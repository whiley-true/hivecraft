"""The settings of a world that is already created, changed by the host in the app and nowhere else: the
game has no screen and no command for it.

They are the settings in setup.CHANGEABLE: what only tunes how the game runs, or how hard it is. The rest
of a setup is what teams and players build and plan against, and is fixed once its world is created. A
change is written into the submitted setup, and into the draft so that submitting the draft later does not
undo it. How it reaches the world is by the setting:

    setup.LIVE (the distances, what a team may have of computers, turtles and scanners)
        a game that is running is handed it as an order with the answer to its next heartbeat (teams.py:
        kind "setting"), and applies it at once. It is left out of the setup's stamp (setup.stamp_of), so
        the game is not held for it
    setup.APP (how many declarations a team, and posts a player, may make in a day of the world)
        the app keeps these itself, reading the submitted setup each time: the change counts at once,
        nothing is sent to the game, and it is not held (they are left out of the stamp as well)
    the rest of CHANGEABLE (difficulty, raids, the API's limits, backups, the map, downtime, ...)
        the world takes the submitted setup when it next starts. A game that is running is held from its
        next heartbeat until it is restarted, by the host or, where App config says so, by itself (game.py)

The host's home page has the LIVE ones in a box of their own (Game settings); the whole of a created
world's setup, with what is fixed greyed out, opens from the world's row there (the Set up game page).

GET and PUT /api/game/settings are the host's (auth.py).
"""

import json

from fastapi import APIRouter, Depends, HTTPException
from typing import Any

from pydantic import BaseModel, Field
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from .auth import Login, host
from .db import aware, now, session
from .game import ONLINE_WITHIN, GameLink, link_of
from .setup import CHANGEABLE, FIELDS, LIVE, SECTIONS, checked, described, known, row_of, stamp_of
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
    settings: list[LiveSetting] = Field(description="The settings a running world is handed as they change, with no restart, in the order of the Set up game page.")
    changeable: list[str] = Field(default=[], description="The ids of every setting that can be changed once the world is created (PUT /api/game/settings takes these and no others): those in settings, and the ones the world takes when it next starts.")
    choices: dict = Field(default={}, description="The submitted setup, every setting by its id with teams, alliance_names, defeated_team and starting_players, as GET /api/game/setup gives the draft. Empty while none is submitted.")
    restart: bool = Field(default=False, description="In the answer to a change: whether what was changed needs the world restarted to take it. A game that is running is then held from its next heartbeat until it is restarted.")
    sent: int = Field(default=0, description="In the answer to a change: how many settings were handed to the running game as orders (GET /api/game/teams/orders shows how each went). 0 where nothing changed, or the game is not running.")


class Changes(BaseModel):
    values: dict[str, Any] = Field(description="The settings to change, by id, each with its new value, of the kind GET /api/game/setup/form gives for it. Only those sent are changed. For a number, 0 is off where the setting can be off.")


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


def shown(db: Session, sent: int = 0, restart: bool = False) -> LiveSettings:
    row = row_of(db)
    link = link_of(db)
    if row is None or not row.submitted:
        return LiveSettings(submitted=False, running=running(link), settings=[])
    values = known(json.loads(row.submitted))
    settings = [LiveSetting(id=f.id, label=f.label, help=described(f), low=f.low, high=f.high, step=f.step, off=f.off, value=values[f.id])
                for f in (FIELDS[name] for name in ORDER)]
    return LiveSettings(submitted=True, running=running(link), settings=settings, changeable=sorted(CHANGEABLE), choices=values, sent=sent, restart=restart)


@router.get("", response_model=LiveSettings, summary="The settings that can be changed once the world is created", responses=REFUSALS)
def read_settings(db: Session = Depends(session), who: Login = Depends(host)) -> LiveSettings:
    """For the host: the submitted setup as it stands ("choices"), which of its settings can still be changed
    once its world is created ("changeable"), and of those the ones a running world is handed at once
    ("settings": the distances, and what a team may have of computers, turtles and scanners, each with its
    range), with whether the world's game is running now. This is the only place they are changed: the
    game has no screen or command for it. Empty while no setup is submitted."""
    return shown(db)


@router.put("", response_model=LiveSettings, summary="Change settings of a world that is already created",
            responses=REFUSALS | {409: {"description": "No setup has been submitted: there is nothing to change yet."},
                                  422: {"description": "Something sent is not a setting that can be changed once the world is created, or not a value it can have; detail lists each."}})
def change_settings(changes: Changes, db: Session = Depends(session), who: Login = Depends(host)) -> LiveSettings:
    """For the host: changes the settings sent, in the submitted setup and in the draft. Only what can be
    changed once a world is created is taken ("changeable" in GET /api/game/settings): anything else is
    refused, being fixed from then on, or changed on the Set up game page before. A setting a running world
    can be handed is sent to it with the answer to its next heartbeat, within five seconds, and applied at
    once ("sent" says how many; each is an order, GET /api/game/teams/orders), without holding the game.
    The limits the app keeps itself (daily_declarations, player_daily_post_limit) count from this answer on.
    Any other needs the world restarted ("restart": true): a game that is running is held from its next
    heartbeat until it is, by the host or, where App config has restart_on_setup_change on, by itself."""
    row = row_of(db)
    if row is None or not row.submitted:
        raise HTTPException(status_code=409, detail="No setup has been submitted yet: set the game up first.")
    wrong = [f'"{name}" is not a setting that can be changed once the world is created.' for name in changes.values if name not in CHANGEABLE]
    if wrong:
        raise HTTPException(status_code=422, detail=wrong)
    before = known(json.loads(row.submitted))
    after = checked(before | changes.values)  # every value sent is checked as the Set up game page's are
    taken = {name: after[name] for name in changes.values}
    same_draft = row.submitted == row.choices
    row.submitted = json.dumps(after)
    row.choices = row.submitted if same_draft else json.dumps(known(json.loads(row.choices)) | taken)
    try:
        sent = send(db, link_of(db), who, before, after)
        db.commit()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return shown(db, sent, restart=stamp_of(before) != stamp_of(after))
