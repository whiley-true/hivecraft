"""A game's setup. It is made here and nowhere else: the game has no setup screens of its own. SECTIONS is
every setting there is, as a form the frontend builds its Set up game page from: the pages in the order
they are filled in, what costs the server first, under the size of the game (SIZE), which every page is
read against. GROUPS holds the same settings by where they go in the game's JSON.

The host fills it in on the Set up game page. It is kept as one row holding two copies: the draft, which
Save writes and nobody but the host sees, with the pages the host has approved; and the submitted setup,
which Submit makes from the draft. Whoever holds the pairing key reads the submitted one as the game's own
setup JSON (game_json, which the game keeps in the world): cli.py server-setup hands it to a dedicated
server before its first start, and on a PC the game's Host Game screen fetches it and creates the world
from it. A draft never reaches a game.

Beside this: presets.py (setups saved under a name, to use again), performance.py (the host's machine,
what the settings are predicted to cost it, and the settings recommended for it) and teamfiles.py (the
teams' flags, anthems and war cries).

The settings the mod lets a host change while the world runs are numbers in the mod's Java too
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
    choices: Mapped[str] = mapped_column(Text)  # the draft
    saved_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    approved: Mapped[str | None] = mapped_column(Text)  # the ids of the pages the host has approved, as JSON
    submitted: Mapped[str | None] = mapped_column(Text)  # the setup a game is given; null = none yet
    submitted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


# ---------------------------------------------------------------- the form


@dataclass(frozen=True)
class Field:
    """One setting. `path` is where it goes in the game's JSON ("system.team_limits.x"); its last part is its
    id. `when` names another field and the values of it for which this one applies. `off` is the word the
    game writes when a number is 0."""

    path: str
    kind: str  # number, choice, flag, text, many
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


JOINS = {"smallest": "The smallest team", "choose": "A team of their choice", "host": "The team the host picks", "random": "A team at random"}

GROUPS: list[tuple[str, str, list[Field]]] = [
    ("world", "World", [
        Field("world.world_name", "text", "World name", "HiveCraft"),
        Field("world.seed", "text", "Seed", "", help="Empty for a random one.", before_world=True),
        choice("world.difficulty", "Difficulty", {"normal": "Normal", "hard": "Hard"}, "normal"),
        flag("world.starving_to_death", "Starving can kill", True),
        choice("world.player_starting_resources", "Starting resources",
               {"minimal": "Minimal", "standard": "Standard", "generous": "Generous", "quickstart": "Quickstart"}, "standard"),
        choice("world.spawning", "Spawning", {"teams": "Each team in a zone of its own", "shared": "Everyone together", "random": "Every player at random"}, "teams", before_world=True),
        number("world.team_spawn_distance", "Team zones apart (blocks)", 500, 10000, 500, 2000, when=when("spawning", "teams"), before_world=True),
        number("system.pregeneration_radius", "Spawn zone generation (blocks, 0 = off)", 0, 2048, 128, 512, off="off", before_world=True),
        choice("world.player_start_type", "Players may move", {"equal": "Equal", "any": "Any"}, "equal"),
        number("world.insomnia_days", "Days without sleep before phantoms (0 = never)", 0, 20, 1, 5, off="never",
               help="The game never sends phantoms before 3 days: 1 and 2 count as 3."),
        number("world.sleeping_percentage", "Players asleep to skip the night (%)", 1, 100, 1, 50),
        choice("world.commands", "Voting on commands", {"off": "Off", "online_vote": "By vote of the players online", "player_vote": "By vote of all players"}, "online_vote"),
        number("world.command_vote_percent", "Votes needed for a command (%)", 1, 100, 1, 51, when=when("commands", "online_vote", "player_vote")),
        number("world.player_lives", "Player lives (0 = unlimited)", 0, 20, 1, 0, off="unlimited"),
        number("world.team_lives", "Team lives (0 = none)", 0, 100, 1, 0, off="none"),
        choice("world.lives_drain", "Lives are taken", {"team_first": "From the team first", "team_last": "From the team last"}, "team_last"),
        flag("world.buying_lives", "Lives can be bought", False),
        number("world.forfeit_days", "Found a hive within (days, 0 = no limit)", 0, 30, 1, 5, off="off"),
    ]),
    ("teams", "Teams", [
        number("teams.max_players", "Max Players in the Game", 1, MOST_PEOPLE, 1, 8),
        number("teams.max_starting_spectators", "Max Spectators in the game", 0, MOST_PEOPLE, 1, 0),
        number("teams.max_players_per_team", "Max Players on one team", 1, MOST_PEOPLE, 1, 4),
        choice("teams.new_players", "When a new player joins", JOINS, "smallest"),
        choice("teams.team_switching", "Switching teams", {"off": "Off", "limited": "Limited", "on": "On"}, "off"),
        flag("teams.alliances", "Alliances", False),
        flag("teams.friendly_fire", "Friendly fire", False),
        choice("teams.defeated_players", "Players of a defeated team", {"defeated_team": "Go to the Defeated team", "reassign": "Join a team still playing"}, "defeated_team"),
        choice("teams.defeated_players_join", "They join", {"victor": "The team that beat them"} | JOINS, "victor", when=when("defeated_players", "reassign")),
        Field("teams.defeated_team.name", "text", "The Defeated team's name", "Defeated", when=when("defeated_players", "defeated_team")),
        choice("teams.defeated_team.players", "The Defeated team's players", {"spectate": "Watch", "play": "Play on"}, "spectate", when=when("defeated_players", "defeated_team")),
        number("teams.claimed_chunks_per_team", "Claimed chunks per team", 100, 2000, 100, 2000),
    ]),
    ("win", "Win", [
        Field("win_conditions.conditions", "many", "Ways to win", [], options={
            "time_limit": "Time limit", "regicide": "Regicide", "deathmatch": "Deathmatch", "exodus": "Exodus",
            "score": "Score", "wonder": "Wonder", "capture_the_flag": "Capture the flag"}),
        number("win_conditions.length_days", "Game length (days)", 5, 200, 5, 100, when=when("conditions", "time_limit")),
        choice("win_conditions.tiebreak", "Tiebreakers", {"score_population": "Score, then population", "population_score": "Population, then score"}, "score_population", when=when("conditions", "time_limit")),
        choice("win_conditions.stalemate", "A stalemate is", {"sudden_death": "Sudden death", "draw": "A draw"}, "sudden_death", when=when("conditions", "time_limit")),
        flag("win_conditions.allied_victory", "Allied victory", True),
        choice("win_conditions.joint_winners", "Joint winners are settled by", {"score": "Point scoring", "sudden_death": "Sudden death"}, "score", when=when("allied_victory", False)),
        number("win_conditions.sudden_death_grace_minutes", "Sudden death grace period (minutes)", 0, 60, 5, 10, when=when("joint_winners", "sudden_death")),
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
        number("system.max_hives", "Max Hives in the game", 1, MAX_TEAMS, 1, 1),
        number("system.active_chunks_per_team", "Active chunks per team", 25, 500, 25, 125),
        number("system.max_active_citizens", "Max active citizens per hive", 25, 500, 25, 250),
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
        # 0 = not allowed: the game is told so in its own words ("chunk_loading_turtles": false), see game_json
        number("system.team_limits.chunk_loading_turtles_per_team", "Max chunk-loading turtles per team", 0, 50, 1, 4),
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

FIELDS: dict[str, Field] = {f.id: f for _, _, fields in GROUPS for f in fields}

# The size of the game: shown above the pages, whichever is open, because every page is read against it.
# The number of teams sits beside these on the page; it is the length of "teams".
SIZE = ["max_hives", "max_players", "max_starting_spectators"]

# The pages of the Set up game page, in the order they are filled in: each opens once the one before it has
# been approved. What costs the server comes first.
LAYOUT: list[tuple[str, str, list[str]]] = [
    ("performance", "Performance", [
        "view_distance", "simulation_distance", "active_chunks_per_team", "max_active_citizens", "chunk_loading_turtles_per_team",
        "computer_ms_per_tick", "computers_per_team", "turtles_per_team",
        "geo_scanners_per_team", "geo_scans_per_minute_per_team", "block_scan_cooldown",
        "environment_detectors_per_team", "environment_scans_per_minute_per_team", "entity_scan_cooldown",
        "scan_free_radius", "scan_max_radius"]),
    ("teams", "Teams", [
        "alliances", "max_players_per_team", "new_players", "team_switching", "friendly_fire",
        "defeated_players", "defeated_players_join", "name", "players", "claimed_chunks_per_team"]),
    ("world", "World", [
        "world_name", "seed", "difficulty", "starving_to_death", "player_starting_resources", "spawning", "team_spawn_distance",
        "pregeneration_radius", "player_start_type", "insomnia_days", "sleeping_percentage", "commands", "command_vote_percent"]),
    ("victory", "Victory", [
        "conditions", "length_days", "tiebreak", "stalemate", "allied_victory", "joint_winners", "sudden_death_grace_minutes",
        "player_lives", "team_lives", "lives_drain", "buying_lives", "forfeit_days"]),
    ("mod", "Mod", [
        "turtle_fuel_limit", "advanced_turtle_fuel_limit", "computer_disk_kb", "advanced_computer_disk_kb", "capturable_turtles",
        "colonies_for_difficulty", "mob_difficulty_cap", "difficulty_per_day", "raid_difficulty"]),
    ("network", "Network and upkeep", [
        "port", "api_requests_per_minute_per_team", "api_requests_per_minute_per_computer", "api_storage_mb_per_team",
        "websocket_connections_per_team", "websockets_per_computer", "websocket_messages_per_second", "websocket_message_kb",
        "backups", "backup_hours", "backups_per_day", "backup_at", "map_pull", "map_pull_hours",
        "scheduled_downtime", "downtime_at", "downtime_hours"]),
]
SECTIONS: list[tuple[str, str, list[Field]]] = [(section, label, [FIELDS[name] for name in names]) for section, label, names in LAYOUT]
SECTION_IDS = [section for section, _, _ in LAYOUT]
assert sorted(SIZE + [name for _, _, names in LAYOUT for name in names]) == sorted(FIELDS), "every setting is on one page, once"
# a faint line is drawn above these on their page: what follows is another kind of thing
RULED = {"computer_ms_per_tick", "player_lives"}

# What each setting is, in a line: the Description column of the Set up game page. A Field's own `help`
# is added after it, and then the page adds what its present value means (SAYS).
DESCRIPTIONS: dict[str, str] = {
    "max_players": "How many players the game has room for, across all teams.",
    "max_starting_spectators": "How many people may join only to watch, on top of the players. They take no part in the game.",
    "view_distance": "How far each player is sent the world, in chunks. Costs memory for every player online.",
    "simulation_distance": "How far around each player the world keeps running: crops, mobs, machines. Costs tick time for every player online.",
    "max_hives": "How many hives the game may have at once. Never fewer than the teams that may have one.",
    "active_chunks_per_team": "Claimed chunks a team may keep running while none of its players is near.",
    "max_active_citizens": "How many of a hive's citizens work at once; the rest wait their turn.",
    "computer_ms_per_tick": "The share of each 50 ms tick that all computers and turtles together may use.",
    "block_scan_cooldown": "How long a geo scanner waits between scans.",
    "entity_scan_cooldown": "How long an environment detector waits between scans.",
    "scan_free_radius": "How far a scanner reaches at no cost in fuel.",
    "scan_max_radius": "The farthest a scanner can reach at all.",
    "computers_per_team": "How many computers one team may have placed.",
    "turtles_per_team": "How many turtles one team may have.",
    "geo_scanners_per_team": "How many geo scanners (they scan for blocks) one team may have.",
    "environment_detectors_per_team": "How many environment detectors (they scan for entities) one team may have.",
    "geo_scans_per_minute_per_team": "How many block scans a team's geo scanners may make a minute, all together.",
    "environment_scans_per_minute_per_team": "How many entity scans a team's environment detectors may make a minute, all together.",
    "chunk_loading_turtles_per_team": "How many of a team's turtles may keep the chunk they are in running. Counted on top of a team's active chunks.",
    "pregeneration_radius": "How far around each spawn the world is made before play starts, so exploring there does not slow the game. Nobody can move until it is done.",
    "max_players_per_team": "The most players one team may have.",
    "new_players": "Which team someone joining for the first time is put in, unless a place is kept for them.",
    "team_switching": "Whether players may move to another team during the game.",
    "alliances": "Whether teams may be allied.",
    "friendly_fire": "Whether players can hurt others of their own team.",
    "defeated_players": "What becomes of a team's players once the team is out of the game.",
    "defeated_players_join": "Which team a defeated player is moved to.",
    "name": "What the team of defeated players is called.",
    "players": "What the Defeated team's players may do.",
    "claimed_chunks_per_team": "How many chunks one team may claim as its own. Claiming costs the server nothing.",
    "world_name": "The world's name, as the game and this app show it.",
    "seed": "The seed the world is made from.",
    "difficulty": "Minecraft's own difficulty.",
    "player_start_type": "When players are let go at the start of the game.",
    "spawning": "Where players first appear.",
    "team_spawn_distance": "How far apart the teams' own zones are.",
    "player_starting_resources": "What each player starts the game holding.",
    "commands": "Whether commands may be run in the game, and who must agree to one.",
    "command_vote_percent": "The share of votes a command needs to be run.",
    "starving_to_death": "Whether hunger can take a player's last health.",
    "insomnia_days": "How long a player can go without sleeping before phantoms come for them.",
    "sleeping_percentage": "The share of players who must be in bed for the night to pass.",
    "player_lives": "How many times each player may die before they are out.",
    "team_lives": "Lives a team shares among its players.",
    "lives_drain": "Which lives a death takes first.",
    "buying_lives": "Whether more lives can be bought during the game.",
    "forfeit_days": "How long a team has to found its hive. A team that has not by then forfeits.",
    "conditions": "What wins the game: more than one can be on, and none is a game with no winner. Once it is won the world stays open, so players can keep a copy.",
    "length_days": "How many days the game lasts under a time limit.",
    "tiebreak": "What decides between teams level when time runs out.",
    "stalemate": "What happens when the tiebreakers leave teams level too.",
    "allied_victory": "Whether allied teams win together.",
    "joint_winners": "How one winner is found among allied teams that would win together.",
    "sudden_death_grace_minutes": "How long teams have to get ready before sudden death begins.",
    "turtle_fuel_limit": "The most fuel a turtle can hold.",
    "advanced_turtle_fuel_limit": "The most fuel an advanced turtle can hold.",
    "computer_disk_kb": "How much a computer can store.",
    "advanced_computer_disk_kb": "How much an advanced computer can store.",
    "capturable_turtles": "Whether a team can take another team's turtles for its own.",
    "colonies_for_difficulty": "Mob difficulty starts to rise once this many teams have founded a colony.",
    "mob_difficulty_cap": "The highest mob difficulty can rise to.",
    "difficulty_per_day": "How much mob difficulty rises each day.",
    "raid_difficulty": "How hard raids on colonies are, as a multiple of the usual.",
    "port": "The port the game listens on.",
    "api_requests_per_minute_per_team": "How many requests a minute all of a team's computers together may make to this app.",
    "api_requests_per_minute_per_computer": "How many requests a minute one computer may make to this app.",
    "api_storage_mb_per_team": "How much a team may store in this app.",
    "websocket_connections_per_team": "How many live connections to this app a team may hold open at once.",
    "websockets_per_computer": "How many live connections one computer may hold open at once.",
    "websocket_messages_per_second": "How many messages a second a live connection may carry.",
    "websocket_message_kb": "The largest single message a live connection may carry.",
    "backups": "Whether the world is backed up by itself, and when.",
    "backup_hours": "How many hours of play pass between backups.",
    "backups_per_day": "How many backups are taken each day, evenly apart.",
    "backup_at": "The time of the day's first backup.",
    "map_pull": "Whether this app fetches the game's map, and when.",
    "map_pull_hours": "How many hours pass between fetches of the map.",
    "scheduled_downtime": "Whether the game stops at a set time every day.",
    "downtime_at": "When the daily downtime begins.",
    "downtime_hours": "How long the daily downtime lasts.",
}
assert set(DESCRIPTIONS) == set(FIELDS), "every setting has a description"

# What a setting's present value means, by the value as text ("true", "0", a choice's own word): the page
# adds it to the description, so the words change as the value does. For a "many", what each option is.
SAYS: dict[str, dict[str, str]] = {
    "max_starting_spectators": {"0": "Now 0: spectators are not allowed."},
    "chunk_loading_turtles_per_team": {"0": "Now 0: turtles may not load chunks."},
    "geo_scanners_per_team": {"0": "Now 0: geo scanners are not allowed."},
    "environment_detectors_per_team": {"0": "Now 0: environment detectors are not allowed."},
    "difficulty": {"normal": "Normal: mobs hit as hard as usual.", "hard": "Hard: mobs hit harder, and zombies break down doors."},
    "starving_to_death": {"true": "On: a player with no food left dies of hunger.", "false": "Off: hunger stops at half a heart."},
    "player_starting_resources": {
        "minimal": "Minimal: the least a player can start with.", "standard": "Standard: the usual kit.",
        "generous": "Generous: a fuller kit, for a quicker start.", "quickstart": "Quickstart: enough to found a hive straight away."},
    "spawning": {"teams": "Each team starts in a zone of its own, the zones set apart.", "shared": "Everyone starts together, in one zone.",
                 "random": "Every player starts somewhere of their own, at random."},
    "player_start_type": {
        "equal": "Equal: nobody can move until the spawn zones are generated and every named player has been online, so all start together.",
        "any": "Any: players can move as soon as the spawn zones are generated. Whoever joins later starts behind."},
    "insomnia_days": {"0": "Now 0: phantoms never come."},
    "commands": {"off": "Off: no commands can be run in the game.",
                 "online_vote": "A command runs once enough of the players online vote for it.",
                 "player_vote": "A command runs once enough of all the game's players vote for it, online or not."},
    "new_players": {"smallest": "They are put in the team with the fewest players.", "choose": "They pick their own team.",
                    "host": "They wait until the host picks a team for them.", "random": "They are put in a team at random."},
    "team_switching": {"off": "Off: a player stays in their team all game.", "limited": "Limited: a player may switch, but not freely.",
                       "on": "On: a player may switch whenever they like."},
    "friendly_fire": {"true": "On: teammates can hurt each other.", "false": "Off: teammates cannot hurt each other."},
    "defeated_players": {"defeated_team": "They are moved to one team of all the defeated.", "reassign": "They are moved to a team still in the game."},
    "defeated_players_join": {"victor": "They join the team that beat theirs.", "smallest": "They join the team with the fewest players.",
                              "choose": "They pick their own team.", "host": "They wait until the host picks a team for them.",
                              "random": "They join a team at random."},
    "players": {"spectate": "Watch: they can only look on.", "play": "Play on: they keep playing, with no team to win for."},
    "player_lives": {"0": "Now 0: players have unlimited lives."},
    "team_lives": {"0": "Now 0: teams have no shared lives."},
    "lives_drain": {"team_first": "A death takes one of the team's lives while it has any, then the player's own.",
                    "team_last": "A death takes one of the player's own lives while they have any, then the team's."},
    "buying_lives": {"true": "On: lives can be bought.", "false": "Off: the lives a game starts with are all there are."},
    "forfeit_days": {"0": "Now 0: there is no limit."},
    "conditions": {
        "time_limit": "The game ends after a set number of days; the tiebreakers decide who has won.",
        "regicide": "A team is out when its leader dies; the last team with its leader wins.",
        "deathmatch": "The last team with a player alive wins.",
        "exodus": "The first team to leave the world wins.",
        "score": "The team with the highest score wins.",
        "wonder": "The first team to build its wonder, and hold it, wins.",
        "capture_the_flag": "A team wins by taking the other teams' flags."},
    "tiebreak": {"score_population": "The higher score wins; if level, the bigger population.",
                 "population_score": "The bigger population wins; if level, the higher score."},
    "stalemate": {"sudden_death": "Sudden death: the teams still level fight it out.", "draw": "A draw: the teams still level share the win."},
    "allied_victory": {"true": "On: allied teams share a win.", "false": "Off: one team wins alone, even among allies."},
    "joint_winners": {"score": "The allied team with the most points wins.", "sudden_death": "The allied teams fight it out."},
    "capturable_turtles": {"true": "On: a turtle can be captured by another team.", "false": "Off: a turtle always stays its team's."},
    "backups": {"off": "Off: the world is never backed up by itself.", "play": "A backup is taken after every so many hours of play.",
                "daily": "Backups are taken at set times every day."},
    "map_pull": {"off": "Never: the app shows no map.", "play": "The map is fetched after every so many hours of play.",
                 "real": "The map is fetched after every so many real hours, played or not."},
    "scheduled_downtime": {"true": "On: the game stops for a while every day.", "false": "Off: the game runs whenever the server does."},
}
assert set(SAYS) <= set(FIELDS)
assert all(set(SAYS[f.id]) == {"true", "false"} for f in FIELDS.values() if f.kind == "flag" and f.id != "alliances"), "every switch says what on and off mean"
assert all(set(SAYS[f.id]) == set(f.options) for f in FIELDS.values() if f.id in SAYS and f.kind in ("choice", "many"))


def described(f: Field) -> str:
    return f"{DESCRIPTIONS[f.id]} {f.help}".strip()


# The settings the mod lets a host change today while the world runs, from HiveCraft Settings in the game or
# the console: the mod's numbers (world/SystemSettings.java) less the ones it locks once the game has
# started. tests/test_setup.py reads the mod's source and fails when this disagrees with it.
LIVE = {"view_distance", "simulation_distance", "active_chunks_per_team", "max_active_citizens", "computer_ms_per_tick",
        "computers_per_team", "turtles_per_team", "geo_scanners_per_team", "environment_detectors_per_team",
        "geo_scans_per_minute_per_team", "environment_scans_per_minute_per_team"}
# The settings a host is meant to be able to change once the world is created: the Changeable column of the
# Set up game page. The rule: what teams and players build, plan or program against is fixed (who is in the
# game and how it is won, the world itself, what a turtle or scanner can do); what only tunes how the game
# runs, or how hard it is, can be changed. This is the design. The mod applies LIVE of it today; nothing
# else reaches a world that is already running yet.
CHANGEABLE = LIVE | {
    "max_players", "max_starting_spectators", "new_players",
    "difficulty", "starving_to_death", "insomnia_days", "sleeping_percentage",
    "mob_difficulty_cap", "difficulty_per_day", "raid_difficulty",
    "port", "api_requests_per_minute_per_team", "api_requests_per_minute_per_computer", "api_storage_mb_per_team",
    "websocket_connections_per_team", "websockets_per_computer", "websocket_messages_per_second", "websocket_message_kb",
    "backups", "backup_hours", "backups_per_day", "backup_at", "map_pull", "map_pull_hours",
    "scheduled_downtime", "downtime_at", "downtime_hours",
}
assert LIVE <= CHANGEABLE <= set(FIELDS)
# written by game_json itself, from other fields, and not straight from their own value
DERIVED = {"tiebreak", "backup_at", "backups_per_day"}
# a team's own files, kept by teamfiles.py: the team names each by its id there and its file name
TEAM_FILES = ["flag", "anthem", "war_cry"]


def default_team(index: int) -> dict:
    colour = COLOURS[index]
    return {"name": f"Team {colour.replace('_', ' ').title()}", "colour": colour, "leader": "", "reserved_for": [], "hive": True, "alliance": 0,
            "flag": None, "anthem": None, "war_cry": None}


def defaults() -> dict:
    values = {f.id: f.start for f in FIELDS.values()}
    values["teams"] = [default_team(0)]
    values["alliance_names"] = []
    return values


def known(choices: dict) -> dict:
    """A setup that was saved, with what has since stopped being a setting left out and what is new at its
    start: a draft or a preset from before the settings changed still opens."""
    start = defaults()
    values = start | {key: value for key, value in choices.items() if key in start}
    for f in FIELDS.values():  # a choice that is no longer offered goes back to its start
        if f.kind == "choice" and values[f.id] not in f.options:
            values[f.id] = f.start
    values["teams"] = [default_team(index) | {k: v for k, v in team.items() if k in default_team(index)}
                       for index, team in enumerate(values["teams"][:MAX_TEAMS])]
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
        elif not isinstance(value, str) or len(value) > 100:
            problems.append(f"{f.label}: text of 100 letters at most is needed.")
        else:
            values[key] = value.strip()

    if not values["world_name"]:
        problems.append("World name: the world needs a name.")

    alliances = sent.get("alliance_names", values["alliance_names"])
    if not isinstance(alliances, list) or len(alliances) > MAX_ALLIANCES or not all(isinstance(a, str) and len(a) <= 40 for a in alliances):
        problems.append(f"Alliances: {MAX_ALLIANCES} at most, each with a name of 40 letters at most.")
        alliances = []
    else:
        values["alliance_names"] = alliances = [name.strip() or ALLIANCES[index] for index, name in enumerate(alliances)]
        if len({name.lower() for name in alliances}) < len(alliances):
            problems.append("Alliances: no two can share a name.")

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
            if isinstance(entry["alliance"], bool) or entry["alliance"] not in range(len(alliances) + 1):
                problems.append(f"{what}: its alliance is 0 (none) or the number of one of the starting alliances.")
            for kind in TEAM_FILES:
                file = entry[kind]
                if file is not None and not (isinstance(file, dict) and isinstance(file.get("id"), int) and not isinstance(file.get("id"), bool)
                                             and isinstance(file.get("name"), str) and len(file["name"]) <= 100):
                    problems.append(f"{what}: its {kind.replace('_', ' ')} is a file uploaded to the app (its id and name), or nothing.")
                elif file is not None:
                    entry[kind] = {"id": file["id"], "name": file["name"]}
            values["teams"].append(entry)
        hive_teams = sum(1 for team in values["teams"] if team["hive"] is True)
        values["max_hives"] = max(values["max_hives"], hive_teams, 1)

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
    win["after_win"] = "continue"  # not a setting: a world that is won stays open, so its players can keep it

    # the game is told in its own words whether turtles may load chunks, and spectators join: here 0 is no
    limits = system["team_limits"]
    limits["chunk_loading_turtles"] = values["chunk_loading_turtles_per_team"] > 0
    if not limits["chunk_loading_turtles"]:
        del limits["chunk_loading_turtles_per_team"]
    teams["spectators"] = values["max_starting_spectators"] > 0
    if not teams["spectators"]:
        del teams["max_starting_spectators"]

    allied = values["alliances"]
    teams["teams"] = []
    for index, team in enumerate(values["teams"]):
        entry = {"team": index + 1, "name": team["name"], "colour": team["colour"], "leader": team["leader"] or "random",
                 "reserved_for": team["reserved_for"], "hive": team["hive"]}
        if allied and team["alliance"]:
            entry["alliance"] = values["alliance_names"][team["alliance"] - 1]
        entry |= {kind: team[kind] for kind in TEAM_FILES if team.get(kind)}  # each fetched by GET /api/game/pairing/files/{id}
        teams["teams"].append(entry)
    if allied:
        teams["starting_alliances"] = [
            {"name": name, "teams": [i + 1 for i, team in enumerate(values["teams"]) if team["alliance"] == alliance]}
            for alliance, name in enumerate(values["alliance_names"], start=1)
        ]
    teams["server_slots"] = values["max_players"] + values["max_starting_spectators"]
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
    kind: str = Described(description='"number", "choice" (one of options), "many" (a list from options), "flag" (true or false) or "text".')
    label: str
    help: str = Described(description="What the setting is, in a line or two: the page's Description column.")
    says: dict[str, str] = Described(description='What a value of it means, by the value as text ("true", "0", a choice\'s own word): added to the description while the setting has that value. For a "many", what each option is. Empty where there is nothing to add.')
    start: Any = Described(description="Its value until the host changes it.")
    low: float | None = Described(description="For a number: the least it can be.")
    high: float | None = Described(description="For a number: the most it can be.")
    step: float | None = Described(description="For a number: it goes in steps of this from the least.")
    options: dict[str, str] = Described(description="For a choice or many: each value, and its words.")
    when: dict[str, list] | None = Described(description="The setting applies only while this other setting has one of these values; null = always.")
    before_world: bool = Described(description="Whether it only has an effect before the world is made.")
    changeable: bool = Described(description="Whether the host is meant to be able to change it once the world is created: the page's Changeable column. False = fixed from then on.")
    live: bool = Described(description="Whether the game can already change it while the world runs, from HiveCraft Settings in the game. The rest of what is changeable is not applied to a running world yet.")
    ruled: bool = Described(description="Whether the page draws a faint line above it: what follows is another kind of setting.")


class FormSection(BaseModel):
    id: str
    label: str
    fields: list[FormField]


class Form(BaseModel):
    size: list[FormField] = Described(description="The size of the game: hives, players and spectators at most. Shown above the pages, with the number of teams, because every page is read against them.")
    sections: list[FormSection] = Described(description="The pages of settings, in the order they are filled in: each opens once the one before it is approved.")
    colours: list[str] = Described(description="The colours a team can have.")
    max_teams: int
    max_alliances: int = Described(description="The most starting alliances there can be.")
    alliance_names: list[str] = Described(description="What a new starting alliance is called until the host renames it, in order.")
    team_files: list[str] = Described(description='The files a team can have: "flag", "anthem", "war_cry" (PUT /api/game/setup/files).')
    defaults: dict = Described(description="A setup nobody has touched: every setting at its start, one team.")


class Saved(BaseModel):
    saved: bool = Described(description="Whether the host has saved a draft. False = these are the defaults.")
    saved_at: datetime | None = Described(description="When the draft was last saved, or null.")
    choices: dict = Described(description='The draft: every setting by its id, with "teams" (a list of name, colour, leader, reserved_for, hive, alliance, flag, anthem, war_cry) and "alliance_names" (the starting alliances; a team\'s alliance is the number of one, from 1, or 0).')
    approved: list[str] = Described(description="The ids of the pages the host has approved, in the pages' order.")
    submitted_at: datetime | None = Described(description="When a setup was last submitted, or null: none has been, and a game is given none.")
    submitted_world_name: str | None = Described(description="The world name in the submitted setup, or null.")
    submitted_is_draft: bool = Described(description="Whether the submitted setup is the draft as it stands. False = the draft was changed since, or nothing is submitted.")


def row_of(db: Session) -> GameSetup | None:
    try:
        return db.get(GameSetup, 1)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


def saved_of(row: GameSetup | None) -> Saved:
    if row is None:
        return Saved(saved=False, saved_at=None, choices=defaults(), approved=[], submitted_at=None,
                     submitted_world_name=None, submitted_is_draft=False)
    approved = json.loads(row.approved or "[]")
    submitted = json.loads(row.submitted) if row.submitted else None
    return Saved(saved=True, saved_at=aware(row.saved_at), choices=known(json.loads(row.choices)),
                 approved=[section for section in SECTION_IDS if section in approved], submitted_at=aware(row.submitted_at),
                 submitted_world_name=submitted and submitted.get("world_name"), submitted_is_draft=row.submitted == row.choices)


def form_field(f: Field) -> FormField:
    return FormField(id=f.id, kind=f.kind, label=f.label, help=described(f), says=SAYS.get(f.id, {}), start=f.start,
                     low=f.low if f.kind == "number" else None, high=f.high if f.kind == "number" else None,
                     step=f.step if f.kind == "number" else None, options=f.options,
                     when={f.when[0]: list(f.when[1])} if f.when else None, before_world=f.before_world,
                     changeable=f.id in CHANGEABLE, live=f.id in LIVE, ruled=f.id in RULED)


@router.get("/setup/form", response_model=Form, summary="The settings a game's setup is made of")
def form() -> Form:
    """For the app's Set up game page: every setting the host can choose, with its kind, range, words and
    starting value, when it applies, what each of its values means, and whether it can be changed once the
    world is created. First the size of the game, then the pages in order. The page is built from this;
    nothing is read or changed."""
    sections = [FormSection(id=section, label=label, fields=[form_field(f) for f in fields]) for section, label, fields in SECTIONS]
    return Form(size=[form_field(FIELDS[name]) for name in SIZE], sections=sections, colours=COLOURS, max_teams=MAX_TEAMS,
                max_alliances=MAX_ALLIANCES, alliance_names=ALLIANCES, team_files=TEAM_FILES, defaults=defaults())


@router.get("/setup", response_model=Saved, summary="The draft of the game's setup, and whether one is submitted",
            responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, 503: {"description": "The database is not answering."}})
def read_setup(db: Session = Depends(session), who: Login = Depends(host)) -> Saved:
    """For the host: the draft as the form's values, or the defaults while none has been saved, with the
    pages approved so far and when a setup was last submitted (POST /api/game/setup/submit). Needs the
    host's login."""
    return saved_of(row_of(db))


@router.put("/setup", response_model=Saved, summary="Save the draft of the game's setup",
            responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, 422: {"description": "Something sent is not a setting, or not a value it can have; detail lists each."},
                       503: {"description": "The database is not answering."}})
def save_setup(choices: dict, db: Session = Depends(session), who: Login = Depends(host)) -> Saved:
    """For the host: saves the draft, replacing the one before. Send the form's values by id; any left out
    take their starting value. "approved" may be sent beside them: the ids of the pages the host has
    approved (left out, the approvals stay as they were). A draft reaches no game: POST
    /api/game/setup/submit makes it the setup a game is given.
    Needs the host's login."""
    approved = choices.pop("approved", None)
    if approved is not None and (not isinstance(approved, list) or any(section not in SECTION_IDS for section in approved)):
        raise HTTPException(status_code=422, detail=[f"approved: a list from {', '.join(SECTION_IDS)} is needed."])
    values = checked(choices)
    row = row_of(db)
    if row is None:
        row = GameSetup(id=1)
        db.add(row)
    row.choices = json.dumps(values)
    row.saved_at = now()
    if approved is not None:
        row.approved = json.dumps(approved)
    try:
        db.commit()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return saved_of(row)


@router.post("/setup/submit", response_model=Saved, summary="Submit the draft: it becomes the setup a game is given",
             responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."},
                        409: {"description": "No draft has been saved, or a page of it has not been approved."},
                        503: {"description": "The database is not answering."}})
def submit_setup(db: Session = Depends(session), who: Login = Depends(host)) -> Saved:
    """For the host: makes the saved draft the setup a game is given, replacing the one submitted before.
    This is the only way a game is set up. Every page has to be approved first (PUT /api/game/setup). Nothing
    is sent to a game: the game asks for the submitted setup when a world is created (GET
    /api/game/pairing/setup), and a world that already exists keeps the setup it has.
    Needs the host's login."""
    row = row_of(db)
    if row is None:
        raise HTTPException(status_code=409, detail="Save the setup first: there is no draft to submit.")
    waiting = [label for section, label, _ in LAYOUT if section not in json.loads(row.approved or "[]")]
    if waiting:
        raise HTTPException(status_code=409, detail=f"Not approved yet: {', '.join(waiting)}.")
    row.submitted = row.choices
    row.submitted_at = now()
    try:
        db.commit()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return saved_of(row)


class ForGame(BaseModel):
    saved: bool = Described(description="Whether the host has submitted a setup in the app. False = setup is null.")
    setup: dict | None = Described(description="The setup as the game keeps it in a world: system, teams, network, world, win_conditions, hivecraft.")


@router.get("/pairing/setup", response_model=ForGame, summary="The saved setup, as the game reads it",
            responses={401: {"description": "The key sent is not this app's pairing key."},
                       503: {"description": "The database is not answering."}})
def setup_for_game(link: GameLink = Depends(keyed), db: Session = Depends(session)) -> ForGame:
    """For whoever holds the pairing key ("Authorization: Bearer <key>"): the setup the host submitted in the
    app (never the draft), in the JSON the game keeps in a world. A world is created from it and from nothing else: cli.py
    server-setup asks for it to set a dedicated server up, and the game's Host Game screen to create a
    world on the host's own PC. A team's flag, anthem and war cry are named in it by id and file name:
    each is fetched with GET /api/game/pairing/files/{id}. Nothing is changed by asking."""
    row = row_of(db)
    if row is None or not row.submitted:
        return ForGame(saved=False, setup=None)
    return ForGame(saved=True, setup=game_json(known(json.loads(row.submitted))))
