"""Each player's own map. The app fetches no map of the world: it is given each player's JourneyMap, the
map that player's own game has drawn of what they have seen, so there are as many maps as players.

JourneyMap keeps a map as PNG pictures 512 blocks square (a tile), named by where they are: tile x, z covers
blocks x*512 to x*512+511 and z*512 to z*512+511. When the game's setup says it is time ("map_pull"), the
server asks every player online for the tiles that changed since they last sent any; each player's game
reads them from its own JourneyMap folder and sends them to the server, which hands each to the app with the
pairing key (PUT /api/game/pairing/maps/...). A tile sent again replaces the one before.

A map is of two kinds, which JourneyMap draws side by side: the day map, the world as it looks from above,
and the topography map, the same places drawn by height, with contour lines. Each is tiles of its own in the
same places; a player's game sends both (the mod keeps JourneyMap drawing its topography map, whatever the
player sets), and a tile is kept by its kind ("day" or "topo"). The Map page shows one kind at a time.

The host sees every player's map; a player sees their own.

A team shares a map, and the map is the team's own: a copy of each tile every one of its players has
brought to it (TeamTile), laid one over another when it is shown (GET /api/game/teams/{team}/map). A tile is
clear wherever its player has not been, so what one has seen shows through what another has not. A player's
tile is copied to the team they are on as it comes in, and the whole of their map when they join a team, as
the game says who is on which (the heartbeat's "teams"). So a player who changes team brings the new team
their own map and nothing of the old team's; and the old team keeps what that player had shown it up to
then, which no longer changes. A team's map is kept by world, and is never shown to another team.

A team's map is brought up to date a player a minute, each of its players in turn, so a place one of them
has just been may be missing for a few minutes. The Map page's Refresh asks for all of it now
(POST /api/game/teams/{team}/map/pull): the app names every player of the team in its answer to the game's
next heartbeat ("map_pull"), and the game asks each of those who is online for the tiles that changed. Who
is waiting to be asked is held in memory, not in the database, and a team is asked once a minute at most,
whoever of it asks (a 429 until then, so the page's own lock on its button cannot be got round):
a player's game writes its changed tiles down once a minute, so asking sooner would find nothing new.

The tiles are kept in the database, and go when the host deletes a player's map: theirs, and what they
brought to any team.
"""

import json
import re
from datetime import datetime, timedelta

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response
from pydantic import BaseModel, Field
from sqlalchemy import DateTime, Integer, LargeBinary, String, delete, func, insert, literal, select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, host, signed_in
from .db import Base, aware, now, session
from .game import ONLINE_WITHIN, GameLink, keyed, link_of

router = APIRouter(prefix="/api/game", tags=["maps"])

PLAYER = r"^[A-Za-z0-9_]{1,16}$"
DIMENSION = r"^[a-z0-9_]{1,40}$"
KIND = r"^(day|topo)$"  # the day map, or the topography map
LARGEST_TILE = 2 * 1024 * 1024  # bytes: a tile of 512 by 512 is a few hundred thousand at most
FARTHEST = 100_000  # tiles from the middle: 51 million blocks, past the world's edge
PNG = b"\x89PNG\r\n\x1a\n"
TILE_BLOCKS = 512
PULL_EVERY = timedelta(seconds=60)  # how often one team's players may all be asked for their maps at once
PULL_KEPT = timedelta(seconds=30)  # how long a player waits to be named to the game: a few heartbeats

_to_pull: dict[str, datetime] = {}  # a player's name in lower case -> when their map was asked for, until the game is told
_pulled: dict[tuple[str, int], datetime] = {}  # a world's team -> when its players were last all asked


class MapTile(Base):
    """One tile of one player's map of one world."""

    __tablename__ = "map_tile"

    world_id: Mapped[str] = mapped_column(String(64), primary_key=True)  # a player has a map to a world: the host may keep several (worlds.py)
    player: Mapped[str] = mapped_column(String(16), primary_key=True)  # the name in lower case
    dimension: Mapped[str] = mapped_column(String(40), primary_key=True)
    kind: Mapped[str] = mapped_column(String(8), primary_key=True)  # "day" or "topo"
    x: Mapped[int] = mapped_column(Integer, primary_key=True)
    z: Mapped[int] = mapped_column(Integer, primary_key=True)
    username: Mapped[str] = mapped_column(String(16))  # the name as the game gave it
    png: Mapped[bytes] = mapped_column(LargeBinary)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class TeamTile(Base):
    """One tile a player brought to a team's map: a copy of theirs, as it was when it was last brought."""

    __tablename__ = "team_map_tile"

    world_id: Mapped[str] = mapped_column(String(64), primary_key=True)  # team numbers mean something in one world only
    team: Mapped[int] = mapped_column(Integer, primary_key=True)
    player: Mapped[str] = mapped_column(String(16), primary_key=True)  # the name in lower case
    dimension: Mapped[str] = mapped_column(String(40), primary_key=True)
    kind: Mapped[str] = mapped_column(String(8), primary_key=True)  # "day" or "topo"
    x: Mapped[int] = mapped_column(Integer, primary_key=True)
    z: Mapped[int] = mapped_column(Integer, primary_key=True)
    username: Mapped[str] = mapped_column(String(16))
    png: Mapped[bytes] = mapped_column(LargeBinary)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class PlayerMap(BaseModel):
    player: str = Field(description="The player's Minecraft name, as the game last gave it.")
    tiles: int = Field(description="How many tiles of their map the app holds, over every dimension and both kinds: a place drawn on the day map and the topography map is two.")
    updated_at: datetime = Field(description="When a tile of it last came in.")


class Tile(BaseModel):
    dimension: str = Field(description='The dimension, as JourneyMap names its folder: "overworld".')
    kind: str = Field(description='Which map the tile is of: "day", the world as it looks from above, or "topo", the topography map of the same place.')
    x: int = Field(description="The tile's place west to east: it covers blocks x*512 to x*512+511.")
    z: int = Field(description="The tile's place north to south: it covers blocks z*512 to z*512+511.")
    updated_at: datetime = Field(description="When this tile last came in. It changes when the tile is sent again, so a browser can tell a new picture from the one it has.")


class TheMap(BaseModel):
    player: str = Field(description="The player's Minecraft name.")
    tile_blocks: int = Field(description="How many blocks a tile is across: 512.")
    tiles: list[Tile] = Field(description="Every tile held, by dimension, then kind, then place.")


class Layer(BaseModel):
    player: str = Field(description="The Minecraft name of the player whose tile it is.")
    updated_at: datetime = Field(description="When their tile last came in.")


class SharedTile(BaseModel):
    dimension: str = Field(description='The dimension, as JourneyMap names its folder: "overworld".')
    kind: str = Field(description='Which map the tile is of: "day", the world as it looks from above, or "topo", the topography map of the same place.')
    x: int = Field(description="The tile's place west to east: it covers blocks x*512 to x*512+511.")
    z: int = Field(description="The tile's place north to south: it covers blocks z*512 to z*512+511.")
    layers: list[Layer] = Field(description="The players who brought the team a tile here, the one that came in last at the end: drawn in this order, the newest is on top.")


class Mapper(BaseModel):
    player: str = Field(description="A player who is on the team, or was and brought it some of its map, by Minecraft name.")
    tiles: int = Field(description="How many tiles they have brought the team, of both kinds; 0 = none has been fetched from their game yet.")
    left: bool = Field(description="Whether they are no longer on the team: what they brought stays, and no longer changes.")


class TeamMap(BaseModel):
    team: int = Field(description="The team's number.")
    name: str = Field(description="What the team is called.")
    tile_blocks: int = Field(description="How many blocks a tile is across: 512.")
    players: list[Mapper] = Field(description="The team's players, as the game last sent them, and then those who have left it and brought it tiles while on it, each with how many.")
    tiles: list[SharedTile] = Field(description="Every place any of them has a tile, by dimension, then kind, then place, with whose.")


class Pulled(BaseModel):
    players: list[str] = Field(description="The team's players the game is told to ask, by Minecraft name: each who is online is asked.")
    again_in: int = Field(description="Seconds until the team may be asked again.")


class Kept(BaseModel):
    status: str = Field(description='Always "ok".')


WHICH = Query("day", pattern=KIND, description='Which of the two maps the tile is of: "day", the world as it looks from above, or "topo", the topography map of the same place.')
DOWN = {503: {"description": "The database is not answering."}}
IN = {401: {"description": "Nobody is logged in."}}
OTHERS = {403: {"description": "A player asked for a map that is not their own."}}


def broken(problem: SQLAlchemyError) -> HTTPException:
    return HTTPException(status_code=503, detail="The database is not answering.")


def roster_of(db: Session) -> list[dict]:
    link = link_of(db)
    return json.loads(link.roster) if link.roster else []


def places(teams: list[dict]) -> dict[str, int]:
    """Which team each player is on, by name in lower case: the playing teams only, not the team of the defeated."""
    return {player["name"].lower(): team["team"] for team in teams if team["team"] > 0 for player in team["players"]}


def may_see(who: Login, player: str) -> None:
    if who.role != "host" and who.username.lower() != player.lower():
        raise HTTPException(status_code=403, detail="A player sees their own map. The host sees everyone's.")


def share(db: Session, world_id: str, team: int, player: str) -> None:
    """Brings a team the whole of a player's map as it is now, in place of what they had brought it before (not committed)."""
    db.execute(delete(TeamTile).where(TeamTile.world_id == world_id, TeamTile.team == team, TeamTile.player == player))
    db.execute(insert(TeamTile).from_select(
        ["world_id", "team", "player", "dimension", "kind", "x", "z", "username", "png", "updated_at"],
        select(literal(world_id), literal(team), MapTile.player, MapTile.dimension, MapTile.kind, MapTile.x, MapTile.z, MapTile.username, MapTile.png, MapTile.updated_at)
        .where(MapTile.world_id == world_id, MapTile.player == player)))


def follow(db: Session, world_id: str, before: list[dict], after: list[dict]) -> None:
    """The game has said who is on which team: a player now on a team they were not on before brings it their
    map (not committed). The team they left keeps what they had brought it. A failure here is not the
    heartbeat's: the map is brought the next time the team's is asked for."""
    was, now_on = places(before), places(after)
    try:
        with db.begin_nested():
            for player, team in now_on.items():
                if was.get(player) != team:
                    share(db, world_id, team, player)
    except SQLAlchemyError:
        pass


def pulls(at: datetime | None = None) -> list[str]:
    """The players whose maps were asked for and whom the game has not been told of, by name in lower case:
    given once, to the heartbeat that asks, and forgotten."""
    at = at or now()
    names = sorted(name for name, asked in _to_pull.items() if at - asked <= PULL_KEPT)
    _to_pull.clear()
    return names


def forget_pulls() -> None:
    """Nobody waits to be asked, and no team has been (between tests)."""
    _to_pull.clear()
    _pulled.clear()


def checked(player: str, dimension: str, x: int, z: int) -> None:
    if not re.match(PLAYER, player) or not re.match(DIMENSION, dimension) or abs(x) > FARTHEST or abs(z) > FARTHEST:
        raise HTTPException(status_code=422, detail="That is not a tile of a map: a Minecraft name, a dimension and a place are needed.")


@router.put("/pairing/maps/{player}/{dimension}/{x}/{z}", response_model=Kept, summary="The game hands over one tile of a player's map",
            responses={401: {"description": "The key sent is not this app's pairing key."}, 409: {"description": "The app is paired with no world yet: a heartbeat pairs it."},
                       413: {"description": "The picture is over 2 MB."},
                       422: {"description": "The name, dimension, kind or place is not one, or the body is not a PNG picture."}, **DOWN})
async def put_tile(player: str, dimension: str, x: int, z: int, request: Request, kind: str = WHICH, link: GameLink = Depends(keyed), db: Session = Depends(session)) -> Kept:
    """For the game, with the pairing key as "Authorization: Bearer <key>": one tile of one player's
    JourneyMap, as the PNG picture that player's own game drew, in the body. "player" is their Minecraft
    name, "dimension" JourneyMap's folder for it ("overworld"), and x and z the tile's place: it covers
    512 blocks each way from x*512, z*512. "kind" says which of the player's maps it is a tile of: "day"
    (taken when not given) or "topo", the topography map. It replaces the tile of that kind the app had there for that player in the
    paired world: a player's map is kept by world, so one who plays in two of the host's worlds has a map of
    each. 2 MB at most. It is copied to the map of the team the player is on (GET /api/game/teams/{team}/map),
    and a tile of the day map is kept as well as it stood on each day of the world, for the game's record
    (GET /api/game/record/maps)."""
    checked(player, dimension, x, z)
    png = await request.body()
    if len(png) > LARGEST_TILE:
        raise HTTPException(status_code=413, detail="A tile is 2 MB at most.")
    if not png.startswith(PNG):
        raise HTTPException(status_code=422, detail="A tile is a PNG picture.")
    if not link.world_id:
        raise HTTPException(status_code=409, detail="The app is paired with no world yet: send a heartbeat first.")
    try:
        tile = db.get(MapTile, (link.world_id, player.lower(), dimension, kind, x, z))
        if tile is None:
            tile = MapTile(world_id=link.world_id, player=player.lower(), dimension=dimension, kind=kind, x=x, z=z)
            db.add(tile)
        tile.username, tile.png, tile.updated_at = player, png, now()
        # and it goes to the map of the team the player is on, as the game last said
        team = places(json.loads(link.roster) if link.roster else []).get(player.lower())
        if team is not None:
            shared = db.get(TeamTile, (link.world_id, team, player.lower(), dimension, kind, x, z))
            if shared is None:
                shared = TeamTile(world_id=link.world_id, team=team, player=player.lower(), dimension=dimension, kind=kind, x=x, z=z)
                db.add(shared)
            shared.username, shared.png, shared.updated_at = player, png, tile.updated_at
            if kind == "day":
                from .record import keep_tile  # record.py is built beside this module

                keep_tile(db, link, team, player, dimension, x, z, png)  # how the team's map grew, for the game's record
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return Kept(status="ok")


@router.get("/maps", response_model=list[PlayerMap], summary="The players whose maps the app holds", responses={**IN, **DOWN})
def maps(db: Session = Depends(session), who: Login = Depends(signed_in)) -> list[PlayerMap]:
    """For anyone logged in: the players the app holds a map of in the paired world, by name, with how many tiles and when the
    last came in. The host is given every player's; a player only their own, so the list is theirs or
    empty. A map is there once the game has fetched it from that player's own game (the setup's "map_pull")."""
    try:
        query = (select(MapTile.player, func.max(MapTile.username), func.count(), func.max(MapTile.updated_at))
                 .where(MapTile.world_id == (link_of(db).world_id or "")).group_by(MapTile.player).order_by(MapTile.player))
        if who.role != "host":
            query = query.where(MapTile.player == who.username.lower())
        return [PlayerMap(player=name, tiles=tiles, updated_at=aware(at)) for _, name, tiles, at in db.execute(query).all()]
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.get("/maps/{player}", response_model=TheMap, summary="The tiles of one player's map", responses={**IN, **OTHERS, **DOWN})
def one_map(player: str, db: Session = Depends(session), who: Login = Depends(signed_in)) -> TheMap:
    """For the host, or the player whose map it is: where every tile of the map is, of which kind (the
    day map or the topography map), and when each last came in. The pictures themselves are fetched one by one (GET /api/game/maps/{player}/{dimension}/{x}/{z}, with the tile's "kind").
    A player the app holds no map of has no tiles."""
    may_see(who, player)
    try:
        rows = db.execute(select(MapTile.username, MapTile.dimension, MapTile.kind, MapTile.x, MapTile.z, MapTile.updated_at)
                          .where(MapTile.world_id == (link_of(db).world_id or ""), MapTile.player == player.lower()).order_by(MapTile.dimension, MapTile.kind, MapTile.z, MapTile.x)).all()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return TheMap(player=rows[0][0] if rows else player, tile_blocks=TILE_BLOCKS,
                  tiles=[Tile(dimension=dimension, kind=kind, x=x, z=z, updated_at=aware(at)) for _, dimension, kind, x, z, at in rows])


@router.get("/maps/{player}/{dimension}/{x}/{z}", summary="One tile of a player's map, as a picture", response_class=Response,
            responses={200: {"content": {"image/png": {}}, "description": "The tile, a PNG picture 512 pixels square: a pixel a block."},
                       404: {"description": "The app holds no such tile."}, **IN, **OTHERS, **DOWN})
def tile_picture(player: str, dimension: str, x: int, z: int, kind: str = WHICH, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Response:
    """For the host, or the player whose map it is: one tile as the PNG picture the player's game drew, a
    pixel to a block, north at the top, clear wherever the player has not been. "kind" picks the day map
    (taken when not given) or the topography map ("topo"). Kept by the browser for a minute; the tile's "updated_at" says when
    there is a newer one."""
    may_see(who, player)
    try:
        tile = db.get(MapTile, (link_of(db).world_id or "", player.lower(), dimension, kind, x, z))
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    if tile is None:
        raise HTTPException(status_code=404, detail="The app holds no such tile.")
    return Response(content=tile.png, media_type="image/png", headers={"Cache-Control": "private, max-age=60"})


def team_seen(db: Session, who: Login, team: int) -> tuple[GameLink, dict, dict[str, str]]:
    """The link, a team as the game last sent it and its players (name in lower case to name), for the host
    or one of those players: a 403 for anyone else, a 404 for a team the game has not."""
    link = link_of(db)
    found = next((one for one in (json.loads(link.roster) if link.roster else []) if one["team"] == team and team > 0), None)
    if found is None or not link.world_id:
        raise HTTPException(status_code=404, detail=f"The game has no team {team}.")
    names = {player["name"].lower(): player["name"] for player in found["players"]}
    if who.role != "host" and who.username.lower() not in names:
        raise HTTPException(status_code=403, detail="Only a team's own players, and the host, see its map.")
    return link, found, names


TEAMS_OWN = {**IN, 403: {"description": "Whoever is logged in is neither the host nor on this team."}, 404: {"description": "The game has no team of that number."}, **DOWN}


@router.get("/teams/{team}/map", response_model=TeamMap, summary="A team's map: what its players have brought it", responses=TEAMS_OWN)
def team_map(team: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> TeamMap:
    """For the players of the team of this number, and the host: the team's map, which is the map of each
    of its players laid one over another. Every place any of them has brought a tile is listed with whose,
    the newest last, once for each kind it is held in: the day map ("day") and the topography map ("topo")
    are two maps of the same places, shown one at a time. The pictures are fetched one by one
    (GET /api/game/teams/{team}/map/{player}/{dimension}/{x}/{z}, with the tile's "kind") and drawn in that order, each clear
    wherever its player has not been. A player who joins the team brings it their own map; one who leaves
    it leaves what they had brought, which no longer changes, and is listed with "left". A team's map is
    never shown to another team."""
    try:
        link, found, names = team_seen(db, who, team)
        mine = (TeamTile.world_id == link.world_id, TeamTile.team == team)
        brought = set(db.scalars(select(TeamTile.player).where(*mine).distinct()))
        # a player whose map the app held before they were on the team, and has not brought it yet
        late = [player for player in names if player not in brought]
        if late and db.scalar(select(func.count()).select_from(MapTile).where(MapTile.world_id == link.world_id, MapTile.player.in_(late))):
            for player in late:
                share(db, link.world_id, team, player)
            db.commit()
        rows = db.execute(select(TeamTile.player, TeamTile.username, TeamTile.dimension, TeamTile.kind, TeamTile.x, TeamTile.z, TeamTile.updated_at)
                          .where(*mine).order_by(TeamTile.dimension, TeamTile.kind, TeamTile.z, TeamTile.x, TeamTile.updated_at)).all()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    tiles: dict[tuple, SharedTile] = {}
    held = dict.fromkeys(names, 0)
    known = dict(names)
    for player, username, dimension, kind, x, z, at in rows:
        held[player] = held.get(player, 0) + 1
        known.setdefault(player, username)
        tiles.setdefault((dimension, kind, x, z), SharedTile(dimension=dimension, kind=kind, x=x, z=z, layers=[])).layers.append(Layer(player=known[player], updated_at=aware(at)))
    return TeamMap(team=team, name=found["name"], tile_blocks=TILE_BLOCKS, tiles=list(tiles.values()),
                   players=[Mapper(player=known[key], tiles=held[key], left=key not in names) for key in held])


@router.post("/teams/{team}/map/pull", response_model=Pulled, summary="Fetch the map of every player of a team now",
             responses={**TEAMS_OWN, 409: {"description": "The game is not running: there is nobody to ask."},
                        429: {"description": "The team was asked less than a minute ago. The Retry-After header says how many seconds are left, and detail says so in words."}})
def pull_team_map(team: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Pulled:
    """For the players of the team of this number, and the host: has the game ask every player of the team
    who is online for the tiles of their map that changed, at once, where it would ask one of them a minute
    in turn. This is the Map page's Refresh. The game hears with its next heartbeat (within five seconds:
    the answer's "map_pull"), each player's game sends its tiles, and they are in the team's map
    (GET /api/game/teams/{team}/map) as they come in, most within a quarter of a minute. A player who is
    not in the game is not asked, and what they brought stays as it is. A team is asked once a minute at
    most, whoever of it asks: asked sooner, nothing is done and the answer is a 429, whose Retry-After
    header says how many seconds are left. "again_in" says how long until it may be asked again. Changes
    nothing in the database."""
    try:
        link, _, names = team_seen(db, who, team)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    at = now()
    if link.last_heard_at is None or at - aware(link.last_heard_at) > ONLINE_WITHIN:
        raise HTTPException(status_code=409, detail="The game is not running, so no map can be fetched.")
    last = _pulled.get((link.world_id, team))
    if last is not None and at - last < PULL_EVERY:
        left = max(1, int((PULL_EVERY - (at - last)).total_seconds()))
        raise HTTPException(status_code=429, detail=f"The map was fetched a moment ago. It can be fetched again in {left} {'second' if left == 1 else 'seconds'}.", headers={"Retry-After": str(left)})
    _pulled[(link.world_id, team)] = at
    for name in names:
        _to_pull[name] = at
    return Pulled(players=sorted(names.values(), key=str.lower), again_in=int(PULL_EVERY.total_seconds()))


@router.get("/teams/{team}/map/{player}/{dimension}/{x}/{z}", summary="One tile of a team's map, as a picture", response_class=Response,
            responses={200: {"content": {"image/png": {}}, "description": "The tile, a PNG picture 512 pixels square: a pixel a block."},
                       **TEAMS_OWN, 404: {"description": "The game has no team of that number, or the team's map has no such tile."}})
def team_tile_picture(team: int, player: str, dimension: str, x: int, z: int, kind: str = WHICH, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Response:
    """For the players of the team of this number, and the host: one tile a player brought to the team's
    map, as the PNG picture that player's game drew, a pixel to a block, north at the top, clear wherever
    the player has not been. "kind" picks the day map (taken when not given) or the topography map
    ("topo"). Kept by the browser for a minute; the layer's "updated_at" says when there is
    a newer one."""
    try:
        link, _, _ = team_seen(db, who, team)
        tile = db.get(TeamTile, (link.world_id, team, player.lower(), dimension, kind, x, z))
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    if tile is None:
        raise HTTPException(status_code=404, detail="The team's map has no such tile.")
    return Response(content=tile.png, media_type="image/png", headers={"Cache-Control": "private, max-age=60"})


@router.delete("/maps/{player}", response_model=Kept, summary="Delete a player's map from the app",
               responses={**IN, 403: {"description": "Whoever is logged in is not the host."}, **DOWN})
def delete_map(player: str, db: Session = Depends(session), who: Login = Depends(host)) -> Kept:
    """For the host: the app forgets every tile of one player's map of the paired world, and every tile they
    brought to a team's map there. Their maps of the host's other worlds are kept. The player's own JourneyMap, in their
    game, is not touched, and only the tiles that change from then on are sent again. Answers "ok" whether
    or not there was a map."""
    try:
        world = link_of(db).world_id or ""
        db.execute(delete(MapTile).where(MapTile.world_id == world, MapTile.player == player.lower()))
        db.execute(delete(TeamTile).where(TeamTile.world_id == world, TeamTile.player == player.lower()))
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return Kept(status="ok")
