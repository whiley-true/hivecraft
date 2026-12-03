"""The link between the app and the one world it serves.

The host has the app make a pairing key on the Set up game page. It is shown once, then and there: the app keeps
only a hash of it, so it cannot be shown again, only replaced. The host types it into the game (the Host
Game screen, or /hivecraft pair on a server). The game then sends a heartbeat every few
seconds with that key and its world's id; the first world to do so is the one the app is paired with, and
from then on any other world is refused. The game runs only while its heartbeat is accepted.

Making a new key replaces the old one and lets go of the world, so the world that was paired is refused
until the host types the new key into it. That is how the app is pointed at another world, and what to do
when a key is lost. An app that has never made a key accepts no game.

GET /api/game is for anyone logged in to the app; POST /api/game/key is for the host alone (auth.py).
"""

import hashlib
import secrets
from datetime import datetime, timedelta

from fastapi import APIRouter, Depends, Header, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import DateTime, String
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, host, signed_in
from .db import Base, aware, now, session  # noqa: F401  (setup.py and the tests take them from here)

router = APIRouter(prefix="/api/game", tags=["game"])

# no 0, O, 1, I or L: the key is read off one screen and typed into another
KEY_LETTERS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
KEY_GROUPS = 4
KEY_GROUP_LENGTH = 4
# the game sends a heartbeat every 5 seconds and allows itself one miss
ONLINE_WITHIN = timedelta(seconds=15)


class GameLink(Base):
    """The one row of the link: the key's hash, and the world paired with it, if any."""

    __tablename__ = "game_link"

    id: Mapped[int] = mapped_column(primary_key=True)
    key_hash: Mapped[str | None] = mapped_column(String(64))  # null = no key has been made yet
    world_id: Mapped[str | None] = mapped_column(String(64))
    world_name: Mapped[str | None] = mapped_column(String(200))
    paired_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    last_heard_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


def new_key() -> str:
    groups = ("".join(secrets.choice(KEY_LETTERS) for _ in range(KEY_GROUP_LENGTH)) for _ in range(KEY_GROUPS))
    return "-".join(groups)


def plain(key: str) -> str:
    """A key as it is compared: typed in lower case, or without its dashes, is still the key."""
    return "".join(letter for letter in key.upper() if letter.isalnum())


def hashed(key: str) -> str:
    return hashlib.sha256(plain(key).encode()).hexdigest()


def link_of(db: Session) -> GameLink:
    """The link, made without a key or a world if the app has never had one."""
    try:
        link = db.get(GameLink, 1)
        if link is None:
            link = GameLink(id=1)
            db.add(link)
            db.commit()
        return link
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


def keyed(authorization: str | None = Header(default=None), db: Session = Depends(session)) -> GameLink:
    """The link, for a game that sent the pairing key as "Authorization: Bearer <key>"."""
    link = link_of(db)
    scheme, _, sent = (authorization or "").partition(" ")
    if scheme.lower() != "bearer" or not link.key_hash or not secrets.compare_digest(hashed(sent), link.key_hash):
        raise HTTPException(status_code=401, detail="That is not this app's pairing key.")
    return link


class World(BaseModel):
    id: str = Field(description="The world's own id, made by the game when the world was first started.")
    name: str = Field(description="The world's name, as the game last gave it.")
    paired_at: datetime = Field(description="When this world was paired with the app.")
    last_heard_at: datetime = Field(description="When the game last sent a heartbeat for this world.")
    online: bool = Field(description="Whether a heartbeat came in the last 15 seconds: the game is running.")


class Game(BaseModel):
    has_key: bool = Field(description="Whether a pairing key has been made. The key itself is never given here.")
    world: World | None = Field(description="The world the app is paired with, or null: it has none yet.")


class NewKey(BaseModel):
    pairing_key: str = Field(description="The new pairing key, to type into the game. This is the only time it is given.")


class Pairing(BaseModel):
    paired: bool = Field(description="Whether the app is paired with a world.")
    world_id: str | None = Field(description="The id of the world it is paired with, or null.")
    world_name: str | None = Field(description="The name of the world it is paired with, or null.")


class Heartbeat(BaseModel):
    world_id: str = Field(min_length=8, max_length=64, description="The world's own id.")
    world_name: str = Field(default="", max_length=200, description="The world's name, to show the host.")


class Accepted(BaseModel):
    status: str = Field(description='Always "ok": the app is paired with this world, and the game may run.')


def game_of(link: GameLink) -> Game:
    world = None
    if link.world_id:
        heard = aware(link.last_heard_at)
        world = World(id=link.world_id, name=link.world_name or "", paired_at=aware(link.paired_at),
                      last_heard_at=heard, online=now() - heard <= ONLINE_WITHIN)
    return Game(has_key=link.key_hash is not None, world=world)


@router.get("", response_model=Game, summary="Whether there is a pairing key, and the paired world",
            responses={401: {"description": "Nobody is logged in."}, 503: {"description": "The database is not answering."}})
def game(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Game:
    """For anyone logged in, player or host: whether a pairing key has been made, and the world the app is
    paired with, with whether its game is running now. The key is not given: it is shown once, when it is
    made (POST /api/game/key)."""
    return game_of(link_of(db))


@router.post("/key", response_model=NewKey, summary="Make a new pairing key and let go of the world",
             responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, 503: {"description": "The database is not answering."}})
def make_key(db: Session = Depends(session), who: Login = Depends(host)) -> NewKey:
    """For the host: makes a pairing key, the first or a replacement, and answers with it this once; only
    its hash is kept. Any key before it stops working and the paired world is forgotten, so that world's
    game freezes from its next heartbeat until the new key is typed into it; the first world given the new
    key becomes the paired one. Needs the host's login."""
    link = link_of(db)
    key = new_key()
    link.key_hash = hashed(key)
    link.world_id = link.world_name = link.paired_at = link.last_heard_at = None
    db.commit()
    return NewKey(pairing_key=key)


@router.delete("/world", response_model=Game, summary="Delete the paired world from the app, with its key",
               responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, 503: {"description": "The database is not answering."}})
def delete_world(db: Session = Depends(session), who: Login = Depends(host)) -> Game:
    """For the host: the app forgets the world it is paired with, and the pairing key with it, so the world
    cannot pair itself again: its game freezes from its next heartbeat. The world's own files, on the
    machine it is played on, are not touched: the app cannot reach them. A new key (POST /api/game/key)
    typed into that world pairs it again. Needs the host's login."""
    link = link_of(db)
    link.key_hash = link.world_id = link.world_name = link.paired_at = link.last_heard_at = None
    db.commit()
    return game_of(link)


@router.get("/pairing", response_model=Pairing, summary="Check a pairing key without pairing",
            responses={401: {"description": "The key sent is not this app's pairing key."},
                       503: {"description": "The database is not answering."}})
def pairing(link: GameLink = Depends(keyed)) -> Pairing:
    """For the game, before a world exists: whether the key sent as "Authorization: Bearer <key>" is this
    app's, and whether the app is already paired with a world. Nothing is changed by asking."""
    return Pairing(paired=link.world_id is not None, world_id=link.world_id, world_name=link.world_name)


@router.post("/heartbeat", response_model=Accepted, summary="The game says its world is running",
             responses={401: {"description": "The key sent is not this app's pairing key."},
                        409: {"description": "The app is paired with another world."},
                        503: {"description": "The database is not answering."}})
def heartbeat(beat: Heartbeat, link: GameLink = Depends(keyed), db: Session = Depends(session)) -> Accepted:
    """For the game, every five seconds, with the pairing key as "Authorization: Bearer <key>". The first
    world to send one is paired with the app. The game runs only while this answers 200; on any other
    answer, or none, it freezes."""
    if link.world_id is None:
        link.world_id = beat.world_id
        link.paired_at = now()
    elif link.world_id != beat.world_id:
        raise HTTPException(status_code=409, detail=f'This app is paired with another world, "{link.world_name}".')
    link.world_name = beat.world_name
    link.last_heard_at = now()
    try:
        db.commit()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return Accepted(status="ok")
