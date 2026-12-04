"""What a game's settings are predicted to cost the host's machine, and the settings recommended for it:
the first page of the Set up game page.

The machine is read by cli.py, which runs on it, and handed to the app when it starts (MACHINE_THREADS,
MACHINE_MEMORY_GB, GAME_MEMORY_GB): the app is in a container and cannot see the machine itself. Run
outside Docker with none of those set, the app reads the processor's threads and says the rest is not known.

Everything here is a rough sum. Its unit costs were measured once, on one machine, by tools/bench.py
(docs/benchmarking.md): what a chunk kept running costs a tick and the memory, what a busy turtle costs,
and what one scan a second costs at a given radius. A setting's worst case is its number times that unit
cost, times the teams where the setting is per team. Turtle moves and scans are work computers ask of the
tick, and all of that work together never takes more than the computer time per tick: past it, the work
waits its turn instead of the tick growing. Computers' programs run off the tick, on the one thread
ComputerCraft gives them all: the first busy computer keeps one core of the machine busy, and more share it.
The settings that have no measurement yet (citizens, the scanners' free radius) go by the load asked for
alone: first guesses, named as such in the answer.
"""

import os

from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field

from .auth import Login, host
from .config import settings
from .setup import FIELDS, MAX_TEAMS, MOST_PEOPLE

router = APIRouter(prefix="/api/game/setup", tags=["game setup"])

TICK_MS = 50.0
# Measured 2026-12-03 on one machine (16 threads, 48 GB, 16 GB for the server), by tools/bench.py.
TICK_MS_PER_CHUNK = 0.003  # a running chunk's slice of a tick: the fit is 0.00285, and its line bends upward
GB_PER_CHUNK = 0.00015  # 150 KB a chunk in memory: also taken for a chunk only in view, an upper bound
PACK_GB = 1.0  # what the pack needs before anyone has joined: 0.81 GB in use, rounded up
TICK_MS_PER_TURTLE = 0.0068  # a turtle moving without rest
GB_PER_TURTLE = 0.0009
# One geo scan a second, in ms a tick, by the radius it scans: roughly the volume scanned. Between the
# radii measured it is drawn straight across the volume, and past the last it grows with the volume.
GEO_MS_PER_SCAN = {8: 0.105, 16: 0.58, 24: 1.65}
GB_PER_GEO_SCANNER = 0.028  # at radius 8: wider radii's heap readings wandered
# One environment scan a second, in ms a tick, at any radius: the world measured had few entities to find,
# and in a world full of mobs and citizens it will cost more.
ENVIRONMENT_MS_PER_SCAN = 0.019
GB_PER_ENVIRONMENT_DETECTOR = 0.0013
# The cores computers' programs keep busy off the tick, however many there are: one busy computer read 1.04
# above the idle server, 200 read 1.06. ComputerCraft runs them all on computer_threads threads (1 in the
# pack), so more computers each run slower instead of costing more. What they add to the tick did not fit a
# line (R2 0.5; 0.3 ms from 1 to 200) and is left out.
COMPUTER_CORES = 1.1
PREGENERATION_CHUNKS_PER_SECOND = 44.0  # Chunky making new world, the server doing nothing else

LEVELS = ["Low", "Moderate", "High", "Ultra-High"]
STEPS = 18  # from the leanest settings a recommendation weighs to the fullest
# the settings a recommendation sets by the load asked for alone, Low to Ultra-High
GUESSES: dict[str, list[float]] = {
    "max_active_citizens": [100, 150, 250, 400],
    "scan_free_radius": [8, 8, 12, 16],
}
HOSTS = {401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}}


def level(share: float) -> int:
    """0 Low to 3 Ultra-High, from a share of what there is: of a tick, or of the game's memory."""
    return 0 if share < 0.4 else 1 if share < 0.7 else 2 if share < 1.0 else 3


def geo_ms_per_scan(radius: float) -> float:
    """What one geo scan a second at this radius costs a tick, in ms."""
    volume = lambda r: (2 * r + 1) ** 3  # noqa: E731
    radii = sorted(GEO_MS_PER_SCAN)
    if radius <= radii[0]:
        return GEO_MS_PER_SCAN[radii[0]]
    for low, high in zip(radii, radii[1:]):
        if radius <= high:
            part = (volume(radius) - volume(low)) / (volume(high) - volume(low))
            return GEO_MS_PER_SCAN[low] + part * (GEO_MS_PER_SCAN[high] - GEO_MS_PER_SCAN[low])
    return GEO_MS_PER_SCAN[radii[-1]] * volume(radius) / volume(radii[-1])


def scans_a_second(scanners: float, cooldown: float, per_minute: float) -> float:
    """A team's scans a second at most: each scanner as often as its cooldown allows, all of them together
    no more than the team's scans a minute. 0 scanners is no limit on them: the scans a minute alone hold."""
    return min(scanners / cooldown, per_minute / 60) if scanners else per_minute / 60


class Machine(BaseModel):
    threads: int = Field(description="The processor's threads.")
    memory_gb: int | None = Field(description="The machine's memory, or null: not known.")
    game_gb: int = Field(description="The memory the game is given to run in. When it was not read, a guess: half the machine's, 16 at most, or 8.")
    game_gb_known: bool = Field(description="Whether game_gb was read from the machine (the server's memory setting, or the Prism Launcher instance's) and is not a guess.")
    read_by: str = Field(description='"menu": cli.py read the machine it runs on. "app": the app read what it could see itself, which in a container is not the host\'s machine.')
    pregeneration_chunks_per_second: float = Field(description="How fast the world is made before play starts, in chunks a second: measured once, on one machine, and not on this one. For the page's estimate of how long spawn zone generation takes.")


def machine_now() -> Machine:
    memory = settings.machine_memory_gb or None
    guess = min(16, max(4, memory // 2)) if memory else 8
    return Machine(threads=settings.machine_threads or os.cpu_count() or 4, memory_gb=memory,
                   game_gb=settings.game_memory_gb or guess, game_gb_known=settings.game_memory_gb > 0,
                   read_by="menu" if settings.machine_threads > 0 else "app",
                   pregeneration_chunks_per_second=PREGENERATION_CHUNKS_PER_SECOND)


def number(name: str, description: str):
    f = FIELDS[name]
    return Field(default=f.start, ge=f.low, le=f.high, description=description)


class Size(BaseModel):
    players: int = Field(ge=1, le=MOST_PEOPLE, description="Players in the game.")
    spectators: int = Field(default=0, ge=0, le=MOST_PEOPLE, description="Spectators the game has room for; 0 when there are none.")
    game_gb: int | None = Field(default=None, ge=1, le=1024, description="The memory the game is given, to weigh against; left out, the machine's own (GET /api/game/setup/machine).")


class Weighed(Size):
    teams: int = Field(ge=1, le=MAX_TEAMS, description="Teams in the game: the limits per team are multiplied by it.")
    view_distance: int = number("view_distance", "View distance, in chunks.")
    simulation_distance: int = number("simulation_distance", "Simulation distance, in chunks.")
    max_hives: int = number("max_hives", "Hives at most.")
    active_chunks_per_team: int = number("active_chunks_per_team", "Active chunks per team.")
    computer_ms_per_tick: int = number("computer_ms_per_tick", "Computer time per tick, in ms.")
    computers_per_team: int = number("computers_per_team", "Computers per team.")
    turtles_per_team: int = number("turtles_per_team", "Turtles per team.")
    chunk_loading_turtles_per_team: int = number("chunk_loading_turtles_per_team", "Chunk-loading turtles per team; 0 is not allowed.")
    geo_scanners_per_team: int = number("geo_scanners_per_team", "Geo scanners per team; 0 is no limit, and is priced as the most the setting goes to.")
    geo_scans_per_minute_per_team: int = number("geo_scans_per_minute_per_team", "Geo scans a minute per team, all its scanners together.")
    block_scan_cooldown: float = number("block_scan_cooldown", "Block scanner cooldown, in seconds.")
    environment_detectors_per_team: int = number("environment_detectors_per_team", "Environment detectors per team; 0 is no limit, and is priced as the most the setting goes to.")
    environment_scans_per_minute_per_team: int = number("environment_scans_per_minute_per_team", "Environment scans a minute per team, all its detectors together.")
    entity_scan_cooldown: float = number("entity_scan_cooldown", "Entity scanner cooldown, in seconds.")
    scan_max_radius: int = number("scan_max_radius", "Scanner max radius, in blocks: a scan is priced at it.")


class Impact(BaseModel):
    ticking_chunks: int = Field(description="Chunks kept running: everyone's simulation distance, every hive's active chunks, and the chunk-loading turtles'.")
    tick_percent: int = Field(description="How much of each 50 ms tick the world and the computers' work on it are predicted to use.")
    ticks_per_second: int = Field(description="The ticks a second the game is predicted to manage: 20 while a tick fits in its 50 ms.")
    computer_percent: int = Field(description="How much of the computer time per tick the turtles and scanners ask for at their busiest. Over 100, their work waits its turn instead of slowing the tick.")
    computer_cores: float = Field(description="The processor cores the computers' programs keep busy off the tick at their busiest: the thread ComputerCraft runs them all on, however many there are.")
    threads: int = Field(description="The processor's threads they were weighed against.")
    memory_gb: float = Field(description="The memory the game is predicted to need.")
    game_gb: int = Field(description="The memory it was weighed against.")
    level: int = Field(description="0 Low, 1 Moderate, 2 High, 3 Ultra-High: the worse of the tick and the memory.")
    level_name: str = Field(description="The level in words.")
    settings: dict[str, int] = Field(description="What each setting that has a sum costs alone, as a level, by its id. Settings that work together share one: hives and active chunks per team; geo scanners, their scans a minute, their cooldown and the scanners' max radius; environment detectors, their scans a minute and their cooldown.")


def impact_of(slots: int, teams: int, values: dict, game_gb: int, threads: int, all_used: bool = False) -> Impact:
    """The cost of a full game at its worst: everyone online, spectators too, and far from the others, and
    every team's turtles and scanners as busy as their limits allow. `values` are the settings by id, those
    Weighed has. With `all_used`, the computer time is counted as all used, whatever asks for it."""
    v = values
    running, seen = (2 * v["simulation_distance"] + 1) ** 2, (2 * v["view_distance"] + 1) ** 2
    hives = v["max_hives"] * v["active_chunks_per_team"]
    loaders = teams * v["chunk_loading_turtles_per_team"]
    kept = hives + loaders
    ticking = slots * running + kept

    turtles = teams * v["turtles_per_team"]
    # no limit on scanners: their memory is priced as the most the setting goes to
    geo_scanners = v["geo_scanners_per_team"] or FIELDS["geo_scanners_per_team"].high
    detectors = v["environment_detectors_per_team"] or FIELDS["environment_detectors_per_team"].high
    geo = teams * scans_a_second(v["geo_scanners_per_team"], v["block_scan_cooldown"], v["geo_scans_per_minute_per_team"])
    environment = teams * scans_a_second(v["environment_detectors_per_team"], v["entity_scan_cooldown"], v["environment_scans_per_minute_per_team"])
    turtle_ms, geo_ms = turtles * TICK_MS_PER_TURTLE, geo * geo_ms_per_scan(v["scan_max_radius"])
    environment_ms = environment * ENVIRONMENT_MS_PER_SCAN
    asked = turtle_ms + geo_ms + environment_ms
    computer_ms = v["computer_ms_per_tick"] if all_used else min(v["computer_ms_per_tick"], asked)  # work past it waits

    tick_percent = round((ticking * TICK_MS_PER_CHUNK + computer_ms) / TICK_MS * 100)
    memory = (PACK_GB + (slots * seen + kept) * GB_PER_CHUNK + turtles * GB_PER_TURTLE
              + teams * (geo_scanners * GB_PER_GEO_SCANNER + detectors * GB_PER_ENVIRONMENT_DETECTOR))
    worst = level(max(tick_percent / 100, memory / game_gb))

    def chunks_level(chunks: int) -> int:
        return level(max(chunks * TICK_MS_PER_CHUNK / TICK_MS, chunks * GB_PER_CHUNK / game_gb))

    geo_level = level(max(geo_ms / TICK_MS, teams * geo_scanners * GB_PER_GEO_SCANNER / game_gb))
    environment_level = level(environment_ms / TICK_MS)
    return Impact(
        ticking_chunks=ticking, tick_percent=tick_percent,
        ticks_per_second=20 if tick_percent <= 100 else max(1, round(2000 / tick_percent)),
        computer_percent=round(asked / v["computer_ms_per_tick"] * 100), computer_cores=COMPUTER_CORES, threads=threads,
        memory_gb=round(memory, 1), game_gb=game_gb, level=worst, level_name=LEVELS[worst],
        settings={"view_distance": level(slots * seen * GB_PER_CHUNK / game_gb),
                  "simulation_distance": level(slots * running * TICK_MS_PER_CHUNK / TICK_MS),
                  "max_hives": chunks_level(hives), "active_chunks_per_team": chunks_level(hives),
                  "chunk_loading_turtles_per_team": chunks_level(loaders),
                  "computer_ms_per_tick": level(computer_ms / TICK_MS),
                  "computers_per_team": level(COMPUTER_CORES / threads),
                  "turtles_per_team": level(max(turtle_ms / TICK_MS, turtles * GB_PER_TURTLE / game_gb)),
                  "geo_scanners_per_team": geo_level, "geo_scans_per_minute_per_team": geo_level,
                  "block_scan_cooldown": geo_level, "scan_max_radius": geo_level,
                  "environment_detectors_per_team": environment_level,
                  "environment_scans_per_minute_per_team": environment_level, "entity_scan_cooldown": environment_level})


def fitted(name: str, value: float) -> float:
    """A value put inside the setting's range, on one of its steps."""
    f = FIELDS[name]
    value = min(f.high, max(f.low, f.low + round((value - f.low) / f.step) * f.step))
    return round(value, 1) if f.step < 1 else int(value)


@router.get("/machine", response_model=Machine, summary="The machine the game is hosted on", responses=HOSTS)
def machine(who: Login = Depends(host)) -> Machine:
    """For the host's Set up game page: the processor's threads, the machine's memory and the memory the
    game is given, as cli.py read them when it started the app. A reading, not a measurement of the game.
    What could not be read is said to be a guess. Needs the host's login."""
    return machine_now()


@router.post("/impact", response_model=Impact, summary="What these settings are predicted to cost the machine", responses=HOSTS)
def impact(sent: Weighed, who: Login = Depends(host)) -> Impact:
    """For the host's Set up game page: the predicted cost of a full game with these settings, as a share
    of each tick and of the game's memory, a level from Low to Ultra-High, and the level of each setting
    that has a sum of its own. Rough sums from one machine's measurements. Nothing is saved. Needs the
    host's login."""
    values = sent.model_dump(exclude={"players", "spectators", "game_gb", "teams"})
    now = machine_now()
    return impact_of(sent.players + sent.spectators, sent.teams, values, sent.game_gb or now.game_gb, now.threads)


class Wanted(Size):
    teams: int = Field(ge=1, le=MAX_TEAMS, description="Teams in the game.")
    max_hives: int = number("max_hives", "Hives at most: the recommendation is made for it, and does not change it.")
    load: int = Field(ge=0, le=3, description="The server load aimed for, 0 Low to 3 Ultra-High: an aim, not a limit. The settings recommended are the fullest that still rate it.")


class Recommended(BaseModel):
    values: dict[str, float] = Field(description="The settings recommended, by id, each inside its range.")
    guessed: list[str] = Field(description="The ids among them that have no sum yet and go by the load asked for alone: first guesses.")
    impact: Impact = Field(description="What the recommended settings are predicted to cost.")


@router.post("/recommend", response_model=Recommended, summary="The performance settings recommended for a game of this size", responses=HOSTS)
def recommend(sent: Wanted, who: Login = Depends(host)) -> Recommended:
    """For the host's Set up game page: the performance settings recommended on this machine for so many
    hives, teams, players and spectators, at the server load asked for. First the world: view distance, simulation
    distance, active chunks per team, chunk-loading turtles and computer time are raised together, step by
    step, counting the computer time as all used, and the fullest step that still rates the load asked for
    is taken (the leanest, if even that rates worse). Then the computers' work: turtles,
    scanners, their scans a minute, cooldowns and the scanners' max radius are raised together, and the
    fullest step whose work fits in that computer time is taken, with the computers raised beside the
    turtles: they cost the machine the same however many there are. The rest (citizens, the scanners' free
    radius) are first guesses by the load alone, listed in "guessed". Pregeneration is not among them:
    it is done before anyone plays and costs a running game nothing. Nothing is saved. Needs the host's
    login."""
    now = machine_now()
    slots, game_gb = sent.players + sent.spectators, sent.game_gb or now.game_gb

    def world(step: int) -> dict[str, float]:
        return {"view_distance": fitted("view_distance", 6 + step),
                "simulation_distance": fitted("simulation_distance", 5 + (step * 2 + 1) // 3),  # always under the view distance
                "active_chunks_per_team": fitted("active_chunks_per_team", 25 * (step + 1)),
                "chunk_loading_turtles_per_team": fitted("chunk_loading_turtles_per_team", 1 + step // 2),
                "computer_ms_per_tick": fitted("computer_ms_per_tick", 4 + step)}

    def computers(step: int) -> dict[str, float]:
        return {"computers_per_team": fitted("computers_per_team", 20 + 10 * step),
                "turtles_per_team": fitted("turtles_per_team", 20 + 10 * step),
                "geo_scanners_per_team": fitted("geo_scanners_per_team", 2 + step),
                "geo_scans_per_minute_per_team": fitted("geo_scans_per_minute_per_team", 30 + 10 * step),
                "block_scan_cooldown": fitted("block_scan_cooldown", 3 - step / 6),
                "environment_detectors_per_team": fitted("environment_detectors_per_team", 2 + step),
                "environment_scans_per_minute_per_team": fitted("environment_scans_per_minute_per_team", 30 + 10 * step),
                "entity_scan_cooldown": fitted("entity_scan_cooldown", 3 - step / 6),
                "scan_max_radius": fitted("scan_max_radius", 16 + 2 * step)}

    def cost(values: dict[str, float], all_used: bool = False) -> Impact:
        return impact_of(slots, sent.teams, values | {"max_hives": sent.max_hives}, game_gb, now.threads, all_used)

    step = STEPS
    while step > 0 and cost(world(step) | computers(0), all_used=True).level > sent.load:
        step -= 1
    chosen = world(step)

    def too_much(values: dict[str, float]) -> bool:
        weighed = cost(values)
        return weighed.computer_percent > 100 or weighed.level > sent.load

    step = STEPS
    while step > 0 and too_much(chosen | computers(step)):
        step -= 1
    values = chosen | computers(step)
    guesses = {name: fitted(name, by_load[sent.load]) for name, by_load in GUESSES.items()}
    return Recommended(values=values | guesses, guessed=list(guesses), impact=cost(values))
