"""Backups of the HiveCraft v2 world: the game's world files and the database, taken and put back together.

cli.py at the top of the repo is the usual way in (backup, restore, backups, wipe); this file also runs alone:

    python tools/backup.py create [label ...] [--force]
    python tools/backup.py restore [name] [--yes]
    python tools/backup.py wipe [--yes]
    python tools/backup.py list

One backup is one folder under <repo>/backups, named <date>_<time>[_label]:

    manifest.json   when, why, which saves, the migration the database was at
    game.zip        the world's files from GAME_DIR (see GAME_PATHS), paths relative to GAME_DIR
    db.dump         pg_dump custom format of the database
    uploads.zip     UPLOAD_DIR, when one is set

The database is the one docker-compose.yml runs (service db): this tool starts it when it is not running and
reaches it with "docker compose exec", so Docker Desktop has to be running and no PostgreSQL install is needed.

restore puts back what the backup holds and runs the migrations, so an older backup works with newer code. Before it touches anything it takes a backup of what is there now
(label before-restore). wipe does the same (label before-wipe) and leaves no world (and an empty database).

GAME_DIR and UPLOAD_DIR come from .env beside this folder; a variable set in the environment wins, and
BACKUP_DIR moves the backups folder. Standard library only.
"""

from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import zipfile
from datetime import datetime
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
DB_SERVICE = "db"  # in docker-compose.yml, as are the user and the database name
DB_USER = "hive"
DB_NAME = "hivecraft_v2"

# What "the world" is inside GAME_DIR. Everything here is backed up, removed by wipe and replaced by
# restore; nothing else in the instance is touched (mods, config, kubejs, the game-data dump).
GAME_PATHS = [
    "saves",  # the world itself
    "journeymap/data/sp",  # JourneyMap's tiles and waypoints for single-player worlds
    "local/ftbchunks/data",  # FTB Chunks' client map
    "local/hive-status.json",  # the v1 mod's status file (stale once the world is gone)
    "local/hive-inventories.json",  # the v1 mod's inventories file (players' slots and backpacks)
    "local/hive-forced-chunks.json",  # the chunks v1's app asked the mod to keep loaded
    "config/jei/world",  # JEI bookmarks per world
]

FORMAT = 1


class Problem(Exception):
    """Something the user has to fix; printed without a traceback."""


# ---------------------------------------------------------------- settings


def read_env_file(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    if not path.is_file():
        return values
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, _, value = line.partition("=")
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "'\"":
            value = value[1:-1]
        values[key.strip().upper()] = value
    return values


class Settings:
    def __init__(self) -> None:
        env = read_env_file(REPO / ".env")

        def get(key: str, default: str = "") -> str:
            return os.environ.get(key) or env.get(key) or default

        self.has_db = (REPO / "docker-compose.yml").is_file()
        self.db_name = DB_NAME
        self.db_user = DB_USER
        self.db_started = False

        game_dir = get("GAME_DIR")
        self.game_dir = Path(game_dir) if game_dir else None
        upload_dir = get("UPLOAD_DIR")  # empty = no uploads
        self.upload_dir = (REPO / upload_dir).resolve() if upload_dir else None
        backup_dir = get("BACKUP_DIR")
        self.backup_dir = Path(backup_dir) if backup_dir else REPO / "backups"


# ---------------------------------------------------------------- postgres


def compose(*args: str, stdin=None, stdout=subprocess.PIPE) -> subprocess.CompletedProcess:
    try:
        return subprocess.run(["docker", "compose", *args], cwd=REPO, stdin=stdin, stdout=stdout, stderr=subprocess.PIPE)
    except OSError as exc:
        raise Problem("docker was not found. Install Docker Desktop and start it.") from exc


def start_db(s: Settings) -> None:
    if s.db_started:
        return
    done = compose("up", "-d", "--wait", DB_SERVICE)
    if done.returncode != 0:
        raise Problem(
            "The database could not be started. Is Docker Desktop running?\n"
            + done.stderr.decode(errors="replace").strip()
        )
    s.db_started = True


def pg(s: Settings, tool: str, *args: str, stdin=None, stdout=subprocess.PIPE) -> str:
    """Run a PostgreSQL tool inside the database's container. Files go in and out through stdin/stdout."""
    start_db(s)
    done = compose("exec", "-T", DB_SERVICE, tool, "-U", s.db_user, *args, stdin=stdin, stdout=stdout)
    if done.returncode != 0:
        raise Problem(f"{tool} failed:\n{done.stderr.decode(errors='replace').strip()}")
    return done.stdout.decode().strip() if done.stdout else ""


def sql(s: Settings, database: str, statement: str) -> str:
    return pg(s, "psql", "-d", database, "-v", "ON_ERROR_STOP=1", "-Atc", statement)


def db_exists(s: Settings) -> bool:
    if not s.has_db:
        return False
    return sql(s, "postgres", f"select 1 from pg_database where datname = '{s.db_name}'") == "1"


def db_revision(s: Settings) -> str | None:
    if sql(s, s.db_name, "select to_regclass('public.alembic_version') is not null") != "t":
        return None
    return sql(s, s.db_name, "select version_num from alembic_version") or None


def db_other_connections(s: Settings) -> int:
    return int(sql(s, "postgres", f"select count(*) from pg_stat_activity where datname = '{s.db_name}'"))


def recreate_db(s: Settings) -> None:
    if not s.has_db:
        return
    if db_exists(s):
        pg(s, "dropdb", s.db_name)
    pg(s, "createdb", "-O", s.db_user, s.db_name)


def migrate(s: Settings) -> None:
    """Bring the database up to date with the app's own image, the way the app does when it starts."""
    if not s.has_db:
        return
    done = compose("run", "--rm", "api", "python", "-m", "alembic", "upgrade", "head")
    if done.returncode != 0:
        raise Problem(
            "The migrations failed. The database holds the restored data as it was dumped.\n"
            + done.stderr.decode(errors="replace").strip()
        )


# ---------------------------------------------------------------- game files


def save_names(s: Settings) -> list[str]:
    saves = s.game_dir / "saves" if s.game_dir else None
    if not saves or not saves.is_dir():
        return []
    return sorted(p.name for p in saves.iterdir() if p.is_dir())


def world_open(s: Settings) -> str | None:
    """The name of a save the game holds open right now (it locks session.lock), or None."""
    for name in save_names(s):
        lock = s.game_dir / "saves" / name / "session.lock"
        if not lock.is_file():
            continue
        try:
            with open(lock, "r+b") as fh:
                if os.name == "nt":
                    fh.read(1)  # Windows refuses the read while the game holds its lock
                else:
                    import fcntl  # elsewhere the lock is advisory: ask for it, without waiting

                    fcntl.lockf(fh, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError:
            return name
    return None


def zip_tree(target: Path, root: Path, relative_paths: list[str], skip_unreadable: bool) -> tuple[int, int]:
    """Zip the given paths (files or folders) under root, names relative to root. Returns files, bytes."""
    files = size = 0
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED, compresslevel=1) as zf:
        for rel in relative_paths:
            top = root / rel
            if top.is_file():
                entries = [top]
            elif top.is_dir():
                entries = sorted(top.rglob("*"))
                if top != root:
                    zf.writestr(rel.rstrip("/") + "/", "")
            else:
                continue
            for path in entries:
                name = path.relative_to(root).as_posix()
                if path.is_dir():
                    zf.writestr(name + "/", "")
                    continue
                try:
                    zf.write(path, name)
                except OSError as exc:
                    if skip_unreadable or path.name == "session.lock":
                        continue
                    raise Problem(f"Could not read {path}: {exc}") from exc
                files += 1
                size += path.stat().st_size
    return files, size


def unzip_into(archive: Path, root: Path) -> int:
    root = root.resolve()
    with zipfile.ZipFile(archive) as zf:
        for info in zf.infolist():
            dest = (root / info.filename).resolve()
            if dest != root and root not in dest.parents:
                raise Problem(f"{archive.name} holds a path outside its folder: {info.filename}")
        zf.extractall(root)
        return sum(1 for info in zf.infolist() if not info.is_dir())


def remove(path: Path) -> None:
    if path.is_dir():
        shutil.rmtree(path)
    elif path.exists():
        path.unlink()


def clear_game_files(s: Settings) -> None:
    for rel in GAME_PATHS:
        path = s.game_dir / rel
        if path.is_dir():
            for child in path.iterdir():  # keep the folder itself, the game expects some of them
                remove(child)
        else:
            remove(path)


def clear_uploads(s: Settings) -> None:
    if s.upload_dir and s.upload_dir.is_dir():
        for child in s.upload_dir.iterdir():
            remove(child)


# ---------------------------------------------------------------- backups


def backup_folders(s: Settings) -> list[Path]:
    if not s.backup_dir.is_dir():
        return []
    return sorted((p for p in s.backup_dir.iterdir() if (p / "manifest.json").is_file()), reverse=True)


def read_manifest(folder: Path) -> dict:
    return json.loads((folder / "manifest.json").read_text(encoding="utf-8"))


def folder_size(folder: Path) -> int:
    return sum(p.stat().st_size for p in folder.iterdir() if p.is_file())


def mb(size: int) -> str:
    return f"{size / 1_048_576:,.0f} MB"


def git_commit() -> str | None:
    try:
        done = subprocess.run(["git", "rev-parse", "--short", "HEAD"], cwd=REPO, text=True, capture_output=True)
        return done.stdout.strip() or None
    except OSError:
        return None


def create(s: Settings, label: str = "", force: bool = False, quiet_if_empty: bool = False) -> Path | None:
    has_db = db_exists(s)
    saves = save_names(s)
    if not has_db and not saves:
        if quiet_if_empty:
            return None
        raise Problem("Nothing to back up: GAME_DIR holds no saves (and there is no database).")
    if s.game_dir is None:
        print("GAME_DIR is not set in .env: only the database and the uploads are backed up.")
    opened = world_open(s)
    if opened and not force:
        raise Problem(
            f'"{opened}" is open in the game. Save and quit to the title screen first, or pass --force to '
            "copy it as it is on disk (the copy may be a few minutes behind and is not guaranteed consistent)."
        )

    stamp = datetime.now()
    slug = re.sub(r"[^A-Za-z0-9]+", "-", label).strip("-").lower()
    name = stamp.strftime("%Y-%m-%d_%H%M%S") + (f"_{slug}" if slug else "")
    folder = s.backup_dir / name
    folder.mkdir(parents=True)
    print(f"Backup {name}")
    try:
        manifest = {
            "format": FORMAT,
            "created": stamp.isoformat(timespec="seconds"),
            "label": label,
            "saves": saves,
            "world_was_open": bool(opened),
            "game_dir": str(s.game_dir) if s.game_dir else None,
            "database": s.db_name if has_db else None,
            "revision": None,
            "commit": git_commit(),
            "files": {},
        }
        if has_db:
            manifest["revision"] = db_revision(s)
            with open(folder / "db.dump", "wb") as fh:
                pg(s, "pg_dump", "-Fc", s.db_name, stdout=fh)
            manifest["files"]["db.dump"] = (folder / "db.dump").stat().st_size
            print(f"  database   {s.db_name} at migration {manifest['revision']}, {mb(manifest['files']['db.dump'])}")
        if s.game_dir and s.game_dir.is_dir():
            count, size = zip_tree(folder / "game.zip", s.game_dir, GAME_PATHS, skip_unreadable=bool(opened))
            manifest["files"]["game.zip"] = (folder / "game.zip").stat().st_size
            manifest["game_files"] = count
            print(f"  game       {', '.join(saves) or 'no saves'}: {count} files, {mb(size)} -> {mb(manifest['files']['game.zip'])}")
        if s.upload_dir and s.upload_dir.is_dir():
            count, _ = zip_tree(folder / "uploads.zip", s.upload_dir, ["."], skip_unreadable=False)
            manifest["files"]["uploads.zip"] = (folder / "uploads.zip").stat().st_size
            manifest["upload_files"] = count
            print(f"  uploads    {count} files")
        (folder / "manifest.json").write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    except BaseException:
        shutil.rmtree(folder, ignore_errors=True)  # never leave half a backup that looks like a whole one
        raise
    print(f"  written to {folder}")
    return folder


def describe(folder: Path) -> str:
    m = read_manifest(folder)
    world = ", ".join(m.get("saves") or []) or "no world"
    return f"{folder.name:<44} {world:<22} migration {m.get('revision') or '-':<6} {mb(folder_size(folder)):>9}"


def list_backups(s: Settings) -> None:
    folders = backup_folders(s)
    if not folders:
        print(f"No backups in {s.backup_dir}")
        return
    for folder in folders:
        print(describe(folder))


def pick(s: Settings, name: str | None) -> Path:
    folders = backup_folders(s)
    if not folders:
        raise Problem(f"No backups in {s.backup_dir}")
    if name:
        matches = [f for f in folders if f.name == name] or [f for f in folders if name.lower() in f.name.lower()]
        if len(matches) != 1:
            raise Problem(f'"{name}" matches {len(matches)} backups; run list to see their names.')
        return matches[0]
    print("Backups, newest first:\n")
    for index, folder in enumerate(folders, 1):
        print(f"  {index:>2}  {describe(folder)}")
    answer = input("\nNumber to restore (Enter to cancel): ").strip()
    if not answer:
        raise Problem("Cancelled.")
    if not answer.isdigit() or not 1 <= int(answer) <= len(folders):
        raise Problem(f'"{answer}" is not one of the numbers above.')
    return folders[int(answer) - 1]


def confirm(word: str, yes: bool) -> None:
    if yes:
        return
    if input(f"Type {word} to go ahead: ").strip() != word:
        raise Problem("Cancelled.")


def require_idle(s: Settings) -> None:
    """Replacing the world needs the game out of it and nothing connected to the database."""
    opened = world_open(s)
    if opened:
        raise Problem(f'"{opened}" is open in the game. Quit to the title screen (or close the game) first.')
    if db_exists(s):
        others = db_other_connections(s)
        if others:
            raise Problem(
                f"{others} connection(s) are open on database {s.db_name}. Stop the app first "
                "(docker compose stop api, or close the dev API window) and close any database tool."
            )


def restore(s: Settings, name: str | None, yes: bool) -> None:
    folder = pick(s, name)
    m = read_manifest(folder)
    if m.get("format", 1) > FORMAT:
        raise Problem(f"{folder.name} was written by a newer version of this tool.")
    has_game = (folder / "game.zip").is_file()
    if has_game and s.game_dir is None:
        raise Problem("GAME_DIR is not set in .env, so the world files have nowhere to go.")
    require_idle(s)

    print(f"\nRestoring {folder.name}")
    print(f"  database   {s.db_name} is dropped and replaced" if (folder / "db.dump").is_file() and s.has_db else "  database   left alone")
    print(f"  game       {s.game_dir}: the world files are replaced" if has_game else "  game       not in this backup, left alone")
    print("  A backup of the current state is taken first.\n")
    confirm("RESTORE", yes)

    create(s, "before-restore", quiet_if_empty=True)

    if (folder / "db.dump").is_file() and s.has_db:
        recreate_db(s)
        with open(folder / "db.dump", "rb") as fh:
            pg(s, "pg_restore", "-d", s.db_name, "--no-owner", "--exit-on-error", stdin=fh)
        print(f"  database   restored at migration {db_revision(s)}")
        migrate(s)
        print(f"  database   now at migration {db_revision(s)}")
    if has_game:
        clear_game_files(s)
        count = unzip_into(folder / "game.zip", s.game_dir)
        print(f"  game       {count} files restored ({', '.join(m.get('saves') or []) or 'no saves'})")
    if (folder / "uploads.zip").is_file() and s.upload_dir:
        clear_uploads(s)
        s.upload_dir.mkdir(parents=True, exist_ok=True)
        print(f"  uploads    {unzip_into(folder / 'uploads.zip', s.upload_dir)} files restored")
    print("Done.")


def wipe(s: Settings, yes: bool) -> None:
    require_idle(s)
    print("Wiping the world")
    if s.has_db:
        print(f"  database   {s.db_name} is dropped and recreated empty")
    print(f"  game       {s.game_dir}: saves, JourneyMap data, FTB Chunks map, JEI bookmarks are deleted")
    print("  A backup of the current state is taken first.\n")
    confirm("WIPE", yes)

    create(s, "before-wipe", quiet_if_empty=True)
    if s.has_db:
        recreate_db(s)
        migrate(s)
        print("  database   empty")
    if s.game_dir and s.game_dir.is_dir():
        clear_game_files(s)
        print("  game       world files removed")
    clear_uploads(s)
    print("Done.")


def main() -> int:
    parser = argparse.ArgumentParser(description="Back up, restore or wipe the HiveCraft v2 world (game files and the database).")
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("create", help="take a backup")
    p.add_argument("label", nargs="*", help="words added to the backup's name")
    p.add_argument("--force", action="store_true", help="back up even while the world is open in the game")
    p = sub.add_parser("restore", help="put a backup back (asks which one when no name is given)")
    p.add_argument("name", nargs="?")
    p.add_argument("--yes", action="store_true", help="do not ask for confirmation")
    p = sub.add_parser("wipe", help="back up, then start over: empty database, no world")
    p.add_argument("--yes", action="store_true", help="do not ask for confirmation")
    sub.add_parser("list", help="list the backups")
    args = parser.parse_args()

    try:
        s = Settings()
        if args.command == "create":
            create(s, " ".join(args.label), force=args.force)
        elif args.command == "restore":
            restore(s, args.name, args.yes)
        elif args.command == "wipe":
            wipe(s, args.yes)
        else:
            list_backups(s)
    except Problem as exc:
        print(f"\n{exc}", file=sys.stderr)
        return 1
    except (KeyboardInterrupt, EOFError):
        print("\nCancelled.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
