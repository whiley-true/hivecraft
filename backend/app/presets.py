"""Presets: setups the host has saved under a name, to load into the Set up game page again. A preset is a
whole setup, checked like one, less its seed: the same seed twice would make the same world twice. Loading
one is the page's doing: nothing here changes the draft or what a game is given (setup.py).
"""

import json
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import DateTime, String, Text, select
from sqlalchemy.exc import IntegrityError, SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, host
from .db import Base, aware, now, session
from .setup import checked, defaults

router = APIRouter(prefix="/api/game/presets", tags=["game setup"])

MOST_PRESETS = 50


class Preset(Base):
    __tablename__ = "setup_preset"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    name: Mapped[str] = mapped_column(String(60), unique=True)
    choices: Mapped[str] = mapped_column(Text)
    saved_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class Listed(BaseModel):
    id: int
    name: str
    saved_at: datetime = Field(description="When its settings were last saved.")


class Whole(Listed):
    choices: dict = Field(description="Its setup, as the form's values by id (GET /api/game/setup). Its seed is always empty.")


class New(BaseModel):
    name: str = Field(max_length=60, description="What to call it. No two presets share a name.")
    choices: dict = Field(description="The setup to keep, as the form's values by id; any left out take their starting value.")


class Change(BaseModel):
    name: str | None = Field(default=None, max_length=60, description="A new name; left out, the name stays.")
    choices: dict | None = Field(default=None, description="A setup to replace its settings with; left out, they stay.")


HOSTS = {401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}}
DOWN = {503: {"description": "The database is not answering."}}
MISSING = {404: {"description": "There is no such preset."}}
TAKEN = {409: {"description": "Another preset has that name."}}
WRONG = {422: {"description": "The name is empty or too long, or something in the setup is not a setting or not a value it can have; detail lists each."}}


def broken(problem: SQLAlchemyError) -> HTTPException:
    return HTTPException(status_code=503, detail="The database is not answering.")


def kept(choices: dict) -> str:
    choices = dict(choices)
    choices.pop("approved", None)
    return json.dumps(checked(choices) | {"seed": ""})


def named(name: str) -> str:
    name = " ".join(name.split())
    if not name:
        raise HTTPException(status_code=422, detail=["A preset needs a name."])
    return name


def taken(name: str) -> HTTPException:
    return HTTPException(status_code=409, detail=f'There is a preset called "{name}" already.')


def found(db: Session, preset_id: int) -> Preset:
    preset = db.get(Preset, preset_id)
    if preset is None:
        raise HTTPException(status_code=404, detail="There is no such preset.")
    return preset


def whole(preset: Preset) -> Whole:
    return Whole(id=preset.id, name=preset.name, saved_at=aware(preset.saved_at), choices=defaults() | json.loads(preset.choices))


@router.get("", response_model=list[Listed], summary="The presets saved", responses={**HOSTS, **DOWN})
def presets(db: Session = Depends(session), who: Login = Depends(host)) -> list[Listed]:
    """For the host: every preset by name, without its settings. Needs the host's login."""
    try:
        rows = db.scalars(select(Preset)).all()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return [Listed(id=row.id, name=row.name, saved_at=aware(row.saved_at)) for row in sorted(rows, key=lambda row: row.name.lower())]


@router.post("", response_model=Whole, summary="Save a setup as a preset", responses={**HOSTS, **TAKEN, **WRONG, **DOWN})
def save_preset(sent: New, db: Session = Depends(session), who: Login = Depends(host)) -> Whole:
    """For the host: keeps a setup under a name, to load again later. It is checked like a setup, and kept
    without its seed. The draft and what a game is given are not touched. 409 for a name another preset
    has, whatever its capitals. Needs the host's login."""
    name, choices = named(sent.name), kept(sent.choices)
    try:
        names = db.scalars(select(Preset.name)).all()
        if any(other.lower() == name.lower() for other in names):
            raise taken(name)
        if len(names) >= MOST_PRESETS:
            raise HTTPException(status_code=409, detail=f"There are {MOST_PRESETS} presets already, which is the most. Delete one first.")
        preset = Preset(name=name, choices=choices, saved_at=now())
        db.add(preset)
        db.commit()
        return whole(preset)
    except IntegrityError as problem:
        raise taken(name) from problem
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.get("/{preset_id}", response_model=Whole, summary="One preset, with its settings", responses={**HOSTS, **MISSING, **DOWN})
def preset(preset_id: int, db: Session = Depends(session), who: Login = Depends(host)) -> Whole:
    """For the host: a preset's settings, as the form's values, to load into the Set up game page. Nothing
    is changed by asking. Needs the host's login."""
    try:
        return whole(found(db, preset_id))
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.put("/{preset_id}", response_model=Whole, summary="Rename a preset, or replace its settings",
            responses={**HOSTS, **MISSING, **TAKEN, **WRONG, **DOWN})
def change_preset(preset_id: int, sent: Change, db: Session = Depends(session), who: Login = Depends(host)) -> Whole:
    """For the host: gives a preset a new name, new settings, or both; what is left out stays as it is.
    Needs the host's login."""
    try:
        row = found(db, preset_id)
        if sent.name is not None:
            name = named(sent.name)
            if any(other.lower() == name.lower() for other in db.scalars(select(Preset.name).where(Preset.id != row.id))):
                raise taken(name)
            row.name = name
        if sent.choices is not None:
            row.choices = kept(sent.choices)
            row.saved_at = now()
        db.commit()
        return whole(row)
    except IntegrityError as problem:
        raise taken(sent.name or "") from problem
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


class Deleted(BaseModel):
    status: str = Field(description='Always "ok".')


@router.delete("/{preset_id}", response_model=Deleted, summary="Delete a preset", responses={**HOSTS, **MISSING, **DOWN})
def delete_preset(preset_id: int, db: Session = Depends(session), who: Login = Depends(host)) -> Deleted:
    """For the host: deletes a preset. The draft, and a setup that was loaded from it, are not touched.
    Needs the host's login."""
    try:
        db.delete(found(db, preset_id))
        db.commit()
        return Deleted(status="ok")
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
