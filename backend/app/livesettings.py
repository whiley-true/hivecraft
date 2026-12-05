"""The settings of a world that is already created, changed by the host in the app and nowhere else: the
game has no screen and no command for it.

They are the settings in setup.LIVE: what only tunes how the game runs (the distances, what a team may have
of computers, turtles and scanners). A change is written into the submitted setup, and into the draft so
that submitting the draft later does not undo it. A game that is running is handed it as an order with the
answer to its next heartbeat (teams.py: kind "setting"), and applies it at once; a world that is not
running takes the submitted setup when it next starts. Neither holds the game: these settings are left out
of the setup's stamp (setup.stamp_of), so changing one is not a setup the world has to be restarted for.

GET and PUT /api/game/settings are the host's (auth.py).
"""

import json

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from .auth import Login, host
from .db import aware, now, session
from .game import ONLINE_WITHIN, GameLink, link_of
from .setup import FIELDS, LIVE, SECTIONS, described, known, row_of
from .teams import TeamOrder

router = APIRouter(prefix="/api/game/settings", tags=["game settings"])

# in the order of the Set up game page
ORDER = [f.id for _, _, fields in SECTIONS for f in fields if f.id in LIVE]
assert set(ORDER) == LIVE

REFUSALS = {401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."},
            503: {"description": "The database is not answering."}}


class LiveSetting(BaseModel):
    id: str = Field(description="The setting's name, as in the setup.")
    label: str
    help: str = Field(description="What the setting is, in a line or two.")
    low: float = Field(description="The least it can be.")
    high: float = Field(description="The most it can be.")
    step: float = Field(description="It goes in steps of this from the least.")
    off: str | None = Field(description='What 0 means for it ("unlimited"), where 0 is not a number like any other; null where it is.')
    value: float = Field(description="What it stands at in the submitted setup.")


class LiveSettings(BaseModel):
    submitted: bool = Field(description="Whether a setup has been submitted. False = there is nothing to change yet, and settings is empty.")
    running: bool = Field(description="Whether the paired world's game is running now: a change reaches it within a few seconds. False = a change is taken when the world next starts.")
    settings: list[LiveSetting] = Field(description="The settings that can be changed once the world is created, in the order of the Set up game page.")
    sent: int = Field(default=0, description="In the answer to a change: how many settings were handed to the running game as orders (GET /api/game/teams/orders shows how each went). 0 where nothing changed, or the game is not running.")


class Changes(BaseModel):
    values: dict[str, float] = Field(description="The settings to change, by id, each with its new value. Only those sent are changed. 0 is off where the setting can be off.")


def running(link: GameLink) -> bool:
    return link.world_id is not None and link.last_heard_at is not None and now() - aware(link.last_heard_at) <= ONLINE_WITHIN


def send(db: Session, link: GameLink, who: Login, before: dict, after: dict) -> int:
    """Hands a running game each of these settings that differs, as an order (not committed). How many."""
    if not running(link):
        return 0
    changed = [name for name in ORDER if before[name] != after[name]]
    for name in changed:
        db.add(TeamOrder(world_id=link.world_id, kind="setting", body=json.dumps({"setting": name, "value": after[name]}),
                         asked_by=who.username, asked_at=now(), status="waiting"))
    return len(changed)


def shown(db: Session, sent: int = 0) -> LiveSettings:
    row = row_of(db)
    link = link_of(db)
    if row is None or not row.submitted:
        return LiveSettings(submitted=False, running=running(link), settings=[])
    values = known(json.loads(row.submitted))
    settings = [LiveSetting(id=f.id, label=f.label, help=described(f), low=f.low, high=f.high, step=f.step, off=f.off, value=values[f.id])
                for f in (FIELDS[name] for name in ORDER)]
    return LiveSettings(submitted=True, running=running(link), settings=settings, sent=sent)


@router.get("", response_model=LiveSettings, summary="The settings that can be changed once the world is created", responses=REFUSALS)
def read_settings(db: Session = Depends(session), who: Login = Depends(host)) -> LiveSettings:
    """For the host: the settings of the submitted setup that can still be changed once its world is created
    (the distances, and what a team may have of computers, turtles and scanners), each with its range and
    what it stands at, and whether the world's game is running now. This is the only place they are
    changed: the game has no screen or command for it. Empty while no setup is submitted."""
    return shown(db)


@router.put("", response_model=LiveSettings, summary="Change settings of a world that is already created",
            responses=REFUSALS | {409: {"description": "No setup has been submitted: there is nothing to change yet."},
                                  422: {"description": "Something sent is not one of these settings, or not a value it can have; detail lists each."}})
def change_settings(changes: Changes, db: Session = Depends(session), who: Login = Depends(host)) -> LiveSettings:
    """For the host: changes the settings sent, in the submitted setup and in the draft. A game that is
    running is handed each change with the answer to its next heartbeat, within five seconds, and applies
    it at once ("sent" says how many; each is an order, GET /api/game/teams/orders). A world that is not
    running takes them when it next starts. The game is not held for it: these settings are no part of the
    setup's stamp. Any setting that is not one of GET /api/game/settings is refused: the rest of a setup
    is fixed once its world is created, or changed on the Set up game page before."""
    row = row_of(db)
    if row is None or not row.submitted:
        raise HTTPException(status_code=409, detail="No setup has been submitted yet: set the game up first.")
    problems: list[str] = []
    taken: dict = {}
    for name, value in changes.values.items():
        f = FIELDS.get(name)
        if f is None or name not in LIVE:
            problems.append(f'"{name}" is not a setting that can be changed once the world is created.')
        elif not f.low <= value <= f.high:
            problems.append(f"{f.label}: a number from {f.low:g} to {f.high:g} is needed.")
        elif abs(round((value - f.low) / f.step) * f.step + f.low - value) > 1e-6:
            problems.append(f"{f.label}: it goes in steps of {f.step:g} from {f.low:g}.")
        else:
            taken[name] = round(value, 1) if f.step < 1 else int(value)
    if problems:
        raise HTTPException(status_code=422, detail=problems)
    before = known(json.loads(row.submitted))
    after = before | taken
    same_draft = row.submitted == row.choices
    row.submitted = json.dumps(after)
    row.choices = row.submitted if same_draft else json.dumps(known(json.loads(row.choices)) | taken)
    try:
        sent = send(db, link_of(db), who, before, after)
        db.commit()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return shown(db, sent)
