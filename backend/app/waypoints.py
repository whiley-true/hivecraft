"""Waypoints: places a player marks on the app's Map page, for themself or for their team.

A waypoint is a name and a colour at a block of a dimension (x and z: the map is seen from above). A
personal one is its maker's alone; a team's is seen, and can be deleted, by everyone on that team, and stays
the team's when its maker leaves. One can only be set where the map shown to its maker has a tile: on what
their team (or, on no team, they themself) has explored. Waypoints belong to the world the app is paired
with, as teams do. The game is told them with every heartbeat's answer (listed) and shows each player
their own and their team's in their own JourneyMap (mod 2.43.0); a waypoint a player makes in JourneyMap
itself is not touched, and does not come to the app.

The host is on no team and sets none: they see every team's (not the personal ones) and may delete those.
Waypoints for allies and for everyone wait for the Diplomacy module.
"""

import re
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import DateTime, Integer, String, func, or_, select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, signed_in
from .db import Base, aware, now, session
from .game import link_of
from .maps import DIMENSION, DOWN, FARTHEST, IN, TILE_BLOCKS, MapTile, TeamTile, broken, places, roster_of

router = APIRouter(prefix="/api/game/waypoints", tags=["maps"])

# a waypoint's colours, as the Map page draws them (frontend/src/pages/Maps.vue) and the game is told them
COLOURS = {"red": 0xE5484D, "orange": 0xF08C2E, "yellow": 0xE9C62B, "green": 0x3FB265, "aqua": 0x2FB9C9, "blue": 0x3F7FE8, "purple": 0x9B59D0, "white": 0xF4F5F7}
MOST = 100  # waypoints a player may keep for themself, and a team for itself


class Waypoint(Base):
    __tablename__ = "waypoint"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    scope: Mapped[str] = mapped_column(String(10))  # "personal" or "team"
    owner: Mapped[str] = mapped_column(String(16))  # who made it, by name in lower case: whose it is while personal
    made_by: Mapped[str] = mapped_column(String(16))  # their name as they logged in
    team: Mapped[int | None] = mapped_column(Integer)  # the team it belongs to; null for a personal one
    name: Mapped[str] = mapped_column(String(40))
    colour: Mapped[str] = mapped_column(String(10))
    dimension: Mapped[str] = mapped_column(String(40))
    x: Mapped[int] = mapped_column(Integer)
    z: Mapped[int] = mapped_column(Integer)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class NewWaypoint(BaseModel):
    name: str = Field(min_length=1, max_length=40, description="What it is called.")
    scope: str = Field(pattern="^(personal|team)$", description='"personal": the maker\'s alone; "team": for everyone on the maker\'s team.')
    colour: str = Field(default="red", description="Its colour on the map: red, orange, yellow, green, aqua, blue, purple or white.")
    dimension: str = Field(default="overworld", pattern=DIMENSION, description='The dimension, as the map names it: "overworld".')
    x: int = Field(ge=-FARTHEST * TILE_BLOCKS, le=FARTHEST * TILE_BLOCKS, description="The block's x: west to east.")
    z: int = Field(ge=-FARTHEST * TILE_BLOCKS, le=FARTHEST * TILE_BLOCKS, description="The block's z: north to south.")


class WaypointOut(BaseModel):
    id: int = Field(description="Its number, to delete it by.")
    name: str = Field(description="What it is called.")
    scope: str = Field(description='"personal" or "team".')
    team: int | None = Field(description="The number of the team it belongs to; null for a personal one.")
    made_by: str = Field(description="The Minecraft name of the player who set it.")
    colour: str = Field(description="Its colour on the map.")
    dimension: str = Field(description="The dimension it is in.")
    x: int = Field(description="The block's x.")
    z: int = Field(description="The block's z.")
    created_at: datetime = Field(description="When it was set.")


class Waypoints(BaseModel):
    waypoints: list[WaypointOut] = Field(description="The waypoints the one asking may see, oldest first.")


class Deleted(BaseModel):
    status: str = Field(description='Always "ok".')


def out(row: Waypoint) -> WaypointOut:
    return WaypointOut(id=row.id, name=row.name, scope=row.scope, team=row.team, made_by=row.made_by, colour=row.colour,
                       dimension=row.dimension, x=row.x, z=row.z, created_at=aware(row.created_at))


def listed(db: Session, world: str | None) -> list[dict]:
    """Every waypoint of a world, as the game is told them with a heartbeat's answer (game.Accepted.waypoints)."""
    if world is None:
        return []
    rows = db.scalars(select(Waypoint).where(Waypoint.world_id == world).order_by(Waypoint.id)).all()
    return [{"id": row.id, "name": row.name, "rgb": COLOURS.get(row.colour, COLOURS["red"]), "dimension": row.dimension, "x": row.x, "z": row.z,
             "scope": row.scope, "owner": row.owner, "team": row.team} for row in rows]


def team_of(db: Session, who: Login) -> int | None:
    """The playing team whoever asks is on, as the game last said; None for the host and a player on none."""
    return None if who.role == "host" else places(roster_of(db)).get(who.username.lower())


@router.get("", response_model=Waypoints, summary="The waypoints the one asking may see", responses={**IN, **DOWN})
def waypoints(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Waypoints:
    """For a player: their own personal waypoints and those of the team they are on now, in the world the
    app is paired with. For the host: every team's, and nobody's personal ones. None while no world is
    paired."""
    try:
        world = link_of(db).world_id
        if world is None:
            return Waypoints(waypoints=[])
        if who.role == "host":
            seen = Waypoint.scope == "team"
        else:
            mine = (Waypoint.scope == "personal") & (Waypoint.owner == who.username.lower())
            team = team_of(db, who)
            seen = mine if team is None else or_(mine, (Waypoint.scope == "team") & (Waypoint.team == team))
        rows = db.scalars(select(Waypoint).where(Waypoint.world_id == world, seen).order_by(Waypoint.id)).all()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return Waypoints(waypoints=[out(row) for row in rows])


@router.post("", response_model=WaypointOut, summary="Set a waypoint, for oneself or one's team",
             responses={**IN, **DOWN, 403: {"description": "The host is on no team and sets no waypoints."},
                        409: {"description": "It cannot be set: no world is paired, the player is on no team (for a team's), the place is not on the map shown to them, or there are 100 already. detail says which."}})
def set_waypoint(new: NewWaypoint, db: Session = Depends(session), who: Login = Depends(signed_in)) -> WaypointOut:
    """For a player: marks a block of the map with a name and a colour, for themself ("personal") or for
    everyone on the team they are on ("team"). The place must be on the map the app shows them: a tile of
    their team's map covers it, or of their own while they are on no team. So a waypoint is only ever set on
    what has been explored. A player keeps 100 at most for themself, and a team 100. The game shows it in
    the JourneyMap of whoever it is for, within a few seconds while they are playing."""
    if who.role != "player":
        raise HTTPException(status_code=403, detail="The host is on no team and sets no waypoints.")
    if new.colour not in COLOURS:
        raise HTTPException(status_code=422, detail="That is not a waypoint's colour: " + ", ".join(COLOURS) + ".")
    name = re.sub(r"\s+", " ", new.name).strip()
    if not name:
        raise HTTPException(status_code=422, detail="A waypoint needs a name.")
    me = who.username.lower()
    try:
        world = link_of(db).world_id
        if world is None:
            raise HTTPException(status_code=409, detail="The app is paired with no world: there is no map to mark.")
        team = team_of(db, who)
        if new.scope == "team" and team is None:
            raise HTTPException(status_code=409, detail="You are on no team: set a personal waypoint.")
        tile = (new.dimension, new.x // TILE_BLOCKS, new.z // TILE_BLOCKS)
        if team is None:
            explored = db.scalar(select(func.count()).select_from(MapTile).where(MapTile.world_id == world, MapTile.player == me, MapTile.dimension == tile[0], MapTile.x == tile[1], MapTile.z == tile[2]))
        else:
            explored = db.scalar(select(func.count()).select_from(TeamTile).where(TeamTile.world_id == world, TeamTile.team == team, TeamTile.dimension == tile[0], TeamTile.x == tile[1], TeamTile.z == tile[2]))
        if not explored:
            raise HTTPException(status_code=409, detail="That place is not on your map yet: a waypoint is set on what has been explored.")
        theirs = (Waypoint.scope == "team") & (Waypoint.team == team) if new.scope == "team" else (Waypoint.scope == "personal") & (Waypoint.owner == me)
        if db.scalar(select(func.count()).select_from(Waypoint).where(Waypoint.world_id == world, theirs)) >= MOST:
            raise HTTPException(status_code=409, detail=f"There are {MOST} already: delete one first.")
        row = Waypoint(world_id=world, scope=new.scope, owner=me, made_by=who.username, team=team if new.scope == "team" else None,
                       name=name, colour=new.colour, dimension=new.dimension, x=new.x, z=new.z, created_at=now())
        db.add(row)
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return out(row)


@router.delete("/{number}", response_model=Deleted, summary="Delete a waypoint",
               responses={**IN, **DOWN, 403: {"description": "It is not theirs to delete."}, 404: {"description": "There is no such waypoint."}})
def delete_waypoint(number: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Deleted:
    """A personal waypoint is deleted by the player who set it; a team's by anyone on that team now, or the
    host. One that the asker may not see is answered as if it were not there."""
    try:
        row = db.get(Waypoint, number)
        if row is None or row.world_id != link_of(db).world_id:
            raise HTTPException(status_code=404, detail="There is no such waypoint.")
        if row.scope == "personal":
            if who.role == "host" or row.owner != who.username.lower():
                raise HTTPException(status_code=404, detail="There is no such waypoint.")
        elif who.role != "host" and team_of(db, who) != row.team:
            raise HTTPException(status_code=403, detail="That waypoint is another team's.")
        db.delete(row)
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return Deleted(status="ok")
