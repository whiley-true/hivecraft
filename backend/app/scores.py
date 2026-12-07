"""Scores: what each team has earned, how, and how that has gone over time.

The game says with its heartbeats what each player who is online has done ("stats": the experience they
have earned, their kills and deaths; mod 2.50.0, and since 2.51.0 without what a spawner's mobs gave) and what each team's hive has ("holdings"). The app keeps the last
it heard of each player (PlayerStat), so a player who has logged off still counts, and adds a team's up
from the players the game has on it now. A team's score is the sum of three parts:

  experience  one point for every ten experience points its players have earned: picked up as orbs, but
              not the orbs of a mob a spawner made. It only goes up; spending levels and dying take nothing
              from it. A game older than mod 2.51.0 says none, and it is then 0
  hive        100 for a founded hive, 50 for each of the HiveMind's components made, 100 for each module
              fitted
  combat      1 for each mob killed (not a spawner's), 25 for each player killed, less 10 for each death

Every five minutes of the game running, each team's score and what it is made of are written down
(ScorePoint), which is what the Score page's graph draws. Everyone logged in sees every team's: a team that
is close to winning is no secret.
"""

import json
from datetime import datetime, timedelta

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import DateTime, Integer, String, Text, select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, signed_in
from .db import Base, aware, now, session
from .game import GameLink, link_of

router = APIRouter(prefix="/api/game/scores", tags=["scores"])

XP_A_POINT = 10
FOUNDED, COMPONENT, MODULE = 100, 50, 100
MOB_KILL, PLAYER_KILL, DEATH = 1, 25, -10
EVERY = timedelta(minutes=5)  # between two points of the graph, unless the host's setup says otherwise (stat_snapshot_minutes)
DRAWN = 240  # the most moments a graph is given: a longer history is thinned to this many

# what the graph can draw, in the order the page offers them
SERIES = [("score", "Score"), ("experience", "Experience points"), ("hive", "Hive points"), ("combat", "Combat points"),
          ("xp", "Experience earned"), ("mob_kills", "Mob kills"), ("player_kills", "Player kills"), ("deaths", "Deaths")]

DOWN = {401: {"description": "Nobody is logged in."}, 503: {"description": "The database is not answering."}}


class PlayerStat(Base):
    """The last the game said of one player in one world."""

    __tablename__ = "player_stat"

    world_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    player_id: Mapped[str] = mapped_column(String(36), primary_key=True)  # their Minecraft id
    name: Mapped[str] = mapped_column(String(40))
    xp: Mapped[int] = mapped_column(Integer, default=0)  # held now
    xp_earned: Mapped[int] = mapped_column(Integer, default=0)  # picked up, without what a spawner's mobs dropped: what scores
    mob_kills: Mapped[int] = mapped_column(Integer, default=0)
    player_kills: Mapped[int] = mapped_column(Integer, default=0)
    deaths: Mapped[int] = mapped_column(Integer, default=0)
    life_ticks: Mapped[int] = mapped_column(Integer, default=0)  # played since they last died
    best_life_ticks: Mapped[int] = mapped_column(Integer, default=0)  # the longest that has been
    heard_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    more: Mapped[str | None] = mapped_column(Text)  # the game's own statistics for them as it last said them, as JSON: for the game's record (record.py)


class ScorePoint(Base):
    """One team's score at one moment, and what it was made of."""

    __tablename__ = "score_point"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    team: Mapped[int] = mapped_column(Integer)
    at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    day: Mapped[int | None] = mapped_column(Integer)  # the day of the world it was written down on
    time: Mapped[int | None] = mapped_column(Integer)  # and the ticks into that day
    score: Mapped[int] = mapped_column(Integer)
    experience: Mapped[int] = mapped_column(Integer)
    hive: Mapped[int] = mapped_column(Integer)
    combat: Mapped[int] = mapped_column(Integer)
    xp: Mapped[int] = mapped_column(Integer)  # experience earned
    mob_kills: Mapped[int] = mapped_column(Integer)
    player_kills: Mapped[int] = mapped_column(Integer)
    deaths: Mapped[int] = mapped_column(Integer)


class Said(BaseModel):
    """What a heartbeat says of one player (mod/…/world/PlayerStats.java)."""

    id: str = Field(max_length=36, description="The player's Minecraft id (a UUID).")
    name: str = Field(max_length=40, description="Their Minecraft name.")
    xp: int = Field(ge=0, le=2_000_000_000, description="The experience points they hold now: their levels and the part of the next, in points.")
    xp_earned: int = Field(default=0, ge=0, le=2_000_000_000, description="The experience they have picked up that counts for the score: not what a spawner's mobs dropped. Since mod 2.51.0.")
    mob_kills: int = Field(default=0, ge=0, le=2_000_000_000, description="Mobs they have killed in this world; since mod 2.51.0 without a spawner's.")
    player_kills: int = Field(default=0, ge=0, le=2_000_000_000, description="Players they have killed in this world.")
    deaths: int = Field(default=0, ge=0, le=2_000_000_000, description="How often they have died in this world.")
    life_ticks: int = Field(default=0, ge=0, le=2_000_000_000, description="Ticks they have played since they last died.")


class Line(BaseModel):
    name: str = Field(description='What is counted: "Mob kills".')
    count: int = Field(description="How many of it the team has.")
    points: int = Field(description="The points that is worth. Less than none for what costs points.")


class Part(BaseModel):
    id: str = Field(description='"experience", "hive" or "combat".')
    name: str = Field(description="The part's name, to show.")
    points: int = Field(description="The points of this part: the sum of its lines.")
    lines: list[Line]


class PlayerScore(BaseModel):
    id: str = Field(description="The player's Minecraft id.")
    name: str
    points: int = Field(description="What the player has brought their team: a point for every ten experience points they have earned, and their combat points (kills, less deaths). The hive's points are the team's alone.")


class TeamScore(BaseModel):
    team: int = Field(description="The team's number.")
    name: str
    colour: str = Field(description="Its colour, as the setup names it.")
    defeated: bool = Field(description="Whether the team is out of the game.")
    total: int = Field(description="The team's score: the sum of its parts.")
    parts: list[Part]
    players: list[PlayerScore] = Field(default=[], description="Each player the game has on the team now, with what they have brought it, the most first. A player the game has said nothing of has 0.")


class Scores(BaseModel):
    counted: bool = Field(description="Whether the game has said what its players have done. False = the game running this world is older than mod 2.50.0, or has not run since: experience and combat are then all 0.")
    teams: list[TeamScore] | None = Field(description="Every team but the team of the defeated, in the order of their numbers; null while the game has sent no teams.")


class Series(BaseModel):
    id: str = Field(description='What a point calls it: "score", "mob_kills".')
    name: str = Field(description="Its name, to show.")


class Point(BaseModel):
    at: datetime = Field(description="When it was written down.")
    day: int | None = Field(description="The day of the world it was written down on; null where the game had sent no clock.")
    time: int | None = Field(description="Ticks into that day, 0 to 23999: 0 is six in the morning.")
    team: int
    score: int
    experience: int
    hive: int
    combat: int
    xp: int = Field(description="Experience earned.")
    mob_kills: int
    player_kills: int
    deaths: int


class History(BaseModel):
    series: list[Series] = Field(description="What a graph can draw of the points, in the order to offer them.")
    points: list[Point] = Field(description="Each team's score and what it was made of, every five minutes of the game running, oldest first. A long history is thinned evenly, and always ends with the newest.")


def take(db: Session, world_id: str, said: list[Said], raw: list[dict] | None = None) -> None:
    """Keeps what a heartbeat says of the players who are online; and of what it says as it came ("raw"),
    each player's own statistics where it carries them ("more", once a minute)."""
    from .record import more_of  # record.py is built beside this module

    more = {one.get("id"): more_of(one) for one in raw or [] if isinstance(one, dict)}
    for one in said:
        row = db.get(PlayerStat, (world_id, one.id))
        if row is None:
            row = PlayerStat(world_id=world_id, player_id=one.id, best_life_ticks=0)
            db.add(row)
        row.name, row.xp, row.mob_kills, row.player_kills, row.deaths, row.life_ticks = one.name, one.xp, one.mob_kills, one.player_kills, one.deaths, one.life_ticks
        row.xp_earned = one.xp_earned
        row.best_life_ticks = max(row.best_life_ticks or 0, one.life_ticks)
        row.heard_at = now()
        if more.get(one.id):
            row.more = more[one.id]


def stats_of(db: Session, world_id: str) -> dict[str, PlayerStat]:
    return {row.player_id: row for row in db.scalars(select(PlayerStat).where(PlayerStat.world_id == world_id)).all()}


def own_points(row: PlayerStat | None) -> int:
    """What one player has brought their team: their experience and their combat."""
    if row is None:
        return 0
    return (row.xp_earned or 0) // XP_A_POINT + (row.mob_kills or 0) * MOB_KILL + (row.player_kills or 0) * PLAYER_KILL + (row.deaths or 0) * DEATH


def scored(team: dict, holding: dict | None, stats: dict[str, PlayerStat]) -> TeamScore:
    """A team's score from who is on it, what its hive has and what its players have done."""
    theirs = [stats[player["id"]] for player in team["players"] if player["id"] in stats]
    xp, mobs, players, deaths = (sum(getattr(row, what) or 0 for row in theirs) for what in ("xp_earned", "mob_kills", "player_kills", "deaths"))
    hive = (holding or {}).get("hive") or {}
    founded, made, fitted = int(bool(hive.get("founded"))), len(hive.get("components") or []), len(hive.get("modules") or [])
    parts = [
        Part(id="experience", name="Experience", points=xp // XP_A_POINT, lines=[Line(name="Experience earned", count=xp, points=xp // XP_A_POINT)]),
        Part(id="hive", name="Hive", points=founded * FOUNDED + made * COMPONENT + fitted * MODULE,
             lines=[Line(name="Hive founded", count=founded, points=founded * FOUNDED), Line(name="Components made", count=made, points=made * COMPONENT),
                    Line(name="Modules fitted", count=fitted, points=fitted * MODULE)]),
        Part(id="combat", name="Combat", points=mobs * MOB_KILL + players * PLAYER_KILL + deaths * DEATH,
             lines=[Line(name="Mob kills", count=mobs, points=mobs * MOB_KILL), Line(name="Player kills", count=players, points=players * PLAYER_KILL),
                    Line(name="Deaths", count=deaths, points=deaths * DEATH)]),
    ]
    own = [PlayerScore(id=player["id"], name=player["name"], points=own_points(stats.get(player["id"]))) for player in team["players"]]
    return TeamScore(team=team["team"], name=team["name"], colour=team["colour"], defeated=bool(team.get("defeated")), total=sum(part.points for part in parts), parts=parts,
                     players=sorted(own, key=lambda one: -one.points))


def all_scored(db: Session, link: GameLink) -> list[TeamScore] | None:
    if not link.world_id or not link.roster:
        return None
    holdings = {held["team"]: held for held in (json.loads(link.holdings) if link.holdings else [])}
    stats = stats_of(db, link.world_id)
    return [scored(team, holdings.get(team["team"]), stats) for team in json.loads(link.roster) if team["team"] > 0]


def mark(db: Session, link: GameLink) -> None:
    """Writes every team's score down, where five minutes have passed since it last was: called with each heartbeat."""
    last = db.scalar(select(ScorePoint.at).where(ScorePoint.world_id == link.world_id).order_by(ScorePoint.at.desc()).limit(1))
    from .setup import submitted_number  # setup.py is built on game.py, as this is

    if last is not None and now() - aware(last) < timedelta(minutes=submitted_number(db, "stat_snapshot_minutes")):
        return
    at = now()
    clock = json.loads(link.clock) if link.clock else {}
    for team in all_scored(db, link) or []:
        points = {part.id: part for part in team.parts}
        count = {line.name: line.count for part in team.parts for line in part.lines}
        db.add(ScorePoint(world_id=link.world_id, team=team.team, at=at, day=clock.get("day"), time=clock.get("time"), score=team.total, experience=points["experience"].points, hive=points["hive"].points,
                          combat=points["combat"].points, xp=count["Experience earned"], mob_kills=count["Mob kills"], player_kills=count["Player kills"], deaths=count["Deaths"]))


@router.get("", response_model=Scores, summary="Every team's score, and what it is made of", responses=DOWN)
def scores(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Scores:
    """For anyone logged in, player or host: each team's score now and its parts (experience earned, hive, combat),
    each part with what was counted and the points that is worth, and each of its players with what they
    have brought it. Worked out from what the game last sent:
    who is on which team, what each hive has, and what each player has done."""
    try:
        link = link_of(db)
        counted = bool(link.world_id) and db.scalar(select(PlayerStat.player_id).where(PlayerStat.world_id == link.world_id).limit(1)) is not None
        return Scores(counted=counted, teams=all_scored(db, link))
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


@router.get("/history", response_model=History, summary="Every team's score over time", responses=DOWN)
def history(db: Session = Depends(session), who: Login = Depends(signed_in)) -> History:
    """For anyone logged in, player or host: each team's score and what it was made of, as it was written
    down every five minutes of the game running, for a graph of the game so far; and the names of what
    such a graph can draw. No points while no world is paired, or before its first five minutes."""
    try:
        link = link_of(db)
        rows = db.scalars(select(ScorePoint).where(ScorePoint.world_id == link.world_id).order_by(ScorePoint.at, ScorePoint.team)).all() if link.world_id else []
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    moments = sorted({row.at for row in rows})
    if len(moments) > DRAWN:
        step = len(moments) / DRAWN
        moments = sorted({moments[min(len(moments) - 1, int(index * step))] for index in range(DRAWN)} | {moments[-1]})
    kept = set(moments)
    return History(series=[Series(id=id_, name=name) for id_, name in SERIES],
                   points=[Point(at=aware(row.at), day=row.day, time=row.time, team=row.team, score=row.score, experience=row.experience, hive=row.hive, combat=row.combat, xp=row.xp,
                                 mob_kills=row.mob_kills, player_kills=row.player_kills, deaths=row.deaths) for row in rows if row.at in kept])
