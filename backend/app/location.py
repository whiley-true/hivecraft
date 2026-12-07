"""Where a player stands, for that player alone (the View Location window of the app).

The game hides its coordinates everywhere else. A player who opens the window and clicks it is shown their
own position, the way they face, the biome they stand in and the block they look at, live: for the programs they write for their computers and turtles.
With a Nature's Compass in hand that has found its biome, they are shown where that is too: the compass's
own line on the game's screen says only that the coordinates are here.

While the window is open it asks GET /api/game/location ten times a second, and that asking is what
makes the player "watched". The game learns who is watched from the answer to its heartbeat (at most five
seconds later), and from then on says where those players are ten times a second (POST
/api/game/locations), each answer naming who is still watched; when the list is empty it stops, and the
next heartbeat starts it again. A player who shuts the window stops being watched ten seconds later.

Nothing here is kept in the database: positions are held in memory, are of no use a few seconds on, and
are gone when the app restarts. Nobody is shown anyone's position but their own.
"""

from datetime import datetime, timedelta

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field

from .auth import Login, signed_in
from .db import now
from .game import GameLink, keyed

router = APIRouter(prefix="/api/game", tags=["game"])

WATCHED_FOR = timedelta(seconds=10)  # how long after a window last asked its player is still watched
FRESH_FOR = timedelta(seconds=3)  # how old a position may be and still be shown

_watched: dict[str, datetime] = {}  # a player's name in lower case -> when their window last asked
_places: dict[str, tuple[datetime, "Place"]] = {}  # a player's name in lower case -> when the game said so, and where


class Target(BaseModel):
    x: int = Field(description="The block's x.")
    y: int = Field(description="The block's y.")
    z: int = Field(description="The block's z.")
    block: str = Field(max_length=200, description='The block\'s id: "minecraft:stone".')
    name: str = Field(default="", max_length=200, description="What the game calls it.")


class Compass(BaseModel):
    biome: str = Field(default="", max_length=200, description='The id of the biome the compass found: "minecraft:cherry_grove".')
    x: int = Field(description="The x of the spot the compass found the biome at.")
    z: int = Field(description="Its z. A compass finds no height.")


class Place(BaseModel):
    dimension: str = Field(max_length=200, description='The dimension the player is in: "minecraft:overworld".')
    x: float = Field(description="Where their feet are, east of the world's centre. The block they stand in is this rounded down.")
    y: float = Field(description="How high their feet are.")
    z: float = Field(description="Where their feet are, south of the world's centre.")
    facing: str = Field(default="", max_length=10, description='The way they face: "north", "east", "south" or "west".')
    yaw: float | None = Field(default=None, ge=-360, le=360, description="The way they face, in degrees, as the game counts them: 0 is south, 90 west, 180 (or -180) north, -90 east. Null from a game older than mod 2.74.0: the window's compass then points by \"facing\".")
    biome: str = Field(default="", max_length=200, description='The id of the biome they stand in: "minecraft:cherry_grove". Empty from a game older than mod 2.74.0.')
    target: Target | None = Field(default=None, description="The block they look at, within 20 blocks; null = none.")
    compass: Compass | None = Field(default=None, description="The biome the Nature's Compass in their hand has found, and where; null = they hold none, or it has found nothing. The game writes \"Coords in HiveCraft\" where the compass wrote these.")


class PlayerPlace(Place):
    name: str = Field(max_length=40, description="The player's Minecraft name.")


class Places(BaseModel):
    world_id: str = Field(min_length=8, max_length=64, description="The world's own id.")
    players: list[PlayerPlace] = Field(max_length=200, description="Where each watched player who is in the game is now.")


class Watching(BaseModel):
    watching: list[str] = Field(description="The Minecraft names, in lower case, of the players whose View Location window is open now: the game says where these are, and stops when there are none.")


class Located(BaseModel):
    place: Place | None = Field(description="Where the player is, as the game said within the last three seconds; null = it has not: the window was only just opened, the game is not running, or the player is not in it.")
    heard_at: datetime | None = Field(description="When the game said so; null with no place.")


def watching(at: datetime | None = None) -> list[str]:
    """The players whose window asked within the last ten seconds, by name in lower case."""
    at = at or now()
    for name in [name for name, asked in _watched.items() if at - asked > WATCHED_FOR]:
        del _watched[name]
        _places.pop(name, None)
    return sorted(_watched)


def forget() -> None:
    """Nobody is watched and no position is kept (between tests)."""
    _watched.clear()
    _places.clear()


@router.get("/location", response_model=Located, summary="Where the player asking is, live",
            responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is the host: only a player has a place in the game."}})
def location(who: Login = Depends(signed_in)) -> Located:
    """For a player, about themselves alone: where they stand in the game (dimension, x, y, z, the way they
    face, the biome they stand in), the block they look at, and the biome the Nature's Compass in their hand has found ("compass":
    its id, x and z; null with no compass held or nothing found), as the game said within the last three seconds. Asking is what has the
    game say it: a player who asks is "watched" for the next ten seconds, the game learns so with its next
    heartbeat (within five seconds), and then reports ten times a second (POST /api/game/locations). So the
    View Location window asks this ten times a second while it is open, gets null at first, and the
    position from then on. Null too while the game is not running or the player is not in it. Nobody's
    position is given to anyone else, and none is kept."""
    if who.role != "player":
        raise HTTPException(status_code=403, detail="Only a player has a place in the game.")
    name = who.username.lower()
    at = now()
    _watched[name] = at
    heard, place = _places.get(name, (None, None))
    if heard is None or at - heard > FRESH_FOR:
        return Located(place=None, heard_at=None)
    return Located(place=place, heard_at=heard)


@router.post("/locations", response_model=Watching, summary="The game says where the watched players are",
             responses={401: {"description": "The key sent is not this app's pairing key."},
                        409: {"description": "The app is paired with another world, or with none."},
                        503: {"description": "The database is not answering."}})
def locations(said: Places, link: GameLink = Depends(keyed)) -> Watching:
    """For the game, ten times a second while a heartbeat's answer or the last answer here named anyone in
    "watching", with the pairing key as "Authorization: Bearer <key>": where each of those players who is in
    the game stands, the block each looks at, and what the Nature's Compass each holds has found. The app holds the last it was told for each, in memory,
    for that player's own View Location window (GET /api/game/location); a player nobody watches is left
    out of what is kept. The answer names who is watched now, so the game goes on, or stops when it is
    empty. Pairs nothing: a world the app is not paired with is refused."""
    if link.world_id is None or link.world_id != said.world_id:
        raise HTTPException(status_code=409, detail="This app is not paired with that world.")
    at = now()
    watched = watching(at)
    for player in said.players:
        name = player.name.lower()
        if name in _watched:
            _places[name] = (at, Place(**player.model_dump(exclude={"name"})))
    return Watching(watching=watched)
