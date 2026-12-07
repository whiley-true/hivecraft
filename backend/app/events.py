"""Events: what has happened in the game, for everyone; and a team's declarations, which join them.

The timeline (GameEvent) is the same for every team, but for who died and who killed them, and says nothing of where anything is. Each event has
the day of the world and the time of that day it happened at, as the game's clock had them in the heartbeat
that brought it: the page shows those, not the time on anyone's wall. It is written from three places:

  the game   says what only it sees, with its heartbeats ("events", mod 2.50.0): a player's death, a boss
             killed, the first of a team to reach the Nether or the End, a lunar event. Each has an id, and
             some a "once": the app keeps an id, and a once, only the first time
  the app    sees the rest for itself in what one heartbeat says and the last did not (noticed): the game
             beginning (its players are first let go), a hive founded, a module fitted (not which), a team joining or leaving an alliance, a team put out of
             the game or let back in, a team renamed, the mobs' difficulty reaching a new whole number
  a team     declares something: a line of its own, to everyone

A death is kept once, with who died and, where a player killed them, who that was (killer_of). Players
see the names of their own team alone in the game, so the timeline names nobody across teams (seen): to
everyone a death is "A Player died", and one at a player's hands "A Player died at the hands of another
Player"; a team's own timeline (?team=) names who died to that team, and who killed to the killer's team,
and never the other. The host is told both, each in its own team's timeline.

A declaration is put to a vote by anyone on a team, one at a time for a team, and is made once two thirds of
the team's players have voted for it; whoever puts it up has voted for it. It fails once that many can no
longer be reached, or after a day. The votes that count are those of the players the game has on the team
now.

Notices are what waits for whoever is logged in, for the small window at the foot of the app: a declaration
of their team's they have not voted on, and for a team's leader an alliance another team has offered.

The Events page's stats are the bests among the players the game has told of (scores.PlayerStat).
"""

import json
import re
from datetime import datetime, timedelta

from fastapi import APIRouter, Depends, HTTPException, Query
from pydantic import BaseModel, Field
from sqlalchemy import Boolean, DateTime, ForeignKey, Integer, String, func, or_, select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, signed_in
from .db import Base, aware, now, session
from .game import GameLink, link_of
from .scores import PlayerStat
from .setup import GameSetup, known

router = APIRouter(prefix="/api/game", tags=["events"])

VOTE_LASTS = timedelta(hours=24)
LONGEST = 200  # letters in a declaration
DOWN = {401: {"description": "Nobody is logged in."}, 503: {"description": "The database is not answering."}}
TICKS_A_SECOND = 20
BEGINS_WITHIN = 60 * TICKS_A_SECOND  # a world first heard from this early in its play is at its beginning


class GameEvent(Base):
    __tablename__ = "game_event"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    key: Mapped[str | None] = mapped_column(String(100), index=True)  # what makes it the only one of its kind in its world; null = nothing does
    kind: Mapped[str] = mapped_column(String(20))
    text: Mapped[str] = mapped_column(String(400))
    team: Mapped[int | None] = mapped_column(Integer)  # the team it is about, where the app knows
    player: Mapped[str | None] = mapped_column(String(40))  # the player it is about: for a death, who died
    killer: Mapped[str | None] = mapped_column(String(40))  # a death at a player's hands: who killed them
    killer_team: Mapped[int | None] = mapped_column(Integer)  # and the team that player was on
    day: Mapped[int | None] = mapped_column(Integer)  # the day of the world it happened on
    time: Mapped[int | None] = mapped_column(Integer)  # and the ticks into that day
    at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    # where it happened, where the game said: for the game's record (record.py), never for the timeline
    dimension: Mapped[str | None] = mapped_column(String(80))
    x: Mapped[int | None] = mapped_column(Integer)
    y: Mapped[int | None] = mapped_column(Integer)
    z: Mapped[int | None] = mapped_column(Integer)


class Declaration(Base):
    __tablename__ = "declaration"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    team: Mapped[int] = mapped_column(Integer)
    text: Mapped[str] = mapped_column(String(LONGEST))
    proposed_by: Mapped[str] = mapped_column(String(16))
    proposed_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    day: Mapped[int | None] = mapped_column(Integer)  # the day of the world it was put up on, which it counts for; null = the game had sent no time
    status: Mapped[str] = mapped_column(String(10))  # "voting", "made" or "failed"
    settled_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


class DeclarationVote(Base):
    __tablename__ = "declaration_vote"

    declaration_id: Mapped[int] = mapped_column(ForeignKey("declaration.id", ondelete="CASCADE"), primary_key=True)
    player: Mapped[str] = mapped_column(String(16), primary_key=True)  # their name in lower case
    yes: Mapped[bool] = mapped_column(Boolean)


class Told(BaseModel):
    """An event as a heartbeat says it (mod/…/world/GameEvents.java)."""

    id: str = Field(min_length=1, max_length=40, description="The event's own id, made by the game: the app takes one only once.")
    kind: str = Field(max_length=20, description='"death", "boss", "travel" or "lunar".')
    text: str = Field(min_length=1, max_length=300, description="The line to show.")
    player: str | None = Field(default=None, max_length=40, description="The Minecraft name of the player it is about.")
    killer: str | None = Field(default=None, max_length=40, description="A death at a player's hands: the Minecraft name of the player who killed them. Where the game leaves it out, the app finds it in the heartbeat's kills, or in the line.")
    once: str | None = Field(default=None, max_length=60, description='Where only the first of its kind is kept: what kind that is ("travel:the_nether:1").')
    place: dict | None = Field(default=None, description='Where it happened: "dimension", "x", "y", "z". Kept for the game\'s record; the timeline does not show it.')


class Event(BaseModel):
    id: int
    kind: str = Field(description='"death", "kill" (a death at the hands of another player), "boss", "travel", "lunar" (from the game); "start", "hive", "module", "alliance", "defeat", "difficulty", "rename" (a team has a new name) (seen by the app); "declaration" (a team\'s).')
    text: str = Field(description='The line to show. A death or a kill names only whom whoever asks may know: "A Player died", "A Player died at the hands of another Player", "Alex was killed by a player of another team", "Blaze killed a player of another team".')
    team: int | None = Field(description="The number of the team it is about, where the app knows. Null for a death or a kill that names nobody.")
    player: str | None = Field(description="The Minecraft name of the player it is about: for a death who died, for a kill told to the killer's team who killed. Null where the line names nobody.")
    day: int | None = Field(description="The day of the world it happened on; null where the game had sent no clock.")
    time: int | None = Field(description="Ticks into that day, 0 to 23999: 0 is six in the morning, 6000 noon, 18000 midnight.")
    at: datetime = Field(description="When the app heard of it, by the clock on the wall.")


class Events(BaseModel):
    events: list[Event] = Field(description="The newest first.")
    more: bool = Field(description="Whether there are older ones: ask again with before = the last id here.")


class Record(BaseModel):
    id: str = Field(description='"mob_kills", "player_kills", "deaths", "xp" (experience earned), "life" (the longest anyone has lived without dying).')
    name: str = Field(description="What it is the most of, to show.")
    player: str | None = Field(description="Who holds it; null while nobody has any.")
    team: int | None = Field(description="Their team's number; null on none.")
    value: int = Field(description='How many: for "life", seconds of the game running.')


class PlayerLine(BaseModel):
    name: str
    team: int | None = Field(description="The number of the team the game has them on; null on none.")
    xp: int = Field(description="The experience points they have earned: what counts for their team's score.")
    mob_kills: int
    player_kills: int
    deaths: int
    longest_life: int = Field(description="The longest they have lived without dying, in seconds of the game running.")


class Stats(BaseModel):
    records: list[Record]
    players: list[PlayerLine] = Field(description="Everyone the game has told of, by name.")


class Proposed(BaseModel):
    text: str = Field(min_length=1, max_length=LONGEST, description="What the team declares, in a line.")


class Vote(BaseModel):
    yes: bool = Field(description="True to vote for it, false against.")


class DeclarationOut(BaseModel):
    id: int
    team: int
    team_name: str
    text: str
    proposed_by: str
    proposed_at: datetime
    status: str = Field(description='"voting", "made" (it is on the timeline) or "failed".')
    yes: int = Field(description="Votes for it, of players on the team now.")
    no: int = Field(description="Votes against it.")
    voters: int = Field(description="How many players the team has now.")
    needed: int = Field(description="The votes for it that make it: two thirds of the team, rounded up.")
    my_vote: bool | None = Field(description="How whoever asks has voted; null = not yet, or they have no vote.")
    ends_at: datetime = Field(description="When it fails if it has not been made by then.")


class Declarations(BaseModel):
    team: int | None = Field(description="The number of the team whoever asks may propose and vote for; null = none (the host, a spectator, a player on no team or a team that is out).")
    declarations: list[DeclarationOut] = Field(description="Their team's, for the host every team's: the ones being voted on, then the last ten settled, newest first.")
    daily: int = Field(default=0, description="How many declarations a team may make in a day of the world (the setup's daily_declarations). 0 = any number.")
    left_today: int | None = Field(default=None, description="For a player on a team: how many more their team may put up today. Null where there is no limit, the game has sent no time yet, or whoever asks is on no team.")


class Notice(BaseModel):
    id: str = Field(description='What it is about, the same for as long as it waits: "vote:12", "alliance:1:2".')
    kind: str = Field(description='"vote" (a declaration of your team waits for your vote) or "alliance" (a team has offered the team you lead an alliance).')
    title: str
    text: str
    declaration: int | None = Field(default=None, description="For a vote: the declaration's id (POST /api/game/declarations/{id}/vote).")
    team: int | None = Field(default=None, description="For an alliance: your team's number.")
    other: int | None = Field(default=None, description="For an alliance: the number of the team that offered it. Accept with POST /api/game/teams/{team}/alliance/offers, refuse with DELETE /api/game/teams/{team}/alliance/offers/from/{other}.")


class Notices(BaseModel):
    notices: list[Notice]


# --- writing the timeline ---

def note(db: Session, world_id: str, kind: str, text: str, *, key: str | None = None, team: int | None = None, player: str | None = None, day: int | None = None, time: int | None = None, place=None,
         killer: str | None = None, killer_team: int | None = None) -> bool:
    """Writes an event down, unless one with this key is there already."""
    if key is not None and db.scalar(select(GameEvent.id).where(GameEvent.world_id == world_id, GameEvent.key == key).limit(1)) is not None:
        return False
    where = {"dimension": place.dimension, "x": place.x, "y": place.y, "z": place.z} if place is not None else {}
    db.add(GameEvent(world_id=world_id, key=key, kind=kind, text=text[:400], team=team, player=player, killer=killer, killer_team=killer_team, day=day, time=time, at=now(), **where))
    db.flush()
    return True


def team_named(teams: list[dict], name: str | None) -> int | None:
    for team in teams:
        if name and any(player["name"].lower() == name.lower() for player in team["players"]):
            return team["team"]
    return None


def killer_of(one: Told, kills: list[dict], teams: list[dict]) -> str | None:
    """The player at whose hands a death was, or None: as the game says ("killer"), else the one a kill of
    the same heartbeat names for who died ("kills": "player" killed "victim_player"), else another player
    of the game whom the line names ("Alex was slain by Blaze")."""
    if one.kind != "death" or not one.player:
        return None
    if one.killer:
        return one.killer if one.killer.lower() != one.player.lower() else None
    for kill in kills:
        if isinstance(kill, dict) and kill.get("victim_player") == one.player and isinstance(kill.get("player"), str) and 0 < len(kill["player"]) <= 40:
            return kill["player"]
    names = [player["name"] for team in teams for player in team["players"] if player["name"].lower() != one.player.lower()]
    return next((name for name in names if re.search(rf"(?<!\w){re.escape(name)}(?!\w)", one.text)), None)


def take(db: Session, world_id: str, told: list[Told], teams: list[dict], day: int | None, time: int | None = None, kills: list[dict] | None = None) -> None:
    """Keeps the events a heartbeat carries, each once; a death with who killed, where a player did."""
    from .record import place_of  # record.py is built beside this module

    for one in told:
        killer = killer_of(one, kills or [], teams)
        note(db, world_id, one.kind, one.text, key=f"once:{one.once}" if one.once else f"game:{one.id}", team=team_named(teams, one.player), player=one.player, day=day, time=time,
             place=place_of(one.place) if one.place else None, killer=killer, killer_team=team_named(teams, killer))


def seen(row: GameEvent, view: int | None, mine: int | None, host: bool) -> Event:
    """An event as whoever asks is told it. All but a death are the same for everyone. A death names
    nobody, and no team, but in a team's own timeline ("view") and to that team's players ("mine") or the
    host: there the team of whoever died is told who died, and the team of whoever killed who killed.
    What a team shares of itself by diplomacy or intel is to be told here later."""
    kind, text, team, player = row.kind, row.text, row.team, row.player
    if row.kind == "death":
        knows = view is not None and (host or view == mine)
        pvp = row.killer is not None
        kind = "kill" if pvp else "death"
        if knows and view == row.team:
            text = row.text if not pvp else f"{row.player} was killed by {row.killer}" if row.killer_team == row.team else f"{row.player} was killed by a player of another team"
        elif knows and pvp and view == row.killer_team:
            text, team, player = f"{row.killer} killed a player of another team", row.killer_team, row.killer
        else:
            text, team, player = "A Player died at the hands of another Player" if pvp else "A Player died", None, None
    return Event(id=row.id, kind=kind, text=text, team=team, player=player, day=row.day, time=row.time, at=aware(row.at))


def ordinal(count: int) -> str:
    return f"{count}{'th' if 10 <= count % 100 <= 20 else {1: 'st', 2: 'nd', 3: 'rd'}.get(count % 10, 'th')}"


def noticed(db: Session, world_id: str, before: dict, after: dict, day: int | None, time: int | None = None) -> None:
    """Writes down what changed between two heartbeats: before and after each hold "teams", "holdings" and "clock"
    as the game sent them (None where it sent none). Nothing is written where there is no before to compare with,
    but the game's beginning: its players are first let go (the clock's played_ticks begins to count), which a
    world met in its first minute of play is taken to be at."""
    stamp = {"day": day, "time": time}
    played, played_before = (after.get("clock") or {}).get("played_ticks"), (before.get("clock") or {}).get("played_ticks")
    if played is not None and ((before.get("clock") is not None and played_before is None) or played < BEGINS_WITHIN):
        note(db, world_id, "start", "The game begins", key="start", **stamp)
    names = {team["team"]: team["name"] for team in after.get("teams") or []}
    old_teams = {team["team"]: team for team in before.get("teams") or []}
    for team in after.get("teams") or []:
        was = old_teams.get(team["team"])
        if was is None or team["team"] == 0:
            continue
        if team["name"] != was["name"]:  # whoever renamed it, in the app or in the game: written once, as the name changes
            note(db, world_id, "rename", f'{was["name"]} are now called {team["name"]}', team=team["team"], **stamp)
        if team.get("alliance") != was.get("alliance"):
            if was.get("alliance"):
                note(db, world_id, "alliance", f'{team["name"]} left the alliance {was["alliance"]}', team=team["team"], **stamp)
            if team.get("alliance"):
                note(db, world_id, "alliance", f'{team["name"]} joined the alliance {team["alliance"]}', team=team["team"], **stamp)
        if bool(team.get("defeated")) != bool(was.get("defeated")):
            note(db, world_id, "defeat", f'{team["name"]} {"are out of the game" if team.get("defeated") else "are back in the game"}', team=team["team"], **stamp)
    old_held = {held["team"]: held for held in before.get("holdings") or []}
    for held in after.get("holdings") or []:
        was, name = old_held.get(held["team"]), names.get(held["team"])
        if was is None or name is None:
            continue
        if held["hive"].get("founded") and not was["hive"].get("founded"):
            note(db, world_id, "hive", f"{name} founded their hive", key=f'hive:{held["team"]}', team=held["team"], **stamp)
        for count in range(len(was["hive"].get("modules") or []) + 1, len(held["hive"].get("modules") or []) + 1):
            note(db, world_id, "module", f"{name} fitted their {ordinal(count)} module", key=f'module:{held["team"]}:{count}', team=held["team"], **stamp)
    old, new = (before.get("clock") or {}).get("difficulty"), (after.get("clock") or {}).get("difficulty")
    if old is not None and new is not None and int(new) > int(old):
        note(db, world_id, "difficulty", f"The mobs grow stronger: difficulty {int(new)}", key=f"difficulty:{int(new)}", **stamp)


# --- declarations ---

def needed(voters: int) -> int:
    """Two thirds of a team, rounded up; one of one."""
    return max(1, -(-2 * voters // 3))


def roster(link: GameLink) -> list[dict]:
    return json.loads(link.roster) if link.world_id and link.roster else []


def my_team(teams: list[dict], who: Login) -> dict | None:
    """The team whoever is logged in proposes and votes for: a player's own, while it is in the game."""
    if who.role != "player":
        return None
    for team in teams:
        if team["team"] > 0 and not team.get("defeated") and any(player["name"].lower() == who.username.lower() for player in team["players"]):
            return team
    return None


def counted(db: Session, row: Declaration, teams: list[dict]) -> tuple[int, int, int, dict[str, bool]]:
    """Votes for, votes against, how many players the team has now, and every vote cast by name."""
    team = next((one for one in teams if one["team"] == row.team), None)
    members = {player["name"].lower() for player in team["players"]} if team else set()
    votes = {vote.player: vote.yes for vote in db.scalars(select(DeclarationVote).where(DeclarationVote.declaration_id == row.id)).all()}
    return sum(1 for name, yes in votes.items() if yes and name in members), sum(1 for name, yes in votes.items() if not yes and name in members), len(members), votes


def settle(db: Session, link: GameLink, row: Declaration, teams: list[dict]) -> None:
    """Makes a declaration that has its votes, and fails one that cannot have them any more or is a day old."""
    if row.status != "voting":
        return
    yes, no, voters, _ = counted(db, row, teams)
    if voters and yes >= needed(voters):
        row.status = "made"
        name = next((team["name"] for team in teams if team["team"] == row.team), f"Team {row.team}")
        clock = json.loads(link.clock) if link.clock else {}
        note(db, row.world_id, "declaration", f"{name} declare: “{row.text}”", key=f"declaration:{row.id}", team=row.team, day=clock.get("day"), time=clock.get("time"))
    elif not voters or no > voters - needed(voters) or now() - aware(row.proposed_at) > VOTE_LASTS:
        row.status = "failed"
    else:
        return
    row.settled_at = now()


def shown(db: Session, row: Declaration, teams: list[dict], who: Login) -> DeclarationOut:
    yes, no, voters, votes = counted(db, row, teams)
    name = next((team["name"] for team in teams if team["team"] == row.team), f"Team {row.team}")
    return DeclarationOut(id=row.id, team=row.team, team_name=name, text=row.text, proposed_by=row.proposed_by, proposed_at=aware(row.proposed_at), status=row.status, yes=yes, no=no,
                          voters=voters, needed=needed(voters), my_vote=votes.get(who.username.lower()) if who.role == "player" else None, ends_at=aware(row.proposed_at) + VOTE_LASTS)


def daily(db: Session) -> int:
    """How many declarations a team may make in a day of the world: the submitted setup's
    daily_declarations, or its starting value while none is submitted. 0 = any number."""
    row = db.get(GameSetup, 1)
    return int(known(json.loads(row.submitted) if row is not None and row.submitted else {})["daily_declarations"])


def today(link: GameLink) -> int | None:
    """The day of the world, as the game last said; None while it has sent no time."""
    return (json.loads(link.clock) if link.clock else {}).get("day")


def used_today(db: Session, link: GameLink, team: int) -> int:
    """How many of a team's declarations count for today: the ones put up today that are made or still
    being voted on. One that failed counts for nothing."""
    day = today(link)
    if day is None:
        return 0
    return db.scalar(select(func.count()).select_from(Declaration).where(
        Declaration.world_id == link.world_id, Declaration.team == team, Declaration.day == day, Declaration.status != "failed")) or 0


def voting(db: Session, link: GameLink, teams: list[dict], team: int | None = None) -> list[Declaration]:
    """The declarations being voted on, each settled first where it can be: a team's, or every team's."""
    asked = select(Declaration).where(Declaration.world_id == link.world_id, Declaration.status == "voting")
    rows = db.scalars(asked.where(Declaration.team == team) if team is not None else asked).all()
    for row in rows:
        settle(db, link, row, teams)
    return [row for row in rows if row.status == "voting"]


@router.get("/events", response_model=Events, summary="What has happened in the game", responses=DOWN)
def events(before: int | None = Query(default=None, description="Only events older than the one of this id: for the next page."),
           limit: int = Query(default=50, ge=1, le=200, description="How many at most."),
           team: int | None = Query(default=None, ge=0, description="Only the events about the team of this number: its players' deaths, kills and journeys, its hive, its alliances, its declarations. Its deaths and kills name its players only to that team's own players and the host. Left out: every team's, and the ones about no team."),
           db: Session = Depends(session), who: Login = Depends(signed_in)) -> Events:
    """For anyone logged in, player or host: the timeline of the paired world, the newest first, each event
    with the day and time of the world it happened at. The same for every team, but for the names in a death: the game beginning, deaths, players killed by players, bosses killed, first journeys to the Nether and the End, lunar events, hives founded,
    modules fitted, alliances, teams out of the game, teams renamed, and the teams' own declarations. None says where
    anything is. A death names nobody and no team: "A Player died", or "A Player died at the hands of
    another Player" (kind "kill"). With "team", only what is about that one team, of the same events:
    anyone may ask for any team's, and its own players and the host are told there who of the team died
    (not who killed them, unless one of the team did) and who of the team killed (not whom). Empty while
    no world is paired."""
    try:
        link = link_of(db)
        if not link.world_id:
            return Events(events=[], more=False)
        asked = select(GameEvent).where(GameEvent.world_id == link.world_id)
        if team is not None:
            asked = asked.where(or_(GameEvent.team == team, GameEvent.killer_team == team))
        rows = db.scalars((asked.where(GameEvent.id < before) if before is not None else asked).order_by(GameEvent.id.desc()).limit(limit + 1)).all()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    mine = team_named(roster(link), who.username) if who.role == "player" else None
    return Events(events=[seen(row, team, mine, who.role == "host") for row in rows[:limit]], more=len(rows) > limit)


@router.get("/events/stats", response_model=Stats, summary="The bests among the players", responses=DOWN)
def stats(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Stats:
    """For anyone logged in, player or host: who has the most mob kills, player kills, deaths and experience earned,
    and who has lived longest without dying; and every player's own counts. As the game last said of each
    player (mod 2.50.0): one who is offline keeps what they had. Empty while the game has told of nobody."""
    try:
        link = link_of(db)
        rows = db.scalars(select(PlayerStat).where(PlayerStat.world_id == link.world_id).order_by(PlayerStat.name)).all() if link.world_id else []
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    teams = roster(link)
    on = {player["id"]: team["team"] for team in teams for player in team["players"]}

    def seconds(row: PlayerStat) -> int:
        return max(row.best_life_ticks or 0, row.life_ticks or 0) // TICKS_A_SECOND

    records = []
    for id_, name, value in (("mob_kills", "Most mob kills", lambda row: row.mob_kills), ("player_kills", "Most player kills", lambda row: row.player_kills), ("deaths", "Most deaths", lambda row: row.deaths),
                             ("xp", "Most experience earned", lambda row: row.xp_earned or 0), ("life", "Longest life", seconds)):
        best = max(rows, key=value, default=None)
        held = best is not None and value(best) > 0
        records.append(Record(id=id_, name=name, player=best.name if held else None, team=on.get(best.player_id) if held else None, value=value(best) if held else 0))
    return Stats(records=records, players=[PlayerLine(name=row.name, team=on.get(row.player_id), xp=row.xp_earned or 0, mob_kills=row.mob_kills, player_kills=row.player_kills, deaths=row.deaths, longest_life=seconds(row)) for row in rows])


@router.get("/declarations", response_model=Declarations, summary="A team's declarations and the votes on them", responses=DOWN)
def declarations(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Declarations:
    """For a player: their own team's declarations, the one being voted on first and then the last ten
    that were made or failed, with how the vote stands and how they voted. For the host: every team's, to
    read. A declaration that is made shows on the timeline (GET /api/game/events) for everyone; one that
    is being voted on, or failed, is its team's alone."""
    try:
        link = link_of(db)
        teams = roster(link)
        mine = my_team(teams, who)
        if not link.world_id or (who.role != "host" and mine is None):
            return Declarations(team=None, declarations=[], daily=daily(db))
        team = None if who.role == "host" else mine["team"]
        open_ = voting(db, link, teams, team)
        asked = select(Declaration).where(Declaration.world_id == link.world_id, Declaration.status != "voting")
        settled = db.scalars((asked.where(Declaration.team == team) if team is not None else asked).order_by(Declaration.id.desc()).limit(10)).all()
        limit = daily(db)
        left = max(0, limit - used_today(db, link, mine["team"])) if mine and limit and today(link) is not None else None
        answer = Declarations(team=mine["team"] if mine else None, declarations=[shown(db, row, teams, who) for row in [*sorted(open_, key=lambda row: -row.id), *settled]],
                              daily=limit, left_today=left)
        db.commit()
        return answer
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


CANNOT = DOWN | {403: {"description": "Whoever is logged in is on no team that is in the game: the host, a spectator, a player on none."},
                 409: {"description": "detail says why not: no world is paired, the team already has a declaration being voted on, the team has made all the declarations it may today, or this one is no longer being voted on."}}


@router.post("/declarations", response_model=DeclarationOut, summary="Put a declaration to your team's vote", responses=CANNOT | {422: {"description": "The declaration is empty or longer than 200 letters."}})
def propose(body: Proposed, db: Session = Depends(session), who: Login = Depends(signed_in)) -> DeclarationOut:
    """For any player on a team that is in the game: puts a declaration, a line the team says to everyone, to
    the team's vote. Whoever puts it up has voted for it. It is made, and shows on the timeline, once two
    thirds of the team's players have voted for it (rounded up: 2 of 2, 2 of 3, 3 of 4), so a player alone
    on a team makes theirs at once; it fails once that can no longer be reached, or after a day. A team
    has one being voted on at a time, and may make only so many in a day of the world (the setup's
    daily_declarations, 1 unless the host changed it; 0 = any number): one put up counts for the day of
    the world it was put up on, unless it fails. GET /api/game/declarations says how many are left today.
    Nothing is counted while the game has sent no time (a game older than mod 2.39.0)."""
    try:
        link = link_of(db)
        teams = roster(link)
        mine = my_team(teams, who)
        if not link.world_id:
            raise HTTPException(status_code=409, detail="The app is paired with no world.")
        if mine is None:
            raise HTTPException(status_code=403, detail="Only a player on a team that is in the game makes declarations.")
        text = " ".join(body.text.split())
        if not text:
            raise HTTPException(status_code=422, detail="A declaration says something.")
        if voting(db, link, teams, mine["team"]):
            raise HTTPException(status_code=409, detail="Your team is already voting on a declaration. It can put up another once that one is settled.")
        limit = daily(db)
        if limit and used_today(db, link, mine["team"]) >= limit:
            raise HTTPException(status_code=409, detail=f"Your team has made {'its declaration' if limit == 1 else f'its {limit} declarations'} for today. It can make another on the next day of the world.")
        row = Declaration(world_id=link.world_id, team=mine["team"], text=text, proposed_by=who.username, proposed_at=now(), day=today(link), status="voting")
        db.add(row)
        db.flush()
        db.add(DeclarationVote(declaration_id=row.id, player=who.username.lower(), yes=True))
        db.flush()
        settle(db, link, row, teams)
        answer = shown(db, row, teams, who)
        db.commit()
        return answer
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


@router.post("/declarations/{declaration_id}/vote", response_model=DeclarationOut, summary="Vote on a declaration of your team's", responses=CANNOT | {404: {"description": "Your team has no such declaration."}})
def vote(declaration_id: int, body: Vote, db: Session = Depends(session), who: Login = Depends(signed_in)) -> DeclarationOut:
    """For a player on the team whose declaration it is: votes for it or against it, or changes their vote
    while it is still being voted on. The answer says how the vote stands, and whether this vote made the
    declaration or failed it."""
    try:
        link = link_of(db)
        teams = roster(link)
        mine = my_team(teams, who)
        if mine is None:
            raise HTTPException(status_code=403, detail="Only a player on a team that is in the game votes on its declarations.")
        row = db.get(Declaration, declaration_id)
        if row is None or row.world_id != link.world_id or row.team != mine["team"]:
            raise HTTPException(status_code=404, detail="Your team has no such declaration.")
        settle(db, link, row, teams)
        if row.status != "voting":
            db.commit()
            raise HTTPException(status_code=409, detail="That declaration is no longer being voted on.")
        cast = db.get(DeclarationVote, (row.id, who.username.lower()))
        if cast is None:
            db.add(DeclarationVote(declaration_id=row.id, player=who.username.lower(), yes=body.yes))
        else:
            cast.yes = body.yes
        db.flush()
        settle(db, link, row, teams)
        answer = shown(db, row, teams, who)
        db.commit()
        return answer
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


@router.get("/notices", response_model=Notices, summary="What waits for whoever is logged in", responses=DOWN)
def notices(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Notices:
    """For a player: what waits for them to decide, for the small window at the foot of the app. A
    declaration of their team's they have not voted on; and, for a team's leader in a game whose alliances
    can change, each alliance another team has offered theirs. None for the host, or a player on no team."""
    from .teams import alliances_change, rules_of  # teams.py is built on game.py, as this is

    try:
        link = link_of(db)
        teams = roster(link)
        mine = my_team(teams, who)
        if mine is None:
            return Notices(notices=[])
        found = []
        for row in voting(db, link, teams, mine["team"]):
            yes, _no, voters, votes = counted(db, row, teams)
            if who.username.lower() not in votes:
                found.append(Notice(id=f"vote:{row.id}", kind="vote", title="Your team is voting on a declaration", text=f"{row.proposed_by} proposes: “{row.text}” ({yes} of the {needed(voters)} votes it needs)", declaration=row.id))
        me = next((player for player in mine["players"] if player["name"].lower() == who.username.lower()), None)
        if me is not None and mine.get("leader") == me["id"] and alliances_change(rules_of(db)):
            names = {team["team"]: team["name"] for team in teams}
            for other in mine.get("offers") or []:
                found.append(Notice(id=f'alliance:{mine["team"]}:{other}', kind="alliance", title="An alliance is offered", text=f'{names.get(other, f"Team {other}")} offers {mine["name"]} an alliance.', team=mine["team"], other=other))
        db.commit()
        return Notices(notices=found)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
