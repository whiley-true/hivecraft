"""The record of a game: everything kept for its wrap-up, when the game is over and its players look back.

It is written as the game runs, from what the heartbeat carries and what the game hands over, and shown to
nobody until the game has ended:

  positions   where every player who is online stands, every fifteen seconds (PositionSample): the game
              says so with each player's "stats" ("place": dimension, x, y, z; mod 2.70.0)
  stats       what each player has done, every five minutes (StatSnapshot): the counts the scores are made
              of, and the game's own statistics for them ("more": blocks mined by block, distance by the
              way it was travelled, damage dealt and taken, what they killed and what killed them)
  kills       every mob and player a player killed, with where (Kill: the heartbeat's "kills")
  events      the timeline's deaths, boss kills and journeys, each with where it happened (events.GameEvent)
  photos      where each photo and clip of a reel was taken (social.ReelPhoto)
  moments     what else happened to a player somewhere (Moment: the heartbeat's "moments", mod 2.71.0): a
              death in detail (its cause, its killer, the items and levels lost), the return to where they
              died, a near miss (down to a heart or less, and alive), and every first: an advancement
              earned, a first jetpack flight
  maps        how each team's map grew: a copy of each tile a player brought the team, one for each day of
              the world it changed on (MapHistory; the day map only)

Who may read it. Once the host has ended the game (PUT /api/game/record/ended), anyone logged in. Before
that nobody, unless the setup's "host_record_access" is on, which is fixed once the world is created: then
the host alone, for debugging, and only after opening it (POST /api/game/record/open), which is counted.
The count goes to the game with every heartbeat's answer ("record_views"), and the game tells each player
in chat that the record was opened, those who were offline when they next join: the record shows where
everyone is, and a host who is also playing could use it.
"""

import json
from datetime import datetime, timedelta

from fastapi import APIRouter, Depends, HTTPException, Response
from pydantic import BaseModel, Field, ValidationError
from sqlalchemy import DateTime, Integer, LargeBinary, String, Text, func, select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, host, signed_in
from .db import Base, aware, now, session
from .game import GameLink, link_of

router = APIRouter(prefix="/api/game/record", tags=["record"])

POSITIONS_EVERY = timedelta(seconds=15)
SNAPSHOT_EVERY = timedelta(minutes=5)
OPEN_FOR = timedelta(minutes=15)  # how long the host reads on after opening it, before the game ends
MOST_MORE = 60_000  # letters of a player's own statistics, as JSON
DAY_TICKS = 24000

DOWN = {503: {"description": "The database is not answering."}}
IN = {401: {"description": "Nobody is logged in."}}
LOCKED = {**IN, 403: {"description": "The game has not ended, and whoever asks is not a host whose world lets them open the record."},
          409: {"description": "The host has not opened the record in the last fifteen minutes (POST /api/game/record/open)."}, **DOWN}


class RecordState(Base):
    """How the record of one world stands: how often it was opened early, and whether its game has ended."""

    __tablename__ = "record_state"

    world_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    views: Mapped[int] = mapped_column(Integer, default=0)  # times the host opened it before the game ended
    opened_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))
    ended_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))  # null = the game is still on


class PositionSample(Base):
    __tablename__ = "position_sample"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    player: Mapped[str] = mapped_column(String(40))
    team: Mapped[int | None] = mapped_column(Integer)  # the team they were on then
    dimension: Mapped[str] = mapped_column(String(80))
    x: Mapped[int] = mapped_column(Integer)
    y: Mapped[int] = mapped_column(Integer)
    z: Mapped[int] = mapped_column(Integer)
    biome: Mapped[str | None] = mapped_column(String(100))  # the biome they stood in, since mod 2.71.0
    day: Mapped[int | None] = mapped_column(Integer)
    time: Mapped[int | None] = mapped_column(Integer)
    at: Mapped[datetime] = mapped_column(DateTime(timezone=True), index=True)


class Moment(Base):
    """Something that happened to one player, with where: a death in detail, a return, a near miss, a first."""

    __tablename__ = "record_moment"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    key: Mapped[str] = mapped_column(String(120), index=True)  # the game's own id for it, or what it is the only one of: kept once
    kind: Mapped[str] = mapped_column(String(20))  # "death", "return", "near_miss", "first"
    player: Mapped[str] = mapped_column(String(40))
    team: Mapped[int | None] = mapped_column(Integer)
    text: Mapped[str] = mapped_column(String(300))
    data: Mapped[str | None] = mapped_column(Text)  # what else the game said of it, as JSON
    dimension: Mapped[str | None] = mapped_column(String(80))
    x: Mapped[int | None] = mapped_column(Integer)
    y: Mapped[int | None] = mapped_column(Integer)
    z: Mapped[int | None] = mapped_column(Integer)
    day: Mapped[int | None] = mapped_column(Integer)
    time: Mapped[int | None] = mapped_column(Integer)
    at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class StatSnapshot(Base):
    __tablename__ = "stat_snapshot"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    player_id: Mapped[str] = mapped_column(String(36))
    player: Mapped[str] = mapped_column(String(40))
    team: Mapped[int | None] = mapped_column(Integer)
    day: Mapped[int | None] = mapped_column(Integer)
    time: Mapped[int | None] = mapped_column(Integer)
    at: Mapped[datetime] = mapped_column(DateTime(timezone=True), index=True)
    xp: Mapped[int] = mapped_column(Integer)
    xp_earned: Mapped[int] = mapped_column(Integer)
    mob_kills: Mapped[int] = mapped_column(Integer)
    player_kills: Mapped[int] = mapped_column(Integer)
    deaths: Mapped[int] = mapped_column(Integer)
    life_ticks: Mapped[int] = mapped_column(Integer)
    more: Mapped[str | None] = mapped_column(Text)  # the game's own statistics for them, as JSON


class Kill(Base):
    __tablename__ = "kill_record"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    key: Mapped[str] = mapped_column(String(40), index=True)  # the game's own id for it: kept once
    player: Mapped[str] = mapped_column(String(40))  # who killed
    team: Mapped[int | None] = mapped_column(Integer)
    victim: Mapped[str] = mapped_column(String(100))  # what was killed: "minecraft:zombie", "minecraft:player"
    victim_player: Mapped[str | None] = mapped_column(String(40))  # and who, where it was a player
    dimension: Mapped[str] = mapped_column(String(80))
    x: Mapped[int] = mapped_column(Integer)
    y: Mapped[int] = mapped_column(Integer)
    z: Mapped[int] = mapped_column(Integer)
    day: Mapped[int | None] = mapped_column(Integer)
    time: Mapped[int | None] = mapped_column(Integer)
    at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class MapHistory(Base):
    """A tile a player brought a team's day map, as it was at the end of one day of the world."""

    __tablename__ = "map_history"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    team: Mapped[int] = mapped_column(Integer)
    player: Mapped[str] = mapped_column(String(16))  # the name in lower case
    username: Mapped[str] = mapped_column(String(16))
    dimension: Mapped[str] = mapped_column(String(40))
    x: Mapped[int] = mapped_column(Integer)
    z: Mapped[int] = mapped_column(Integer)
    day: Mapped[int | None] = mapped_column(Integer)  # null = what the team's map held before the record began
    png: Mapped[bytes] = mapped_column(LargeBinary)
    at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


# ---------------------------------------------------------------- what the game says


class Where(BaseModel):
    """A place, as the game says it."""

    dimension: str = Field(max_length=80, description='The dimension: "minecraft:overworld".')
    x: int = Field(ge=-40_000_000, le=40_000_000)
    y: int = Field(ge=-4096, le=4096)
    z: int = Field(ge=-40_000_000, le=40_000_000)


class Killed(Where):
    id: str = Field(min_length=1, max_length=40, description="The kill's own id, made by the game: the app takes one only once.")
    player: str = Field(min_length=1, max_length=40, description="The Minecraft name of the player who killed.")
    victim: str = Field(min_length=1, max_length=100, description='What was killed: "minecraft:zombie", or "minecraft:player".')
    victim_player: str | None = Field(default=None, max_length=40, description="Where a player was killed: their Minecraft name.")


class Happened(BaseModel):
    """A moment as a heartbeat says it (mod/…/world/RecordTracker.java)."""

    id: str = Field(min_length=1, max_length=120, description="Its own id, made by the game, or what it is the only one of (\"first:Alex:minecraft:story/mine_diamond\"): the app takes one only once.")
    kind: str = Field(pattern="^(death|return|near_miss|first)$", description='"death", "return" (back where they died), "near_miss" or "first".')
    player: str = Field(min_length=1, max_length=40)
    text: str = Field(min_length=1, max_length=300, description="What happened, in a line.")
    place: dict | None = Field(default=None, description='Where: "dimension", "x", "y", "z".')
    data: dict = Field(default={}, description='What else is known. A death: "cause", "killer", "items", "levels". A return: "death" (the death\'s id) and "ticks". A near miss: "health", "cause". A first: "what" (an advancement\'s id, or "jetpack") and "title".')


def team_of(teams: list[dict], name: str | None) -> int | None:
    for team in teams:
        if name and any(player["name"].lower() == name.lower() for player in team["players"]):
            return team["team"]
    return None


def place_of(place) -> Where | None:
    """A place as a heartbeat says it ("dimension", "x", "y", "z"), or None for one that cannot be read."""
    try:
        return Where.model_validate(place)
    except ValidationError:
        return None


def world_time_at(db: Session, world_id: str, earned_at) -> tuple[int, int] | None:
    """The day of the world, and the ticks into it, that it was at a moment by the clock on the wall: worked
    out from the scores, which have been written down with both every five minutes of the game running since
    the world began. None for a moment that cannot be read, or a world with no score written down."""
    from .scores import ScorePoint  # scores.py is built beside this module

    try:
        earned = aware(datetime.fromisoformat(str(earned_at).replace("Z", "+00:00")))
    except ValueError:
        return None
    before = db.execute(select(ScorePoint.at, ScorePoint.day, ScorePoint.time).where(ScorePoint.world_id == world_id, ScorePoint.day.is_not(None), ScorePoint.at <= earned)
                        .order_by(ScorePoint.at.desc()).limit(1)).first()
    if before is None:  # earned before the first score was written down: the world was then at its beginning
        first = db.execute(select(ScorePoint.day, ScorePoint.time).where(ScorePoint.world_id == world_id, ScorePoint.day.is_not(None)).order_by(ScorePoint.at).limit(1)).first()
        return (first[0], first[1] or 0) if first else None
    at, day, time = before
    ticks = (day - 1) * DAY_TICKS + (time or 0)
    # between two scores the world's time is taken to have passed evenly: none of it where the game was held
    after = db.execute(select(ScorePoint.at, ScorePoint.day, ScorePoint.time).where(ScorePoint.world_id == world_id, ScorePoint.day.is_not(None), ScorePoint.at > earned)
                       .order_by(ScorePoint.at).limit(1)).first()
    if after is not None:
        later = (after[1] - 1) * DAY_TICKS + (after[2] or 0)
        whole = (aware(after[0]) - aware(at)).total_seconds()
        if later > ticks and whole > 0:
            ticks += int((later - ticks) * (earned - aware(at)).total_seconds() / whole)
    return ticks // DAY_TICKS + 1, ticks % DAY_TICKS


def take_moments(db: Session, link: GameLink, moments: list[dict], teams: list[dict], clock: dict) -> None:
    """Keeps the moments a heartbeat carries, each once (not committed). One that happened before the game
    could say so (an advancement from before mod 2.71.0, told with when it was earned by the clock on the
    wall) is given the day of the world it was then, as the scores have it."""
    for one in moments:
        try:
            said = Happened.model_validate(one)
        except ValidationError:
            continue
        if db.scalar(select(Moment.id).where(Moment.world_id == link.world_id, Moment.key == said.id).limit(1)) is not None:
            continue
        place = place_of(said.place) if said.place else None
        where = {"dimension": place.dimension, "x": place.x, "y": place.y, "z": place.z} if place is not None else {}
        day, time = clock.get("day"), clock.get("time")
        if said.data.get("earned_at"):
            then = world_time_at(db, link.world_id, said.data["earned_at"])
            if then is not None:
                day, time = then
                said.data["estimated"] = True
        data = json.dumps(said.data)
        db.add(Moment(world_id=link.world_id, key=said.id, kind=said.kind, player=said.player, team=team_of(teams, said.player), text=said.text, data=data if len(data) <= 4000 else None,
                      day=day, time=time, at=now(), **where))
        db.flush()


def take(db: Session, link: GameLink, stats: list[dict], kills: list[dict], teams: list[dict], clock: dict) -> None:
    """Keeps what a heartbeat says for the record (not committed): where its players are, a quarter of a
    minute after the last time; what they have done, five minutes after; and every kill, once."""
    world, at = link.world_id, now()
    day, time = clock.get("day"), clock.get("time")
    for one in kills:
        try:
            kill = Killed.model_validate(one)
        except ValidationError:
            continue
        if db.scalar(select(Kill.id).where(Kill.world_id == world, Kill.key == kill.id).limit(1)) is None:
            db.add(Kill(world_id=world, key=kill.id, player=kill.player, team=team_of(teams, kill.player), victim=kill.victim, victim_player=kill.victim_player,
                        dimension=kill.dimension, x=kill.x, y=kill.y, z=kill.z, day=day, time=time, at=at))
    named = [one for one in stats if isinstance(one, dict) and isinstance(one.get("name"), str) and 0 < len(one["name"]) <= 40]
    if not named:
        return
    last = db.scalar(select(func.max(PositionSample.at)).where(PositionSample.world_id == world))
    if last is None or at - aware(last) >= POSITIONS_EVERY:
        for one in named:
            place = place_of(one.get("place"))
            if place is not None:
                biome = one["place"].get("biome")
                db.add(PositionSample(world_id=world, player=one["name"], team=team_of(teams, one["name"]), dimension=place.dimension, x=place.x, y=place.y, z=place.z,
                                      biome=biome[:100] if isinstance(biome, str) else None, day=day, time=time, at=at))
    last = db.scalar(select(func.max(StatSnapshot.at)).where(StatSnapshot.world_id == world))
    if last is None or at - aware(last) >= SNAPSHOT_EVERY:
        from .scores import PlayerStat  # scores.py is built beside this module

        db.flush()
        for row in db.scalars(select(PlayerStat).where(PlayerStat.world_id == world)).all():
            db.add(StatSnapshot(world_id=world, player_id=row.player_id, player=row.name, team=team_of(teams, row.name), day=day, time=time, at=at, xp=row.xp or 0, xp_earned=row.xp_earned or 0,
                                mob_kills=row.mob_kills or 0, player_kills=row.player_kills or 0, deaths=row.deaths or 0, life_ticks=row.life_ticks or 0, more=row.more))


def more_of(said: dict) -> str | None:
    """A player's own statistics as they are kept: a small object of numbers and of objects of numbers; None for anything else."""
    more = said.get("more")
    if not isinstance(more, dict):
        return None
    kept = {}
    for key, value in more.items():
        if isinstance(value, int) and not isinstance(value, bool):
            kept[str(key)[:60]] = value
        elif isinstance(value, dict):
            kept[str(key)[:60]] = {str(name)[:100]: count for name, count in value.items() if isinstance(count, int) and not isinstance(count, bool)}
    text = json.dumps(kept)
    return text if len(text) <= MOST_MORE else None


def keep_tile(db: Session, link: GameLink, team: int, player: str, dimension: str, x: int, z: int, png: bytes) -> None:
    """A tile of the day map a player has just brought a team joins the record (not committed): one copy for
    each day of the world it changed on, the last of that day."""
    day = (json.loads(link.clock) if link.clock else {}).get("day")
    last = db.scalars(select(MapHistory).where(MapHistory.world_id == link.world_id, MapHistory.team == team, MapHistory.player == player.lower(), MapHistory.dimension == dimension,
                                               MapHistory.x == x, MapHistory.z == z).order_by(MapHistory.id.desc()).limit(1)).first()
    if last is not None and last.png == png:
        return
    if last is not None and last.day is not None and last.day == day:
        last.png, last.at = png, now()
        return
    db.add(MapHistory(world_id=link.world_id, team=team, player=player.lower(), username=player, dimension=dimension, x=x, z=z, day=day, png=png, at=now()))


# ---------------------------------------------------------------- who may read it


def state_of(db: Session, world_id: str) -> RecordState:
    state = db.get(RecordState, world_id)
    if state is None:
        state = RecordState(world_id=world_id, views=0)
        db.add(state)
        db.flush()
    return state


def host_access(db: Session) -> bool:
    """Whether the submitted setup lets the host open the record before the game ends."""
    from .setup import GameSetup, known  # setup.py is built on game.py, as this is

    row = db.get(GameSetup, 1)
    return bool(row is not None and row.submitted and known(json.loads(row.submitted))["host_record_access"])


def views(db: Session, link: GameLink) -> int:
    """How often the host has opened the record of the paired world before its game ended: said to the game with every heartbeat's answer."""
    state = db.get(RecordState, link.world_id) if link.world_id else None
    return (state.views or 0) if state is not None else 0


def reading(db: Session = Depends(session), who: Login = Depends(signed_in)) -> GameLink:
    """The link, for someone who may read the record now."""
    try:
        link = link_of(db)
        if not link.world_id:
            raise HTTPException(status_code=403, detail="The app is paired with no world: there is no record.")
        state = db.get(RecordState, link.world_id)
        if state is not None and state.ended_at is not None:
            return link
        if who.role != "host" or not host_access(db):
            raise HTTPException(status_code=403, detail="The record is locked until the game has ended.")
        if state is None or state.opened_at is None or now() - aware(state.opened_at) > OPEN_FOR:
            raise HTTPException(status_code=409, detail="Open the record first.")
        return link
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


class Counts(BaseModel):
    positions: int
    moments: int = Field(default=0, description="Deaths in detail, returns, near misses and firsts.")
    snapshots: int
    kills: int
    events: int = Field(description="Events of the timeline that have a place.")
    photos: int = Field(description="Photos and clips that have a place.")
    map_tiles: int


class Status(BaseModel):
    world: bool = Field(description="Whether the app is paired with a world: without one there is no record.")
    ended: bool = Field(description="Whether the host has ended the game: the record is then open to everyone logged in.")
    ended_at: datetime | None
    host_access: bool = Field(description='Whether the setup lets the host open the record before the game ends ("host_record_access", fixed once the world is created).')
    may_read: bool = Field(description="Whether whoever asks may read the record: the game has ended, or they are the host and host_access is on.")
    warn: bool = Field(description="Whether reading means opening it early (POST /api/game/record/open): the host is to be warned first, and every player is told.")
    open: bool = Field(description="Whether it is open to whoever asks right now: ended, or the host opened it within the last fifteen minutes.")
    views: int = Field(description="How often the host has opened it before the game ended.")
    since: datetime | None = Field(description="When the first position was kept: the record knows nothing of where players were before then.")
    counts: Counts


def status_of(db: Session, link: GameLink, who: Login) -> Status:
    from .events import GameEvent
    from .social import ReelPhoto

    if not link.world_id:
        return Status(world=False, ended=False, ended_at=None, host_access=False, may_read=False, warn=False, open=False, views=0, since=None,
                      counts=Counts(positions=0, snapshots=0, kills=0, events=0, photos=0, map_tiles=0))
    world = link.world_id
    state = db.get(RecordState, world)
    ended = state is not None and state.ended_at is not None
    access = host_access(db)
    early = not ended and who.role == "host" and access

    def count(table, *more) -> int:
        return db.scalar(select(func.count()).select_from(table).where(table.world_id == world, *more)) or 0

    since = db.scalar(select(func.min(PositionSample.at)).where(PositionSample.world_id == world))
    return Status(world=True, ended=ended, ended_at=aware(state.ended_at) if ended else None, host_access=access, may_read=ended or early, warn=early,
                  open=ended or (early and state is not None and state.opened_at is not None and now() - aware(state.opened_at) <= OPEN_FOR),
                  views=(state.views or 0) if state is not None else 0, since=aware(since) if since else None,
                  counts=Counts(positions=count(PositionSample), moments=count(Moment), snapshots=count(StatSnapshot), kills=count(Kill), events=count(GameEvent, GameEvent.x.is_not(None)),
                                photos=count(ReelPhoto, ReelPhoto.x.is_not(None)), map_tiles=count(MapHistory)))


@router.get("", response_model=Status, summary="How the game's record stands, and whether it can be read", responses={**IN, **DOWN})
def status(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Status:
    """For anyone logged in: whether the game has ended, whether whoever asks may read its record, how much
    of it there is, and how often the host has opened it early. Nothing of the record itself is given."""
    try:
        return status_of(db, link_of(db), who)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


HOSTS = {**IN, 403: {"description": "Whoever is logged in is not the host, or the world's setup does not let the host open the record before the game ends."},
         409: {"description": "The app is paired with no world."}, **DOWN}


@router.post("/open", response_model=Status, summary="The host opens the record before the game has ended", responses=HOSTS)
def open_record(db: Session = Depends(session), who: Login = Depends(host)) -> Status:
    """For the host, in a world whose setup has "host_record_access" on, while the game is still on: opens
    the record for the next fifteen minutes, after the app's warning that it can break the game. Each
    opening is counted, and the game tells every player in chat that the host opened the record, those who
    are offline when they next join (the heartbeat's "record_views"). Once the game has ended there is
    nothing to open: this then changes nothing. Needs the host's login."""
    try:
        link = link_of(db)
        if not link.world_id:
            raise HTTPException(status_code=409, detail="The app is paired with no world: there is no record.")
        state = state_of(db, link.world_id)
        if state.ended_at is None:
            if not host_access(db):
                raise HTTPException(status_code=403, detail="This world's setup does not let the host open the record before the game ends.")
            state.views = (state.views or 0) + 1
            state.opened_at = now()
            db.commit()
        return status_of(db, link, who)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


class Ended(BaseModel):
    ended: bool = Field(description="True: the game is over, and its record opens to everyone logged in. False: it is on again, and the record is locked.")


@router.put("/ended", response_model=Status, summary="End the game, which opens its record to everyone",
            responses={**IN, 403: {"description": "Whoever is logged in is not the host."}, 409: {"description": "The app is paired with no world."}, **DOWN})
def end(body: Ended, db: Session = Depends(session), who: Login = Depends(host)) -> Status:
    """For the host: says the paired world's game is over. From then on anyone logged in may read its
    record, with no warning and no word to the players: this is the wrap-up. The world itself is not
    touched and goes on running; the record goes on being written. False takes it back, and the record is
    locked again. Needs the host's login."""
    try:
        link = link_of(db)
        if not link.world_id:
            raise HTTPException(status_code=409, detail="The app is paired with no world: there is no game to end.")
        state = state_of(db, link.world_id)
        state.ended_at = (state.ended_at or now()) if body.ended else None
        db.commit()
        return status_of(db, link, who)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


# ---------------------------------------------------------------- reading it


def tick(day: int | None, time: int | None) -> int | None:
    """A moment of the world as one number: ticks since the morning of day 1."""
    return None if day is None else (day - 1) * DAY_TICKS + (time or 0)


class Trail(BaseModel):
    player: str
    team: int | None = Field(description="The team they were last on.")
    points: list[list[int]] = Field(description='Where they were, oldest first: each is [tick, dimension, x, y, z, seconds]: tick the moment of the world (ticks since the morning of day 1; -1 where the game had sent no clock), dimension a place in "dimensions", and seconds the clock on the wall, since the first point of all.')


class Positions(BaseModel):
    dimensions: list[str] = Field(description='The dimensions the points are in, as a point names them by place: "minecraft:overworld".')
    began_at: datetime | None = Field(description="When the first point was kept.")
    players: list[Trail]


@router.get("/positions", response_model=Positions, summary="Where every player was, through the game", responses=LOCKED)
def positions(link: GameLink = Depends(reading), db: Session = Depends(session)) -> Positions:
    """For whoever may read the record: every player's position as it was kept every fifteen seconds they
    were online, oldest first, by player. Since mod 2.70.0: nothing of the game before then."""
    try:
        rows = db.execute(select(PositionSample.player, PositionSample.team, PositionSample.dimension, PositionSample.x, PositionSample.y, PositionSample.z, PositionSample.day,
                                 PositionSample.time, PositionSample.at).where(PositionSample.world_id == link.world_id).order_by(PositionSample.at, PositionSample.id)).all()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    dimensions: list[str] = []
    trails: dict[str, Trail] = {}
    began = aware(rows[0][8]) if rows else None
    for player, team, dimension, x, y, z, day, time, at in rows:
        if dimension not in dimensions:
            dimensions.append(dimension)
        trail = trails.setdefault(player.lower(), Trail(player=player, team=team, points=[]))
        trail.player, trail.team = player, team
        moment = tick(day, time)
        trail.points.append([-1 if moment is None else moment, dimensions.index(dimension), x, y, z, int((aware(at) - began).total_seconds())])
    return Positions(dimensions=dimensions, began_at=began, players=list(trails.values()))


class Snapshot(BaseModel):
    player: str
    team: int | None
    tick: int | None = Field(description="The moment of the world: ticks since the morning of day 1.")
    day: int | None
    at: datetime
    xp: int
    xp_earned: int
    mob_kills: int
    player_kills: int
    deaths: int
    life_ticks: int
    more: dict = Field(description='The game\'s own statistics for the player then, where it had said any: "play_ticks", "damage_dealt", "damage_taken", "jumps", "crafted", "mined_total", "distance" (centimetres, by the way travelled: "walk", "sprint", "swim", "fly", "elytra", "boat", "horse", ...), "mined" (blocks broken, by block id), "killed" (by entity id) and "killed_by".')


class Snapshots(BaseModel):
    snapshots: list[Snapshot] = Field(description="Every player's counts, as they were written down every five minutes of the game running, oldest first.")


@router.get("/stats", response_model=Snapshots, summary="What every player had done, through the game", responses=LOCKED)
def stats(link: GameLink = Depends(reading), db: Session = Depends(session)) -> Snapshots:
    """For whoever may read the record: each player's counts as they stood every five minutes of the game
    running: experience held and earned, kills, deaths, and the game's own statistics for them."""
    try:
        rows = db.scalars(select(StatSnapshot).where(StatSnapshot.world_id == link.world_id).order_by(StatSnapshot.at, StatSnapshot.id)).all()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return Snapshots(snapshots=[Snapshot(player=row.player, team=row.team, tick=tick(row.day, row.time), day=row.day, at=aware(row.at), xp=row.xp, xp_earned=row.xp_earned, mob_kills=row.mob_kills,
                                         player_kills=row.player_kills, deaths=row.deaths, life_ticks=row.life_ticks, more=json.loads(row.more) if row.more else {}) for row in rows])


class Mark(BaseModel):
    kind: str = Field(description='"death", "boss", "travel" (an event of the timeline), "kill" (a mob killed), "player_kill", "photo", "clip", "near_miss" (down to a heart or less, and alive) or "first" (an advancement earned, a first jetpack flight).')
    text: str = Field(description="What happened, in a line.")
    player: str | None
    team: int | None
    dimension: str
    x: int
    y: int
    z: int
    tick: int | None = Field(description="The moment of the world: ticks since the morning of day 1.")
    day: int | None
    at: datetime
    photo: int | None = Field(default=None, description="For a photo or a clip: its number in the reel (GET /api/game/record/photos/{id}).")


class Marks(BaseModel):
    marks: list[Mark] = Field(description="Everything the record has a place for, oldest first.")


@router.get("/marks", response_model=Marks, summary="Everything that happened somewhere: deaths, kills, photos", responses=LOCKED)
def marks(link: GameLink = Depends(reading), db: Session = Depends(session)) -> Marks:
    """For whoever may read the record: every event of the timeline that has a place (deaths, bosses killed,
    first journeys), every kill a player made, and every photo and clip, each with where and when."""
    from .events import GameEvent
    from .social import CLIP, ReelPhoto

    try:
        world = link.world_id
        teams = json.loads(link.roster) if link.roster else []
        found = [Mark(kind=row.kind, text=row.text, player=row.player, team=row.team, dimension=row.dimension, x=row.x, y=row.y, z=row.z, tick=tick(row.day, row.time), day=row.day, at=aware(row.at))
                 for row in db.scalars(select(GameEvent).where(GameEvent.world_id == world, GameEvent.x.is_not(None))).all()]
        found += [Mark(kind="player_kill" if row.victim_player else "kill", text=f"{row.player} killed {row.victim_player or row.victim.split(':')[-1].replace('_', ' ')}", player=row.player, team=row.team,
                       dimension=row.dimension, x=row.x, y=row.y, z=row.z, tick=tick(row.day, row.time), day=row.day, at=aware(row.at))
                  for row in db.scalars(select(Kill).where(Kill.world_id == world)).all()]
        photos = db.execute(select(ReelPhoto.id, ReelPhoto.username, ReelPhoto.caption, ReelPhoto.media_type, ReelPhoto.dimension, ReelPhoto.x, ReelPhoto.y, ReelPhoto.z, ReelPhoto.day, ReelPhoto.time,
                                   ReelPhoto.taken_at).where(ReelPhoto.world_id == world, ReelPhoto.x.is_not(None))).all()
        found += [Mark(kind="clip" if media == CLIP else "photo", text=caption or f"A {'clip' if media == CLIP else 'photo'} by {name}", player=name, team=team_of(teams, name), dimension=dimension, x=x, y=y, z=z,
                       tick=tick(day, time), day=day, at=aware(at), photo=id_) for id_, name, caption, media, dimension, x, y, z, day, time, at in photos]
        found += [Mark(kind=row.kind, text=row.text, player=row.player, team=row.team, dimension=row.dimension, x=row.x, y=row.y, z=row.z, tick=tick(row.day, row.time), day=row.day, at=aware(row.at))
                  for row in db.scalars(select(Moment).where(Moment.world_id == world, Moment.kind.in_(["near_miss", "first"]), Moment.x.is_not(None))).all()]
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return Marks(marks=sorted(found, key=lambda mark: mark.at))


@router.get("/photos/{photo_id}", summary="A photo of the record, as a picture", response_class=Response,
            responses={200: {"content": {"image/jpeg": {}, "image/png": {}}, "description": "The photo; for a clip, its first frame."}, 404: {"description": "The record has no such photo."}, **LOCKED})
def photo(photo_id: int, link: GameLink = Depends(reading), db: Session = Depends(session)) -> Response:
    """For whoever may read the record: one of the photos GET /api/game/record/marks lists, whoever's reel
    it is in, as a picture; a clip as its first frame."""
    from .social import ReelPhoto, still

    try:
        row = db.get(ReelPhoto, photo_id)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    if row is None or row.world_id != link.world_id:
        raise HTTPException(status_code=404, detail="The record has no such photo.")
    return still(row)


class MapTeam(BaseModel):
    team: int
    name: str
    colour: str


class HistoryTile(BaseModel):
    id: int = Field(description="Its picture is GET /api/game/record/maps/{id}.")
    team: int
    player: str
    dimension: str
    x: int = Field(description="The tile's place west to east: it covers blocks x*512 to x*512+511.")
    z: int = Field(description="The tile's place north to south.")
    day: int | None = Field(description="The day of the world this copy is of: the tile as it was when that day ended. Null = what the team's map held before the record began.")


class MapsHistory(BaseModel):
    tile_blocks: int = Field(description="How many blocks a tile is across: 512.")
    teams: list[MapTeam]
    tiles: list[HistoryTile] = Field(description="Every copy kept, oldest first: to draw a team's map as it was on a day, take for each player and place the last copy of that day or before.")


@router.get("/maps", response_model=MapsHistory, summary="How each team's map grew, day by day", responses=LOCKED)
def maps(link: GameLink = Depends(reading), db: Session = Depends(session)) -> MapsHistory:
    """For whoever may read the record: every copy kept of the tiles the players brought their teams' day
    maps, one for each day of the world a tile changed on, with whose it is. The pictures are fetched one by
    one. Laid over one another by day they show each team's map growing, and who explored when."""
    try:
        rows = db.execute(select(MapHistory.id, MapHistory.team, MapHistory.username, MapHistory.dimension, MapHistory.x, MapHistory.z, MapHistory.day)
                          .where(MapHistory.world_id == link.world_id).order_by(MapHistory.id)).all()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    teams = [MapTeam(team=team["team"], name=team["name"], colour=team["colour"]) for team in (json.loads(link.roster) if link.roster else []) if team["team"] > 0]
    return MapsHistory(tile_blocks=512, teams=teams, tiles=[HistoryTile(id=id_, team=team, player=player, dimension=dimension, x=x, z=z, day=day) for id_, team, player, dimension, x, z, day in rows])


@router.get("/maps/{tile_id}", summary="One copy of a tile of a team's map, as a picture", response_class=Response,
            responses={200: {"content": {"image/png": {}}, "description": "The tile, a PNG picture 512 pixels square: a pixel a block."}, 404: {"description": "The record has no such tile."}, **LOCKED})
def map_tile(tile_id: int, link: GameLink = Depends(reading), db: Session = Depends(session)) -> Response:
    """For whoever may read the record: one copy of a tile as the PNG picture its player's game drew, clear
    wherever the player had not been. The copy of the day the world is on changes until that day ends."""
    try:
        row = db.get(MapHistory, tile_id)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    if row is None or row.world_id != link.world_id:
        raise HTTPException(status_code=404, detail="The record has no such tile.")
    return Response(content=row.png, media_type="image/png", headers={"Cache-Control": "private, max-age=60"})


# ---------------------------------------------------------------- moments, habits, politics, social

NEAR = 50  # blocks: two players this close, in one dimension at one moment, were together
DEPTH = 16  # blocks of height to a step of the depth profile


class MomentOut(BaseModel):
    kind: str = Field(description='"death" (in detail), "return" (back where they died), "near_miss" or "first".')
    text: str
    player: str
    team: int | None
    dimension: str | None
    x: int | None
    y: int | None
    z: int | None
    tick: int | None = Field(description="The moment of the world: ticks since the morning of day 1.")
    day: int | None
    at: datetime
    data: dict = Field(description='What else the game said. A death: "cause" (the kind of damage), "killer" (what or who, or null), "items" (how many items they carried) and "levels" (their experience levels); and, once they have been back within 30 minutes, "return_ticks" (how long that took). A near miss: "health", "cause". A first: "what" (an advancement\'s id, or "jetpack") and "title".')


class Moments(BaseModel):
    moments: list[MomentOut] = Field(description="Deaths in detail, near misses and firsts, oldest first. A return is not listed by itself: it is its death's \"return_ticks\".")


@router.get("/moments", response_model=Moments, summary="Deaths in detail, near misses and firsts", responses=LOCKED)
def moments(link: GameLink = Depends(reading), db: Session = Depends(session)) -> Moments:
    """For whoever may read the record: every death with what caused it, who or what killed, what the player
    carried and how long they took to get back to the spot; every time a player was down to a heart or less
    and lived; and every first: each advancement a player earned, and their first jetpack flight. Since mod
    2.71.0."""
    try:
        rows = db.scalars(select(Moment).where(Moment.world_id == link.world_id).order_by(Moment.id)).all()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    returns = {}
    for row in rows:
        if row.kind == "return":
            data = json.loads(row.data) if row.data else {}
            returns[data.get("death")] = data.get("ticks")
    found = []
    for row in rows:
        if row.kind == "return":
            continue
        data = json.loads(row.data) if row.data else {}
        if row.kind == "death" and row.key in returns:
            data["return_ticks"] = returns[row.key]
        found.append(MomentOut(kind=row.kind, text=row.text, player=row.player, team=row.team, dimension=row.dimension, x=row.x, y=row.y, z=row.z, tick=tick(row.day, row.time), day=row.day, at=aware(row.at), data=data))
    return Moments(moments=found)


class Habit(BaseModel):
    player: str
    team: int | None
    seconds: int = Field(description="How long the record has them for: fifteen seconds for every position kept.")
    dimensions: dict[str, int] = Field(description="Seconds in each dimension.")
    biomes: dict[str, int] = Field(description="Seconds in each biome, where the game said which (mod 2.71.0).")
    depth: dict[str, int] = Field(description="Seconds at each height in the overworld, by the foot of a step of 16 blocks: \"-64\" is y -64 to -49.")


class Pair(BaseModel):
    a: str
    b: str
    same_team: bool
    seconds: int = Field(description="How long the two were within 50 blocks of each other, in one dimension.")


class Habits(BaseModel):
    players: list[Habit]
    together: list[Pair] = Field(description="Every two players who were ever together, the longest first.")


@router.get("/habits", response_model=Habits, summary="Where each player spent their time, and with whom", responses=LOCKED)
def habits(link: GameLink = Depends(reading), db: Session = Depends(session)) -> Habits:
    """For whoever may read the record, worked out from the positions kept every fifteen seconds: how long
    each player spent in each dimension and biome and at each height, and how long each two players were
    within 50 blocks of each other."""
    try:
        rows = db.execute(select(PositionSample.player, PositionSample.team, PositionSample.dimension, PositionSample.x, PositionSample.y, PositionSample.z, PositionSample.biome, PositionSample.at)
                          .where(PositionSample.world_id == link.world_id).order_by(PositionSample.at, PositionSample.id)).all()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    each = int(POSITIONS_EVERY.total_seconds())
    found: dict[str, Habit] = {}
    pairs: dict[tuple[str, str], int] = {}
    teams: dict[str, int | None] = {}
    moment: list = []
    at_now = None

    def close() -> None:
        for index, (one, dimension, x, y, z) in enumerate(moment):
            for other, other_dimension, ox, oy, oz in moment[index + 1:]:
                if dimension == other_dimension and (x - ox) ** 2 + (y - oy) ** 2 + (z - oz) ** 2 <= NEAR * NEAR:
                    key = tuple(sorted((one, other)))
                    pairs[key] = pairs.get(key, 0) + each

    for player, team, dimension, x, y, z, biome, at in rows:
        habit = found.setdefault(player, Habit(player=player, team=team, seconds=0, dimensions={}, biomes={}, depth={}))
        habit.team = teams[player] = team
        habit.seconds += each
        habit.dimensions[dimension] = habit.dimensions.get(dimension, 0) + each
        if biome:
            habit.biomes[biome] = habit.biomes.get(biome, 0) + each
        if dimension.endswith("overworld"):
            step = str(y // DEPTH * DEPTH)
            habit.depth[step] = habit.depth.get(step, 0) + each
        if at != at_now:
            close()
            moment, at_now = [], at
        moment.append((player, dimension, x, y, z))
    close()
    together = [Pair(a=a, b=b, same_team=teams.get(a) is not None and teams.get(a) == teams.get(b), seconds=seconds) for (a, b), seconds in pairs.items()]
    return Habits(players=list(found.values()), together=sorted(together, key=lambda pair: -pair.seconds))


class Stance(BaseModel):
    tick: int | None
    day: int | None
    team: int | None
    kind: str = Field(description='"alliance" (a team joined or left one), "defeat" (a team out of the game, or back in) or "declaration" (one that was made).')
    text: str


class Vote(BaseModel):
    id: int
    team: int
    text: str
    proposed_by: str
    status: str = Field(description='"voting", "made" or "failed".')
    day: int | None
    yes: list[str] = Field(description="Who voted for it.")
    no: list[str] = Field(description="Who voted against it.")


class Politics(BaseModel):
    timeline: list[Stance] = Field(description="Every change of alliance, every team put out or let back in, and every declaration made, oldest first.")
    declarations: list[Vote] = Field(description="Every declaration any team put to a vote, made or not, with how each player voted.")


@router.get("/politics", response_model=Politics, summary="Alliances through the game, and how every declaration was voted on", responses=LOCKED)
def politics(link: GameLink = Depends(reading), db: Session = Depends(session)) -> Politics:
    """For whoever may read the record: the alliances as they were made and left, the teams put out of the
    game, and every team's declarations, the ones that failed too, with who voted which way. While the game
    is on a team sees only its own votes; here every team's are shown."""
    from .events import Declaration, DeclarationVote, GameEvent

    try:
        events = db.scalars(select(GameEvent).where(GameEvent.world_id == link.world_id, GameEvent.kind.in_(["alliance", "defeat", "declaration"])).order_by(GameEvent.id)).all()
        declared = db.scalars(select(Declaration).where(Declaration.world_id == link.world_id).order_by(Declaration.id)).all()
        votes = db.scalars(select(DeclarationVote).where(DeclarationVote.declaration_id.in_([row.id for row in declared]))).all() if declared else []
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return Politics(timeline=[Stance(tick=tick(row.day, row.time), day=row.day, team=row.team, kind=row.kind, text=row.text) for row in events],
                    declarations=[Vote(id=row.id, team=row.team, text=row.text, proposed_by=row.proposed_by, status=row.status, day=row.day,
                                       yes=sorted(vote.player for vote in votes if vote.declaration_id == row.id and vote.yes),
                                       no=sorted(vote.player for vote in votes if vote.declaration_id == row.id and not vote.yes)) for row in declared])


class Snapper(BaseModel):
    player: str
    team: int | None
    photos: int
    clips: int
    selfies: int
    filter: str | None = Field(description="The filter they used most, or null where they took nothing.")
    posts: int
    reactions_given: int
    reactions_received: int
    comments: int
    appearances: int = Field(description="How many photos and clips of other players they are in, as the game worked out from where the camera looked (mod 2.71.0).")


class Liked(BaseModel):
    post: int
    photo: int | None = Field(description="The photo's number in the record (GET /api/game/record/photos/{id}); null for a post of words, or one taken down.")
    player: str
    caption: str
    reactions: int
    comments: int
    day: int | None


class SocialStats(BaseModel):
    players: list[Snapper]
    liked: list[Liked] = Field(description="The ten posts with the most reactions, the most first.")


@router.get("/social", response_model=SocialStats, summary="Who photographed, posted and reacted the most", responses=LOCKED)
def social(link: GameLink = Depends(reading), db: Session = Depends(session)) -> SocialStats:
    """For whoever may read the record: for each player the photos, clips and selfies they took, the filter
    they liked best, their posts, the reactions they gave and were given, and how often they are in someone
    else's photo; and the posts with the most reactions."""
    from .social import CLIP, ReelPhoto, SocialComment, SocialPost, SocialReaction

    try:
        world = link.world_id
        photos = db.execute(select(ReelPhoto.id, ReelPhoto.username, ReelPhoto.media_type, ReelPhoto.selfie, ReelPhoto.filter, ReelPhoto.in_frame, ReelPhoto.caption).where(ReelPhoto.world_id == world)).all()
        posts = db.scalars(select(SocialPost).where(SocialPost.world_id == world)).all()
        ids = [post.id for post in posts]
        reactions = db.scalars(select(SocialReaction).where(SocialReaction.post_id.in_(ids))).all() if ids else []
        comments = db.scalars(select(SocialComment).where(SocialComment.post_id.in_(ids))).all() if ids else []
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    teams = json.loads(link.roster) if link.roster else []
    found: dict[str, Snapper] = {}
    filters: dict[str, dict[str, int]] = {}

    def of(name: str) -> Snapper:
        return found.setdefault(name.lower(), Snapper(player=name, team=team_of(teams, name), photos=0, clips=0, selfies=0, filter=None, posts=0, reactions_given=0, reactions_received=0, comments=0, appearances=0))

    captions = {}
    for id_, name, media, selfie, filter_, in_frame, caption in photos:
        one = of(name)
        one.clips += media == CLIP
        one.photos += media != CLIP
        one.selfies += bool(selfie)
        used = filters.setdefault(name.lower(), {})
        used[filter_] = used.get(filter_, 0) + 1
        captions[id_] = caption
        for seen in (in_frame or "").split(","):
            if seen and seen.lower() != name.lower():
                of(seen).appearances += 1
    for name, used in filters.items():
        found[name].filter = max(used, key=used.get)
    author = {post.id: post.username for post in posts}
    got: dict[int, int] = {}
    said: dict[int, int] = {}
    for post in posts:
        of(post.username).posts += 1
    for reaction in reactions:
        of(reaction.player).reactions_given += 1
        of(author[reaction.post_id]).reactions_received += 1
        got[reaction.post_id] = got.get(reaction.post_id, 0) + 1
    for comment in comments:
        of(comment.username).comments += 1
        said[comment.post_id] = said.get(comment.post_id, 0) + 1
    best = sorted((post for post in posts if got.get(post.id)), key=lambda post: -got[post.id])[:10]
    return SocialStats(players=sorted(found.values(), key=lambda one: one.player.lower()),
                       liked=[Liked(post=post.id, photo=post.photo_id, player=post.username, caption=captions.get(post.photo_id) or post.title or "", reactions=got[post.id], comments=said.get(post.id, 0), day=post.day) for post in best])
