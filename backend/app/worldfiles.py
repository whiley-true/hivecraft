"""The paired world's own files, on the machine the app runs on: finding them, and deleting them.

A Minecraft world is a folder. The app can reach two places one may be: the saves of the game the host
plays in (SAVES_DIR, or saves/ under GAME_DIR in .env when the app runs outside its container) and the
dedicated server's folder (SERVER_ROOT, or SERVER_DIR, or server/ at the top of the repo), where the world
is the folder server.properties names (level-name; "world"). cli.py start hands both to the container
(docker-compose.yml). A world on another machine is out of reach, and so is one where neither is set.

A folder is the paired world's only if the mod's own data in it (data/hivecraft.dat) holds the world's id,
the same id its heartbeats carry: a folder is never deleted for its name. Deleting first renames the
folder, which fails while the game has it open, and then removes it; nothing is kept, and it cannot be
undone.

A world among the game's saves leaves more behind in the game's own folder (the one holding saves/), kept
there under the world's folder name and not under its id, so a new world given the same name would open
with the old one's: JourneyMap's map and waypoints (journeymap/data/sp/<name>) and JEI's bookmarks
(config/jei/world/local/<name, as JEI writes it>). Those go with the world (leftovers). A dedicated
server's world leaves none on this machine: each player's JourneyMap keeps a server's map under an id the
server makes anew with each world.
"""

import gzip
import re
import shutil
import time
from pathlib import Path

from .config import REPO, settings

MOD_DATA = Path("data") / "hivecraft.dat"  # HiveWorldData, kept by the game as gzipped NBT
LARGEST = 4 * 1024 * 1024  # bytes of it read: it is a few kilobytes


class InUse(Exception):
    """The folder could not be taken: something has it open."""


def places() -> list[tuple[str, Path]]:
    """Where a world may be: ("saves", a folder of worlds) and ("server", a server's folder)."""
    found = []
    saves = Path(settings.saves_dir) if settings.saves_dir else Path(settings.game_dir) / "saves" if settings.game_dir else None
    if saves is not None and saves.is_dir():
        found.append(("saves", saves))
    server = Path(settings.server_root or settings.server_dir) if (settings.server_root or settings.server_dir) else REPO / "server"
    if server.is_dir():
        found.append(("server", server))
    return found


def level_name(server: Path) -> str:
    try:
        for line in (server / "server.properties").read_text(encoding="utf-8", errors="replace").splitlines():
            if line.startswith("level-name="):
                return line.partition("=")[2].strip() or "world"
    except OSError:
        pass
    return "world"


def is_world(folder: Path, world_id: str) -> bool:
    """Whether a folder is a Minecraft world whose HiveCraft data holds this id."""
    try:
        if not (folder / "level.dat").is_file() or not world_id:
            return False
        raw = (folder / MOD_DATA).read_bytes()[:LARGEST]
        try:
            raw = gzip.decompress(raw)
        except (OSError, EOFError):
            pass  # not gzipped: read as it is
        return world_id.encode() in raw
    except OSError:
        return False


def find(world_id: str | None) -> tuple[str, Path] | None:
    """The folder of the world with this id, and where it is ("saves" or "server"); None when it is not in reach."""
    if not world_id:
        return None
    for where, root in places():
        try:
            folders = [root / level_name(root)] if where == "server" else sorted(child for child in root.iterdir() if child.is_dir())
        except OSError:
            continue
        for folder in folders:
            if is_world(folder, world_id):
                return where, folder
    return None


def plain(name: str) -> str:
    """A world's name as JEI may have written it for a folder: JEI puts "_" where a character does not suit one."""
    return re.sub(r"[^A-Za-z0-9]", "_", name)


def leftovers(where: str, folder: Path) -> list[Path]:
    """What the game keeps outside a world's folder under the world's name: JourneyMap's map and waypoints, and
    JEI's bookmarks. Only for a world among the game's saves; only folders that are there."""
    if where != "saves":
        return []
    game = folder.parent.parent  # the folder holding saves/
    found = [game / "journeymap" / "data" / "sp" / folder.name]
    try:
        found += [child for child in (game / "config" / "jei" / "world" / "local").iterdir() if plain(child.name) == plain(folder.name)]
    except OSError:
        pass  # JEI has kept nothing
    return [path for path in found if path.is_dir() and not path.is_symlink()]


def delete(folder: Path, where: str = "") -> None:
    """Removes a world's folder for good, and with it what the game kept under its name (leftovers). InUse
    when the folder cannot be taken (the game has it open): nothing is then lost. Once the world is gone,
    a leftover that will not go is left: the world is deleted all the same."""
    also = leftovers(where, folder)
    aside = folder.with_name(f"{folder.name}.hivecraft-deleting-{int(time.time())}")
    try:
        folder.rename(aside)
    except OSError as problem:
        raise InUse(str(problem)) from problem
    shutil.rmtree(aside)
    for path in also:
        shutil.rmtree(path, ignore_errors=True)
