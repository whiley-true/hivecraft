"""A team's flag, anthem and war cry, as the app shows and plays them.

The host gives each team its three files in the setup (setup.py, teamfiles.py). Once the world is going a
team's leader may change them for their own team from the Team page, and so may the host: what they upload
is kept here, by world and team, over what the setup names, and taking it away again brings the setup's
back. The setup itself is not touched, so nothing here holds the game for a restart.

Everyone logged in sees every team's flag and may hear its anthem and war cry: the Score page shows them.
The team of the defeated (0) has the flag and war cry the setup gives it, and nobody changes them here.

These are the app's: the game took the setup's files when its world was created, and a file changed here
does not reach the game yet.
"""

import json
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response
from pydantic import BaseModel, Field
from sqlalchemy import DateTime, Integer, String
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, signed_in
from .db import Base, aware, now, session
from .game import link_of
from .teamfiles import KINDS, TeamFile, found, kept

router = APIRouter(prefix="/api/game/teams", tags=["teams"])


class TeamLook(Base):
    """What a team's leader (or the host) has put in place of one of the setup's files."""

    __tablename__ = "team_look"

    world_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    team: Mapped[int] = mapped_column(Integer, primary_key=True)
    kind: Mapped[str] = mapped_column(String(16), primary_key=True)  # "flag", "anthem" or "war_cry"
    file_id: Mapped[int] = mapped_column(Integer)
    name: Mapped[str] = mapped_column(String(100))
    changed_by: Mapped[str] = mapped_column(String(16))
    changed_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class LookFile(BaseModel):
    id: int = Field(description="The file's id: it changes when the file does, so a browser can tell a new one from the one it has.")
    name: str = Field(description="Its file name, as it was uploaded.")
    changed_by: str | None = Field(description="The Minecraft name of whoever put it in place of the setup's; null = it is the one the host gave the team in the setup.")
    changed_at: datetime | None = Field(description="When they did; null with the setup's.")


class Look(BaseModel):
    team: int = Field(description="The team's number; 0 = the team of the defeated.")
    flag: LookFile | None = Field(description="The team's flag, a PNG picture of 20 by 40 pixels in the colours of Minecraft's wool; null = it has none.")
    anthem: LookFile | None = Field(description="Its anthem, an OGG sound; null = it has none.")
    war_cry: LookFile | None = Field(description="Its war cry, an OGG sound; null = it has none.")
    may_change: bool = Field(description="Whether the one asking may change them: the team's leader, or the host. Never for the team of the defeated.")


class Looks(BaseModel):
    teams: list[Look] = Field(description="Every team of the game, in the order of their numbers, the team of the defeated first where there is one.")


IN = {401: {"description": "Nobody is logged in."}}
DOWN = {503: {"description": "The database is not answering."}}
NO_TEAM = {404: {"description": "The game has no team of that number, or the team has no such file."}}
NOT_THEIRS = {403: {"description": "Only the team's leader, and the host, change these."}}


def from_setup(db: Session) -> dict[int, dict]:
    """The files the submitted setup names, by team number: kind -> {"id", "name"} or None."""
    from .setup import known, row_of  # setup.py is built on game.py, as this is

    row = row_of(db)
    if row is None or not row.submitted:
        return {}
    values = known(json.loads(row.submitted))
    given = {number: {kind: team.get(kind) for kind in KINDS} for number, team in enumerate(values.get("teams", []), start=1)}
    defeated = values.get("defeated_team") or {}
    given[0] = {"flag": defeated.get("flag"), "anthem": None, "war_cry": defeated.get("war_cry")}
    return given


def leads(team: dict, who: Login) -> bool:
    """Whether a player leads a team, as the game last said who is on it and who leads."""
    mine = next((player["id"] for player in team["players"] if player["name"].lower() == who.username.lower()), None)
    return mine is not None and team.get("leader") == mine


def looks_of(db: Session, who: Login) -> list[Look]:
    link = link_of(db)
    roster = json.loads(link.roster) if link.roster else []
    given = from_setup(db)
    changed: dict[tuple[int, str], TeamLook] = {}
    if link.world_id:
        for row in db.query(TeamLook).filter(TeamLook.world_id == link.world_id):
            changed[(row.team, row.kind)] = row
    looks = []
    for team in sorted(roster, key=lambda each: each["team"]):
        number = team["team"]
        files: dict[str, LookFile | None] = {}
        for kind in KINDS:
            own = changed.get((number, kind)) if number > 0 else None
            setups = (given.get(number) or {}).get(kind)
            if own is not None:
                files[kind] = LookFile(id=own.file_id, name=own.name, changed_by=own.changed_by, changed_at=aware(own.changed_at))
            elif isinstance(setups, dict) and isinstance(setups.get("id"), int):
                files[kind] = LookFile(id=setups["id"], name=str(setups.get("name", "")), changed_by=None, changed_at=None)
            else:
                files[kind] = None
        looks.append(Look(team=number, may_change=number > 0 and (who.role == "host" or leads(team, who)), **files))
    return looks


def theirs(db: Session, who: Login, number: int, kind: str) -> tuple[str, dict]:
    """The paired world and a team of it, for whoever may change that team's files: a 404, 403 or 409 otherwise."""
    if kind not in KINDS:
        raise HTTPException(status_code=422, detail=f"The kind is one of {', '.join(KINDS)}.")
    link = link_of(db)
    team = next((each for each in (json.loads(link.roster) if link.roster else []) if each["team"] == number and number > 0), None)
    if link.world_id is None or team is None:
        raise HTTPException(status_code=404, detail="The game has no team of that number.")
    if who.role != "host" and not leads(team, who):
        raise HTTPException(status_code=403, detail="Only the team's leader, and the host, change its flag, anthem and war cry.")
    return link.world_id, team


@router.get("/looks", response_model=Looks, summary="Every team's flag, anthem and war cry", responses={**IN, **DOWN})
def looks(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Looks:
    """For anyone logged in: which flag, anthem and war cry each team of the paired world has, by file id and
    name (the files themselves: GET /api/game/teams/{team}/files/{kind}), and whether the one asking may
    change them. A team's are the ones its leader or the host last put in place, else those the host gave it
    in the setup. No teams while the game has sent none."""
    try:
        return Looks(teams=looks_of(db, who))
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


@router.get("/{team}/files/{kind}", summary="A team's flag, anthem or war cry", response_class=Response,
            responses={200: {"description": "The file itself: image/png or audio/ogg.", "content": {"image/png": {}, "audio/ogg": {}}}, **IN, **NO_TEAM, **DOWN})
def look_file(team: int, kind: str, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Response:
    """For anyone logged in: the flag (a PNG picture), anthem or war cry (OGG sound) a team has now. The
    address stays the same when the file changes: add the file's id from GET /api/game/teams/looks as a
    query (?v=) to be given the new one."""
    try:
        look = next((each for each in looks_of(db, who) if each.team == team), None)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    file = getattr(look, kind, None) if look is not None and kind in KINDS else None
    if file is None:
        raise HTTPException(status_code=404, detail="That team has no such file.")
    return found(db, file.id)


@router.put("/{team}/files/{kind}", response_model=Look, summary="Change a team's flag, anthem or war cry",
            responses={**IN, **NOT_THEIRS, **NO_TEAM, **DOWN, 413: {"description": "The file is larger than its kind may be."},
                       422: {"description": "The kind is not one there is, the name is empty, or the file is not a PNG picture of 20 by 40 pixels that can be read (flag) or an OGG sound (anthem, war cry)."}})
async def change(team: int, kind: str, request: Request, name: str = Query(max_length=100, description="The file's name, to show beside it."),
                 db: Session = Depends(session), who: Login = Depends(signed_in)) -> Look:
    """For the team's leader, and the host: gives the team a new flag ("flag": a PNG picture of 20 by 40
    pixels, 512 KB at most), anthem ("anthem": OGG sound, 4 MB at most) or war cry ("war_cry": OGG sound, 1 MB
    at most), in place of the one it had. Send the file itself as the request's body, nothing around it.
    A flag is kept in the sixteen colours of Minecraft's wool: each pixel becomes the wool nearest its
    colour, and one less than half solid becomes clear (the Team page shows the flag so before it sends it).
    It is the app's from then on, on the Score and Team pages; the setup is not changed, and the file the
    game took when its world was created stays as it was."""
    world, _ = theirs(db, who, team, kind)
    file = kept(db, kind, name, await request.body())
    try:
        row = db.get(TeamLook, (world, team, kind))
        if row is None:
            row = TeamLook(world_id=world, team=team, kind=kind)
            db.add(row)
        row.file_id, row.name, row.changed_by, row.changed_at = file.id, file.name, who.username, now()
        db.commit()
        return next(each for each in looks_of(db, who) if each.team == team)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


@router.delete("/{team}/files/{kind}", response_model=Look, summary="Go back to the setup's flag, anthem or war cry",
               responses={**IN, **NOT_THEIRS, **NO_TEAM, **DOWN, 422: {"description": "The kind is not one there is."}})
def restore(team: int, kind: str, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Look:
    """For the team's leader, and the host: takes away the file put in place from the Team page, so the team
    has the one the host gave it in the setup again, or none where the setup gave none. Nothing happens
    where none was put in place."""
    world, _ = theirs(db, who, team, kind)
    try:
        row = db.get(TeamLook, (world, team, kind))
        if row is not None:
            db.delete(row)
            db.commit()
        return next(each for each in looks_of(db, who) if each.team == team)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
