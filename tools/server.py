"""A dedicated server for HiveCraft, set up from the instance the host plays in. cli.py runs it:

    python cli.py server-setup [--key <key>] [--eula] [--world <save>]    install or update the server
    python cli.py server                                    run it; its console is this window. Where the
                                                            app has the game restart to take a changed setup,
                                                            the server stops and is started again here

server-setup, in the server's folder (SERVER_DIR in .env; server/ beside cli.py when that is empty):

    1. downloads the NeoForge installer (the version below, checked against its SHA-256) and installs the server
    2. copies the instance's mods, without the ones a server cannot load, and its config, kubejs and
       defaultconfigs, from GAME_DIR
    3. writes eula.txt once the host has agreed to Minecraft's licence, the memory line in
       user_jvm_args.txt, and a server.properties if there is none
    4. with --world, copies that save from the instance in as the server's world
    5. given the app's pairing key (--key, or typed when asked), fetches the setup the host saved on the
       app's Set up game page and leaves it, with the key, in hivecraft-server.json, which the mod reads
       when the server starts (ServerSetup.java); and writes what a world is made from into
       server.properties: its seed, and the port, difficulty, players and distances

Running it again updates the mods and settings from the instance. It leaves the world, server.properties,
the operators and the whitelist alone. A world that already has a setup or a key keeps its own: the file
only reaches a world without. Standard library only.
"""

from __future__ import annotations

import hashlib
import json
import os
import re
import shutil
import subprocess
import urllib.error
import urllib.request
from pathlib import Path

from backup import Problem, read_env_file

REPO = Path(__file__).resolve().parent.parent
ENV = REPO / ".env"
WINDOWS = os.name == "nt"

NEOFORGE = "21.1.265"  # must be the instance's own version
INSTALLER = f"neoforge-{NEOFORGE}-installer.jar"
INSTALLER_URL = f"https://maven.neoforged.net/releases/net/neoforged/neoforge/{NEOFORGE}/{INSTALLER}"
INSTALLER_SHA256 = "a547ccc30a80a675d1c61d04b55d10c45c39a86971e09731482c50a24399d1a2"
JAVA_VERSION = 21
EULA_URL = "https://aka.ms/MinecraftEULA"
SETUP_FILE = "hivecraft-server.json"  # ServerSetup.FILE in the mod

# jars that crash a dedicated server: they are for the game's window only. Matched on the start of the name.
CLIENT_ONLY = ("sodium", "iris", "moreoverlays", "freecam")
# folders of settings laid over the server's own; mods is handled apart, because stale jars must go
SETTINGS = ("config", "kubejs", "defaultconfigs")

PROPERTIES = """\
# Written by cli.py server-setup. The server adds every line that is missing the first time it starts.
server-port={port}
motd=HiveCraft
difficulty=normal
max-players=20
white-list=false
level-seed=
# HiveCraft treats a level 4 operator as the host
op-permission-level=4
"""


def setting(key: str, default: str = "") -> str:
    return os.environ.get(key) or read_env_file(ENV).get(key) or default


def server_dir() -> Path:
    value = setting("SERVER_DIR")
    return Path(value) if value else REPO / "server"


def instance_dir() -> Path:
    value = setting("GAME_DIR")
    if not value:
        raise Problem("GAME_DIR is not set in .env. Set it to the instance's minecraft folder (the one holding mods).")
    path = Path(value)
    if not (path / "mods").is_dir():
        raise Problem(f"GAME_DIR in .env holds no mods folder: {path}")
    return path


# ---------------------------------------------------------------- java


def java_version(java: str) -> int | None:
    try:
        said = subprocess.run([java, "-version"], capture_output=True, text=True, timeout=30).stderr
    except (OSError, subprocess.SubprocessError):
        return None
    found = re.search(r'version "(\d+)', said)
    return int(found.group(1)) if found else None


def find_java() -> str:
    """Java 21: JAVA_HOME, then the PATH, then the ones Prism downloaded for the instance."""
    name = "java.exe" if WINDOWS else "java"
    candidates = []
    if os.environ.get("JAVA_HOME"):
        candidates.append(str(Path(os.environ["JAVA_HOME"]) / "bin" / name))
    if shutil.which("java"):
        candidates.append(shutil.which("java"))
    game = setting("GAME_DIR")
    if game:  # <prism>/instances/<instance>/minecraft -> <prism>/java/<runtime>/bin/java
        candidates += sorted(str(p) for p in (Path(game).parents[2] / "java").glob(f"*/bin/{name}"))
    for java in candidates:
        if java_version(java) == JAVA_VERSION:
            return java
    raise Problem(
        f"Java {JAVA_VERSION} was not found. Install it (https://adoptium.net/temurin/releases/?version={JAVA_VERSION}) "
        "and either put it on the PATH or set JAVA_HOME to its folder."
    )


def with_java(java: str) -> dict[str, str]:
    """The environment for the server's own start script, which runs whichever java comes first on the PATH."""
    env = dict(os.environ)
    env["PATH"] = str(Path(java).parent) + os.pathsep + env.get("PATH", "")
    return env


# ---------------------------------------------------------------- the steps


def installed(folder: Path) -> bool:
    return (folder / "libraries" / "net" / "neoforged" / "neoforge" / NEOFORGE).is_dir()


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as file:
        for block in iter(lambda: file.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def install(folder: Path, java: str) -> None:
    if installed(folder):
        print(f"NeoForge {NEOFORGE} is already installed.")
        return
    installer = folder / INSTALLER
    if not installer.is_file() or sha256(installer) != INSTALLER_SHA256:
        print(f"Downloading {INSTALLER_URL} ...")
        try:
            urllib.request.urlretrieve(INSTALLER_URL, installer)
        except OSError as exc:
            raise Problem(f"Could not download the NeoForge installer: {exc}") from exc
        if sha256(installer) != INSTALLER_SHA256:
            installer.unlink()
            raise Problem("The NeoForge installer that was downloaded is not the file expected. Nothing was installed.")
    print("Installing the server (this downloads Minecraft and takes a few minutes) ...")
    if subprocess.run([java, "-jar", INSTALLER, "--installServer"], cwd=folder).returncode != 0 or not installed(folder):
        raise Problem("The NeoForge installer failed; the lines above say why.")
    installer.unlink()
    (folder / f"{INSTALLER}.log").unlink(missing_ok=True)


def client_only(jar: Path) -> bool:
    return jar.name.lower().startswith(CLIENT_ONLY)


def version(jar: Path) -> tuple[int, ...]:
    """hivecraft-2.18.0.jar -> (2, 18, 0), so that 2.18 sorts after 2.9."""
    return tuple(int(part) for part in re.findall(r"\d+", jar.stem))


def copy_pack(folder: Path, instance: Path) -> None:
    """The instance's jars, minus the client's own, replace the server's; its settings are laid over the server's."""
    mods = folder / "mods"
    mods.mkdir(exist_ok=True)
    for old in mods.glob("*.jar"):
        old.unlink()
    left_out = []
    copied = 0
    for jar in sorted((instance / "mods").glob("*.jar")):
        if client_only(jar):
            left_out.append(jar.name)
        else:
            shutil.copy2(jar, mods / jar.name)
            copied += 1
    print(f"Copied {copied} mods from {instance / 'mods'}.")
    for name in left_out:
        print(f"  left out (the game's window only): {name}")
    for name in SETTINGS:
        if (instance / name).is_dir():
            shutil.copytree(instance / name, folder / name, dirs_exist_ok=True)
            print(f"Copied {name}.")
    ours = sorted(mods.glob("hivecraft-*.jar"), key=version)
    built = sorted((p for p in (REPO / "mod" / "build" / "libs").glob("hivecraft-*.jar") if "sources" not in p.name), key=version)
    if not ours:
        print("\nWARNING: the instance has no hivecraft jar, so neither has the server.")
    elif built and built[-1].name not in [p.name for p in ours]:
        print(f"\nNote: the instance has {ours[-1].name}, and mod/build/libs has {built[-1].name}. The server got the")
        print("instance's. Players and the server need the same one: update the instance, then run this again.")


def agreed(folder: Path) -> bool:
    file = folder / "eula.txt"
    return file.is_file() and bool(re.search(r"^eula\s*=\s*true\s*$", file.read_text(encoding="utf-8"), re.M | re.I))


def agree(folder: Path, eula: bool) -> bool:
    """Whether the host has agreed to the licence, asking when eula.txt does not say so already."""
    file = folder / "eula.txt"
    if agreed(folder):
        return True
    if not eula:
        print(f"\nA server only starts once you have agreed to the Minecraft End User Licence Agreement:\n  {EULA_URL}")
        try:
            eula = input("Do you agree to it? (yes/no): ").strip().lower() in ("y", "yes")
        except EOFError:
            eula = False
    if eula:
        file.write_text(f"# Agreed to by the host through cli.py server-setup ({EULA_URL})\neula=true\n", encoding="utf-8")
    else:
        print("Not agreed: the server will not start until eula.txt says eula=true.")
    return eula


def memory(folder: Path) -> None:
    amount = setting("SERVER_MEMORY", "16G")  # what the instance is given to play in
    file = folder / "user_jvm_args.txt"
    lines = file.read_text(encoding="utf-8").splitlines() if file.is_file() else []
    lines = [line for line in lines if not line.strip().startswith("-Xmx")] + [f"-Xmx{amount}"]
    file.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"Memory for the server: {amount} (SERVER_MEMORY in .env).")


def properties(folder: Path) -> None:
    file = folder / "server.properties"
    if file.is_file():
        print("server.properties is there already: left as it is.")
        return
    port = setting("SERVER_PORT", "25565")
    file.write_text(PROPERTIES.format(port=port), encoding="utf-8")
    print(f"Wrote server.properties: port {port}, no whitelist. Change it there.")


def set_properties(file: Path, changes: dict[str, str]) -> None:
    """Sets these lines in server.properties, in place where they are there and at the end where not."""
    lines = file.read_text(encoding="utf-8").splitlines()
    left = dict(changes)
    for index, line in enumerate(lines):
        name, sep, _ = line.partition("=")
        if sep and not line.lstrip().startswith("#") and name.strip() in left:
            lines[index] = f"{name.strip()}={left.pop(name.strip())}"
    lines += [f"{name}={value}" for name, value in left.items()]
    file.write_text("\n".join(lines) + "\n", encoding="utf-8")


def app_address() -> str:
    return f"http://127.0.0.1:{setting('APP_PORT', '8200')}"


def saved_setup(key: str) -> dict | None:
    """The setup the host saved in the app, as the game reads it; None when none has been saved."""
    request = urllib.request.Request(f"{app_address()}/api/game/pairing/setup", headers={"Authorization": f"Bearer {key}"})
    try:
        with urllib.request.urlopen(request, timeout=10) as response:
            answer = json.load(response)
    except urllib.error.HTTPError as exc:
        if exc.code == 401:
            raise Problem("That is not the app's pairing key. Make a new one on the app's Set up game page if it is lost.") from exc
        raise Problem(f"The app answered {exc.code} when asked for the setup.") from exc
    except (OSError, ValueError) as exc:
        raise Problem(f"The app is not answering at {app_address()}. Start it first: run_cli start") from exc
    return answer["setup"] if answer.get("saved") else None


def pair(folder: Path, key: str | None) -> bool:
    """Leaves the pairing key, and the setup saved in the app, for the server to take at its next start."""
    if key is None:
        print("\nThe app's pairing key pairs the server with the app and brings the setup saved on its Set up game page.")
        try:
            key = input("Pairing key (Enter to leave this for later): ").strip()
        except EOFError:
            key = ""
    if not key:
        print(f"No key given: {SETUP_FILE} is left as it is.")
        return (folder / SETUP_FILE).is_file()
    setup = saved_setup(key)
    content = {"app": app_address(), "key": key}
    if setup is None:
        print("The key is the app's, but no setup is saved in the app: the world will be paired and have no teams or rules.")
        print(f"Make one at {app_address()}/setup and run this again before the server's first start.")
    else:
        content["setup"] = setup
        world, system = setup["world"], setup["system"]
        seed = "" if world["seed"] == "random" else str(world["seed"])
        changes = {
            "server-port": str(setup["network"]["port"]), "level-seed": seed, "difficulty": world["difficulty"],
            "gamemode": "survival", "max-players": str(setup["teams"]["server_slots"]),
            "view-distance": str(system["view_distance"]), "simulation-distance": str(system["simulation_distance"]),
        }
        set_properties(folder / "server.properties", changes)
        print(f'Took the setup "{world["world_name"]}" from the app: {len(setup["teams"]["teams"])} team(s), '
              f'port {changes["server-port"]}, seed {seed or "random"}, {changes["max-players"]} places.')
    (folder / SETUP_FILE).write_text(json.dumps(content, indent=2) + "\n", encoding="utf-8")
    if (folder / "world" / "level.dat").is_file():
        print("The server already has a world. One that has a setup or a key keeps its own; the seed cannot change.")
    return True


def copy_world(folder: Path, instance: Path, save: str) -> None:
    source = instance / "saves" / save
    if not (source / "level.dat").is_file():
        raise Problem(f'There is no save named "{save}" in {instance / "saves"}.')
    if (source / "session.lock").is_file():
        try:  # the game holds this file locked while the world is open
            with (source / "session.lock").open("r+b"):
                pass
        except OSError as exc:
            raise Problem(f'"{save}" is open in the game. Save and quit to the title screen, then try again.') from exc
    target = folder / "world"
    if target.exists():
        raise Problem(f"The server already has a world ({target}). Move or delete it yourself first: it is not replaced.")
    shutil.copytree(source, target, ignore=shutil.ignore_patterns("session.lock"))
    print(f'Copied the save "{save}" in as the server\'s world.')


# ---------------------------------------------------------------- the commands


def setup(eula: bool = False, world: str | None = None, key: str | None = None) -> None:
    instance = instance_dir()
    folder = server_dir()
    java = find_java()
    folder.mkdir(parents=True, exist_ok=True)
    print(f"The server's folder: {folder}\nJava: {java}\n")
    install(folder, java)
    copy_pack(folder, instance)
    memory(folder)
    properties(folder)
    if world:
        copy_world(folder, instance, world)
    paired = pair(folder, key)
    if agree(folder, eula):
        print("\nThe server is set up. Start it with: run_cli server")
    else:
        print("\nThe server is set up but for the licence. Run this again to agree, then start it with: run_cli server")
    if paired:
        print("Then, in its console: op <your Minecraft name>.")
        return
    print("Then, in its console: hivecraft pair <key from the app's Set up game page>, and op <your Minecraft name>.")


# The mod stops a server to take a setup changed in the app (world/SetupRestart.java) only where it is told
# it will be started again: this variable says so, and the file, left in the server's folder as it stops,
# is what asks for the start.
RESTARTS = "HIVECRAFT_RESTARTS"
RESTART = "hivecraft-restart"


def start_command(folder: Path, java: str) -> list[str]:
    """What starts the server. On Windows the server's own run.bat ends in "pause", which would hold a
    restart until someone pressed a key, so its one line is run here instead."""
    arguments = sorted(folder.glob("libraries/net/neoforged/neoforge/*/win_args.txt"))
    if WINDOWS and arguments:
        return [java, "@user_jvm_args.txt", f"@{arguments[-1].relative_to(folder).as_posix()}", "nogui"]
    return [str(folder / "run.bat"), "nogui"] if WINDOWS else ["bash", str(folder / "run.sh"), "nogui"]


def start() -> None:
    folder = server_dir()
    if not installed(folder):
        raise Problem(f"There is no server in {folder}. Set one up first: run_cli server-setup")
    java = find_java()
    again = folder / RESTART
    again.unlink(missing_ok=True)
    print(f"Starting the server in {folder}. This window is its console: type stop to save and stop it.\n")
    while True:
        code = subprocess.run(start_command(folder, java), cwd=folder, env=with_java(java) | {RESTARTS: "1"}).returncode
        if code != 0:
            raise Problem(f"The server stopped with an error ({code}); the lines above and {folder / 'logs'} say why.")
        if not again.exists():
            return
        again.unlink()
        print("\nThe server stopped to take a setup changed in the app. Starting it again.\n")
