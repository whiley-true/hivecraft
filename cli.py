"""The one entry point for running HiveCraft. run_cli.cmd (Windows) and run_cli.sh (Linux, macOS) start it,
installing what it needs (requirements.txt) into .venv the first time.

    python cli.py                      the menu: Start, Stop, Open, Backups, World, Settings. Its first run asks
                                       how this machine hosts (HOST_MODE in .env: pc or server), and Start
                                       then does all of it: the app, and on a server its setup and the server
    python cli.py start                run the app in Docker (the database and the app) and open it
    python cli.py stop                 stop it; nothing is deleted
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


def start(open_browser: bool = True) -> None:
    require_docker()
    ensure_env()
    tell_game_where_app_is()
    if run("docker", "compose", "up", "-d", "--build", "--wait") != 0:
        raise Problem('HiveCraft did not start. The lines above say why; "docker compose logs" has more.')
    click.secho(f"\nHiveCraft is running at {app_url()}", fg="green")
    if open_browser:
        webbrowser.open(app_url())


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
        return bool(host_mode())
    return True


def start_everything() -> None:
    """Start HiveCraft, whatever that takes here: the app; on a dedicated server its first setup too, then the
    server itself, whose console this window becomes."""
    mode = host_mode()
    folder = server.server_dir()
    first = mode == "server" and not server.installed(folder)
    steps = ["start the app"] + (["set the server up"] if first else []) + (["run the server"] if mode == "server" else [])

    def step(number: int) -> None:
        if len(steps) > 1:
            click.secho(f"{'' if number == 1 else chr(10)}Step {number} of {len(steps)}: {steps[number - 1]}", fg="yellow", bold=True)

    step(1)
    show = mode == "pc" or first  # a server's host needs the app's pages only while setting up
    if listening(env_value("APP_PORT", "8200")):
        click.echo(f"The app is already running at {app_url()}.")
        if show:
            webbrowser.open(app_url())
    else:
        start(open_browser=show)
    if mode == "pc":
        click.echo("\nA new game is set up on the app's Set up game page, then made in the game: Host Game, New Game from App.")
        return

    if first:
        step(2)
        click.echo(
            "The server takes its game from the app, which is open in your browser:\n"
            "  1. fill in the Set up game page and save it\n"
            "  2. make a pairing key on the home page; it is asked for below\n"
        )
        server_setup_from_menu()
        if not server.agreed(folder):
            raise Problem("The server is set up but cannot run until the licence is agreed to. Choose Start HiveCraft again to agree.")
    elif not server.agree(folder, False):
        raise Problem("The server cannot run until the licence is agreed to.")
    step(len(steps))
    server.start()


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
            state = good(f"running on port {server_port()}") if running else ("stopped" if there else "not set up yet: Start HiveCraft sets it up")
            status.append(f"Server   {state}")
        if not env_value("GAME_DIR"):
            status.append(warn("The game folder is not set (Settings): backups and the server need it."))

        if mode == "pc":
            start_detail = "opens the app" if app_running else "starts the app and opens it; the first start takes a few minutes"
        elif not there:
            start_detail = "starts the app, sets the server up, then runs it"
        else:
            start_detail = "starts the app, then the server; this window becomes the server's console"
        stop_detail = "nothing is deleted" if mode == "pc" else "stops the app; the server stops when stop is typed in its console"
        not_running = None if app_running else "not running"
        items = [
            Item("Start HiveCraft", start_detail, start_everything),
            Item("Stop HiveCraft", stop_detail, stop, disabled=not_running),
            Item("Open the app", app_url(), lambda: webbrowser.open(app_url()), quiet=True, disabled=not_running),
        ]
        if mode == "server":
            items.append(Item("Update the server", "after the instance's mods or settings change, or for a new pairing key",
                              server_setup_from_menu, disabled=None if there else "Start HiveCraft sets it up first"))
        items += [
            Item("Backups", value=backups_page, quiet=True),
            Item("World", f"in play: {world_in_play() or 'none set'}", world_page, quiet=True),
            Item("Settings", "the game folder, ports, how you host", settings_page, quiet=True),
        ]
        return status, items, None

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
