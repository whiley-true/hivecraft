"""Several worlds, one of them active.

The app serves one world at a time: one pairing key, one paired world, one setup (game.py, setup.py), and
every page shows that world's. The host may keep others beside it. A world that is not the active one is
put aside whole: its key's hash, the world it is paired with and all the game last said of it, and its
setup, draft and submitted, kept as they were in one row here. Nothing of it is lost, and nothing of it is
in play: its game is refused by the heartbeat, as any world with another key is, and freezes until the
host makes it the active world again.

Starting a new setup puts the active world aside and leaves an empty one in its place (POST
/api/game/worlds/new): a new world no longer takes the place of the one before. Making a world that was
put aside the active one swaps the two (PUT /api/game/worlds/active). What belongs to a world by its id
stays with it through all of this: its players' and teams' maps, waypoints, flags and the changes asked of
its game.

All of it is the host's alone.
"""

import json
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import DateTime, String, Text, select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, host
from .db import Base, aware, now, session
from .game import GameLink, game_of, link_of
from .location import forget as forget_places
from .setup import GameSetup, row_of

router = APIRouter(prefix="/api/game/worlds", tags=["game"])


class WorldSlot(Base):
    """A world that is put aside: everything the app keeps of it while it is not the active one."""

    __tablename__ = "world_slot"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    name: Mapped[str] = mapped_column(String(200))
    link: Mapped[str] = mapped_column(Text)  # the game_link row as it was, as JSON
    setup: Mapped[str | None] = mapped_column(Text)  # the game_setup row as it was, as JSON; null = it had none
    put_aside_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class Aside(BaseModel):
    id: int = Field(description="The number to make it active by, or to delete it by.")
    name: str = Field(description="The world's name: as its game last gave it, else as its setup names it.")
    paired: bool = Field(description="Whether a world's game was paired with it: false = a setup alone, whose world is not created yet.")
    has_key: bool = Field(description="Whether it has a pairing key: the same key pairs its game again once it is active.")
    submitted: bool = Field(description="Whether it has a submitted setup.")
    put_aside_at: datetime = Field(description="When it was put aside.")


class Active(BaseModel):
    name: str | None = Field(description="The active world's name: as its game last gave it, else as its setup names it; null = there is nothing active: no key, no world, no setup.")
    paired: bool = Field(description="Whether a world's game is paired with it.")
    running: bool = Field(description="Whether that game is running now.")


class Worlds(BaseModel):
    active: Active = Field(description="The world every page of the app shows, and the only one whose game runs.")
    aside: list[Aside] = Field(description="The worlds put aside, the one put aside last first.")


class Chosen(BaseModel):
    id: int = Field(description="The number of the world put aside that is to be the active one.")


HOSTS = {401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, 503: {"description": "The database is not answering."}}
MISSING = {404: {"description": "No world put aside has that number."}}


def packed(row) -> str:
    """A row's columns but its id, as JSON; a time is kept as text under "$at"."""
    values = {}
    for column in row.__table__.columns:
        if column.name == "id":
            continue
        value = getattr(row, column.name)
        values[column.name] = {"$at": aware(value).isoformat()} if isinstance(value, datetime) else value
    return json.dumps(values)


def unpacked(row, kept: str) -> None:
    """Puts back what packed() kept; a column added since is left empty."""
    values = json.loads(kept)
    for column in row.__table__.columns:
        if column.name == "id":
            continue
        value = values.get(column.name)
        setattr(row, column.name, datetime.fromisoformat(value["$at"]) if isinstance(value, dict) and "$at" in value else value)


def name_of(link: GameLink, setup: GameSetup | None) -> str | None:
    if link.world_name:
        return link.world_name
    for kept in (setup.submitted, setup.choices) if setup is not None else ():
        try:
            named = json.loads(kept).get("world_name") if kept else None
        except ValueError:
            named = None
        if named:
            return str(named)
    return "A world with no name" if link.key_hash or link.world_id or setup is not None else None


def put_aside(db: Session) -> WorldSlot | None:
    """Puts the active world aside and leaves nothing active (not committed). None where there was nothing to put aside."""
    link, setup = link_of(db), row_of(db)
    name = name_of(link, setup)
    if name is None:
        return None
    slot = WorldSlot(name=name[:200], link=packed(link), setup=packed(setup) if setup is not None else None, put_aside_at=now())
    db.add(slot)
    for column in GameLink.__table__.columns:
        if column.name != "id":
            setattr(link, column.name, None)
    if setup is not None:
        db.delete(setup)
    db.flush()
    forget_places()  # nobody's position in the world before is anybody's in this one
    return slot


def listed(db: Session) -> Worlds:
    link, setup = link_of(db), row_of(db)
    world = game_of(link).world
    aside = []
    for slot in db.scalars(select(WorldSlot).order_by(WorldSlot.put_aside_at.desc(), WorldSlot.id.desc())).all():
        kept = json.loads(slot.link)
        setups = json.loads(slot.setup) if slot.setup else {}
        aside.append(Aside(id=slot.id, name=slot.name, paired=bool(kept.get("world_id")), has_key=bool(kept.get("key_hash")),
                           submitted=bool(setups.get("submitted")), put_aside_at=aware(slot.put_aside_at)))
    return Worlds(active=Active(name=name_of(link, setup), paired=world is not None, running=bool(world and world.online)), aside=aside)


@router.get("", response_model=Worlds, summary="The active world, and the worlds put aside", responses=HOSTS)
def worlds(db: Session = Depends(session), who: Login = Depends(host)) -> Worlds:
    """For the host: the world the app is serving now, and every world put aside, each with its name and
    what it has (a paired game, a pairing key, a submitted setup). Needs the host's login."""
    try:
        return listed(db)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


@router.post("/new", response_model=Worlds, summary="Put the active world aside and start with nothing", responses=HOSTS)
def new_world(db: Session = Depends(session), who: Login = Depends(host)) -> Worlds:
    """For the host, before setting up another world: the active world is put aside whole (its pairing key,
    the world paired with it, its setup's draft and submitted), and the app is left with no key, no world
    and no setup, ready for a new one. If the world put aside is running, its game freezes from its next
    heartbeat, and stays frozen until it is made the active world again (PUT /api/game/worlds/active).
    Nothing happens where nothing is active. Needs the host's login."""
    try:
        put_aside(db)
        db.commit()
        return listed(db)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


@router.put("/active", response_model=Worlds, summary="Make a world that was put aside the active one", responses={**HOSTS, **MISSING})
def make_active(chosen: Chosen, db: Session = Depends(session), who: Login = Depends(host)) -> Worlds:
    """For the host: the world of this number becomes the one the app serves, as it was when it was put
    aside (its key, its paired world, its setup), and the world that was active is put aside in its place.
    The game of the world that was active freezes from its next heartbeat; the game of the one made active
    is accepted again from its next, with the key it always had, and runs. Every page of the app shows the
    newly active world's teams, maps and settings from then on. Needs the host's login."""
    try:
        slot = db.get(WorldSlot, chosen.id)
        if slot is None:
            raise HTTPException(status_code=404, detail="No world put aside has that number.")
        kept_link, kept_setup = slot.link, slot.setup
        db.delete(slot)
        put_aside(db)
        unpacked(link_of(db), kept_link)
        if kept_setup is not None:
            setup = GameSetup(id=1)
            unpacked(setup, kept_setup)
            db.add(setup)
        db.commit()
        return listed(db)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


@router.delete("/{number}", response_model=Worlds, summary="Delete a world that was put aside", responses={**HOSTS, **MISSING})
def delete_aside(number: int, db: Session = Depends(session), who: Login = Depends(host)) -> Worlds:
    """For the host: the app forgets a world that was put aside, with its key and its setup. Its game can
    never be made active again; the world's own files, on the machine it is played on, are not touched. The
    active world is deleted with DELETE /api/game/world. Needs the host's login."""
    try:
        slot = db.get(WorldSlot, number)
        if slot is None:
            raise HTTPException(status_code=404, detail="No world put aside has that number.")
        db.delete(slot)
        db.commit()
        return listed(db)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
