"""Each player's own map. The app fetches no map of the world: it is given each player's JourneyMap, the
map that player's own game has drawn of what they have seen, so there are as many maps as players.

JourneyMap keeps a map as PNG pictures 512 blocks square (a tile), named by where they are: tile x, z covers
blocks x*512 to x*512+511 and z*512 to z*512+511. When the game's setup says it is time ("map_pull"), the
server asks every player online for the tiles that changed since they last sent any; each player's game
reads them from its own JourneyMap folder and sends them to the server, which hands each to the app with the
pairing key (PUT /api/game/pairing/maps/...). A tile sent again replaces the one before.

The host sees every player's map; a player sees their own. The tiles are kept in the database, and go when
the host deletes a player's map.
"""

import re
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Request, Response
from pydantic import BaseModel, Field
from sqlalchemy import DateTime, Integer, LargeBinary, String, delete, func, select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, host, signed_in
from .db import Base, aware, now, session
from .game import GameLink, keyed

router = APIRouter(prefix="/api/game", tags=["maps"])

PLAYER = r"^[A-Za-z0-9_]{1,16}$"
DIMENSION = r"^[a-z0-9_]{1,40}$"
LARGEST_TILE = 2 * 1024 * 1024  # bytes: a tile of 512 by 512 is a few hundred thousand at most
FARTHEST = 100_000  # tiles from the middle: 51 million blocks, past the world's edge
PNG = b"\x89PNG\r\n\x1a\n"
TILE_BLOCKS = 512


class MapTile(Base):
    """One tile of one player's map."""

    __tablename__ = "map_tile"

    player: Mapped[str] = mapped_column(String(16), primary_key=True)  # the name in lower case
    dimension: Mapped[str] = mapped_column(String(40), primary_key=True)
    x: Mapped[int] = mapped_column(Integer, primary_key=True)
    z: Mapped[int] = mapped_column(Integer, primary_key=True)
    username: Mapped[str] = mapped_column(String(16))  # the name as the game gave it
    png: Mapped[bytes] = mapped_column(LargeBinary)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class PlayerMap(BaseModel):
    player: str = Field(description="The player's Minecraft name, as the game last gave it.")
    tiles: int = Field(description="How many tiles of their map the app holds, over every dimension.")
    updated_at: datetime = Field(description="When a tile of it last came in.")


class Tile(BaseModel):
    dimension: str = Field(description='The dimension, as JourneyMap names its folder: "overworld".')
    x: int = Field(description="The tile's place west to east: it covers blocks x*512 to x*512+511.")
    z: int = Field(description="The tile's place north to south: it covers blocks z*512 to z*512+511.")
    updated_at: datetime = Field(description="When this tile last came in. It changes when the tile is sent again, so a browser can tell a new picture from the one it has.")


class TheMap(BaseModel):
    player: str = Field(description="The player's Minecraft name.")
    tile_blocks: int = Field(description="How many blocks a tile is across: 512.")
    tiles: list[Tile] = Field(description="Every tile held, by dimension and then by place.")


class Kept(BaseModel):
    status: str = Field(description='Always "ok".')


DOWN = {503: {"description": "The database is not answering."}}
IN = {401: {"description": "Nobody is logged in."}}
OTHERS = {403: {"description": "A player asked for a map that is not their own."}}


def broken(problem: SQLAlchemyError) -> HTTPException:
    return HTTPException(status_code=503, detail="The database is not answering.")


def may_see(who: Login, player: str) -> None:
    if who.role != "host" and who.username.lower() != player.lower():
        raise HTTPException(status_code=403, detail="A player sees their own map. The host sees everyone's.")


def checked(player: str, dimension: str, x: int, z: int) -> None:
    if not re.match(PLAYER, player) or not re.match(DIMENSION, dimension) or abs(x) > FARTHEST or abs(z) > FARTHEST:
        raise HTTPException(status_code=422, detail="That is not a tile of a map: a Minecraft name, a dimension and a place are needed.")


@router.put("/pairing/maps/{player}/{dimension}/{x}/{z}", response_model=Kept, summary="The game hands over one tile of a player's map",
            responses={401: {"description": "The key sent is not this app's pairing key."}, 413: {"description": "The picture is over 2 MB."},
                       422: {"description": "The name, dimension or place is not one, or the body is not a PNG picture."}, **DOWN})
async def put_tile(player: str, dimension: str, x: int, z: int, request: Request, link: GameLink = Depends(keyed), db: Session = Depends(session)) -> Kept:
    """For the game, with the pairing key as "Authorization: Bearer <key>": one tile of one player's
    JourneyMap, as the PNG picture that player's own game drew, in the body. "player" is their Minecraft
    name, "dimension" JourneyMap's folder for it ("overworld"), and x and z the tile's place: it covers
    512 blocks each way from x*512, z*512. It replaces the tile the app had there for that player. 2 MB at
    most."""
    checked(player, dimension, x, z)
    png = await request.body()
    if len(png) > LARGEST_TILE:
        raise HTTPException(status_code=413, detail="A tile is 2 MB at most.")
    if not png.startswith(PNG):
        raise HTTPException(status_code=422, detail="A tile is a PNG picture.")
    try:
        tile = db.get(MapTile, (player.lower(), dimension, x, z))
        if tile is None:
            tile = MapTile(player=player.lower(), dimension=dimension, x=x, z=z)
            db.add(tile)
        tile.username, tile.png, tile.updated_at = player, png, now()
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return Kept(status="ok")


@router.get("/maps", response_model=list[PlayerMap], summary="The players whose maps the app holds", responses={**IN, **DOWN})
def maps(db: Session = Depends(session), who: Login = Depends(signed_in)) -> list[PlayerMap]:
    """For anyone logged in: the players the app holds a map of, by name, with how many tiles and when the
    last came in. The host is given every player's; a player only their own, so the list is theirs or
    empty. A map is there once the game has fetched it from that player's own game (the setup's "map_pull")."""
    try:
        query = select(MapTile.player, func.max(MapTile.username), func.count(), func.max(MapTile.updated_at)).group_by(MapTile.player).order_by(MapTile.player)
        if who.role != "host":
            query = query.where(MapTile.player == who.username.lower())
        return [PlayerMap(player=name, tiles=tiles, updated_at=aware(at)) for _, name, tiles, at in db.execute(query).all()]
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.get("/maps/{player}", response_model=TheMap, summary="The tiles of one player's map", responses={**IN, **OTHERS, **DOWN})
def one_map(player: str, db: Session = Depends(session), who: Login = Depends(signed_in)) -> TheMap:
    """For the host, or the player whose map it is: where every tile of the map is, and when each last
    came in. The pictures themselves are fetched one by one (GET /api/game/maps/{player}/{dimension}/{x}/{z}).
    A player the app holds no map of has no tiles."""
    may_see(who, player)
    try:
        rows = db.execute(select(MapTile.username, MapTile.dimension, MapTile.x, MapTile.z, MapTile.updated_at)
                          .where(MapTile.player == player.lower()).order_by(MapTile.dimension, MapTile.z, MapTile.x)).all()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return TheMap(player=rows[0][0] if rows else player, tile_blocks=TILE_BLOCKS,
                  tiles=[Tile(dimension=dimension, x=x, z=z, updated_at=aware(at)) for _, dimension, x, z, at in rows])


@router.get("/maps/{player}/{dimension}/{x}/{z}", summary="One tile of a player's map, as a picture", response_class=Response,
            responses={200: {"content": {"image/png": {}}, "description": "The tile, a PNG picture 512 pixels square: a pixel a block."},
                       404: {"description": "The app holds no such tile."}, **IN, **OTHERS, **DOWN})
def tile_picture(player: str, dimension: str, x: int, z: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Response:
    """For the host, or the player whose map it is: one tile as the PNG picture the player's game drew, a
    pixel to a block, north at the top. Kept by the browser for a minute; the tile's "updated_at" says when
    there is a newer one."""
    may_see(who, player)
    try:
        tile = db.get(MapTile, (player.lower(), dimension, x, z))
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    if tile is None:
        raise HTTPException(status_code=404, detail="The app holds no such tile.")
    return Response(content=tile.png, media_type="image/png", headers={"Cache-Control": "private, max-age=60"})


@router.delete("/maps/{player}", response_model=Kept, summary="Delete a player's map from the app",
               responses={**IN, 403: {"description": "Whoever is logged in is not the host."}, **DOWN})
def delete_map(player: str, db: Session = Depends(session), who: Login = Depends(host)) -> Kept:
    """For the host: the app forgets every tile of one player's map. The player's own JourneyMap, in their
    game, is not touched, and only the tiles that change from then on are sent again. Answers "ok" whether
    or not there was a map."""
    try:
        db.execute(delete(MapTile).where(MapTile.player == player.lower()))
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return Kept(status="ok")
