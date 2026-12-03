"""Measures what the things a game's settings allow cost a dedicated server, so the sums on the app's Set up
game page (backend/app/performance.py) can be measurements and not guesses. The runbook, with what each
scenario is for and what to do with its numbers, is docs/benchmarking.md.

    python tools/bench.py prepare [--radius BLOCKS]   a server of its own in bench/server, an app of its own to pair it
                                                      with, a world made and pregenerated; run once
    python tools/bench.py run SCENARIO ...            measure scenarios (or: all), one server start for them all
    python tools/bench.py list                        the scenarios
    python tools/bench.py report                      fit a cost per unit to everything measured: bench/report.md
    python tools/bench.py console                     the bench server with its console in this window, to look around

Nothing here touches the host's own server (server/), app (port 8200) or database (hivecraft_v2):

  - the server is a copy of server/ in bench/server, with a world of its own, on port 25599;
  - a world is frozen unless the app is running and paired with it, so the harness runs an app of its own,
    from backend/.venv on port 8299, on a database of its own (hivecraft_v2_bench) in the compose Postgres.

What is measured: the server's mean tick time (/neoforge tps, the mean of its last 100 ticks, sampled every
few seconds), the processor time the server's process used while it was sampled (as cores kept busy: work
off the tick, such as ComputerCraft's own threads, shows here and not in the tick), and the heap in use after
a collection (jcmd). A scenario raises one thing level by level
(chunks kept running, computers, turtles, scanners) and measures at each; report fits a line through them.

Most of the Config settings are only recorded by the mod so far, not enforced (LiveSettings.java), so what
is measured is the cost of a thing a setting allows, not of the setting: a team allowed 50 computers costs
what 50 computers cost.

Standard library only. Needs Docker running (for the database) and server/ set up (run_cli server-setup).
"""

from __future__ import annotations

import argparse
import ctypes
import http.cookiejar
import json
import os
import re
import secrets
import shutil
import statistics
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
from datetime import datetime
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import server  # noqa: E402  (tools/server.py)
from backup import Problem, read_env_file  # noqa: E402

REPO = Path(__file__).resolve().parent.parent
BENCH = REPO / "bench"
SERVER = BENCH / "server"
RESULTS = BENCH / "results"
LOGS = BENCH / "logs"
STATE = BENCH / "state.json"  # the bench app's pairing key, and what prepare measured
WINDOWS = os.name == "nt"

APP_PORT = 8299
GAME_PORT = 25599
DATABASE = "hivecraft_v2_bench"
DB_CONTAINER = "hivecraft-v2-db-1"
SEED = "hivecraft-bench"
PREGENERATE = 560  # blocks around 0,0 made before anything is measured: room for 4096 chunks kept running
HEIGHT = 200  # where computers and turtles are placed: in the air, clear of the land
DEEP = 30  # where scanners are placed: under the ground, with blocks around them to find
TILE = 16  # chunks along one side of a forceload: /forceload takes 256 chunks at most at once

# ---------------------------------------------------------------- the bench app


def env(key: str, default: str = "") -> str:
    return os.environ.get(key) or read_env_file(REPO / ".env").get(key) or default


def database_url() -> str:
    return f"postgresql+psycopg://hive:{env('POSTGRES_PASSWORD', 'hivecraft')}@127.0.0.1:{env('DB_PORT', '5433')}/{DATABASE}"


def backend_python() -> str:
    python = REPO / "backend" / ".venv" / ("Scripts/python.exe" if WINDOWS else "bin/python")
    if not python.is_file():
        raise Problem(f"The app's own Python is not there: {python}. Run dev.py run once, which makes backend/.venv.")
    return str(python)


def run(*command: str, cwd: Path = REPO, extra: dict[str, str] | None = None) -> subprocess.CompletedProcess:
    return subprocess.run(command, cwd=cwd, env={**os.environ, **(extra or {})}, capture_output=True, text=True)


def need_database() -> None:
    """The compose database, started if it is not running. The app's own container is left as it is."""
    up = run("docker", "compose", "up", "-d", "--wait", "db")
    if up.returncode != 0:
        raise Problem(f"The database did not start. Is Docker running?\n{up.stderr.strip()}")


class App:
    """The bench's own app: the API alone, run from backend/.venv for as long as this is open."""

    def __init__(self) -> None:
        self.address = f"http://127.0.0.1:{APP_PORT}"
        self.cookies = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.process: subprocess.Popen | None = None

    def __enter__(self) -> "App":
        need_database()
        LOGS.mkdir(parents=True, exist_ok=True)
        log = open(LOGS / "app.log", "a", encoding="utf-8")
        self.process = subprocess.Popen(
            [backend_python(), "-m", "uvicorn", "app.main:app", "--port", str(APP_PORT)], cwd=REPO / "backend",
            env={**os.environ, "DATABASE_URL": database_url()}, stdout=log, stderr=subprocess.STDOUT)
        for _ in range(60):
            if self.process.poll() is not None:
                raise Problem(f"The bench app stopped as it started: see {LOGS / 'app.log'}.")
            try:
                if self.ask("/api/health")["database"] == "ok":
                    return self
            except (OSError, Problem):
                pass
            time.sleep(0.5)
        raise Problem(f"The bench app did not answer on port {APP_PORT}: see {LOGS / 'app.log'}.")

    def __exit__(self, *_) -> None:
        if self.process and self.process.poll() is None:
            self.process.terminate()
            try:
                self.process.wait(10)
            except subprocess.TimeoutExpired:
                self.process.kill()

    def ask(self, path: str, method: str = "GET", send: dict | None = None) -> dict:
        request = urllib.request.Request(self.address + path, method=method, data=None if send is None else json.dumps(send).encode(),
                                         headers={"Content-Type": "application/json"})
        try:
            with self.cookies.open(request, timeout=20) as response:
                return json.load(response)
        except urllib.error.HTTPError as refused:
            raise Problem(f"The bench app answered {refused.code} to {method} {path}: {refused.read().decode(errors='replace')[:300]}") from refused


def make_app_database() -> None:
    need_database()
    for command in ("dropdb --if-exists --force", "createdb"):
        done = run("docker", "exec", DB_CONTAINER, *command.split(), "-U", "hive", DATABASE)
        if done.returncode != 0:
            raise Problem(f"{command.split()[0]} {DATABASE} failed: {done.stderr.strip()}")
    migrated = run(backend_python(), "-m", "alembic", "upgrade", "head", cwd=REPO / "backend", extra={"DATABASE_URL": database_url()})
    if migrated.returncode != 0:
        raise Problem(f"The bench database could not be made ready:\n{migrated.stderr.strip()[-800:]}")


def make_game(app: App) -> str:
    """A host, a submitted setup and a pairing key in the bench app. The answer is the key."""
    app.ask("/api/auth/host/setup", "POST", {"username": "Bench", "password": secrets.token_urlsafe(18)})
    form = app.ask("/api/game/setup/form")
    setup = {"world_name": "bench", "seed": SEED, "port": GAME_PORT,
             # nothing may hold the world: no pregeneration of the mod's own, nobody to wait for
             "pregeneration_radius": 0, "player_start_type": "any",
             "approved": [section["id"] for section in form["sections"]]}
    app.ask("/api/game/setup", "PUT", setup)
    app.ask("/api/game/setup/submit", "POST")
    return app.ask("/api/game/key", "POST")["pairing_key"]


# ---------------------------------------------------------------- the bench server


def copy_server() -> None:
    """bench/server: the host's server as it is set up, without its world. The licence the host agreed to
    for server/ comes with it: the same machine, the same server."""
    source = server.server_dir()
    if not server.installed(source) or not server.agreed(source):
        raise Problem(f"There is no server set up in {source}. Set one up first: run_cli server-setup (it asks you to agree to Minecraft's licence).")
    if SERVER.exists():
        shutil.rmtree(SERVER)
    skip = shutil.ignore_patterns("world", "logs", "crash-reports", server.SETUP_FILE, "*.log", "session.lock")
    shutil.copytree(source, SERVER, ignore=skip)
    unpowered()


def unpowered() -> None:
    """The pack's computers need energy to run (cc_battery), and one placed by a command has none. The
    bench is of what computing costs, not of wiring: its server's computers run without."""
    file = SERVER / "config" / "cc_battery-common.toml"
    if file.is_file():
        file.write_text(re.sub(r"(?m)^requireEnergy\s*=\s*true", "requireEnergy = false", file.read_text(encoding="utf-8")), encoding="utf-8")


def free_scans(radius: int) -> None:
    """A scan wider than the free radius is paid for in energy, and a scanner placed by a command has none:
    it refuses. So the bench server scans free out to the radius being measured (never less than the pack's 8)."""
    file = SERVER / "config" / "Advancedperipherals" / "peripherals.toml"
    if file.is_file():
        text = re.sub(r"(?m)^(\s*scan(?:Blocks|Entities)MaxFreeRadius\s*=\s*)\d+", rf"\g<1>{max(radius, 8)}", file.read_text(encoding="utf-8"))
        text = re.sub(r"(?m)^(\s*scan(?:Blocks|Entities)MaxCostRadius\s*=\s*)\d+", rf"\g<1>{max(radius, 24)}", text)
        new = file.with_suffix(".new")
        new.write_text(text, encoding="utf-8")
        os.replace(new, file)


def cpu_seconds(pid: int) -> float | None:
    """The processor time a process has used so far, user and kernel, in seconds, on all its threads; None
    when it cannot be read."""
    if WINDOWS:
        kernel32 = ctypes.windll.kernel32
        handle = kernel32.OpenProcess(0x1000, False, pid)  # PROCESS_QUERY_LIMITED_INFORMATION
        if not handle:
            return None
        try:
            times = [ctypes.c_ulonglong() for _ in range(4)]  # created, exited, kernel, user: FILETIMEs of 100 ns
            if not kernel32.GetProcessTimes(handle, *[ctypes.byref(t) for t in times]):
                return None
            return (times[2].value + times[3].value) / 1e7
        finally:
            kernel32.CloseHandle(handle)
    try:
        fields = Path(f"/proc/{pid}/stat").read_text().rsplit(")", 1)[1].split()
        return (int(fields[11]) + int(fields[12])) / os.sysconf("SC_CLK_TCK")  # utime and stime
    except (OSError, ValueError, IndexError):
        return None


class Game:
    """The bench server, running: its console written to, its log read."""

    def __init__(self, echo: bool = False) -> None:
        self.lines: list[str] = []
        self.echo = echo
        java = server.find_java()
        self.jcmd = str(Path(java).with_name("jcmd.exe" if WINDOWS else "jcmd"))
        arguments = next(iter(sorted(SERVER.glob(f"libraries/net/neoforged/neoforge/*/{'win' if WINDOWS else 'unix'}_args.txt"))), None)
        if arguments is None:
            raise Problem(f"{SERVER} is not a NeoForge server. Run: python tools/bench.py prepare")
        LOGS.mkdir(parents=True, exist_ok=True)
        self.log = open(LOGS / f"server-{datetime.now():%Y%m%d-%H%M%S}.log", "w", encoding="utf-8")
        self.process = subprocess.Popen(
            [java, "@user_jvm_args.txt", f"@{arguments.relative_to(SERVER).as_posix()}", "nogui"], cwd=SERVER,
            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace", bufsize=1)
        threading.Thread(target=self.read, daemon=True).start()

    def read(self) -> None:
        for line in self.process.stdout:
            self.lines.append(line.rstrip("\n"))
            self.log.write(line)
            self.log.flush()
            if self.echo:
                print(line, end="")

    def send(self, command: str) -> int:
        """Types a command into the console. The answer is where the log stood, to wait from."""
        at = len(self.lines)
        if self.process.poll() is not None:
            raise Problem(f"The server has stopped: see {self.log.name}.")
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()
        return at

    def wait(self, pattern: str, since: int = 0, seconds: float = 60, what: str = "") -> re.Match:
        """The first line of the log from `since` on that the pattern is found in."""
        until = time.monotonic() + seconds
        seen = since
        while time.monotonic() < until:
            while seen < len(self.lines):
                found = re.search(pattern, self.lines[seen])
                if found:
                    return found
                seen += 1
            if self.process.poll() is not None:
                raise Problem(f"The server stopped while waiting for {what or pattern}: see {self.log.name}.")
            time.sleep(0.2)
        raise Problem(f"Waited {seconds:.0f} s for {what or pattern} and it did not come: see {self.log.name}.")

    def ask(self, command: str, pattern: str, seconds: float = 30) -> re.Match:
        return self.wait(pattern, self.send(command), seconds, f'the answer to "{command}"')

    def started(self) -> None:
        self.wait(r'Done \([\d.]+s\)! For help', seconds=900, what="the server to start")
        # A world is held (frozen) until the app has answered the game. A new world says "the world runs"
        # when it is let go; one started again is paired before its first tick and is never held at all.
        self.wait(r"HiveCraft: (the world runs|the app at \S+ is paired with this world)", seconds=90, what="the app to answer the game")
        time.sleep(8)  # past the mod's next look at the link
        if "frozen" in self.ask("tick query", r"The game is .*").group(0):
            said = [line for line in self.lines if "HiveCraft:" in line][-5:]
            raise Problem("The world is held, so nothing in it runs and nothing can be measured. The mod said:\n  " + "\n  ".join(said))

    def tick_ms(self) -> float:
        """The mean of the last 100 ticks, in ms, as NeoForge counts it."""
        # "Overall: 20.000 TPS (0.190 ms/tick)"
        return float(self.ask("neoforge tps", r"Overall: [\d.,]+ TPS \(([\d.,]+) ms/tick\)").group(1).replace(",", "."))

    def heap_gb(self) -> float | None:
        """The heap in use after a collection, in GB; None when jcmd cannot say."""
        try:
            subprocess.run([self.jcmd, str(self.process.pid), "GC.run"], capture_output=True, text=True, timeout=60)
            time.sleep(2)
            told = subprocess.run([self.jcmd, str(self.process.pid), "GC.heap_info"], capture_output=True, text=True, timeout=60).stdout
        except (OSError, subprocess.TimeoutExpired):
            return None
        used = re.search(r"used (\d+)K", told)
        return round(int(used.group(1)) / 1024**2, 3) if used else None

    def measure(self, settle: float, samples: int, every: float = 6) -> dict:
        """Waits for the world to settle, then samples the tick time. 100 ticks are 5 s, so samples 6 s
        apart do not share ticks. The processor time is read over the same while: the cores the server's
        process kept busy, on and off the tick."""
        time.sleep(settle)
        ticks = []
        cpu_before, began = cpu_seconds(self.process.pid), time.monotonic()
        for _ in range(samples):
            ticks.append(self.tick_ms())
            time.sleep(every)
        cpu_after, ended = cpu_seconds(self.process.pid), time.monotonic()
        cores = round((cpu_after - cpu_before) / (ended - began), 3) if cpu_before is not None and cpu_after is not None else None
        ticks.sort()
        return {"tick_ms": round(statistics.mean(ticks), 3), "tick_ms_median": round(statistics.median(ticks), 3),
                "tick_ms_max": ticks[-1], "samples": samples, "cpu_cores": cores, "heap_gb": self.heap_gb()}

    def stop(self) -> None:
        if self.process.poll() is None:
            try:
                self.send("stop")
                self.process.wait(180)
            except (Problem, subprocess.TimeoutExpired, OSError):
                self.process.kill()
        self.log.close()


# ---------------------------------------------------------------- what is placed in the world


def tiles(count: int) -> list[tuple[int, int]]:
    """Where `count` forceload tiles go, in chunks: a square of tiles around 0,0, filled row by row."""
    side = 1
    while side * side < count:
        side += 1
    start = -(side * TILE) // 2
    return [(start + (n % side) * TILE, start + (n // side) * TILE) for n in range(count)]


def keep_running(game: Game, chunks: int, have: int = 0) -> None:
    """Keeps `chunks` chunks running (a multiple of 256), of which `have` are kept already."""
    wanted, laid = tiles(chunks // (TILE * TILE)), have // (TILE * TILE)
    if laid and tiles(laid) != wanted[:laid]:  # the square grew a side: lay it all again
        game.ask("forceload remove all", r"forceload|force loaded|No chunks", 60)
        laid = 0
    for x, z in wanted[laid:]:
        game.ask(f"forceload add {x * 16} {z * 16} {(x + TILE) * 16 - 1} {(z + TILE) * 16 - 1}", r"force loaded|Marked|No chunks were", 120)


def spots(count: int, y: int, apart: int = 3) -> list[tuple[int, int, int]]:
    """Places for `count` blocks, `apart` apart, inside the first forceload tile's 256 by 256 blocks."""
    side = 240 // apart
    if count > side * side:
        raise Problem(f"There is room for {side * side} at most.")
    return [(-120 + (n % side) * apart, y, -120 + (n // side) * apart) for n in range(count)]


def write_program(computer: int, lua: str) -> None:
    folder = SERVER / "world" / "computercraft" / "computer" / str(computer)
    folder.mkdir(parents=True, exist_ok=True)
    (folder / "startup.lua").write_text(lua, encoding="utf-8")


FIRST_COMPUTER = 1000  # the ids the bench's computers have: clear of any the world made itself

# Every program counts the work it has done and writes the count to its own disk every two seconds
# (world/computercraft/computer/<id>/bench), so the harness can see that it ran and how much it did.
COUNTED = """local done, wrote = 0, os.epoch("utc")
local function count()
  done = done + 1
  if os.epoch("utc") - wrote > 2000 then
    local file = fs.open("bench", "w")
    file.write(tostring(done))
    file.close()
    wrote = os.epoch("utc")
  end
end
"""
BUSY = COUNTED + """-- a program that never rests: sums, then yields for the next turn
while true do
  local sum = 0
  for i = 1, 200000 do sum = sum + i end
  count()
  os.queueEvent("bench")
  os.pullEvent("bench")
end
"""
WALK = COUNTED + """-- a turtle that never rests: a step forward, a step back; a step counts when it was taken
while true do
  if turtle.forward() then count() else sleep(0.05) end
  if turtle.back() then count() else sleep(0.05) end
end
"""
SCAN = COUNTED + """-- scans as often as the scanner allows: a refused scan (cooling down) waits a tick
local scanner = peripheral.find("%s")
while true do
  if scanner.%s(%d) then count() else sleep(0.05) end
end
"""


def work_done(computers: int) -> tuple[int, int]:
    """How many of the bench's first `computers` computers have written a count, and the sum of the counts."""
    working = total = 0
    for n in range(computers):
        try:
            total += int((SERVER / "world" / "computercraft" / "computer" / str(FIRST_COMPUTER + n) / "bench").read_text(encoding="utf-8").strip() or 0)
            working += 1
        except (OSError, ValueError):
            pass
    return working, total


def place(game: Game, where: tuple[int, int, int], block: str) -> None:
    x, y, z = where
    said = game.ask(f"setblock {x} {y} {z} {block}", r"Changed the block|Could not set the block|That position is not loaded|Unknown block|Incorrect argument|<--\[HERE\]", 30)
    if said.group(0) not in ("Changed the block", "Could not set the block"):  # "could not" = it is there already
        raise Problem(f"{block} could not be placed at {x} {y} {z}: {said.string.strip()}")


def computers(game: Game, wanted: int, have: int, radius: int) -> None:
    for n, where in enumerate(spots(wanted, HEIGHT)[have:], have):
        write_program(FIRST_COMPUTER + n, BUSY)
        place(game, where, f"computercraft:computer_normal{{ComputerId:{FIRST_COMPUTER + n},On:1b}}")


def turtles(game: Game, wanted: int, have: int, radius: int) -> None:
    for n, where in enumerate(spots(wanted, HEIGHT, apart=4)[have:], have):
        write_program(FIRST_COMPUTER + n, WALK)
        place(game, where, f"computercraft:turtle_normal{{ComputerId:{FIRST_COMPUTER + n},On:1b,Fuel:1000000}}")


def scanners(block: str, peripheral: str, method: str):
    def lay(game: Game, wanted: int, have: int, radius: int) -> None:
        for n, (x, y, z) in enumerate(spots(wanted, DEEP, apart=24)[have:], have):
            write_program(FIRST_COMPUTER + n, SCAN % (peripheral, method, radius))
            place(game, (x, y + 1, z), block)
            place(game, (x, y, z), f"computercraft:computer_normal{{ComputerId:{FIRST_COMPUTER + n},On:1b}}")
    return lay


def chunks(game: Game, wanted: int, have: int, radius: int) -> None:
    keep_running(game, wanted, have)


# name: (what one unit is, the levels measured, how more are laid, whether the first tile must be kept running)
SCENARIOS: dict[str, tuple[str, list[int], object, bool]] = {
    "baseline": ("nothing: the server alone, measured three times, to see how much two measurements differ", [0, 0, 0], lambda *_: None, False),
    "chunks": ("a chunk kept running with nobody near (/forceload): what simulation distance and active chunks cost", [0, 256, 1024, 2304, 4096], chunks, False),
    # ComputerCraft runs every computer's program on computer_threads threads (1 in the pack), so their
    # processor time stops growing once that thread is full: the low levels find where
    "computers": ("a computer running a program that never rests", [0, 1, 2, 5, 10, 50, 100, 200], computers, True),
    "turtles": ("a turtle stepping forward and back without rest", [0, 10, 50, 100, 200], turtles, True),
    "geo_scans": ("a geo scanner scanning as often as it is allowed (--radius, 8 unless given)", [0, 4, 8, 16, 32], scanners("advancedperipherals:geo_scanner", "geo_scanner", "scanBlocks"), True),
    "environment_scans": ("an environment detector scanning for entities as often as it is allowed (--radius)", [0, 4, 8, 16, 32],
                          scanners("advancedperipherals:environment_detector", "environment_detector", "scanEntities"), True),
}


def clear_world(game: Game) -> None:
    """Takes away what a scenario placed, so the next starts from the server alone."""
    game.ask("forceload add -128 -128 127 127", r"force loaded|Marked|No chunks were", 120)
    for block in ("computercraft:computer_normal", "computercraft:turtle_normal", "advancedperipherals:geo_scanner", "advancedperipherals:environment_detector"):
        for y in (HEIGHT, DEEP, DEEP + 1):
            for x in range(-128, 128, 64):  # /fill takes 32768 blocks at most at once
                game.ask(f"fill {x} {y} -128 {x + 63} {y} 127 minecraft:air replace {block}", r"Successfully filled|No blocks were filled|not loaded|Unknown|<--\[HERE\]", 60)
    game.ask("forceload remove all", r"forceload|force loaded|No chunks|Unmarked|Removed", 60)
    shutil.rmtree(SERVER / "world" / "computercraft" / "computer", ignore_errors=True)


def run_scenario(game: Game, name: str, settle: float, samples: int, radius: int) -> list[dict]:
    what, levels, lay, needs_tile = SCENARIOS[name]
    print(f"\n{name}: {what}")
    clear_world(game)
    if needs_tile:
        keep_running(game, TILE * TILE)
    rows, have = [], 0
    for level in levels:
        lay(game, level, have, radius)
        have = max(have, level)
        before, began = work_done(level)[1], time.monotonic()
        measured = game.measure(settle, samples)
        row = {"scenario": name, "level": level, "radius": radius if "scans" in name else None, **measured}
        heap = f", heap {row['heap_gb']} GB" if row["heap_gb"] is not None else ""
        heap += f", {row['cpu_cores']} cores busy" if row.get("cpu_cores") is not None else ""
        work = ""
        if needs_tile and level:
            # a level whose programs did nothing would read as "costs nothing": it is refused instead
            time.sleep(3)
            working, total = work_done(level)
            row |= {"working": working, "work_per_second": round((total - before) / (time.monotonic() - began), 1)}
            if working == 0:
                raise Problem(f"none of the {level} did any work: the blocks were placed but their programs are not running. "
                              f"Look at one with: python tools/bench.py console, then data get block <x> <y> <z>")
            # fewer than all is not a failure: ComputerCraft runs programs a few at a time on threads of
            # its own, and with many busy ones the last have not had their first turn yet
            work = f", {working} of {level} working, {row['work_per_second']} units of work a second"
        rows.append(row)
        print(f"  {level:>5}: {row['tick_ms']:.3f} ms a tick (median {row['tick_ms_median']:.3f}, worst {row['tick_ms_max']:.3f}){heap}{work}")
    clear_world(game)
    return rows


# ---------------------------------------------------------------- the commands


def prepare(radius: int) -> None:
    print(f"Copying the server to {SERVER} ...")
    copy_server()
    print(f"Making the bench app's database ({DATABASE}) ...")
    make_app_database()
    os.environ.update({"SERVER_DIR": str(SERVER), "APP_PORT": str(APP_PORT)})  # tools/server.py reads both
    with App() as app:
        key = make_game(app)
        server.pair(SERVER, key)
        server.set_properties(SERVER / "server.properties", {"server-port": str(GAME_PORT), "motd": "HiveCraft bench", "white-list": "true", "enable-rcon": "false"})
        print("Starting the server for the first time: it makes its world, which takes a few minutes ...")
        game = Game()
        try:
            game.started()
            print(f"The world runs. Pregenerating {radius} blocks around 0,0 with Chunky ...")
            for command in ("chunky world minecraft:overworld", "chunky center 0 0", f"chunky radius {radius}"):
                game.send(command)
                time.sleep(0.5)
            began = time.monotonic()
            done = game.ask("chunky start", r"Task finished for .*?Processed:\s*([\d,.]+) chunks", 3600)
            seconds = time.monotonic() - began
            made = int(re.sub(r"\D", "", done.group(1)))
            idle = game.measure(30, 5)
        finally:
            game.stop()
    state = {"key": key, "prepared_at": datetime.now().isoformat(timespec="seconds"), "pregenerated_blocks": radius,
             "pregeneration": {"chunks": made, "seconds": round(seconds, 1), "chunks_per_second": round(made / seconds, 1), "threads": os.cpu_count()},
             "idle": idle}
    STATE.write_text(json.dumps(state, indent=2) + "\n", encoding="utf-8")
    print(f"Pregenerated {made} chunks in {seconds:.0f} s: {made / seconds:.1f} a second on {os.cpu_count()} threads.")
    print(f"Idle: {idle['tick_ms']} ms a tick, heap {idle['heap_gb']} GB.\nReady: python tools/bench.py run all")


def prepared() -> dict:
    if not STATE.is_file() or not (SERVER / "world" / "level.dat").is_file():
        raise Problem("The bench is not prepared. Run: python tools/bench.py prepare")
    return json.loads(STATE.read_text(encoding="utf-8"))


def run_scenarios(names: list[str], settle: float, samples: int, radius: int) -> None:
    prepared()
    names = list(SCENARIOS) if names == ["all"] else names
    unknown = [name for name in names if name not in SCENARIOS]
    if unknown:
        raise Problem(f"No such scenario: {', '.join(unknown)}. There are: {', '.join(SCENARIOS)}")
    RESULTS.mkdir(parents=True, exist_ok=True)
    free_scans(radius)
    with App():
        game = Game()
        try:
            game.started()
            for name in names:
                try:
                    rows = run_scenario(game, name, settle, samples, radius)
                except Problem as problem:
                    print(f"  {name} was not measured: {problem}")
                    if game.process.poll() is not None:
                        raise
                    continue
                file = RESULTS / f"{datetime.now():%Y%m%d-%H%M%S}-{name}.json"
                file.write_text(json.dumps({"scenario": name, "settle": settle, "threads": os.cpu_count(), "rows": rows}, indent=2) + "\n", encoding="utf-8")
                print(f"  written to {file.relative_to(REPO)}")
        finally:
            game.stop()


def fit(points: list[tuple[float, float]]) -> tuple[float, float, float]:
    """A line through the points by least squares: its slope, where it starts, and how well it fits (R squared, R2)."""
    xs, ys = [p[0] for p in points], [p[1] for p in points]
    mean_x, mean_y = statistics.mean(xs), statistics.mean(ys)
    spread = sum((x - mean_x) ** 2 for x in xs)
    if spread == 0:
        return 0.0, mean_y, 0.0
    slope = sum((x - mean_x) * (y - mean_y) for x, y in points) / spread
    start = mean_y - slope * mean_x
    total = sum((y - mean_y) ** 2 for y in ys)
    left = sum((y - (start + slope * x)) ** 2 for x, y in points)
    return slope, start, (1 - left / total) if total else 1.0


def report() -> None:
    state = prepared()
    latest: dict[tuple[str, int | None], dict] = {}
    for file in sorted(RESULTS.glob("*.json")):  # by name, which is by time: a later run of a scenario replaces an earlier
        data = json.loads(file.read_text(encoding="utf-8"))
        latest[(data["scenario"], data["rows"][0].get("radius"))] = data
    if not latest:
        raise Problem("Nothing has been measured yet. Run: python tools/bench.py run all")
    lines = ["# Bench report", "", f"Measured on this machine ({os.cpu_count()} threads). Written by `python tools/bench.py report`; what to do with it is in docs/benchmarking.md.", ""]
    made = state["pregeneration"]
    lines += [f"- Pregeneration: {made['chunks']} chunks in {made['seconds']} s, **{made['chunks_per_second']} chunks a second**.",
              f"- The server alone: {state['idle']['tick_ms']} ms a tick, heap {state['idle']['heap_gb']} GB.", "",
              "| Scenario | One unit | ms a tick per unit | R2 | GB of heap per unit | Levels: ms a tick | Levels: cores busy |",
              "| --- | --- | --- | --- | --- | --- | --- |"]
    for (name, radius), data in latest.items():
        rows = data["rows"]
        label = name + (f" (radius {radius})" if radius else "")
        shown = ", ".join(f"{row['level']}: {row['tick_ms']}" for row in rows)
        # cores are not fitted: work off the tick stops growing when its threads are full, so a line misleads
        cores = ", ".join(f"{row['level']}: {row['cpu_cores']}" for row in rows if row.get("cpu_cores") is not None) or "not measured"
        if name == "baseline":
            ticks = [row["tick_ms"] for row in rows]
            lines.append(f"| {label} | no unit: the spread between runs | spread {max(ticks) - min(ticks):.3f} ms | | | {shown} | {cores} |")
            continue
        slope, _, fitness = fit([(row["level"], row["tick_ms"]) for row in rows])
        heaps = [(row["level"], row["heap_gb"]) for row in rows if row["heap_gb"] is not None]
        heap = f"{fit(heaps)[0]:.6f}" if len(heaps) > 1 else "not measured"
        lines.append(f"| {label} | {SCENARIOS[name][0].split(':')[0]} | {slope:.5f} | {fitness:.2f} | {heap} | {shown} | {cores} |")
    lines += ["", "A fit (R2) well under 0.9, or a slope smaller than the baseline's spread, is not a measurement yet: run it again with more samples, or higher levels.", ""]
    (BENCH / "report.md").write_text("\n".join(lines), encoding="utf-8")
    print("\n".join(lines))
    print(f"Written to {(BENCH / 'report.md').relative_to(REPO)}")


def console() -> None:
    prepared()
    with App():
        game = Game(echo=True)
        try:
            game.started()
            print("\nThe bench server runs. Type its commands here; stop ends it.\n")
            for line in sys.stdin:
                if game.process.poll() is not None:
                    break
                game.send(line.strip())
                if line.strip() == "stop":
                    break
        finally:
            game.stop()


def main() -> int:
    parser = argparse.ArgumentParser(description="Measure what the things a game's settings allow cost a dedicated server (docs/benchmarking.md).")
    commands = parser.add_subparsers(dest="command", required=True)
    p = commands.add_parser("prepare", help="make the bench server, its app and its pregenerated world; run once")
    p.add_argument("--radius", type=int, default=PREGENERATE, help=f"blocks around 0,0 to pregenerate ({PREGENERATE})")
    p = commands.add_parser("run", help="measure scenarios")
    p.add_argument("scenarios", nargs="+", help="scenario names, or: all")
    p.add_argument("--settle", type=float, default=45, help="seconds to wait at each level before measuring (45)")
    p.add_argument("--samples", type=int, default=10, help="tick-time samples at each level, 6 s apart (10)")
    p.add_argument("--radius", type=int, default=8, help="the radius scanners scan at (8)")
    commands.add_parser("list", help="the scenarios")
    commands.add_parser("report", help="fit a cost per unit to everything measured")
    commands.add_parser("console", help="run the bench server with its console here")
    args = parser.parse_args()
    try:
        if args.command == "prepare":
            prepare(args.radius)
        elif args.command == "run":
            run_scenarios(args.scenarios, args.settle, args.samples, args.radius)
        elif args.command == "list":
            for name, (what, levels, _, _) in SCENARIOS.items():
                print(f"{name:<18} {what}\n{'':<18} levels: {', '.join(map(str, levels))}")
        elif args.command == "report":
            report()
        else:
            console()
    except Problem as problem:
        print(f"\n{problem}", file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("\nStopped.", file=sys.stderr)
        return 130
    return 0


if __name__ == "__main__":
    sys.exit(main())
