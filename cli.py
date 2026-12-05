"""The one entry point for running HiveCraft. run_cli.cmd (Windows) and run_cli.sh (Linux, macOS) start it,
installing what it needs (requirements.txt) into .venv the first time.

    python cli.py                      the menu: Start, Stop, Restart, Open, Check, Backups, World, Settings. Its first run asks
                                       how this machine hosts (HOST_MODE in .env: pc or server). Start HiveCraft
                                       is the app; a server has Start the server too, which sets it up the first time
    python cli.py start                run the app in Docker (the database and the app) and open it; while the
                                       app has no host, asks for the host's Minecraft name and password first
    python cli.py stop                 stop it; nothing is deleted
    python cli.py restart              build the app again and start it afresh, to take an update; nothing is deleted
    python cli.py check                whether everything HiveCraft needs is on this machine, for how it hosts
    python cli.py backup [label ...] [--force]
    python cli.py restore [name] [--yes]
    python cli.py backups              list the backups
    python cli.py wipe [--yes]         back up, then start over: empty database, no world
    python cli.py set-world [name]     choose which save in GAME_DIR is the world in play
    python cli.py configure-world      not built yet
    python cli.py server-setup [--key <key>] [--eula] [--world <save>]
                                       install or update a dedicated server from the instance (tools/server.py)
    python cli.py server               run that server; its console is this window

Settings come from .env beside this file (copied from .env.example on first use); the menu's Settings page
edits it. The world in play is the WORLD line there: the name of a folder under GAME_DIR/saves.
Commands for working on HiveCraft itself are in dev.py.
"""

from __future__ import annotations

import functools
import json
import os
import re
import socket
import sys
import webbrowser
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Callable

REPO = Path(__file__).resolve().parent
sys.path.insert(0, str(REPO / "tools"))

NEEDS_PACKAGES = (
    "HiveCraft's menu needs its packages. run_cli.cmd (Windows) and bash run_cli.sh (Linux, macOS) install\n"
    "them for you; or do it yourself:  python -m pip install -r requirements.txt"
)

try:
    import click
except ImportError:
    sys.exit(NEEDS_PACKAGES)

import backup  # noqa: E402  (tools/backup.py)
import server  # noqa: E402  (tools/server.py)
from backup import Problem  # noqa: E402
from common import (  # noqa: E402  (tools/common.py)
    WINDOWS, ensure_env, env_value, latest_version, require_docker, run, set_env_value, version,
)

# ---------------------------------------------------------------- the app


def app_url() -> str:
    return f"http://localhost:{env_value('APP_PORT', '8200')}"


def tell_game_where_app_is() -> None:
    """Writes the app's address into the game's own HiveCraft settings (config/hivecraft-common.toml in the game
    folder; HiveConfig in the mod), so the game's Host Game button looks for the app on the port in .env.
    Does nothing without a game folder, and leaves alone an address someone pointed at another machine."""
    folder = Path(env_value("GAME_DIR"))
    if not env_value("GAME_DIR") or not ((folder / "config").is_dir() or (folder / "mods").is_dir()):
        return
    file = folder / "config" / "hivecraft-common.toml"
    line = f'address = "http://127.0.0.1:{env_value("APP_PORT", "8200")}"'
    text = file.read_text(encoding="utf-8") if file.is_file() else ""
    section = re.search(r"(?ms)^\[app\][ \t]*$(.*?)(?=^\[|\Z)", text)
    if not section:  # the mod fills in the rest of the file when the game next starts
        text = (text.rstrip("\n") + "\n\n" if text.strip() else "") + f"[app]\n\t{line}\n"
    else:
        was = re.search(r'(?m)^([ \t]*)address[ \t]*=[ \t]*"([^"]*)"', section.group(1))
        if was and not re.fullmatch(r"https?://(127\.0\.0\.1|localhost)(:\d+)?/?", was.group(2)):
            return
        start, end = (section.start(1) + was.start(), section.start(1) + was.end()) if was else (section.start(1), section.start(1))
        new = (was.group(1) + line) if was else f"\n\t{line}"
        if text[start:end] == new:
            return
        text = text[:start] + new + text[end:]
    file.parent.mkdir(parents=True, exist_ok=True)
    file.write_text(text, encoding="utf-8")


def start(open_browser: bool = True, afresh: bool = False) -> bool:
    """Runs the app and opens it. True when the host's login was made on the way, which opens the browser on
    the login page instead. afresh: the app and the database are started again even where nothing changed
    (restart)."""
    require_docker()
    ensure_env()
    tell_game_where_app_is()
    # the app is in a container and cannot look in Prism Launcher: the names found there go in with it
    os.environ.setdefault("HOST_NAMES", ",".join(prism_names()))
    for name, value in machine().items():  # and what the game's settings are weighed against (backend/app/performance.py)
        os.environ.setdefault(name, str(value))
    # nor can it reach the world's own files unless it is handed the folders: the game's folder (its saves,
    # and JourneyMap's and JEI's data for a world) and the dedicated server's folder, so the host can
    # delete a world's files with the world (backend/app/worldfiles.py)
    saves = Path(env_value("GAME_DIR")) / "saves" if env_value("GAME_DIR") else None
    if saves is not None and saves.is_dir():
        os.environ.setdefault("WORLD_GAME_DIR", str(saves.parent))
    if server.server_dir().is_dir():
        os.environ.setdefault("WORLD_SERVER_DIR", str(server.server_dir()))
    if run("docker", "compose", "up", "-d", "--build", "--wait", *(["--force-recreate"] if afresh else [])) != 0:
        raise Problem('HiveCraft did not start. The lines above say why; "docker compose logs" has more.')
    click.secho(f"\nHiveCraft is running at {app_url()}", fg="green")
    if sys.stdin.isatty() and make_host_login():
        return True  # the browser is open on the host's login
    if open_browser:
        webbrowser.open(app_url())
    return False


def restart() -> None:
    """Builds the app again and starts it and the database afresh: how an update to HiveCraft is taken while
    it runs. Nothing is deleted. A running game is held while the app is away, and carries on when it is back."""
    click.echo("Restarting HiveCraft: a running game is held until the app is back.")
    start(open_browser=False, afresh=True)


def stop() -> None:
    if run("docker", "compose", "down") != 0:
        raise Problem("docker compose down failed; the lines above say why.")
    click.secho("\nHiveCraft is stopped. Nothing was deleted.", fg="green")


def listening(port: str) -> bool:
    """Whether something on this machine answers on the port: how the menu tells running from stopped."""
    try:
        with socket.create_connection(("127.0.0.1", int(port)), timeout=0.25):
            return True
    except (OSError, ValueError):
        return False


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


def last_played(world: Path) -> str:
    return datetime.fromtimestamp((world / "level.dat").stat().st_mtime).strftime("%Y-%m-%d %H:%M")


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
        if current and current not in [w.name for w in found]:
            click.secho(f'The world in play, "{current}", is no longer in the instance.\n', fg="yellow")
        items = [
            Item(world.name, f"last played {last_played(world)}" + ("  (in play)" if world.name == current else ""), world)
            for world in found
        ]
        chosen = choose("Which world is in play?", items + [Item("Cancel", value=None)], default=current)
        if chosen is None:
            raise Problem("Cancelled.")
    set_env_value("WORLD", chosen.name, "the save (a folder under GAME_DIR/saves) that is in play; cli.py set-world sets it")
    click.secho(f'"{chosen.name}" is now the world in play.', fg="green")


def configure_world() -> None:
    click.echo("Configure world is not built yet.")


# ---------------------------------------------------------------- backups


def backup_settings() -> backup.Settings:
    ensure_env()
    return backup.Settings()


def take_backup() -> None:
    backup.create(backup_settings(), ask("Name for the backup (Enter for none)"))


def restore_backup(name: str | None = None, yes: bool = False) -> None:
    settings = backup_settings()
    if name is None:
        folders = backup.backup_folders(settings)
        if not folders:
            raise Problem(f"No backups in {settings.backup_dir}")
        items = [Item(backup.describe(folder), value=folder.name) for folder in folders]
        name = choose("Which backup? (newest first)", items + [Item("Cancel", value=None)])
        if name is None:
            raise Problem("Cancelled.")
    backup.restore(settings, name, yes)


# ---------------------------------------------------------------- the dedicated server


def server_port() -> str:
    """The port players join on: server.properties once there is one, SERVER_PORT in .env before."""
    file = server.server_dir() / "server.properties"
    if file.is_file():
        found = re.search(r"^server-port\s*=\s*(\d+)", file.read_text(encoding="utf-8", errors="replace"), re.M)
        if found:
            return found.group(1)
    return env_value("SERVER_PORT", "25565")


def server_setup_from_menu() -> None:
    """Set up or update, asking first which world a server without one starts with."""
    world = None
    if not (server.server_dir() / "world").exists():
        try:
            saves = worlds()
        except Problem:
            saves = []  # server.setup says what is wrong with GAME_DIR
        if saves:
            items = [Item("A new world", "made at the first start from the setup saved in the app", "")]
            items += [Item(f'Copy "{save.name}"', f"from the instance, last played {last_played(save)}", save.name) for save in saves]
            world = choose("The server has no world yet. Which should it start with?", items + [Item("Cancel", value=None)])
            if world is None:
                raise Problem("Cancelled.")
    server.setup(world=world or None)


# ---------------------------------------------------------------- settings (.env)


@dataclass
class Setting:
    key: str
    label: str
    kind: str  # folder, port or memory
    default: str  # shown when .env has no value
    comment: str  # written above the line when .env lacks it
    note: str = ""  # said after a change


SETTINGS = {
    s.key: s
    for s in [
        Setting("GAME_DIR", "Game folder", "folder", "not set", "the instance's minecraft folder (the one holding saves/)"),
        Setting("APP_PORT", "App port", "port", "8200", "where the app is served", "The app uses it the next time it is started."),
        Setting("BACKUP_DIR", "Backup folder", "folder", str(REPO / "backups"), "where backups go; empty = backups beside this file"),
        Setting("SERVER_DIR", "Server folder", "folder", str(REPO / "server"), "the dedicated server's folder; empty = server beside this file"),
        Setting("SERVER_PORT", "Server port", "port", "25565", "the port players join on, used when server.properties is first written",
                "It is used when server.properties is first written; a setup from the app sets its own."),
        Setting("SERVER_MEMORY", "Server memory", "memory", "16G", "the memory the dedicated server may use",
                "Set up or update the server to apply it."),
    ]
}


PRISM = (  # where Prism Launcher keeps its instances
    [Path(os.environ.get("APPDATA", "")) / "PrismLauncher"] if WINDOWS else [
        Path.home() / "Library/Application Support/PrismLauncher",
        Path.home() / ".local/share/PrismLauncher",
        Path.home() / ".var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher",
    ]
)
PRISM_HINT = (
    "%APPDATA%\\PrismLauncher\\instances\\<instance>\\minecraft" if WINDOWS
    else "~/Library/Application Support/PrismLauncher/instances/<instance>/minecraft" if sys.platform == "darwin"
    else "~/.local/share/PrismLauncher/instances/<instance>/minecraft"
)
BROWSE, TYPE = object(), object()


def prism_instances() -> list[Path]:
    """The minecraft folders of the Prism Launcher instances on this machine, the last used first."""
    found = [p for root in PRISM for name in ("minecraft", ".minecraft") for p in root.glob(f"instances/*/{name}") if p.is_dir()]
    return sorted(found, key=lambda p: p.stat().st_mtime, reverse=True)[:5]


def prism_names() -> list[str]:
    """The Minecraft names of the accounts in Prism Launcher, the one in use first: offered in the app when
    the host's login is made (backend/app/auth.py has the same search, for the app run outside Docker). Only
    the names are read from accounts.json."""
    names: list[str] = []
    for root in PRISM:
        try:
            accounts = json.loads((root / "accounts.json").read_text(encoding="utf-8"))["accounts"]
            accounts = sorted(accounts, key=lambda account: not account.get("active"))
            names += [account["profile"]["name"] for account in accounts if account.get("profile", {}).get("name")]
        except (OSError, ValueError, KeyError, TypeError, AttributeError):
            continue
    return [name for name in dict.fromkeys(names) if re.fullmatch(r"[A-Za-z0-9_]{1,16}", name)]


def game_memory_gb() -> int:
    """The memory the game is given, in GB; 0 when it cannot be told. A server's is SERVER_MEMORY. A game
    hosted from Prism Launcher has what its instance is given (instance.cfg beside the game folder, when it
    sets its own), else what Prism gives every instance."""
    def megabytes(file: Path, needs_override: bool) -> int:
        try:
            text = file.read_text(encoding="utf-8", errors="replace")
        except OSError:
            return 0
        if needs_override and not re.search(r"(?m)^OverrideMemory=true\s*$", text):
            return 0
        found = re.search(r"(?m)^MaxMemAlloc=(\d+)\s*$", text)
        return int(found.group(1)) if found else 0

    if host_mode() == "server":
        found = re.fullmatch(r"(\d+)\s*([GgMm])[Bb]?", env_value("SERVER_MEMORY", "16G").strip())
        return 0 if not found else int(found.group(1)) if found.group(2) in "Gg" else round(int(found.group(1)) / 1024)
    folder = Path(env_value("GAME_DIR")) if env_value("GAME_DIR") else None
    megs = megabytes(folder.parent / "instance.cfg", True) if folder else 0
    megs = megs or next((found for root in PRISM if (found := megabytes(root / "prismlauncher.cfg", False))), 0)
    return round(megs / 1024)


def machine() -> dict[str, int]:
    """This machine, for the app's Set up game page to weigh a game's settings against: the processor's
    threads, the memory, and the memory the game is given. The app is in a container and cannot read them."""
    return {"MACHINE_THREADS": os.cpu_count() or 0, "MACHINE_MEMORY_GB": round((total_memory() or 0) / 1024**3),
            "GAME_MEMORY_GB": game_memory_gb()}


def hidden_window():
    """A tkinter window that is not shown, for a file explorer window to belong to."""
    import tkinter

    if sys.prefix != sys.base_prefix:  # in a venv on Windows, Tcl does not find its own files
        for name, pattern in (("TCL_LIBRARY", "tcl8*"), ("TK_LIBRARY", "tk8*")):
            found = sorted((Path(sys.base_prefix) / "tcl").glob(pattern))
            if found and name not in os.environ:
                os.environ[name] = str(found[-1])
    root = tkinter.Tk()
    root.withdraw()
    return root


@functools.cache
def can_browse() -> bool:
    """Whether a file explorer window can be opened here: not over SSH, and not without Python's tkinter."""
    if not WINDOWS and sys.platform != "darwin" and not (os.environ.get("DISPLAY") or os.environ.get("WAYLAND_DISPLAY")):
        return False
    try:
        hidden_window().destroy()
    except Exception:  # no tkinter in this Python, or no display after all
        return False
    return True


def browse_folder(title: str, start: str) -> str:
    """The folder chosen in a file explorer window; empty when the window was closed."""
    from tkinter import filedialog

    root = hidden_window()
    root.attributes("-topmost", True)  # or the window opens behind the terminal
    try:
        chosen = filedialog.askdirectory(title=title, initialdir=start or None, mustexist=True, parent=root)
    finally:
        root.destroy()
    return str(Path(chosen)) if chosen else ""


def ask_folder(setting: Setting, current: str, leave: str) -> str | None:
    """Ask for a folder: one that was found, one picked in a file explorer window, or a typed path.
    None when the question was left; empty for the setting's default."""
    import questionary

    game = setting.key == "GAME_DIR"
    question = "Where is your Minecraft folder located?" if game else f"Where should the {setting.label.lower()} be?"
    hint = f"With Prism Launcher (recommended) this is usually {PRISM_HINT}" if game else f"Now {current or setting.default}"
    while True:
        items = [Item(p.parent.name, f"found in Prism Launcher: {p}", str(p)) for p in (prism_instances() if game else [])]
        if can_browse():
            items.append(Item("Browse", "choose the folder in a file explorer window", BROWSE))
        items.append(Item("Type the path", "type or paste it; Tab completes folder names", TYPE))
        if not game:
            items.append(Item("Use the default", setting.default, ""))
        items.append(Item(leave, value=None))
        picked = choose(question, items, instruction=hint, echo=False)
        if picked is BROWSE:
            note = "A file explorer window has opened; it may be behind this one."
            click.echo(note, nl=False)
            start = current or next((str(root / "instances") for root in PRISM if (root / "instances").is_dir()), "")
            try:
                picked = browse_folder(question, start)
            except Exception:  # no display after all, or a broken tkinter
                picked = ""
            click.echo("\r" + " " * len(note) + "\r", nl=False)  # take the note away again
            if not picked:
                continue
        elif picked is TYPE:
            picked = answer_to(questionary.path(
                "Path:", default=current, only_directories=True, qmark=">", style=style(), erase_when_done=True,
            ))
            if picked is None or not picked.strip():
                continue
        if picked is not None:
            answered(question, picked.strip().strip('"') or f"{setting.default} (default)")
        return picked


def edit_setting(setting: Setting, leave: str = "Cancel") -> None:
    import questionary

    current = env_value(setting.key)
    if setting.kind == "folder":
        answer = ask_folder(setting, current, leave)
    else:
        answer = answer_to(questionary.text(f"{setting.label} (empty for {setting.default})", default=current, qmark=">", style=style()))
    if answer is None:
        raise Problem("Cancelled.")
    value = answer.strip().strip('"')
    if value:
        if setting.kind == "port" and not (value.isdigit() and 1 <= int(value) <= 65535):
            raise Problem(f'"{value}" is not a port (1 to 65535). Nothing was changed.')
        if setting.kind == "memory" and not re.fullmatch(r"\d+[GgMm]", value):
            raise Problem(f'"{value}" is not an amount of memory such as 16G or 8192M. Nothing was changed.')
        if setting.key == "GAME_DIR":
            if not Path(value).is_dir():
                raise Problem(f"That is not a folder: {value}. Nothing was changed.")
            if not (Path(value) / "saves").is_dir() and not (Path(value) / "mods").is_dir():
                click.secho("That folder holds no saves or mods folder. Is it the instance's minecraft folder?", fg="yellow")
    if value == current:
        return
    set_env_value(setting.key, value.upper() if setting.kind == "memory" else value, setting.comment)
    if setting.key in ("APP_PORT", "GAME_DIR"):
        tell_game_where_app_is()
    if setting.kind != "folder":  # a folder's answer is already on the question's line
        click.secho(f"{setting.label}: {value or setting.default}", fg="green")
    if setting.note:
        click.echo(setting.note)


# ---------------------------------------------------------------- the menu


@dataclass
class Item:
    label: str
    detail: str = ""
    value: object = None  # what choose() returns; on a page, the function to run
    pause: bool = True  # wait for a key after it has run, so its output can be read
    quiet: bool = False  # pause only when it failed (a page of its own, or a one-line change)
    disabled: str | None = None  # why it cannot be chosen


BACK = object()

GLYPHS = {  # figlet's standard font: plain ASCII, so it prints in any terminal
    'H': [' _   _ ', '| | | |', '| |_| |', '|  _  |', '|_| |_|'],
    'i': [' _ ', '(_)', '| |', '| |', '|_|'],
    'v': ['       ', '__   __', '\\ \\ / /', ' \\ V / ', '  \\_/  '],
    'e': ['      ', '  ___ ', ' / _ \\', '|  __/', ' \\___|'],
    'C': ['  ____ ', ' / ___|', '| |    ', '| |___ ', ' \\____|'],
    'r': ['      ', ' _ __ ', "| '__|", '| |   ', '|_|   '],
    'a': ['       ', '  __ _ ', ' / _` |', '| (_| |', ' \\__,_|'],
    'f': ['  __ ', ' / _|', '| |_ ', '|  _|', '|_|  '],
    't': [' _   ', '| |_ ', '| __|', '| |_ ', ' \\__|'],
}


def banner(text: str = "HiveCraft") -> list[str]:
    return ["".join(GLYPHS[letter][row] for letter in text) for row in range(5)]


def style():
    import questionary

    return questionary.Style([
        ("qmark", "fg:ansiyellow bold"), ("question", "bold"), ("pointer", "fg:ansiyellow bold"),
        ("highlighted", "fg:ansiyellow bold"), ("detail", "fg:ansibrightblack"), ("disabled", "fg:ansibrightblack italic"),
        ("answer", "fg:ansiyellow"), ("instruction", "fg:ansibrightblack"),
    ])


def answer_to(question):
    """What was answered, or None when the question was left with Ctrl+C."""
    try:
        return question.unsafe_ask()
    except KeyboardInterrupt:
        return None


def answered(question: str, answer: str) -> None:
    """The line an answered question leaves behind."""
    click.echo(f"{click.style('>', fg='yellow', bold=True)} {click.style(question, bold=True)} {click.style(answer, fg='yellow')}")


def choose(question: str, items: list[Item], default: object = None, instruction: str = "(arrow keys, then Enter)", echo: bool = True):
    """An arrow-key list. Returns the chosen item's value, or None when it is left with Ctrl+C.
    Once answered, the list is replaced with one line: the question and the chosen label, without its detail."""
    try:
        import questionary
    except ImportError:
        raise Problem(NEEDS_PACKAGES) from None
    width = max(len(item.label) for item in items)
    choices = [
        questionary.Choice(
            [("", f"{item.label:<{width}}"), ("class:detail", f"   {item.detail}" if item.detail else "")],
            value=item, disabled=item.disabled,
        )
        for item in items
    ]
    first = next((c for c in choices if not c.disabled and default is not None and default in (c.value.value, c.value.label)), None)
    picked = answer_to(questionary.select(
        question, choices=choices, default=first, qmark=">", pointer=">", style=style(),
        instruction=instruction, erase_when_done=True,
    ))
    if picked and echo:
        answered(question, picked.label)
    return picked.value if picked else None


def ask(question: str) -> str:
    import questionary

    answer = answer_to(questionary.text(question, qmark=">", style=style()))
    if answer is None:
        raise Problem("Cancelled.")
    return answer.strip()


def header(title: str, status: list[str]) -> None:
    click.clear()
    click.echo()
    for line in banner():
        click.secho(f"  {line}", fg="yellow", bold=True)
    current, latest = version(), latest_version()
    note = click.style("(latest)", fg="green") if current == latest else click.style(f"(v{latest} is out)", fg="yellow")
    pad = " " * max(0, len(banner()[0]) - len(f"v{current} {click.unstyle(note)}"))
    click.echo(f"  {pad}v{current} {note}\n")
    if title:
        click.secho(f"  {title}", bold=True)
    for line in status:
        click.echo(f"  {line}")
    click.echo()


def page(title: str, build: Callable[[], tuple[list[str], list[Item], object]]) -> None:
    """One page of the menu, shown until Back is chosen. build() answers its status lines, its items and the
    item the cursor starts on, and is asked again each time, so the page shows what the last action changed."""
    while True:
        status, items, default = build()
        header(title, status)
        last = Item("Back" if title else "Quit", value=BACK)
        action = choose("What would you like to do?", items + [last], default)
        if action is None or action is BACK:
            return
        item = next(i for i in items if i.value is action)
        click.echo()
        failed = False
        try:
            action()
        except Problem as exc:
            failed = True
            click.secho(f"\n{exc}", fg="red")
        except (KeyboardInterrupt, EOFError):
            failed = True
            click.echo("\nCancelled.")
        if failed or (item.pause and not item.quiet):
            click.echo()
            click.pause("Press any key to go back to the menu ...")


def good(text: str) -> str:
    return click.style(text, fg="green")


def warn(text: str) -> str:
    return click.style(text, fg="yellow")


def setting_items(keys: list[str]) -> list[Item]:
    """One item per setting from .env, each showing its value; choosing one changes it."""
    return [
        Item(SETTINGS[key].label, env_value(key) or f"{SETTINGS[key].default} (default)", lambda key=key: edit_setting(SETTINGS[key]), quiet=True)
        for key in keys
    ]


# ---------------------------------------------------------------- how this machine hosts

MODES = {
    "pc": ("From your Minecraft game", "others can join only while you have the world open"),
    "server": ("On a Minecraft server", "others can join whenever the server is running, even when you are not playing"),
}
MODE_COMMENT = "how HiveCraft is hosted here: pc (you play and host on this machine) or server (a dedicated server)"


def host_mode() -> str:
    """pc or server; empty until the menu's first run has asked."""
    value = env_value("HOST_MODE").lower()
    return value if value in MODES else ""


def choose_mode() -> None:
    items = [Item(label, detail, mode) for mode, (label, detail) in MODES.items()]
    mode = choose("How will your Minecraft world be hosted?", items + [Item("Cancel", value=None)], default=host_mode() or None)
    if mode is None:
        raise Problem("Cancelled.")
    set_env_value("HOST_MODE", mode, MODE_COMMENT)


def welcome() -> bool:
    """The first run: how this machine hosts, and where the game is. False when it was left unanswered."""
    header("", ["Welcome, please answer the questions below to complete your setup. You can change your answers in settings."])
    try:
        choose_mode()
        if not env_value("GAME_DIR"):
            for _ in range(3):
                try:
                    edit_setting(SETTINGS["GAME_DIR"], leave="Skip for now")
                    break
                except Problem as exc:
                    if str(exc) == "Cancelled.":
                        raise
                    click.secho(str(exc), fg="red")
    except Problem:
        if not host_mode():
            return False
    click.echo()
    if check_asking():  # so a new host sees what is missing before the first Start
        click.echo()
        click.pause("Press any key to open the menu ...")
    return True


def app_asked(path: str, send: dict | None = None) -> tuple[int, dict]:
    """Asks the app on this machine (a POST when there is something to send). Its answer's status and JSON;
    0 and nothing when it did not answer."""
    import urllib.error
    import urllib.request

    request = urllib.request.Request(
        f"http://127.0.0.1:{env_value('APP_PORT', '8200')}{path}",
        data=None if send is None else json.dumps(send).encode(), headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(request, timeout=10) as response:
            return response.status, json.load(response)
    except urllib.error.HTTPError as refused:
        try:
            return refused.code, json.load(refused)
        except ValueError:
            return refused.code, {}
    except (OSError, ValueError):
        return 0, {}


def make_host_login() -> bool:
    """While the app has no host: asks for the host's Minecraft name (the ones found in Prism Launcher are
    offered) and a password, and makes the host's login in the app (POST /api/auth/host/setup), which keeps
    the name and a hash of the password; nothing of it is kept here. Then opens the browser on the app's
    login page, filled in for the host: the address carries a ticket the app made for this (good once, for
    five minutes), not the password. True when it did. Does nothing once the app has a host.
    It can be skipped: the app's login page makes the host's login too, on its Host tab."""
    status, state = app_asked("/api/auth")
    if status != 200 or state.get("host_exists"):
        return False
    import questionary  # only to ask: an app that has its host needs none of it

    click.echo("\nThis app has no host yet. Choose the host's login: the Minecraft name you play as, and a password.")
    other, skip = object(), object()
    try:
        name = other
        found = prism_names()
        if found:
            items = [Item(found_name, "found in Prism Launcher", found_name) for found_name in found]
            name = choose("The host's Minecraft name", items + [Item("Another name", value=other), Item("Skip", "make it in the app instead", skip)])
            if name is None or name is skip:
                raise Problem("Cancelled.")
        while name is other or not re.fullmatch(r"[A-Za-z0-9_]{1,16}", name):
            if name is not other:
                click.secho("A Minecraft name is letters, numbers and _, 16 at most.", fg="red")
            name = ask("The host's Minecraft name (empty to skip)")
            if not name:
                raise Problem("Cancelled.")
        while True:
            password = answer_to(questionary.password("A password for the host (8 letters at least, empty to skip)", qmark=">", style=style()))
            if not password:
                raise Problem("Cancelled.")
            if len(password) < 8:
                click.secho("It needs 8 letters at least.", fg="red")
            elif answer_to(questionary.password("The password again", qmark=">", style=style())) != password:
                click.secho("The two were not the same.", fg="red")
            else:
                break
    except Problem:
        click.echo("Skipped: the Host tab of the app's first page makes the host's login instead.")
        return False
    status, answer = app_asked("/api/auth/host/setup", {"username": name, "password": password})
    if status == 200:
        # after the #, so the ticket is never sent anywhere but to the page, which takes it out of the address
        ticket = app_asked("/api/auth/host/ticket", {"username": name, "password": password})[1].get("ticket", "")
        webbrowser.open(f"{app_url()}/login#host={name}" + (f"&ticket={ticket}" if ticket else ""))
        click.secho("Browser opened to host login, complete login there to continue setting up a new world", fg="green")
        return True
    if status == 409:
        click.echo("The app was given a host in the meantime: log in as them on its Host tab.")
    else:
        detail = answer.get("detail")
        click.secho(f"The host's login was not made{': ' + detail if isinstance(detail, str) else ''}. The app's Host tab makes it instead.", fg="red")
    return False


def start_app() -> None:
    """Start HiveCraft: the app, opened in the browser. The same however the world is hosted; a dedicated
    server is started on its own (start_server), once its game is set up in the app. The menu does not
    offer it while the app is running: Open the app is the way to it then."""
    if start():
        return
    click.echo("\nA new game is set up on the app's Set up game page: save a setup there and make a pairing key.")
    if host_mode() == "server":
        click.echo("Then choose Start the server here; its first start asks for the key.")
    else:
        click.echo("Then make the world in the game: Host Game, New Game from App.")


def start_server() -> None:
    """Run the dedicated server, whose console this window becomes; its first start sets it up first, taking
    the game from the app. The app has to be running: the server is set up from it and frozen without it."""
    if not listening(env_value("APP_PORT", "8200")):
        raise Problem("The app is not running. Choose Start HiveCraft first: the server takes its game from the app.")
    folder = server.server_dir()
    if not server.installed(folder):
        click.secho("Step 1 of 2: set the server up", fg="yellow", bold=True)
        click.echo(
            "The server takes its game from the app's Set up game page:\n"
            "  1. choose everything about the game there and save it\n"
            "  2. make a pairing key there; it is asked for below\n"
        )
        server_setup_from_menu()
        if not server.agreed(folder):
            raise Problem("The server is set up but cannot run until the licence is agreed to. Choose Start the server again to agree.")
        click.secho("\nStep 2 of 2: run the server", fg="yellow", bold=True)
    elif not server.agree(folder, False):
        raise Problem("The server cannot run until the licence is agreed to.")
    server.start()


# ---------------------------------------------------------------- what HiveCraft needs


@dataclass
class Check:
    name: str
    ok: bool | None  # None: not wrong, but worth saying (a server not set up yet, a port in use by the server)
    said: str
    fix: str = ""  # what to do about it, when it is not ok


def app_answers(port: str) -> bool:
    """Whether what listens on the port is the HiveCraft app."""
    import json
    import urllib.request

    try:
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/api/health", timeout=3) as response:
            return json.load(response).get("status") == "ok"
    except (OSError, ValueError, AttributeError):
        return False


def total_memory() -> int | None:
    """This machine's memory in bytes; None when it cannot be told."""
    try:
        if WINDOWS:
            import ctypes

            class Status(ctypes.Structure):
                _fields_ = [("length", ctypes.c_ulong), ("load", ctypes.c_ulong)] + [
                    (name, ctypes.c_ulonglong) for name in ("total", "free", "page", "page_free", "virtual", "virtual_free", "extended")
                ]

            status = Status()
            status.length = ctypes.sizeof(Status)
            return status.total if ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(status)) else None
        if sys.platform == "darwin":
            import subprocess

            return int(subprocess.run(["sysctl", "-n", "hw.memsize"], capture_output=True, text=True, timeout=10).stdout)
        return os.sysconf("SC_PHYS_PAGES") * os.sysconf("SC_PAGE_SIZE")
    except (OSError, ValueError, AttributeError):
        return None


def check_docker() -> Check:
    import shutil

    if not shutil.which("docker"):
        return Check("Docker", False, "not installed", "Install Docker Desktop (https://www.docker.com/products/docker-desktop/); the app runs in it."
                     if WINDOWS or sys.platform == "darwin" else "Install Docker Engine (https://docs.docker.com/engine/install/); the app runs in it.")
    try:
        require_docker()
    except Problem as exc:
        return Check("Docker", False, "installed, but not running", str(exc))
    return Check("Docker", True, "running")


def check_app_port() -> Check:
    port = env_value("APP_PORT", "8200")
    if not listening(port):
        return Check("App port", True, f"{port} is free")
    if app_answers(port):
        return Check("App port", True, f"{port}: the HiveCraft app is running on it")
    return Check("App port", False, f"{port} is in use by another program", "Close that program, or choose another app port in Settings.")


def check_game_folder() -> Check:
    value = env_value("GAME_DIR")
    if not value:
        return Check("Game folder", False, "not set", "Set it in Settings: the instance's minecraft folder.")
    if not Path(value).is_dir():
        return Check("Game folder", False, f"not a folder: {value}", "Set it again in Settings.")
    if not (Path(value) / "mods").is_dir():
        return Check("Game folder", False, f"holds no mods folder: {value}", "It should be the HiveCraft instance's minecraft folder. Set it again in Settings.")
    return Check("Game folder", True, value)


def check_mod() -> Check:
    """The HiveCraft mod in the game folder, and whether it is this copy of HiveCraft's version: the app and
    the mod are made for each other."""
    mods = Path(env_value("GAME_DIR")) / "mods"
    if not env_value("GAME_DIR") or not mods.is_dir():
        return Check("HiveCraft mod", None, "not looked for: there is no game folder")
    found = sorted(found.group(1) for jar in mods.glob("hivecraft-*.jar") if (found := re.fullmatch(r"hivecraft-(\d+(?:\.\d+)*)\.jar", jar.name)))
    wanted = version()
    put = f"Put hivecraft-{wanted}.jar in {mods}"
    if not found:
        return Check("HiveCraft mod", False, "not in the game folder's mods", f"{put}.")
    if len(found) > 1:
        return Check("HiveCraft mod", False, f"more than one in the game folder's mods: {', '.join(found)}", f"Keep hivecraft-{wanted}.jar only.")
    if found[0] != wanted:
        return Check("HiveCraft mod", False, f"the game has {found[0]}; this copy of HiveCraft is {wanted}", f"{put}, in place of the other.")
    return Check("HiveCraft mod", True, wanted)


def check_java() -> Check:
    try:
        return Check(f"Java {server.JAVA_VERSION}", True, server.find_java())
    except Problem as exc:
        return Check(f"Java {server.JAVA_VERSION}", False, "not found", str(exc))


def check_memory() -> Check:
    amount = env_value("SERVER_MEMORY", "16G")
    asked = re.fullmatch(r"(\d+)([GgMm])", amount)
    total = total_memory()
    if not asked or total is None:
        return Check("Memory", None, f"not checked: the server is given {amount}")
    wanted = int(asked.group(1)) * (1024 ** 3 if asked.group(2) in "Gg" else 1024 ** 2)
    has = f"this machine has {total / 1024 ** 3:.0f} GB; the server is given {amount}"
    if total < wanted:
        return Check("Memory", False, has, "Give the server less (Server memory in Settings), or use a machine with more.")
    if total < wanted + 4 * 1024 ** 3:  # the app, its database and the machine itself need some too
        return Check("Memory", None, f"{has}, which leaves little for the app and the machine itself")
    return Check("Memory", True, has)


def check_server() -> list[Check]:
    folder = server.server_dir()
    there = server.installed(folder)
    port = server_port()
    if not listening(port):
        on_port = Check("Server port", True, f"{port} is free")
    elif there:
        on_port = Check("Server port", None, f"{port} is in use: right if the server is running now")
    else:
        on_port = Check("Server port", False, f"{port} is in use by another program", "Close that program, or choose another server port in Settings.")
    if not there:
        state = Check("Server", None, "not set up yet: Start the server sets it up")
    elif not server.agreed(folder):
        state = Check("Server", None, "set up; the Minecraft licence is not agreed to yet: Start the server asks")
    else:
        state = Check("Server", True, f"set up in {folder}")
    return [on_port, state]


def requirements() -> list[Check]:
    checks = [check_docker(), check_app_port(), check_game_folder(), check_mod()]
    if host_mode() == "server":
        checks += [check_java(), check_memory(), *check_server()]
    return checks


def check_requirements() -> None:
    """Says, line by line, whether what HiveCraft needs on this machine is here, for how it is hosted."""
    try:
        "✓✗".encode(sys.stdout.encoding or "ascii")
        marks = {True: "✓", False: "✗", None: "-"}
    except (UnicodeError, LookupError):
        marks = {True: "ok", False: "XX", None: "--"}
    colours = {True: "green", False: "red", None: "yellow"}
    mode = host_mode()
    click.echo(f"Checking what HiveCraft needs, hosting {MODES[mode][0][0].lower()}{MODES[mode][0][1:]} ...\n" if mode else "Checking what HiveCraft needs ...\n")
    checks = requirements()
    width = max(len(check.name) for check in checks)
    for check in checks:
        click.echo(f"  {click.style(marks[check.ok], fg=colours[check.ok], bold=True)} {check.name:<{width}}   {check.said}")
        if check.fix and check.ok is False:
            click.secho(f"  {' ' * (len(marks[False]) + 1 + width)}   {check.fix}", fg="bright_black")
    wrong = sum(check.ok is False for check in checks)
    if wrong:
        raise Problem(f"{wrong} thing{'s' if wrong > 1 else ''} to put right before HiveCraft will run properly.")
    click.secho("\nEverything HiveCraft needs is here.", fg="green")


def check_asking() -> bool:
    """Checks what HiveCraft needs; while something is missing, asks whether to check again (once it has been
    put right) or to carry on without. True when everything is here, False when the host carried on."""
    while True:
        try:
            check_requirements()
            return True
        except Problem as exc:
            click.secho(f"\n{exc}", fg="red")
        click.echo()
        items = [Item("Retry", "check again, once it is put right", True), Item("Continue", "carry on as things are", False)]
        if not choose("What would you like to do?", items):
            return False
        click.echo()


def check_from_menu() -> None:
    if check_asking():
        click.echo()
        click.pause("Press any key to go back to the menu ...")


# ---------------------------------------------------------------- the menu's pages


def world_page() -> None:
    def build():
        status = [f"In play      {world_in_play() or 'none set'}"]
        items = [
            Item("Set world", "choose which save in the game folder is in play", set_world),
            Item("Configure world", value=configure_world, disabled="not built yet"),
        ]
        return status, items, None

    page("World", build)


def backups_page() -> None:
    def build():
        settings = backup_settings()
        count = len(backup.backup_folders(settings))
        status = [f"Taken        {count}, in {settings.backup_dir}"]
        items = [
            Item("Take a backup", "the world's files and the database; quit the world to the title screen first", take_backup),
            Item("Restore a backup", "what is there now is backed up first", restore_backup, disabled=None if count else "there are none"),
            Item("List backups", value=lambda: backup.list_backups(backup_settings())),
            Item("Start over (wipe)", "back up, then an empty database and no world", lambda: backup.wipe(backup_settings(), False)),
        ]
        return status, items, None

    page("Backups", build)


def reset_values() -> None:
    """Puts every value the menu keeps in .env back to .env.example's, how you host included, so the next launch
    asks the welcome questions again; then closes the menu. Nothing but .env is touched."""
    keys = ["HOST_MODE", "WORLD", *SETTINGS]
    click.echo("This puts how you host, the game folder, the world in play, the ports, the backup folder and the")
    click.echo("server's folder and memory back to their defaults. Backups, the database, the world and the")
    click.echo("server's own files are not touched.")
    click.echo()
    items = [Item("Cancel", value=False), Item("Reset the values", "the menu closes; its next launch asks how you host again", True)]
    if not choose("Reset the values?", items):
        raise Problem("Cancelled.")
    defaults = backup.read_env_file(REPO / ".env.example")
    for key in keys:
        set_env_value(key, defaults.get(key, ""), MODE_COMMENT if key == "HOST_MODE" else key)
    click.echo()
    click.secho("The values are reset. Open the menu again to set HiveCraft up.", fg="green")
    click.echo()
    click.pause("Press any key to close ...")
    raise SystemExit(0)


def settings_page() -> None:
    def build():
        mode = host_mode()
        keys = ["GAME_DIR", "APP_PORT", "BACKUP_DIR"] + (["SERVER_DIR", "SERVER_PORT", "SERVER_MEMORY"] if mode == "server" else [])
        items = [Item("Hosting", MODES[mode][0] if mode else "not chosen", choose_mode, quiet=True)] + setting_items(keys)
        items.append(Item("Reset Values", "back to the defaults; the next launch asks how you host again", reset_values))
        return ["Kept in .env beside cli.py."], items, None

    page("Settings", build)


def menu() -> None:
    ensure_env()
    if not host_mode() and not welcome():
        return

    def build():
        mode = host_mode()
        app_running = listening(env_value("APP_PORT", "8200"))
        status = [f"Hosting {MODES[mode][0][0].lower()}{MODES[mode][0][1:]}"]
        status.append(f"App      {good('running at ' + app_url()) if app_running else 'stopped'}")
        there = running = False
        if mode == "server":
            there = server.installed(server.server_dir())
            running = there and listening(server_port())
            state = good(f"running on port {server_port()}") if running else ("stopped" if there else "not set up yet: Start the server sets it up")
            status.append(f"Server   {state}")
        if not env_value("GAME_DIR"):
            status.append(warn("The game folder is not set (Settings): backups and the server need it."))

        start_detail = "starts the app and opens it; the first start takes a few minutes"
        stop_detail = "nothing is deleted" if mode == "pc" else "stops the app; the server stops when stop is typed in its console"
        not_running = None if app_running else "not running"
        items = [Item("Start HiveCraft", start_detail, start_app, disabled="already running" if app_running else None)]
        default = None
        if mode == "server":
            if there:
                server_detail = "this window becomes the server's console"
            else:
                server_detail = "sets the server up first, with the pairing key from the app's Set up game page, then runs it"
            why_not = "Start HiveCraft first" if not app_running else "already running" if running else None
            items.append(Item("Start the server", server_detail, start_server, disabled=why_not))
            default = "Start the server" if why_not is None else None  # the app is up: the server is the next thing to start
        items += [
            Item("Stop HiveCraft", stop_detail, stop, disabled=not_running),
            Item("Restart HiveCraft", "builds the app again and starts it afresh, to take an update; nothing is deleted", restart, disabled=not_running),
            Item("Open the app", app_url(), lambda: webbrowser.open(app_url()), quiet=True, disabled=not_running),
        ]
        if mode == "server":
            items.append(Item("Update the server", "after the instance's mods or settings change, or for a new pairing key",
                              server_setup_from_menu, disabled=None if there else "Start the server sets it up first"))
        items += [
            Item("Check requirements", "whether everything HiveCraft needs is on this machine", check_from_menu, quiet=True),
            Item("Backups", value=backups_page, quiet=True),
            Item("World", f"in play: {world_in_play() or 'none set'}", world_page, quiet=True),
            Item("Settings", "the game folder, ports, how you host", settings_page, quiet=True),
        ]
        return status, items, default

    page("", build)


# ---------------------------------------------------------------- the commands


@click.group(invoke_without_command=True, context_settings={"help_option_names": ["-h", "--help"]})
@click.version_option(version(), "-V", "--version", prog_name="HiveCraft")
@click.pass_context
def cli(ctx: click.Context) -> None:
    """Run, back up and set up HiveCraft. With no command, opens the menu."""
    if ctx.invoked_subcommand is None:
        menu()


@cli.command("start")
def start_command() -> None:
    """Run the app in Docker and open it in the browser."""
    start()


@cli.command("stop")
def stop_command() -> None:
    """Stop the app and the database; nothing is deleted."""
    stop()


@cli.command("restart")
def restart_command() -> None:
    """Build the app again and start it afresh, to take an update; nothing is deleted."""
    restart()


@cli.command("backup")
@click.argument("label", nargs=-1)
@click.option("--force", is_flag=True, help="Back up even while the world is open in the game.")
def backup_command(label: tuple[str, ...], force: bool) -> None:
    """Take a backup. Words after it are added to the backup's name."""
    backup.create(backup_settings(), " ".join(label), force=force)


@cli.command("restore")
@click.argument("name", required=False)
@click.option("--yes", is_flag=True, help="Do not ask for confirmation.")
def restore_command(name: str | None, yes: bool) -> None:
    """Put a backup back (asks which one when no name is given)."""
    restore_backup(name, yes)


@cli.command("backups")
def backups_command() -> None:
    """List the backups."""
    backup.list_backups(backup_settings())


@cli.command("wipe")
@click.option("--yes", is_flag=True, help="Do not ask for confirmation.")
def wipe_command(yes: bool) -> None:
    """Back up, then start over: empty database, no world."""
    backup.wipe(backup_settings(), yes)


@cli.command("set-world")
@click.argument("name", required=False)
def set_world_command(name: str | None) -> None:
    """Choose which save in the instance is the world in play (asks when no name is given)."""
    set_world(name)


@cli.command("configure-world")
def configure_world_command() -> None:
    """Not built yet."""
    configure_world()


@cli.command("check")
def check_command() -> None:
    """Check that everything HiveCraft needs is on this machine."""
    ensure_env()
    check_requirements()


@cli.command("server-setup")
@click.option("--eula", is_flag=True, help="You agree to the Minecraft EULA (https://aka.ms/MinecraftEULA); otherwise it asks.")
@click.option("--key", help="The app's pairing key: pairs the server and brings the setup saved in the app; otherwise it asks.")
@click.option("--world", metavar="SAVE", help="Copy this save from the instance in as the server's world.")
def server_setup_command(eula: bool, key: str | None, world: str | None) -> None:
    """Install or update a dedicated server from the instance in GAME_DIR."""
    server.setup(eula, world, key)


@cli.command("server")
def server_command() -> None:
    """Run the dedicated server; its console is this window."""
    server.start()


def main(group: click.Group = cli) -> int:
    """Runs a click group the way every HiveCraft command line ends: a Problem is one red line, not a traceback."""
    try:
        group.main(standalone_mode=False)
    except Problem as exc:
        click.secho(f"\n{exc}", fg="red", err=True)
        return 1
    except click.exceptions.Exit as exc:
        return exc.exit_code
    except click.ClickException as exc:
        exc.show()
        return exc.exit_code
    except (click.Abort, KeyboardInterrupt, EOFError):
        click.echo("\nCancelled.", err=True)
        return 1
    except Exception as exc:
        if type(exc).__name__ == "NoConsoleScreenBufferError":  # Git Bash's own window, or output sent to a file
            click.secho("\nThe menu needs a real terminal (cmd, PowerShell, Windows Terminal). One command at a time\n"
                        "works anywhere: python cli.py --help lists them.", fg="red", err=True)
            return 1
        raise
    return 0


if __name__ == "__main__":
    sys.exit(main())
