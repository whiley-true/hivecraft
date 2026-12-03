"""A game's setup. It is made here and nowhere else: the game has no setup screens of its own. SECTIONS is
every setting there is, as a form the frontend builds its Set up game page from.

The host fills it in on the Set up game page; it is kept as one row. Whoever holds the pairing key can then
read it as the game's own setup JSON (game_json, which the game keeps in the world): cli.py server-setup
hands it to a dedicated server before its first start, and on a PC the game's Host Game screen fetches it
and creates the world from it.

The settings a host may also change while the world runs are numbers in the mod's Java too
(world/SystemSettings.java): tests/test_setup.py reads that source and fails when the two disagree. Not in
a setup: the pairing key.

GET and PUT /api/game/setup are the host's: they need the host's login (auth.py).
"""

from __future__ import annotations

import json
import re
from dataclasses import dataclass, field as dataclass_field
from datetime import datetime
from typing import Any

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field as Described
from sqlalchemy import DateTime, Text
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, host
from .db import Base
from .game import GameLink, aware, keyed, now, session

router = APIRouter(prefix="/api/game", tags=["game setup"])

MAX_TEAMS = 5
MOST_PEOPLE = 50
MAX_ALLIANCES = 3
RARE_DROP_PERCENT = 5  # fixed in the mod: not a setting
COLOURS = ["red", "blue", "green", "yellow", "light_purple", "aqua", "gold", "white"]
ALLIANCES = ["Alpha", "Bravo", "Charlie"]
BACKUPS_PER_DAY = [1, 2, 3, 4, 6, 8, 12, 24]
CLOCK = [f"{half // 2:02d}:{half % 2 * 30:02d}" for half in range(48)]
PLAYER_NAME = re.compile(r"^[A-Za-z0-9_]{1,16}$")


class GameSetup(Base):
    """The one row: the form's values as JSON text."""

    __tablename__ = "game_setup"

    id: Mapped[int] = mapped_column(primary_key=True)
    choices: Mapped[str] = mapped_column(Text)
    saved_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


# ---------------------------------------------------------------- the form


@dataclass(frozen=True)
class Field:
    """One setting. `path` is where it goes in the game's JSON ("system.team_limits.x"); its last part is its
    id. `when` names another field and the values of it for which this one applies. `off` is the word the
    game writes when a number is 0."""

    path: str
    kind: str  # number, choice, flag, text, names, many
    label: str
    start: Any
    low: float = 0
    high: float = 0
    step: float = 1
    off: str | None = None
    options: dict[str, str] = dataclass_field(default_factory=dict)
    when: tuple[str, tuple] | None = None
    help: str = ""
    before_world: bool = False  # only has an effect before the world is made

    @property
    def id(self) -> str:
        return self.path.rsplit(".", 1)[-1]


def number(path, label, low, high, step, start, **more) -> Field:
    return Field(path, "number", label, start, low, high, step, **more)


def choice(path, label, options: dict[str, str], start, **more) -> Field:
    return Field(path, "choice", label, start, options=options, **more)


def flag(path, label, start, **more) -> Field:
    return Field(path, "flag", label, start, **more)


def when(field_id: str, *values) -> tuple[str, tuple]:
    return (field_id, values)


SECTIONS: list[tuple[str, str, list[Field]]] = [
    ("world", "World", [
        Field("world.world_name", "text", "World name", "HiveCraft"),
        Field("world.seed", "text", "Seed", "", help="Empty for a random one.", before_world=True),
        choice("world.difficulty", "Difficulty", {"easy": "Easy", "normal": "Normal", "hard": "Hard"}, "normal"),
        choice("world.player_start_type", "Players may move", {
            "equal": "Equal: once the world is pregenerated and every named player has been online",
            "any": "Any: once the world is pregenerated"}, "equal"),
        choice("world.spawning", "Spawning", {"teams": "Each team in a zone of its own", "shared": "Everyone together", "random": "Everyone at random"}, "teams", before_world=True),
        number("world.team_spawn_distance", "Team zones apart (blocks)", 500, 10000, 500, 2000, when=when("spawning", "teams"), before_world=True),
        number("system.pregeneration_radius", "Pregenerate around spawn (blocks, 0 = off)", 0, 2048, 128, 512, off="off", before_world=True,
               help="Made before anyone plays; nobody can move until it is done. One square for each team where teams spawn apart."),
        choice("world.player_starting_resources", "Starting resources", {"minimal": "Minimal", "generous": "Generous", "quickstart": "Quickstart"}, "minimal"),
        choice("world.commands", "Commands", {"off": "Off", "online_vote": "By vote of the players online", "player_vote": "By vote of all players"}, "online_vote"),
        number("world.command_vote_percent", "Votes needed for a command (%)", 1, 100, 1, 51, when=when("commands", "online_vote", "player_vote")),
        flag("world.starving_to_death", "Starving can kill", True),
        number("world.insomnia_days", "Days without sleep before phantoms (0 = never)", 0, 20, 1, 5, off="never",
               help="The game never sends phantoms before 3 days: 1 and 2 count as 3."),
        number("world.sleeping_percentage", "Players asleep to skip the night (%)", 1, 100, 1, 50),
        number("world.player_lives", "Player lives (0 = unlimited)", 0, 20, 1, 0, off="unlimited"),
        number("world.team_lives", "Team lives (0 = none)", 0, 100, 1, 0, off="none"),
        choice("world.lives_drain", "Lives are taken", {"team_first": "From the team first", "team_last": "From the team last"}, "team_last"),
        flag("world.buying_lives", "Lives can be bought", False),
        number("world.forfeit_days", "Found a hive within (days, 0 = no limit)", 0, 30, 1, 5, off="off",
               help="A team that has not founded its hive by then forfeits."),
    ]),
    ("teams", "Teams", [
        number("teams.max_players", "Players in the game", 1, MOST_PEOPLE, 1, 8),
        number("teams.max_players_per_team", "Players in one team", 1, MOST_PEOPLE, 1, 4),
        choice("teams.new_players", "A new player joins", {"smallest": "The smallest team", "choose": "A team of their choice", "host": "The team the host picks", "random": "A team at random"}, "smallest"),
        choice("teams.team_switching", "Switching teams", {"off": "Off", "limited": "Limited", "on": "On"}, "off"),
        flag("teams.alliances", "Alliances", False),
        flag("teams.friendly_fire", "Friendly fire", False),
        flag("teams.whitelist", "Whitelist", False),
        Field("teams.whitelisted", "names", "Players allowed", [], when=when("whitelist", True)),
        flag("teams.spectators", "Spectators may join", False),
        number("teams.max_starting_spectators", "Spectators at most", 0, MOST_PEOPLE, 1, 8, when=when("spectators", True)),
        choice("teams.defeated_players", "Players of a defeated team", {"defeated_team": "Go to the Defeated team", "reassign": "Join a team still playing"}, "defeated_team"),
        choice("teams.defeated_players_join", "They join", {"victor": "The team that beat them", "smallest": "The smallest team", "choose": "A team of their choice", "host": "The team the host picks", "random": "A team at random"}, "victor", when=when("defeated_players", "reassign")),
        Field("teams.defeated_team.name", "text", "The Defeated team's name", "Defeated", when=when("defeated_players", "defeated_team")),
        choice("teams.defeated_team.players", "The Defeated team's players", {"spectate": "Watch", "play": "Play on, with no team to win for"}, "spectate", when=when("defeated_players", "defeated_team")),
        number("teams.claimed_chunks_per_team", "Claimed chunks per team", 100, 2000, 100, 2000),
    ]),
    ("win", "Win", [
        Field("win_conditions.conditions", "many", "Ways to win", [], options={
            "time_limit": "Time limit", "regicide": "Regicide", "deathmatch": "Deathmatch", "exodus": "Exodus",
            "score": "Score", "wonder": "Wonder", "capture_the_flag": "Capture the flag"},
            help="More than one can be on. None is a game with no winner."),
        number("win_conditions.length_days", "Game length (days)", 5, 200, 5, 100, when=when("conditions", "time_limit")),
        choice("win_conditions.tiebreak", "Tiebreakers", {"score_population": "Score, then population", "population_score": "Population, then score"}, "score_population", when=when("conditions", "time_limit")),
        choice("win_conditions.stalemate", "A stalemate is", {"sudden_death": "Sudden death", "draw": "A draw"}, "sudden_death", when=when("conditions", "time_limit")),
        flag("win_conditions.allied_victory", "Allied victory", True),
        choice("win_conditions.joint_winners", "Joint winners are settled by", {"score": "Point scoring", "sudden_death": "Sudden death"}, "score", when=when("allied_victory", False)),
        number("win_conditions.sudden_death_grace_minutes", "Sudden death grace period (minutes)", 0, 60, 5, 10, when=when("joint_winners", "sudden_death")),
        choice("win_conditions.after_win", "After a win", {"end": "The game ends", "continue": "Play carries on"}, "continue"),
    ]),
    ("hivecraft", "HiveCraft", [
        number("hivecraft.turtle_fuel_limit", "Turtle fuel limit", 5000, 100000, 5000, 20000),
        number("hivecraft.advanced_turtle_fuel_limit", "Advanced turtle fuel limit", 20000, 500000, 20000, 100000),
        number("hivecraft.computer_disk_kb", "Computer disk space (KB)", 100, 2000, 100, 500),
        number("hivecraft.advanced_computer_disk_kb", "Advanced computer disk space (KB)", 100, 4000, 100, 1000),
        flag("hivecraft.capturable_turtles", "Turtles can be captured", True),
        number("hivecraft.colonies_for_difficulty", "Difficulty rises once this many teams have a colony", 1, MAX_TEAMS, 1, 1),
        number("hivecraft.mob_difficulty_cap", "Mob difficulty cap", 0, 250, 10, 80),
        number("hivecraft.difficulty_per_day", "Difficulty gained per day", 0, 2, 0.1, 0.5),
        number("hivecraft.raid_difficulty", "Raid difficulty (x)", 0.5, 3, 0.1, 1.5),
    ]),
    ("config", "Config", [
        number("system.view_distance", "View distance (chunks)", 4, 24, 1, 10),
        number("system.simulation_distance", "Simulation distance (chunks)", 5, 24, 1, 8),
        number("system.max_hives", "Hives at most", 1, MAX_TEAMS, 1, 1, help="Never fewer than the teams that may have one."),
        number("system.active_chunks_per_team", "Active chunks per team", 25, 500, 25, 125, help="Claimed chunks a team may keep running with nobody near."),
        number("system.max_active_citizens", "Active citizens per colony at most", 25, 500, 25, 250),
        number("system.computer_ms_per_tick", "Computer time per tick (ms)", 1, 50, 1, 10),
        number("system.block_scan_cooldown", "Block scanner cooldown (s)", 1, 10, 0.5, 1),
        number("system.entity_scan_cooldown", "Entity scanner cooldown (s)", 1, 10, 0.5, 1),
        number("system.scan_free_radius", "Scanner free radius (blocks)", 8, 24, 1, 8),
        number("system.scan_max_radius", "Scanner max radius (blocks)", 8, 64, 4, 24),
        number("system.team_limits.computers_per_team", "Computers per team", 5, 200, 5, 50),
        number("system.team_limits.turtles_per_team", "Turtles per team", 5, 200, 5, 50),
        number("system.team_limits.geo_scanners_per_team", "Geo scanners per team (0 = off)", 0, 32, 1, 8, off="off"),
        number("system.team_limits.environment_detectors_per_team", "Environment detectors per team (0 = off)", 0, 32, 1, 8, off="off"),
        number("system.team_limits.geo_scans_per_minute_per_team", "Geo scans per minute per team", 10, 600, 10, 60),
        number("system.team_limits.environment_scans_per_minute_per_team", "Environment scans per minute per team", 10, 600, 10, 60),
        flag("system.team_limits.chunk_loading_turtles", "Chunk-loading turtles", True),
        number("system.team_limits.chunk_loading_turtles_per_team", "Chunk-loading turtles per team", 1, 50, 1, 4, when=when("chunk_loading_turtles", True)),
        choice("system.backups", "Backups", {"off": "Off", "play": "After hours of play", "daily": "At set times each day"}, "play"),
        number("system.backup_hours", "Backup every (hours of play)", 1, 48, 1, 1, when=when("backups", "play")),
        choice("system.backups_per_day", "Backups a day", {str(n): str(n) for n in BACKUPS_PER_DAY}, "1", when=when("backups", "daily")),
        choice("system.backup_at", "First backup at", {time: time for time in CLOCK}, "04:00", when=when("backups", "daily")),
        choice("system.map_pull", "The app fetches the map", {"off": "Never", "play": "After hours of play", "real": "After real hours"}, "play"),
        number("system.map_pull_hours", "Map pull every (hours)", 1, 48, 1, 2, when=when("map_pull", "play", "real")),
        flag("system.scheduled_downtime", "Scheduled downtime", False),
        choice("system.downtime_at", "Downtime starts at", {time: time for time in CLOCK}, "04:00", when=when("scheduled_downtime", True)),
        number("system.downtime_hours", "Downtime lasts (hours)", 1, 12, 1, 1, when=when("scheduled_downtime", True)),
    ]),
    ("network", "Network", [
        number("network.port", "Game port (other players join on it)", 1024, 65535, 1, 25565),
        number("network.api.api_requests_per_minute_per_team", "API requests per minute per team", 60, 6000, 60, 600),
        number("network.api.api_requests_per_minute_per_computer", "API requests per minute per computer", 10, 600, 10, 60),
        number("network.api.api_storage_mb_per_team", "Stored data per team (MB)", 100, 10000, 100, 1000),
        number("network.websockets.websocket_connections_per_team", "Live connections per team", 1, 64, 1, 8),
        number("network.websockets.websockets_per_computer", "Live connections per computer", 1, 16, 1, 4),
        number("network.websockets.websocket_messages_per_second", "Messages per second", 1, 60, 1, 10),
        number("network.websockets.websocket_message_kb", "Largest message (KB)", 16, 1024, 16, 128),
    ]),
]

FIELDS: dict[str, Field] = {f.id: f for _, _, fields in SECTIONS for f in fields}
# written by game_json itself, from other fields, and not straight from their own value
DERIVED = {"tiebreak", "backup_at", "backups_per_day"}


def default_team(index: int) -> dict:
    colour = COLOURS[index]
    return {"name": f"Team {colour.replace('_', ' ').title()}", "colour": colour, "leader": "", "reserved_for": [], "hive": True, "alliance": 0}


def defaults() -> dict:
    values = {f.id: f.start for f in FIELDS.values()}
    values["teams"] = [default_team(0)]
    values["alliance_names"] = list(ALLIANCES)
    return values


def applies(f: Field, values: dict) -> bool:
    """Whether a field counts, given the others: its own condition, and that of the field it hangs on."""
    if f.when is None:
        return True
    other, wanted = f.when
    if not applies(FIELDS[other], values):
        return False
    have = values[other]
    return any(w in have for w in wanted) if isinstance(have, list) else have in wanted


# ---------------------------------------------------------------- checking what the host sent


def names_of(value: Any, what: str, problems: list[str]) -> list[str]:
    if isinstance(value, str):
        value = [part.strip() for part in value.split(",") if part.strip()]
    if not isinstance(value, list) or not all(isinstance(name, str) for name in value):
        problems.append(f"{what}: a list of player names is needed.")
        return []
    for name in value:
        if not PLAYER_NAME.match(name):
            problems.append(f'{what}: "{name}" is not a Minecraft name (letters, numbers and _, 16 at most).')
    return value


def checked(sent: dict) -> dict:
    """The values sent, laid over the defaults and put right in type. Raises 422 naming everything wrong."""
    problems: list[str] = []
    values = defaults()
    for key, value in sent.items():
        if key in ("teams", "alliance_names"):
            continue
        f = FIELDS.get(key)
        if f is None:
            problems.append(f'"{key}" is not a setting.')
        elif f.kind == "number":
            if isinstance(value, bool) or not isinstance(value, (int, float)) or not f.low <= value <= f.high:
                problems.append(f"{f.label}: a number from {f.low:g} to {f.high:g} is needed.")
            elif abs(round((value - f.low) / f.step) * f.step + f.low - value) > 1e-6:
                problems.append(f"{f.label}: it goes in steps of {f.step:g} from {f.low:g}.")
            else:
                values[key] = round(value, 1) if f.step < 1 else int(value)
        elif f.kind == "choice":
            if value not in f.options:
                problems.append(f"{f.label}: one of {', '.join(f.options)} is needed.")
            else:
                values[key] = value
        elif f.kind == "many":
            if not isinstance(value, list) or any(v not in f.options for v in value):
                problems.append(f"{f.label}: a list from {', '.join(f.options)} is needed.")
            else:
                values[key] = [option for option in f.options if option in value]
        elif f.kind == "flag":
            if not isinstance(value, bool):
                problems.append(f"{f.label}: true or false is needed.")
            else:
                values[key] = value
        elif f.kind == "names":
            values[key] = names_of(value, f.label, problems)
        elif not isinstance(value, str) or len(value) > 100:
            problems.append(f"{f.label}: text of 100 letters at most is needed.")
        else:
            values[key] = value.strip()

    if not values["world_name"]:
        problems.append("World name: the world needs a name.")

    teams = sent.get("teams", values["teams"])
    if not isinstance(teams, list) or not 1 <= len(teams) <= MAX_TEAMS or not all(isinstance(t, dict) for t in teams):
        problems.append(f"Teams: from 1 to {MAX_TEAMS} teams are needed.")
    else:
        values["teams"] = []
        for index, team in enumerate(teams):
            what = f"Team {index + 1}"
            entry = default_team(index) | {k: v for k, v in team.items() if k in default_team(index)}
            if not isinstance(entry["name"], str) or not entry["name"].strip() or len(entry["name"]) > 40:
                problems.append(f"{what}: it needs a name of 40 letters at most.")
            else:
                entry["name"] = entry["name"].strip()
            if entry["colour"] not in COLOURS:
                problems.append(f"{what}: its colour is one of {', '.join(COLOURS)}.")
            if not isinstance(entry["leader"], str) or entry["leader"].strip() and not PLAYER_NAME.match(entry["leader"].strip()):
                problems.append(f"{what}: its leader is a Minecraft name, or empty for one chosen at random.")
            else:
                entry["leader"] = entry["leader"].strip()
            entry["reserved_for"] = names_of(entry["reserved_for"], f"{what}, places kept for", problems)
            if not isinstance(entry["hive"], bool):
                problems.append(f"{what}: hive is true or false.")
            if isinstance(entry["alliance"], bool) or entry["alliance"] not in range(MAX_ALLIANCES + 1):
                problems.append(f"{what}: its alliance is 0 (none) to {MAX_ALLIANCES}.")
            values["teams"].append(entry)
        hive_teams = sum(1 for team in values["teams"] if team["hive"] is True)
        values["max_hives"] = max(values["max_hives"], hive_teams, 1)

    alliances = sent.get("alliance_names", values["alliance_names"])
    if not isinstance(alliances, list) or len(alliances) != MAX_ALLIANCES or not all(isinstance(a, str) and len(a) <= 40 for a in alliances):
        problems.append(f"Alliances: {MAX_ALLIANCES} names of 40 letters at most are needed.")
    else:
        values["alliance_names"] = [name.strip() or ALLIANCES[index] for index, name in enumerate(alliances)]

    if problems:
        raise HTTPException(status_code=422, detail=problems)
    return values


# ---------------------------------------------------------------- the setup as the game reads it


def put(into: dict, path: str, value: Any) -> None:
    *parents, last = path.split(".")
    for part in parents:
        into = into.setdefault(part, {})
    into[last] = value


def game_json(values: dict) -> dict:
    """The setup as the game reads it: what applies and no more, numbers that are off as words."""
    setup: dict = {"system": {}, "teams": {}, "network": {}, "world": {}, "win_conditions": {}, "hivecraft": {}}
    for f in FIELDS.values():
        if f.id in DERIVED or not applies(f, values):
            continue
        value = values[f.id]
        if f.kind == "number" and f.off and value == 0:
            value = f.off
        put(setup, f.path, value)

    system, teams, world, win = setup["system"], setup["teams"], setup["world"], setup["win_conditions"]
    if values["backups"] == "daily":
        per_day, first = int(values["backups_per_day"]), CLOCK.index(values["backup_at"])
        system["backups_per_day"] = per_day
        system["backup_times"] = [CLOCK[(first + n * 48 // per_day) % 48] for n in range(per_day)]
    if applies(FIELDS["tiebreak"], values):
        win["tiebreakers"] = values["tiebreak"].split("_")

    allied = values["alliances"]
    teams["teams"] = []
    for index, team in enumerate(values["teams"]):
        entry = {"team": index + 1, "name": team["name"], "colour": team["colour"], "leader": team["leader"] or "random",
                 "reserved_for": team["reserved_for"], "hive": team["hive"]}
        if allied and team["alliance"]:
            entry["alliance"] = values["alliance_names"][team["alliance"] - 1]
        teams["teams"].append(entry)
    if allied:
        teams["starting_alliances"] = [
            {"name": values["alliance_names"][alliance - 1], "teams": members}
            for alliance in range(1, MAX_ALLIANCES + 1)
            if (members := [i + 1 for i, team in enumerate(values["teams"]) if team["alliance"] == alliance])
        ]
    teams["server_slots"] = values["max_players"] + (values["max_starting_spectators"] if values["spectators"] else 0)
    if "defeated_team" in teams:
        teams["defeated_team"]["hive"] = False

    world["seed"] = world["seed"] or "random"
    world |= {"game_mode": "survival", "seed_biases": {}, "world_type": "default", "generate_structures": True,
              "bonus_chest": False, "data_packs": False, "experiments": False}
    setup["hivecraft"]["rare_drop_percent"] = RARE_DROP_PERCENT
    return setup


# ---------------------------------------------------------------- the routes


class FormField(BaseModel):
    id: str = Described(description="The setting's name, as it is sent and saved.")
    kind: str = Described(description='"number", "choice" (one of options), "many" (a list from options), "flag" (true or false), "text" or "names" (a list of player names).')
    label: str
    help: str = Described(description="A line more about it, or empty.")
    start: Any = Described(description="Its value until the host changes it.")
    low: float | None = Described(description="For a number: the least it can be.")
    high: float | None = Described(description="For a number: the most it can be.")
    step: float | None = Described(description="For a number: it goes in steps of this from the least.")
    options: dict[str, str] = Described(description="For a choice or many: each value, and its words.")
    when: dict[str, list] | None = Described(description="The setting applies only while this other setting has one of these values; null = always.")
    before_world: bool = Described(description="Whether it only has an effect before the world is made.")


class FormSection(BaseModel):
    id: str
    label: str
    fields: list[FormField]


class Form(BaseModel):
    sections: list[FormSection] = Described(description="The pages of settings, in order.")
    colours: list[str] = Described(description="The colours a team can have.")
    max_teams: int
    max_alliances: int
    defaults: dict = Described(description="A setup nobody has touched: every setting at its start, one team.")


class Saved(BaseModel):
    saved: bool = Described(description="Whether the host has saved a setup. False = these are the defaults.")
    saved_at: datetime | None = Described(description="When it was last saved, or null.")
    choices: dict = Described(description='Every setting by its id, with "teams" (a list of name, colour, leader, reserved_for, hive, alliance) and "alliance_names".')


def row_of(db: Session) -> GameSetup | None:
    try:
        return db.get(GameSetup, 1)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


def saved_of(row: GameSetup | None) -> Saved:
    if row is None:
        return Saved(saved=False, saved_at=None, choices=defaults())
    return Saved(saved=True, saved_at=aware(row.saved_at), choices=defaults() | json.loads(row.choices))


@router.get("/setup/form", response_model=Form, summary="The settings a game's setup is made of")
def form() -> Form:
    """For the app's Set up game page: every setting the host can choose, in pages, with its kind, range,
    words and starting value, and when it applies. The page is built from this; nothing is read or changed."""
    sections = [
        FormSection(id=section, label=label, fields=[
            FormField(id=f.id, kind=f.kind, label=f.label, help=f.help, start=f.start,
                      low=f.low if f.kind == "number" else None, high=f.high if f.kind == "number" else None,
                      step=f.step if f.kind == "number" else None, options=f.options,
                      when={f.when[0]: list(f.when[1])} if f.when else None, before_world=f.before_world)
            for f in fields])
        for section, label, fields in SECTIONS
    ]
    return Form(sections=sections, colours=COLOURS, max_teams=MAX_TEAMS, max_alliances=MAX_ALLIANCES, defaults=defaults())


@router.get("/setup", response_model=Saved, summary="The game setup the host has saved",
            responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, 503: {"description": "The database is not answering."}})
def read_setup(db: Session = Depends(session), who: Login = Depends(host)) -> Saved:
    """For the host: the setup as the form's values, or the defaults while none has been saved. Needs the
    host's login."""
    return saved_of(row_of(db))


@router.put("/setup", response_model=Saved, summary="Save the game setup",
            responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, 422: {"description": "Something sent is not a setting, or not a value it can have; detail lists each."},
                       503: {"description": "The database is not answering."}})
def save_setup(choices: dict, db: Session = Depends(session), who: Login = Depends(host)) -> Saved:
    """For the host: saves the setup, replacing the one before. Send the form's values by id; any left out
    take their starting value. This is the only way a game is set up. Nothing reaches a game from here:
    the game asks for the setup when a world is created (GET /api/game/pairing/setup), and a world that
    already exists keeps the setup it has.
    Needs the host's login."""
    values = checked(choices)
    row = row_of(db)
    if row is None:
        row = GameSetup(id=1)
        db.add(row)
    row.choices = json.dumps(values)
    row.saved_at = now()
    try:
        db.commit()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return saved_of(row)


class ForGame(BaseModel):
    saved: bool = Described(description="Whether the host has saved a setup in the app. False = setup is null.")
    setup: dict | None = Described(description="The setup as the game keeps it in a world: system, teams, network, world, win_conditions, hivecraft.")


@router.get("/pairing/setup", response_model=ForGame, summary="The saved setup, as the game reads it",
            responses={401: {"description": "The key sent is not this app's pairing key."},
                       503: {"description": "The database is not answering."}})
def setup_for_game(link: GameLink = Depends(keyed), db: Session = Depends(session)) -> ForGame:
    """For whoever holds the pairing key ("Authorization: Bearer <key>"): the setup the host saved in the
    app, in the JSON the game keeps in a world. A world is created from it and from nothing else: cli.py
    server-setup asks for it to set a dedicated server up, and the game's Host Game screen to create a
    world on the host's own PC. Nothing is changed by asking."""
    row = row_of(db)
    if row is None:
        return ForGame(saved=False, setup=None)
    return ForGame(saved=True, setup=game_json(defaults() | json.loads(row.choices)))
