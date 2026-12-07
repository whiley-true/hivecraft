"""The link between the app and the one world it serves.

The host has the app make a pairing key on the Set up game page. It is shown once, then and there: the app keeps
only a hash of it, so it cannot be shown again, only replaced. The host types it into the game (the Host
Game screen, or /hivecraft pair on a server). The game then sends a heartbeat every few
seconds with that key and its world's id; the first world to do so is the one the app is paired with, and
from then on any other world is refused. The game runs only while its heartbeat is accepted.

The heartbeat also carries the stamp of the setup the world runs (setup.py). When the host has submitted
another setup since, the answer says so, and the game holds everyone still until the world is restarted:
a world takes the submitted setup each time it starts.

Making a new key replaces the old one and lets go of the world, so the world that was paired is refused
until the host types the new key into it. That is how the app is pointed at another world, and what to do
when a key is lost. An app that has never made a key accepts no game.

A world with teams sends them with each heartbeat: every team of the game and the players on it, as the game
has them. The app keeps the last it was sent (GET /api/game/teams) and lets go of it with the world.
The teams are changed from the app by orders the heartbeat's answer hands the game (teams.py).

The host can freeze the paired world's game from the app and unfreeze it again (PUT /api/game/frozen): the
heartbeat's answer says so, and the game holds everyone still, as it does for anything else it is held for,
until the host flips it back.

GET /api/game and GET /api/game/teams are for anyone logged in to the app; POST /api/game/key and PUT
/api/game/frozen are for the host alone (auth.py).
"""

import hashlib
import json
import secrets
from datetime import datetime, timedelta

from fastapi import APIRouter, Depends, Header, HTTPException, Query
from pydantic import BaseModel, Field
from sqlalchemy import Boolean, DateTime, String, Text, select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, host, signed_in
from . import worldfiles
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
    roster: Mapped[str | None] = mapped_column(Text)  # the teams as the game last sent them, as JSON; null = it never has
    setup_stamp: Mapped[str | None] = mapped_column(String(64))  # the stamp of the setup the game last said it runs
    setup_current: Mapped[bool | None] = mapped_column(Boolean)  # whether that was the submitted setup's, when it was last heard from
    frozen: Mapped[bool | None] = mapped_column(Boolean)  # whether the host has the game frozen from the app; null = not
    holdings: Mapped[str | None] = mapped_column(Text)  # each team's hive and team chest as the game last sent them, as JSON; null = it never has
    claims: Mapped[str | None] = mapped_column(Text)  # each team's claimed chunks as the game last sent them, as JSON; null = it never has
    clock: Mapped[str | None] = mapped_column(Text)  # the world's time and counters as the game last sent them, as JSON; null = it never has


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
    frozen: bool = Field(description="Whether the host has frozen the game from the app (PUT /api/game/frozen): the game holds every player still, and the world's time does not pass, until the host unfreezes it.")
    setup_current: bool = Field(description="Whether the world runs the setup that is submitted in the app, as of its last heartbeat. False = the setup was changed in the app since the world last started: the game holds everyone still until the world is restarted, which takes the new setup. True for a game that sends no stamp.")


class Game(BaseModel):
    has_key: bool = Field(description="Whether a pairing key has been made. The key itself is never given here.")
    world: World | None = Field(description="The world the app is paired with, or null: it has none yet.")


class NewKey(BaseModel):
    pairing_key: str = Field(description="The new pairing key, to type into the game. This is the only time it is given.")


class Pairing(BaseModel):
    paired: bool = Field(description="Whether the app is paired with a world.")
    world_id: str | None = Field(description="The id of the world it is paired with, or null.")
    world_name: str | None = Field(description="The name of the world it is paired with, or null.")


class RosterPlayer(BaseModel):
    id: str = Field(max_length=36, description="The player's Minecraft id (a UUID).")
    name: str = Field(max_length=40, description="Their Minecraft name, as the game last saw it.")


class RosterTeam(BaseModel):
    team: int = Field(ge=0, le=5, description="The team's number: 1 to 5 as the host listed them in the setup, 0 for the team of the defeated.")
    id: str = Field(max_length=36, description="The team's id in the game (a UUID), made from its number: the same from before the team has a player.")
    name: str = Field(max_length=100, description="What the team is called.")
    colour: str = Field(max_length=20, description='Its colour, as the setup names it ("red", "light_purple").')
    hive: bool = Field(description="Whether the team may have a hive.")
    players: list[RosterPlayer] = Field(max_length=200, description="The players on the team, by name.")
    leader: str | None = Field(default=None, max_length=36, description="The id of the player who leads the team: the one who makes and leaves its alliances. Null for a team with no players.")
    alliance: str | None = Field(default=None, max_length=100, description="The name of the alliance the team is in; teams with the same one are allied. Null = it is in none.")
    defeated: bool = Field(default=False, description="Whether the team is out of the game: it takes no player.")
    offers: list[int] = Field(default=[], max_length=5, description="The numbers of the teams that have offered this one an alliance it has not taken up.")


class Roster(BaseModel):
    teams: list[RosterTeam] | None = Field(description="The game's teams, in the order of their numbers, each with its players; null while the game has sent none: no world is paired, or its world has no teams.")


class ChestSlot(BaseModel):
    slot: int = Field(ge=0, lt=54, description="The slot, from 0: nine to a row, the top row first.")
    item: str = Field(max_length=200, description='The item\'s id: "minecraft:iron_ingot".')
    name: str = Field(max_length=200, description="What the game calls it.")
    count: int = Field(ge=1, le=9999, description="How many are in the slot.")


class Chest(BaseModel):
    rows: int = Field(ge=1, le=6, description="How many rows of nine slots a team chest shows.")
    slots: list[ChestSlot] = Field(max_length=54, description="The slots that hold something; the rest are empty.")


class Hive(BaseModel):
    founded: bool = Field(description="Whether the team has woken a HiveMind of its own.")
    modules: list[str] = Field(max_length=40, description='The ids of the modules fitted to it: "rc", "gps".')
    components: list[str] | None = Field(default=None, max_length=4, description='Which of the HiveMind\'s four components the team has made: "power", "computer", "storage", "peripheral". All four once it has a hive. Left out by a game older than mod 2.43.0: nothing is then known of them.')


class Limited(BaseModel):
    kind: str = Field(max_length=40, description='What is limited, as the mod names it: "chest", "projector", "enchanting_table", "brewing_stand", "computer", "turtle", "geo_scanner", "environment_detector"; and, not placed, "trespass_potion" (held by the team) and "pocket_computer" (one to a player: how many of its players have theirs, of how many players).')
    count: int = Field(ge=0, le=100000, description="How many of them the team has placed and are counted against it.")
    limit: int = Field(ge=0, le=100000, description="How many it may have; 0 = any number.")


class Holding(BaseModel):
    team: int = Field(ge=1, le=5, description="The team's number.")
    hive: Hive
    chest: Chest
    limits: list[Limited] | None = Field(default=None, max_length=40, description="Everything a team may have only so many of, with how many it has. Left out by a game older than mod 2.45.0: nothing is then known of them.")


class TeamClaims(BaseModel):
    team: int = Field(ge=1, le=5, description="The team's number.")
    claim_limit: int = Field(ge=0, le=100000, description="How many chunks the team may claim; 0 = the game sets no number.")
    load_limit: int = Field(ge=0, le=100000, description="How many of them it may keep loaded; 0 = the game sets no number.")
    dimensions: dict[str, list[tuple[int, int, int]]] = Field(description='The chunks the team has claimed, by dimension as the map names it ("overworld"): each is [x, z, loaded], the chunk x and z (a chunk is 16 blocks: chunk x covers blocks x*16 to x*16+15) and 1 where the team keeps it loaded, else 0.')


class Clock(BaseModel):
    day: int = Field(ge=1, description="The day of the world, from 1.")
    time: int = Field(ge=0, lt=24000, description="Ticks into that day, 0 to 23999: 0 is six in the morning, 6000 noon, 18000 midnight. A day is 24000 ticks, twenty minutes of the game running.")
    played_ticks: int | None = Field(default=None, ge=0, description="Ticks of the game running since its players were first let go, 20 to a second. Null until they are.")
    forfeit_ticks: int | None = Field(default=None, ge=0, description="Ticks left for a team to found its hive; it stands still at the whole time until the players are let go. Null in a world with no limit.")
    difficulty: float | None = Field(default=None, ge=0, description="The mobs' difficulty, as the pack sets it from the colonies. Null until it has begun.")


class GameClock(Clock):
    game_ticks_left: int | None = Field(description="Ticks left of the game's length, where the submitted setup has a time limit among its ways to win (length_days, counted from when the players were first let go). Null with no time limit, or with no setup submitted.")
    heard_at: datetime = Field(description="When the game last said so: the counters have run on since, while the game runs.")


class ClockNow(BaseModel):
    clock: GameClock | None = Field(description="The world's time and counters; null while the game has sent none: no world is paired, or its game is older than mod 2.39.0.")


class OrderResult(BaseModel):
    id: int = Field(description="The order's number, as a heartbeat's answer gave it.")
    ok: bool = Field(description="Whether the game carried it out.")
    message: str = Field(default="", max_length=500, description="What the game says of it, in a line: what was done, or why not.")


class Heartbeat(BaseModel):
    world_id: str = Field(min_length=8, max_length=64, description="The world's own id.")
    world_name: str = Field(default="", max_length=200, description="The world's name, to show the host.")
    teams: list[RosterTeam] | None = Field(default=None, max_length=6, description="The game's teams and who is on which. Left out by a world with no teams, and what the app has is then kept.")
    holdings: list[Holding] | None = Field(default=None, max_length=5, description="What each team has: its hive with the modules fitted, and what is in its team chest (GET /api/game/teams/{team}/hive and /chest show them, to that team and the host). Left out by a world with no teams or a game older than mod 2.39.0, and what the app has is then kept.")
    clock: Clock | None = Field(default=None, description="The world's time and counters (GET /api/game/clock shows them). Left out by a game older than mod 2.39.0, and what the app has is then kept.")
    claims: list[TeamClaims] | None = Field(default=None, max_length=5, description="The chunks each team has claimed and which of them it keeps loaded (GET /api/game/teams/{team}/claims), from a game of mod 2.66.0 with FTB Chunks. Every team is listed, one with no claims too. Sent when they change and once a minute, not with every heartbeat: left out, what the app has is kept.")
    setup_stamp: str | None = Field(default=None, max_length=64, description="The stamp of the setup the world runs, as GET /api/game/pairing/setup gave it. Left out by a game that keeps none: nothing is then checked.")
    stats: list[dict] | None = Field(default=None, max_length=200, description='What each player who is online has done, for the scores (GET /api/game/scores) and the Events page\'s stats: each with "id" and "name" (the player\'s Minecraft id and name), "xp" (the experience points they hold now), "xp_earned" (the experience they have picked up that counts for the score: not what a spawner\'s mobs dropped; since mod 2.51.0, and 0 from an older game), "mob_kills" (since mod 2.51.0 without a spawner\'s mobs), "player_kills", "deaths" (the game\'s own counts for them in this world) and "life_ticks" (ticks played since they last died). The app keeps the last it heard of each player. Since mod 2.70.0 each also says where the player stands ("place": "dimension", "x", "y", "z", kept every fifteen seconds for the game\'s record and shown to nobody until the game has ended) and, once a minute, the game\'s own statistics for them ("more": numbers, and objects of numbers by block or entity id). Since mod 2.50.0; left out by an older game, and experience and combat then score nothing.')
    events: list[dict] = Field(default=[], max_length=50, description='What has happened that everyone may know, for the timeline (GET /api/game/events): each with "id" (its own, made by the game), "kind" ("death", "boss", "travel", "lunar"), "text" (the line to show), and where they apply "player" (whom it is about), "place" (where it happened: "dimension", "x", "y", "z"; since mod 2.70.0, kept for the game\'s record and not shown on the timeline) and "once" (only the first event with this is kept: "travel:the_nether:1"). The game sends each until a heartbeat carrying it is answered, and the app takes an id once. Since mod 2.50.0.')
    kills: list[dict] = Field(default=[], max_length=200, description='Every mob and player a player has killed, for the game\'s record (record.py): each with "id" (its own, made by the game), "player" (who killed), "victim" (what: "minecraft:zombie", "minecraft:player"), "victim_player" (who, where it was a player) and where: "dimension", "x", "y", "z". The game sends each until a heartbeat carrying it is answered, and the app takes an id once. Shown to nobody until the game has ended. Since mod 2.70.0.')
    moments: list[dict] = Field(default=[], max_length=200, description='What else happened to a player, for the game\'s record (record.py): each with "id" (its own, or what it is the only one of), "kind" ("death": a death in detail, "return": back where they died, "near_miss": down to a heart or less and alive, "first": a first jetpack flight; the game has no advancements since mod 2.73.0, and one an older mod tells is not kept), "player", "text" (a line), "place" ("dimension", "x", "y", "z") and "data" (a death: "cause", "killer", "items", "levels"; a return: "death", "ticks"; a near miss: "health", "cause"; a first: "what", "title"). Sent until a heartbeat carrying it is answered; the app takes an id once. Shown to nobody until the game has ended. Since mod 2.71.0.')
    results: list[OrderResult] = Field(default=[], max_length=200, description="How the orders an earlier answer handed the game went (teams.py). The game sends each until a heartbeat carrying it is answered.")
    waystones: list[dict] | None = Field(default=None, max_length=500, description='Every waystone of the world (the Waystones mod), for the Map page (GET /api/game/waypoints): each with "id" (its own, as Waystones gives it), "name", "dimension" ("minecraft:overworld"), "x", "y", "z", "global" (whether it is a global waystone, which every player has) and "known_by" (the Minecraft names of the players who have found it). A player is shown the global ones and those they or anyone on their team has found. Sent when they change and once a minute, not with every heartbeat: left out, what the app has is kept. One that cannot be read is passed over. No mod sends it yet.')


class Accepted(BaseModel):
    status: str = Field(description='Always "ok": the app is paired with this world, and the game may run.')
    orders: list[dict] = Field(default=[], description='The changes asked for in the app and not yet answered (the routes under /api/game/teams), oldest first. Each has "id" and "kind", and by kind: "move" (player, team, by: "host" or "player"), "spectate" (player), "leader" (team, player), "ally_offer" (team, to), "ally_withdraw" (team, to: the offer the team made that one is taken back), "ally_leave" (team), "ally_set" (team, alliance: a name, or null for none), "defeat" (team), "restore" (team), "rename" (team, name: what the team is called from now on; a game whose mod does not know the order refuses it); and a setting of the world changed in the app (PUT /api/game/settings): "setting" (setting: its id, value: the number it is now, 0 for off). The game carries each out by its own rules and says how it went in "results" of its next heartbeat; one is handed over again until then, so the game carries out an id once.')
    spectators: list[str] = Field(default=[], description="The Minecraft names, in lower case, of the players who said in the app that they will join the game as a spectator (the tick on the login and invite pages). The game puts such a player to watch when they first join, where the setup has room for spectators; one who already has a team is left on it.")
    frozen: bool = Field(default=False, description="Whether the host has the game frozen from the app (PUT /api/game/frozen). True = the game holds every player still, and does not let the world's time pass, until a heartbeat's answer says false again.")
    restart: bool = Field(default=False, description="Whether the game is to restart its world by itself to take the setup: setup_current is false, and the host has App config's restart_on_setup_change on. The game warns its players in chat for half a minute, then stops and starts again. False = it stays held until the host restarts it.")
    map_pull: list[str] = Field(default=[], description="The Minecraft names, in lower case, of the players whose maps are asked for now from the app's Map page (POST /api/game/teams/{team}/map/pull): every player of a team. The game asks each who is online for the tiles of their map that changed, at once. Named in one answer only. Since mod 2.65.0; an older game ignores it.")
    watching: list[str] = Field(default=[], description="The Minecraft names, in lower case, of the players whose View Location window is open in the app (GET /api/game/location). The game says where those players are ten times a second (POST /api/game/locations) until an answer there names nobody. Since mod 2.40.0; every two ticks since 2.41.0, every five before.")
    waypoints: list[dict] = Field(default=[], description='Every waypoint set on the app\'s Map page in this world (the routes under /api/game/waypoints): "id", "name", "rgb" (its colour, as one number), "dimension" (as the map names it: "overworld"), "x", "z", "scope" ("personal", "team" or "global": a global one is every player\'s), "owner" (its maker\'s Minecraft name in lower case), "team" (the team\'s number, or null), "icon" (pin, house, mine, skull, star, flag, portal or chest), "category" (the name of the category it is in, or null) and "hidden_for" (the Minecraft names, in lower case, of the players who have hidden it on the Map page, by itself or with its category: it is not shown in their JourneyMap, on its map or on screen). The game shows each player their own personal ones, their team\'s and the global ones, in their own JourneyMap. Since mod 2.43.0; "global", "icon", "category" and "hidden_for" are not read by a mod yet.')
    deaths: list[dict] = Field(default=[], description='Where players died, for the game to show as waypoints in JourneyMap, as each player has chosen on the Map page (PUT /api/game/waypoints/view): the latest 200 of the world at most, each with "id", "player" (who died), "dimension" (as the game said it), "x", "y", "z", "name" (the label: who died), "name_stamped" (the label with when it was: "Alex (Day 3, 14:20)"), "show_to" (the Minecraft names, in lower case, of the players it is shown to: those on the dead player\'s team who have not hidden it) and "stamped_for" (those of them shown the label with when). One shown to nobody is left out. Not read by a mod yet.')
    waystones_hidden: dict[str, list[str]] = Field(default={}, description='The waystones each player has hidden on the Map page, by Minecraft name in lower case: the ids of the heartbeat\'s "waystones". The game hides those waystones\' waypoints in that player\'s JourneyMap. A player who has hidden none is left out. Not read by a mod yet.')
    record_views: int = Field(default=0, description="How often the host has opened the game's record before the game ended (POST /api/game/record/open). The game tells each player in chat when this has gone up since they were last told, those who were offline when they next join. Since mod 2.70.0.")
    setup_current: bool = Field(description="Whether the stamp sent is that of the setup submitted in the app. False = the setup was changed in the app since this world took it: the game holds every player still, and does not let the world's time pass, until the world is restarted and takes the new setup (GET /api/game/pairing/setup). True where the game sent no stamp, or no setup is submitted.")


def game_of(link: GameLink) -> Game:
    world = None
    if link.world_id:
        heard = aware(link.last_heard_at)
        world = World(id=link.world_id, name=link.world_name or "", paired_at=aware(link.paired_at),
                      last_heard_at=heard, online=now() - heard <= ONLINE_WITHIN, frozen=bool(link.frozen), setup_current=link.setup_current is not False)
    return Game(has_key=link.key_hash is not None, world=world)


@router.get("", response_model=Game, summary="Whether there is a pairing key, and the paired world",
            responses={401: {"description": "Nobody is logged in."}, 503: {"description": "The database is not answering."}})
def game(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Game:
    """For anyone logged in, player or host: whether a pairing key has been made, and the world the app is
    paired with, with whether its game is running now. The key is not given: it is shown once, when it is
    made (POST /api/game/key)."""
    return game_of(link_of(db))


@router.get("/teams", response_model=Roster, summary="The game's teams and who is on which",
            responses={401: {"description": "Nobody is logged in."}, 503: {"description": "The database is not answering."}})
def teams(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Roster:
    """For anyone logged in, player or host: the teams of the paired world and the players on each, as the
    game last sent them with its heartbeat (POST /api/game/heartbeat), each with its leader, its alliance
    and whether it is out of the game. The game decides who is on which team: a change is asked of it
    with the routes under /api/game/teams, and shows here once the game has made it. Null while the game has sent none, and again once the world is let
    go of (a new key, or DELETE /api/game/world)."""
    link = link_of(db)
    return Roster(teams=json.loads(link.roster) if link.roster else None)


@router.get("/clock", response_model=ClockNow, summary="The world's time, and its counters",
            responses={401: {"description": "Nobody is logged in."}, 503: {"description": "The database is not answering."}})
def clock(db: Session = Depends(session), who: Login = Depends(signed_in)) -> ClockNow:
    """For anyone logged in, player or host: the day and time of the paired world, how long its game has
    run, the time left to found a hive (the forfeit) and the mobs' difficulty, as the game last sent them
    with its heartbeat; and the time left of the game's length, where the submitted setup has a time
    limit. All in ticks, 20 to a second of the game running. Null while the game has sent none."""
    from .setup import game_json, known, row_of  # setup.py is built on this module

    link = link_of(db)
    if not link.clock:
        return ClockNow(clock=None)
    said = Clock(**json.loads(link.clock))
    left = None
    row = row_of(db)
    if row is not None and row.submitted:
        wins = game_json(known(json.loads(row.submitted))).get("win_conditions", {})
        if "time_limit" in wins.get("conditions", []) and isinstance(wins.get("length_days"), int):
            left = max(0, wins["length_days"] * 24000 - (said.played_ticks or 0))
    return ClockNow(clock=GameClock(**said.model_dump(), game_ticks_left=left, heard_at=aware(link.last_heard_at)))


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
    link.world_id = link.world_name = link.paired_at = link.last_heard_at = link.roster = link.holdings = link.claims = link.clock = link.setup_stamp = link.setup_current = link.frozen = None
    db.commit()
    return NewKey(pairing_key=key)


@router.delete("/world", response_model=Game, summary="Delete the paired world from the app, with its key",
               responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, 503: {"description": "The database is not answering."}})
def delete_world(files: bool = Query(default=False, description="Also delete the Minecraft world itself: its folder, on this machine, and what the game kept under its name (JourneyMap's map and waypoints, JEI's bookmarks). Only while the world is not running, and only where the app can reach it (GET /api/game/world/files says). It cannot be undone."),
                 db: Session = Depends(session), who: Login = Depends(host)) -> Game:
    """For the host: the app forgets the world it is paired with, and the pairing key with it, so the world
    cannot pair itself again: its game freezes from its next heartbeat. A new key (POST /api/game/key)
    typed into that world pairs it again. The world's own files are left alone unless "files" is true: then
    the world's folder is deleted too, for good, and the app forgets the world only once it is gone. With a
    world among the game's saves go JourneyMap's map and waypoints and JEI's bookmarks for it, which the
    game keeps under the world's name: a new world of that name would open with them otherwise. That
    is refused while the world is running, where the app cannot find the folder, and where the game still
    has it open: nothing is deleted or forgotten then. Needs the host's login."""
    link = link_of(db)
    if files:
        if link.world_id is None:
            raise HTTPException(status_code=409, detail="The app is paired with no world: there are no files to delete.")
        if game_of(link).world.online:
            raise HTTPException(status_code=409, detail="The world is running. Stop it first: its files can only be deleted while it is closed.")
        there = worldfiles.find(link.world_id)
        if there is None:
            raise HTTPException(status_code=409, detail="The app cannot find this world's files on this machine. Nothing was deleted.")
        try:
            worldfiles.delete(there[1], there[0])
        except worldfiles.InUse as problem:
            raise HTTPException(status_code=409, detail="The world's folder is in use: close the game or the server first. Nothing was deleted.") from problem
        except OSError as problem:
            raise HTTPException(status_code=500, detail=f"The world's folder could not be removed completely: what is left of it is beside where it was, with \".hivecraft-deleting\" in its name. ({problem})") from problem
    link.key_hash = link.world_id = link.world_name = link.paired_at = link.last_heard_at = link.roster = link.holdings = link.claims = link.clock = link.setup_stamp = link.setup_current = link.frozen = None
    db.commit()
    return game_of(link)


class Freeze(BaseModel):
    frozen: bool = Field(description="True to freeze the game, false to let it run again.")


class WorldFiles(BaseModel):
    found: bool = Field(description="Whether the app can reach the paired world's own folder on this machine: it holds the mod's data with this world's id.")
    where: str | None = Field(description='Where it is: "saves" (the saves of the game the host plays in) or "server" (the dedicated server\'s folder); null where it was not found.')
    folder: str | None = Field(description="The folder's name; null where it was not found.")
    running: bool = Field(description="Whether the world is running now: its files cannot be deleted while it is.")


@router.get("/world/files", response_model=WorldFiles, summary="Whether the paired world's own files can be deleted from the app",
            responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, 503: {"description": "The database is not answering."}})
def world_files(db: Session = Depends(session), who: Login = Depends(host)) -> WorldFiles:
    """For the host, before deleting a world: whether the app can find the world's folder on the machine it
    runs on (among the game's saves, or the dedicated server's world), and whether the world is running.
    DELETE /api/game/world with files=true deletes the folder with the world. Nothing is changed by
    asking. Needs the host's login."""
    link = link_of(db)
    there = worldfiles.find(link.world_id)
    return WorldFiles(found=there is not None, where=there[0] if there else None, folder=there[1].name if there else None,
                      running=bool(link.world_id) and game_of(link).world.online)


@router.put("/frozen", response_model=Game, summary="Freeze the paired world's game, or unfreeze it",
            responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."},
                       409: {"description": "The app is paired with no world: there is no game to freeze."}, 503: {"description": "The database is not answering."}})
def freeze(body: Freeze, db: Session = Depends(session), who: Login = Depends(host)) -> Game:
    """For the host: freezes the paired world's game, or with false lets it run again. The game is told with
    the answer to its next heartbeat, within five seconds: frozen, it holds every player where they stand
    and the world's time does not pass, with a line above the hotbar saying the host has frozen the game.
    It stays frozen, through restarts of the world too, until the host unfreezes it. Kept with the
    world: a new pairing key, or deleting the world, lets go of it. Needs the host's login."""
    link = link_of(db)
    if link.world_id is None:
        raise HTTPException(status_code=409, detail="The app is paired with no world: there is no game to freeze.")
    link.frozen = body.frozen
    db.commit()
    return game_of(link)


def chronicle(db: Session, link: GameLink, beat: Heartbeat, before: dict) -> None:
    """What a heartbeat means for the scores and the timeline: the players' counts are kept, each team's score
    is written down every five minutes, and what the game says has happened, or the app can see has changed
    since the last heartbeat, joins the events. What a heartbeat says of these that cannot be read is left out."""
    from pydantic import ValidationError

    from . import events, record, scores  # all built on this module

    after = {"teams": json.loads(link.roster) if link.roster else None, "holdings": json.loads(link.holdings) if link.holdings else None, "clock": json.loads(link.clock) if link.clock else None}
    day, time = (after["clock"] or {}).get("day"), (after["clock"] or {}).get("time")
    said, told = [], []
    for one in beat.stats or []:
        try:
            said.append(scores.Said.model_validate(one))
        except ValidationError:
            pass
    for one in beat.events:
        try:
            told.append(events.Told.model_validate(one))
        except ValidationError:
            pass
    scores.take(db, link.world_id, said, beat.stats or [])
    events.take(db, link.world_id, told, after["teams"] or [], day, time, kills=beat.kills)
    events.noticed(db, link.world_id, before, after, day, time)
    if after["teams"]:
        scores.mark(db, link)
    record.take(db, link, beat.stats or [], beat.kills, after["teams"] or [], after["clock"] or {})
    record.take_moments(db, link, beat.moments, after["teams"] or [], after["clock"] or {})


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
    answer, or none, it freezes. A world with teams sends them along, each with its players, and the app
    keeps the last it was sent (GET /api/game/teams); so with what each team has ("holdings") and the world's time and counters ("clock",
    GET /api/game/clock). A game that keeps the stamp of its setup sends that
    too: the answer's "setup_current" is false once the host has submitted a different setup in the app,
    and the game then holds everyone still until the world is restarted with the new one; "restart" says
    whether it is to restart by itself (App config's restart_on_setup_change), and "frozen" whether the
    host has the game frozen from the app (PUT /api/game/frozen). The answer also
    hands the game the changes to its teams asked for in the app ("orders"), and the game says how each
    went with its next heartbeat ("results"): see the routes under /api/game/teams. It names, too, the
    players who said in the app that they will watch ("spectators"), and those whose View Location window is
    open ("watching": the game then says where they are, POST /api/game/locations); and it lists the
    waypoints set on the app's Map page ("waypoints"), which the game shows each player in their own map,
    with where players died ("deaths") and the waystones each player has hidden ("waystones_hidden"); a game
    that knows the world's waystones says them ("waystones") for the Map page.
    It names once the players whose maps the Map page's Refresh asked for ("map_pull": the game asks each
    who is online for their changed tiles; POST /api/game/teams/{team}/map/pull).
    A game of mod 2.66.0 says which chunks each team has claimed and keeps loaded ("claims", when they change
    and once a minute), and takes a leader's claiming from the Map page as orders (POST /api/game/teams/{team}/claims).
    A game of mod 2.50.0 also says what each online player has done ("stats", for the scores) and what has
    happened ("events", for the timeline). A game of mod 2.70.0 says too where each online player stands and
    every kill they make ("kills"), which the app keeps for the game's record (the routes under
    /api/game/record), and is told how often the host has opened that record early ("record_views")."""
    from .setup import submitted_stamp  # setup.py is built on this module
    from .teams import settle, waiting  # and so is teams.py
    from .appconfig import config_of
    from .auth import PlayerAccount
    from .location import watching  # location.py is built on this module
    from .maps import pulls  # and so is maps.py
    from .record import views  # and record.py
    from .waypoints import deaths_listed, keep_waystones, listed, waystones_hidden  # and so is waypoints.py

    if link.world_id is None:
        link.world_id = beat.world_id
        link.paired_at = now()
    elif link.world_id != beat.world_id:
        raise HTTPException(status_code=409, detail=f'This app is paired with another world, "{link.world_name}".')
    link.world_name = beat.world_name
    link.last_heard_at = now()
    before = {"teams": json.loads(link.roster) if link.roster else None, "holdings": json.loads(link.holdings) if link.holdings else None, "clock": json.loads(link.clock) if link.clock else None}
    if beat.teams is not None:
        from .maps import follow  # maps.py is built on this module

        teams = [team.model_dump() for team in beat.teams]
        follow(db, link.world_id, json.loads(link.roster) if link.roster else [], teams)  # a player new to a team brings it their map
        link.roster = json.dumps(teams)
    if beat.holdings is not None:
        link.holdings = json.dumps([holding.model_dump() for holding in beat.holdings])
    if beat.claims is not None:
        link.claims = json.dumps([claims.model_dump() for claims in beat.claims])
    if beat.clock is not None:
        link.clock = beat.clock.model_dump_json()
    try:
        wanted = submitted_stamp(db) if beat.setup_stamp else None
        link.setup_stamp = beat.setup_stamp
        link.setup_current = None if beat.setup_stamp is None else wanted is None or wanted == beat.setup_stamp
        settle(db, link.world_id, beat.results)
        chronicle(db, link, beat, before)
        orders = waiting(db, link.world_id)
        spectators = sorted(db.scalars(select(PlayerAccount.key).where(PlayerAccount.spectator.is_(True))).all())
        restart = link.setup_current is False and config_of(db).restart_on_setup_change
        if beat.waystones is not None:
            keep_waystones(db, link.world_id, beat.waystones)
        waypoints = listed(db, link.world_id)
        deaths = deaths_listed(db, link.world_id, json.loads(link.roster) if link.roster else [])
        stones = waystones_hidden(db, link.world_id)
        opened = views(db, link)
        db.commit()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return Accepted(status="ok", setup_current=link.setup_current is not False, frozen=bool(link.frozen), restart=restart, orders=orders, spectators=spectators, watching=watching(), waypoints=waypoints, deaths=deaths, waystones_hidden=stones, map_pull=pulls(), record_views=opened)
