"""The one entry point for running HiveCraft v2. run_cli.cmd (Windows) and run_cli.sh (Linux, macOS) start it.

    python cli.py                      a menu of everything below
    python cli.py start                run the app in Docker (the database and the app) and open it
    python cli.py stop                 stop it; nothing is deleted
    python cli.py dev                  the database in Docker, the API (8200) and frontend (5200) outside it
    python cli.py backup [label ...] [--force]
    python cli.py restore [name] [--yes]
    python cli.py backups              list the backups
    python cli.py wipe [--yes]         back up, then start over: empty database, no world
    python cli.py set-world [name]     choose which save in GAME_DIR is the world in play
    python cli.py configure-world      not built yet
    python cli.py server-setup [--key <key>] [--eula] [--world <save>]
                                       install or update a dedicated server from the instance (tools/server.py)
    python cli.py server               run that server; its console is this window

Settings come from .env beside this file (copied from .env.example on first use). The world in play is the
WORLD line there: the name of a folder under GAME_DIR/saves. Standard library only.
"""

from __future__ import annotations

import argparse
import os
import shutil
import subprocess
import sys
import time
import webbrowser
from datetime import datetime
from pathlib import Path

REPO = Path(__file__).resolve().parent
sys.path.insert(0, str(REPO / "tools"))

import backup  # noqa: E402  (tools/backup.py)
from backup import Problem  # noqa: E402
import server  # noqa: E402  (tools/server.py)

ENV = REPO / ".env"
WINDOWS = os.name == "nt"
API_PORT = 8200  # dev only; start serves the app on APP_PORT
WEB_PORT = 5200


# ---------------------------------------------------------------- .env


def ensure_env() -> None:
    if not ENV.is_file():
        shutil.copyfile(REPO / ".env.example", ENV)


def env_value(key: str, default: str = "") -> str:
    return os.environ.get(key) or backup.read_env_file(ENV).get(key) or default


def set_env_value(key: str, value: str, comment: str) -> None:
    """Set KEY=value in .env, in place when the key is there and at the end (under the comment) when not."""
    ensure_env()
    lines = ENV.read_text(encoding="utf-8").splitlines()
    for index, line in enumerate(lines):
        name, sep, _ = line.partition("=")
        if sep and not line.lstrip().startswith("#") and name.strip().upper() == key:
            lines[index] = f"{key}={value}"
            break
    else:
        if lines and lines[-1].strip():
            lines.append("")
        lines += [f"# {comment}", f"{key}={value}"]
    ENV.write_text("\n".join(lines) + "\n", encoding="utf-8")


# ---------------------------------------------------------------- docker


def run(*command: str, cwd: Path = REPO, quiet: bool = False) -> int:
    try:
        return subprocess.run(command, cwd=cwd, capture_output=quiet).returncode
    except OSError as exc:
        raise Problem(f"{command[0]} was not found. Is it installed and on the PATH?") from exc


def require_docker() -> None:
    try:
        ok = run("docker", "info", quiet=True) == 0
    except Problem:
        ok = False
    if not ok:
        raise Problem(
            "Docker is not running. Start Docker Desktop, wait until it says it is running, then try again."
            if WINDOWS
            else "Docker is not running (or this user may not use it). Start it, then try again."
        )


# ---------------------------------------------------------------- start, stop, dev


def start() -> None:
    require_docker()
    ensure_env()
    if run("docker", "compose", "up", "-d", "--build", "--wait") != 0:
        raise Problem('HiveCraft did not start. The lines above say why; "docker compose logs" has more.')
    url = f"http://localhost:{env_value('APP_PORT', '8200')}"
    print(f"\nHiveCraft is running at {url}")
    webbrowser.open(url)


def stop() -> None:
    if run("docker", "compose", "down") != 0:
        raise Problem("docker compose down failed; the lines above say why.")


def venv_python() -> Path:
    venv = REPO / "backend" / ".venv"
    return venv / ("Scripts/python.exe" if WINDOWS else "bin/python")


def dev() -> None:
    """The database in Docker; the API and the frontend outside it, each reloading when its code changes.
    Windows: each in its own window, close a window to stop that half. Elsewhere: both here, Ctrl+C stops both."""
    require_docker()
    ensure_env()
    run("docker", "compose", "stop", "api", quiet=True)  # the app's container would hold port 8200
    if run("docker", "compose", "up", "-d", "--wait", "db") != 0:
        raise Problem("The database did not start; the lines above say why.")

    backend, frontend = REPO / "backend", REPO / "frontend"
    python = venv_python()
    if not python.is_file():
        print("Setting up backend/.venv ...")
        if run(sys.executable, "-m", "venv", str(backend / ".venv")) != 0:
            raise Problem("Could not create backend/.venv.")
    if run(str(python), "-c", "import fastapi, alembic, pytest", quiet=True) != 0:
        if run(str(python), "-m", "pip", "install", "-q", "-r", "requirements-dev.txt", cwd=backend) != 0:
            raise Problem("Installing the backend's packages failed; the lines above say why.")
    npm = shutil.which("npm")
    if not npm:
        raise Problem("npm was not found. Install Node 22.")
    if not (frontend / "node_modules").is_dir():
        print("Installing the frontend's packages ...")
        if run(npm, "install", cwd=frontend) != 0:
            raise Problem("npm install failed; the lines above say why.")

    api = [str(python), "-m", "uvicorn", "app.main:app", "--reload", "--port", str(API_PORT)]
    url = f"http://localhost:{WEB_PORT}"
    if WINDOWS:
        migrate_then_api = f'title HiveCraft v2 API ({API_PORT}) && "{python}" -m alembic upgrade head && {subprocess.list2cmdline(api)}'
        new_window = subprocess.CREATE_NEW_CONSOLE
        subprocess.Popen(f"cmd /k {migrate_then_api}", cwd=backend, creationflags=new_window)
        subprocess.Popen(f"cmd /k title HiveCraft v2 web ({WEB_PORT}) && npm run dev", cwd=frontend, creationflags=new_window)
        time.sleep(5)
        webbrowser.open(url)
        print(f"HiveCraft (dev) is at {url}. Close the API's or the frontend's window to stop that half.")
        return

    if run(str(python), "-m", "alembic", "upgrade", "head", cwd=backend) != 0:
        raise Problem("The migrations failed; the lines above say why.")
    children = [subprocess.Popen(api, cwd=backend), subprocess.Popen([npm, "run", "dev"], cwd=frontend)]
    print(f"\nHiveCraft (dev) is at {url} - Ctrl+C stops it")
    try:
        while all(child.poll() is None for child in children):
            time.sleep(0.5)
    except KeyboardInterrupt:
        print()
    finally:
        for child in children:
            if child.poll() is None:
                child.terminate()
        for child in children:
            child.wait()


# ---------------------------------------------------------------- worlds


def game_dir() -> Path:
    value = env_value("GAME_DIR")
    if not value:
        raise Problem("GAME_DIR is not set in .env. Set it to the instance's minecraft folder (the one holding saves).")
    path = Path(value)
    if not path.is_dir():
        raise Problem(f"GAME_DIR in .env is not a folder: {path}")
    return path


def worlds() -> list[Path]:
    """The saves in the instance, most recently played first. A save is a folder holding level.dat."""
    saves = game_dir() / "saves"
    if not saves.is_dir():
        return []
    found = [p for p in saves.iterdir() if (p / "level.dat").is_file()]
    return sorted(found, key=lambda p: (p / "level.dat").stat().st_mtime, reverse=True)


def world_in_play() -> str:
    return env_value("WORLD")


def set_world(name: str | None = None) -> None:
    found = worlds()
    if not found:
        raise Problem(f"No worlds in {game_dir() / 'saves'}. Create one in the game first.")
    current = world_in_play()
    if name:
        matches = [w for w in found if w.name == name] or [w for w in found if name.lower() in w.name.lower()]
        if len(matches) != 1:
            names = ", ".join(w.name for w in found)
            raise Problem(f'"{name}" matches {len(matches)} worlds. The worlds are: {names}')
        chosen = matches[0]
    else:
        print(f"Worlds in {game_dir() / 'saves'}, most recently played first:\n")
        for index, world in enumerate(found, 1):
            played = datetime.fromtimestamp((world / "level.dat").stat().st_mtime).strftime("%Y-%m-%d %H:%M")
            mark = "  (in play)" if world.name == current else ""
            print(f"  {index:>2}  {world.name:<32} last played {played}{mark}")
        if current and current not in [w.name for w in found]:
            print(f'\n  The world in play, "{current}", is no longer in the instance.')
        answer = input("\nNumber to set as in play (Enter to cancel): ").strip()
        if not answer:
            raise Problem("Cancelled.")
        if not answer.isdigit() or not 1 <= int(answer) <= len(found):
            raise Problem(f'"{answer}" is not one of the numbers above.')
        chosen = found[int(answer) - 1]
    set_env_value("WORLD", chosen.name, "the save (a folder under GAME_DIR/saves) that is in play; cli.py set-world sets it")
    print(f'"{chosen.name}" is now the world in play.')


def configure_world() -> None:
    print("Configure world is not built yet.")


# ---------------------------------------------------------------- the menu


def backup_settings() -> backup.Settings:
    ensure_env()
    return backup.Settings()


MENU = [
    ("Start the app", start),
    ("Stop the app", stop),
    ("Work on it (dev)", dev),
    ("Take a backup", lambda: backup.create(backup_settings(), input("Name for the backup (Enter for none): ").strip())),
    ("Restore a backup", lambda: backup.restore(backup_settings(), None, False)),
    ("List backups", lambda: backup.list_backups(backup_settings())),
    ("Set world", set_world),
    ("Configure world (not built yet)", configure_world),
    ("Set up or update the dedicated server", server.setup),
    ("Run the dedicated server", server.start),
]


def menu() -> int:
    while True:
        print(f"\nHiveCraft v2    world in play: {world_in_play() or 'none set'}\n")
        for index, (label, _) in enumerate(MENU, 1):
            print(f"  {index}  {label}")
        print("  q  Quit")
        answer = input("\n> ").strip().lower()
        if answer in ("q", "quit", "exit"):
            return 0
        if not answer.isdigit() or not 1 <= int(answer) <= len(MENU):
            continue
        print()
        try:
            MENU[int(answer) - 1][1]()
        except Problem as exc:
            print(f"\n{exc}")
        except KeyboardInterrupt:
            print("\nCancelled.")


def main() -> int:
    parser = argparse.ArgumentParser(description="Run, back up and set up HiveCraft v2. With no command, shows a menu.")
    sub = parser.add_subparsers(dest="command")
    sub.add_parser("start", help="run the app in Docker and open it in the browser")
    sub.add_parser("stop", help="stop the app and the database; nothing is deleted")
    sub.add_parser("dev", help="run it for development: the API and the frontend outside Docker, reloading")
    p = sub.add_parser("backup", help="take a backup")
    p.add_argument("label", nargs="*", help="words added to the backup's name")
    p.add_argument("--force", action="store_true", help="back up even while the world is open in the game")
    p = sub.add_parser("restore", help="put a backup back (asks which one when no name is given)")
    p.add_argument("name", nargs="?")
    p.add_argument("--yes", action="store_true", help="do not ask for confirmation")
    sub.add_parser("backups", help="list the backups")
    p = sub.add_parser("wipe", help="back up, then start over: empty database, no world")
    p.add_argument("--yes", action="store_true", help="do not ask for confirmation")
    p = sub.add_parser("set-world", help="choose which save in the instance is the world in play")
    p.add_argument("name", nargs="?", help="the save's folder name (asks when not given)")
    sub.add_parser("configure-world", help="not built yet")
    p = sub.add_parser("server-setup", help="install or update a dedicated server from the instance in GAME_DIR")
    p.add_argument("--eula", action="store_true", help="you agree to the Minecraft EULA (https://aka.ms/MinecraftEULA); otherwise it asks")
    p.add_argument("--key", help="the app's pairing key: pairs the server and brings the setup saved in the app; otherwise it asks")
    p.add_argument("--world", metavar="SAVE", help="copy this save from the instance in as the server's world")
    sub.add_parser("server", help="run the dedicated server; its console is this window")
    args = parser.parse_args()

    try:
        if args.command is None:
            return menu()
        if args.command == "start":
            start()
        elif args.command == "stop":
            stop()
        elif args.command == "dev":
            dev()
        elif args.command == "backup":
            backup.create(backup_settings(), " ".join(args.label), force=args.force)
        elif args.command == "restore":
            backup.restore(backup_settings(), args.name, args.yes)
        elif args.command == "backups":
            backup.list_backups(backup_settings())
        elif args.command == "wipe":
            backup.wipe(backup_settings(), args.yes)
        elif args.command == "set-world":
            set_world(args.name)
        elif args.command == "configure-world":
            configure_world()
        elif args.command == "server-setup":
            server.setup(args.eula, args.world, args.key)
        elif args.command == "server":
            server.start()
    except Problem as exc:
        print(f"\n{exc}", file=sys.stderr)
        return 1
    except (KeyboardInterrupt, EOFError):
        print("\nCancelled.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
