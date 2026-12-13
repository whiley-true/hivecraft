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

import hashlib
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

from .auth import Login, host, signed_in
from .db import Base
from .game import GameLink, aware, keyed, link_of, now, session

router = APIRouter(prefix="/api/game", tags=["game setup"])

MAX_TEAMS = 5
MOST_PEOPLE = 50
MAX_ALLIANCES = MAX_TEAMS
RARE_DROP_PERCENT = 5  # fixed in the mod: not a setting
COLOURS = ["red", "blue", "green", "yellow", "light_purple", "aqua", "gold", "white"]
ALLIANCES = ["Alpha", "Bravo", "Charlie", "Delta", "Echo"]
BACKUPS_PER_DAY = [1, 2, 3, 4, 6, 8, 12, 24]
CLOCK = [f"{half // 2:02d}:{half % 2 * 30:02d}" for half in range(48)]
PLAYER_NAME = re.compile(r"^[A-Za-z0-9_]{1,16}$")
MOD_ID = r"^[a-z0-9_.-]{1,64}$"
BLOCK_ID = r"^[a-z0-9_.-]{1,64}:[a-z0-9_./-]{1,100}$"
MOST_LISTED = 100
# the raids the pack's custom raids mod can send (pack/config/mccustomraids-raids.json: tests/test_setup.py
# fails when the two disagree)
RAID_TYPES = {"shamble": "Shamble", "crawl": "Crawl", "volley": "Volley", "patrol": "Patrol", "sappers": "Sappers", "horde": "Horde"}
# each raid as the pack sends it, which is where its own settings start: the mobs in its waves, the colony
# raid level it comes from, and its weight in the draw (how often it is the one sent)
RAID_DEFAULTS: dict[str, tuple[list[str], int, int]] = {
    "shamble": (["minecraft:zombie", "minecraft:husk"], 1, 10),
    "crawl": (["minecraft:spider", "minecraft:cave_spider"], 3, 7),
    "volley": (["minecraft:skeleton", "minecraft:stray"], 6, 8),
    "patrol": (["minecraft:pillager", "minecraft:vindicator"], 10, 6),
    "sappers": (["minecraft:creeper", "minecraft:zombie"], 15, 4),
    "horde": (["minecraft:zombie", "minecraft:skeleton", "minecraft:spider", "minecraft:witch", "minecraft:vindicator"], 25, 3),
}
RAID_RULES = ["mobs", "level", "weight", "by_day"]  # a raid's own settings: each is the setting "<raid>_<rule>"


def mob_name(entity: str) -> str:
    return entity.split(":", 1)[1].replace("_", " ").capitalize()
# the mods whose blocks a base cannot work without: raiders leave them standing until the host says otherwise
FEWEST_RAIDERS = 6  # the fewest MineColonies takes as the most raiders in a raid; 0 here is no limit
PROTECTED_MODS = ["hivecraft", "computercraft", "advancedperipherals", "cc_battery", "mekanism", "mekanismgenerators", "create", "refinedstorage", "mffs"]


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
    kind: str  # number, choice, flag, text, many, picks (a list from options, shown as tick boxes in one row), list (ids, typed)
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
    pattern: str = ""  # for a list: what each entry has to look like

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


def raid_fields() -> list[Field]:
    """Each raid's own settings, set beside it in its row of the page."""
    fields = []
    for raid, (mobs, level, weight) in RAID_DEFAULTS.items():
        on = when("raid_types", raid)
        fields += [
            Field(f"hivecraft.raids.raid_rules.{raid}_mobs", "picks", "Mobs", list(mobs), options={mob: mob_name(mob) for mob in mobs}, when=on),
            number(f"hivecraft.raids.raid_rules.{raid}_level", "From colony raid level", 1, 100, 1, level, when=on),
            number(f"hivecraft.raids.raid_rules.{raid}_weight", "Weight", 1, 20, 1, weight, when=on),
            flag(f"hivecraft.raids.raid_rules.{raid}_by_day", "By day too", False, when=on),
        ]
    return fields


JOINS = {"smallest": "The smallest team", "choose": "A team of their choice", "host": "The team the host picks", "random": "A team at random"}

GROUPS: list[tuple[str, str, list[Field]]] = [
    ("world", "World", [
        Field("world.world_name", "text", "World name", "HiveCraft"),
        Field("world.seed", "text", "Seed", "", help="Empty for a random one.", before_world=True),
        choice("world.difficulty", "Difficulty", {"normal": "Normal", "hard": "Hard"}, "normal"),
        flag("world.starving_to_death", "Starving can kill", True),
        flag("world.afk_starves", "AFK starves", False, help="AFK time is set on the Mod page, under HiveCraft."),
        choice("world.player_starting_resources", "Starting resources",
               {"minimal": "Minimal", "standard": "Standard", "generous": "Generous", "quickstart": "Quickstart"}, "standard"),
        number("world.village_waystones_kept", "Village waystones kept (%)", 0, 100, 5, 50, before_world=True),
        choice("world.spawning", "Spawning", {"teams": "Each team in a zone of its own", "shared": "Everyone together", "random": "Every player at random"}, "teams", before_world=True),
        number("world.team_spawn_distance", "Team zones apart (blocks)", 500, 10000, 500, 2000, when=when("spawning", "teams"), before_world=True),
        number("world.random_spawn_distance", "Farthest from the world's spawn (blocks)", 100, 10000, 100, 1500, when=when("spawning", "random"), before_world=True),
        number("system.pregeneration_radius", "Spawn zone generation (blocks, 0 = off)", 0, 2048, 128, 512, off="off", before_world=True),
        choice("world.player_start_type", "Players may move", {"equal": "Equal", "any": "Any"}, "equal"),
        number("world.insomnia_days", "Days without sleep before phantoms (0 = never)", 0, 20, 1, 5, off="never",
               help="The game never sends phantoms before 3 days: 1 and 2 count as 3."),
        number("world.sleeping_percentage", "Players asleep to skip the night (%)", 1, 100, 1, 50),
        choice("world.commands", "Voting on commands", {"off": "Off", "online_vote": "By vote of the players online", "player_vote": "By vote of all players",
                                                         "starting_vote": "By vote of all starting players"}, "online_vote"),
        number("world.command_vote_percent", "Votes needed for a command (%)", 1, 100, 1, 51, when=when("commands", "online_vote", "player_vote", "starting_vote")),
        flag("world.host_commands", "Host may use commands", False),
        number("world.player_lives", "Player lives (0 = unlimited)", 0, 20, 1, 0, off="unlimited"),
        number("world.team_lives", "Team lives stockpile (0 = none)", 0, 100, 1, 0, off="none"),
        choice("world.lives_drain", "Lives are taken", {"team_first": "From the team first", "team_last": "From the team last"}, "team_last"),
        flag("world.buying_lives", "Lives can be traded", False),
        number("world.forfeit_days", "Found a colony within (days, 0 = no limit)", 0, 30, 1, 21, off="off"),
    ]),
    ("teams", "Teams", [
        number("teams.max_players", "Max Players in the Game", 1, MOST_PEOPLE, 1, 8),
        number("teams.max_starting_spectators", "Max Spectators in the game", 0, MOST_PEOPLE, 1, 0),
        number("teams.max_players_per_team", "Max Players on one team", 1, MOST_PEOPLE, 1, 4),
        choice("teams.new_players", "When a new player joins", JOINS, "smallest"),
        choice("teams.team_switching", "Switching teams", {"off": "Off", "limited": "Limited", "on": "On"}, "off"),
        choice("teams.team_switching_limit", "A player may switch", {"losing_team": "To a losing team", "host": "When the host decides"}, "losing_team",
               when=when("team_switching", "limited")),
        flag("teams.alliances", "Alliances", False),
        flag("teams.alliance_changing", "Alliances can change", True, when=when("alliances", True)),
        flag("teams.friendly_fire", "Friendly fire", False),
        number("teams.daily_declarations", "Daily Declarations (0 = unlimited)", 0, 20, 1, 1, off="unlimited"),
        number("teams.social.player_daily_post_limit", "Player Daily Post Limit (0 = unlimited)", 0, 100, 1, 5, off="unlimited"),
        choice("teams.defeated_players", "Players of a defeated team", {"defeated_team": "Go to the Defeated team", "reassign": "Join a team still playing"}, "defeated_team"),
        choice("teams.defeated_players_join", "They join", {"losing": "The losing team"} | JOINS, "losing", when=when("defeated_players", "reassign")),
        Field("teams.defeated_team.name", "text", "The Defeated team's name", "Defeated", when=when("defeated_players", "defeated_team")),
        choice("teams.defeated_team.players", "The Defeated team's players", {"spectate": "Watch", "play": "Play on"}, "spectate", when=when("defeated_players", "defeated_team")),
        number("teams.claimed_chunks_per_team", "Claimed chunks per team", 100, 2000, 100, 2000),
    ]),
    ("win", "Win", [
        Field("win_conditions.conditions", "many", "Ways to win", [], options={
            "time_limit": "Time limit", "score": "Score", "deathmatch": "Deathmatch", "wonder": "Wonder",
            "capture_the_flag": "Capture the flag", "regicide": "Regicide", "technology": "Technology", "exodus": "Exodus"}),
        number("win_conditions.length_days", "Game length (days)", 5, 200, 5, 100, when=when("conditions", "time_limit")),
        choice("win_conditions.tiebreak", "Tiebreakers", {"score_population": "Score, then population", "population_score": "Population, then score"}, "score_population", when=when("conditions", "time_limit")),
        number("win_conditions.score_goal", "Score to reach", 1000, 1000000, 1000, 10000, when=when("conditions", "score")),
        flag("win_conditions.complete_kill", "Complete kill required", True, when=when("conditions", "deathmatch")),
        flag("win_conditions.wonder_random_build", "Random build", False, when=when("conditions", "wonder")),
        number("win_conditions.wonder_hold_days", "Wonder must stand (days)", 0, 30, 1, 3, when=when("conditions", "wonder")),
        number("win_conditions.flags_for_victory", "Flags for victory", 1, 20, 1, 3, when=when("conditions", "capture_the_flag")),
        number("win_conditions.flag_return_seconds", "Flag return time (s)", 0, 600, 5, 30, when=when("conditions", "capture_the_flag")),
        flag("win_conditions.players_carry_flags", "Players can carry flags", True, when=when("conditions", "capture_the_flag")),
        choice("win_conditions.regicide_rule", "A team is defeated by", {"bloodline": "Bloodline", "headcount": "Headcount"}, "bloodline", when=when("conditions", "regicide")),
        number("win_conditions.regent_headcount", "Regents to kill", 1, 20, 1, 3, when=when("regicide_rule", "headcount")),
        flag("win_conditions.tradeable_technologies", "Tradeable technologies", False, when=when("conditions", "technology")),
        flag("win_conditions.complete_tech_tree", "Complete tech tree required", True, when=when("conditions", "technology")),
        number("win_conditions.exodus_after_days", "Ship arrives after (days)", 5, 200, 5, 50, when=when("conditions", "exodus")),
        number("win_conditions.exodus_colonists", "Colonists to board", 5, 500, 5, 50, when=when("conditions", "exodus")),
        choice("win_conditions.exodus_ship", "The ship lands", {"spawn": "At spawn", "random": "At a random place"}, "spawn", when=when("conditions", "exodus")),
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
        flag("hivecraft.pocket_computers", "Pocket computers", True),
        number("hivecraft.colonies_for_difficulty", "Difficulty rises once this many teams have a colony", 1, MAX_TEAMS, 1, 1),
        number("hivecraft.mob_difficulty_cap", "Mob difficulty cap (0 = unlimited)", 0, 80, 5, 0, off="unlimited"),
        number("hivecraft.difficulty_per_day", "Difficulty gained per day", 0, 2, 0.1, 0.5),
        flag("hivecraft.raids.raids", "Raids", True),
        number("hivecraft.raid_difficulty", "Raid difficulty (x)", 0.5, 3, 0.1, 1.5, when=when("raids", True)),
        number("hivecraft.raids.raid_nights_average", "Nights between raids, on average", 1, 50, 1, 14, when=when("raids", True)),
        number("hivecraft.raids.raid_nights_minimum", "Nights between raids, at least", 1, 30, 1, 10, when=when("raids", True)),
        number("hivecraft.raids.max_raiders", "Most raiders in a raid (0 = no limit)", 0, 400, 1, 80, off="unlimited", when=when("raids", True),
               help=f"Otherwise {FEWEST_RAIDERS} at least."),
        flag("hivecraft.raids.raiders_break_blocks", "Raiders break blocks", True, when=when("raids", True)),
        flag("hivecraft.raids.raiders_break_doors", "Raiders break doors", True, when=when("raids", True)),
        Field("hivecraft.raids.raid_protected_mods", "list", "Mods raiders cannot break", PROTECTED_MODS, when=when("raids", True), pattern=MOD_ID),
        Field("hivecraft.raids.raid_protected_blocks", "list", "Blocks and doors raiders cannot break", [], when=when("raids", True), pattern=BLOCK_ID),
        Field("hivecraft.raids.raid_types", "many", "Raid types", list(RAID_TYPES), options=RAID_TYPES, when=when("raids", True)),
        *raid_fields(),
        flag("hivecraft.colony.no_colony_explosions", "No explosions in colonies", True),
        flag("hivecraft.colony.mob_explosions", "Mob explosions in colonies", True, when=when("no_colony_explosions", False)),
        flag("hivecraft.colony.players_harm_colonists", "Players may harm colonists", True),
        choice("hivecraft.colony.enemy_colony_entry", "Entering a non-allied team's colony", {"on": "Allowed", "drain": "Allowed, with a drain", "off": "Not allowed"}, "on"),
        number("hivecraft.colony.colony_drain", "Drain (1 to 10)", 1, 10, 1, 3, when=when("enemy_colony_entry", "drain")),
        flag("hivecraft.colony.colony_drain_kills", "The drain can kill", True, when=when("enemy_colony_entry", "drain")),
        flag("hivecraft.colony.potion_of_trespass", "Potion of Trespass", False),
        number("hivecraft.colony.trespass_potions_per_team", "Potions of Trespass a team may hold (0 = unlimited)", 0, 64, 1, 4, off="unlimited", when=when("potion_of_trespass", True)),
        number("hivecraft.officers.hive_officers", "Officers per team", 0, 50, 1, 10),
        flag("hivecraft.officers.officers_enchant_equipment", "Officers' equipment can be enchanted", True),
        flag("hivecraft.host_record_access", "Host can open the game record before the game ends", False),
        number("hivecraft.afk_seconds", "Global AFK Detection Time (seconds)", 10, 3600, 10, 90, help="Team Automations may set their own AFK time limits."),
    ]),
    ("config", "Config", [
        number("system.view_distance", "View distance (chunks)", 4, 24, 1, 10),
        number("system.simulation_distance", "Simulation distance (chunks)", 5, 24, 1, 8),
        number("system.max_hives", "Max Hives in the game", 1, MAX_TEAMS, 1, 1),
        number("system.active_chunks_per_team", "Active chunks per team", 25, 500, 25, 125),
        number("system.max_active_citizens", "Max active citizens per hive", 25, 500, 25, 250),
        number("system.record_position_seconds", "Record position timer (seconds)", 5, 600, 5, 15),
        number("system.stat_snapshot_minutes", "Stat snapshot (minutes)", 1, 60, 1, 5),
        number("system.computer_ms_per_tick", "Computer time per tick (ms)", 1, 50, 1, 10),
        number("system.block_scan_cooldown", "Block scanner cooldown (s)", 1, 10, 0.5, 1),
        number("system.entity_scan_cooldown", "Entity scanner cooldown (s)", 1, 10, 0.5, 1),
        number("system.scan_free_radius", "Scanner free radius (blocks)", 8, 24, 1, 8),
        number("system.scan_max_radius", "Scanner max radius (blocks)", 8, 64, 4, 24),
        number("system.team_limits.computers_per_team", "Computers per team", 5, 200, 5, 50),
        number("system.team_limits.turtles_per_team", "Turtles per team", 5, 200, 5, 50),
        number("system.team_limits.geo_scanners_per_team", "Geo scanners per team (0 = unlimited)", 0, 32, 1, 8, off="unlimited"),
        number("system.team_limits.environment_detectors_per_team", "Environment detectors per team (0 = unlimited)", 0, 32, 1, 8, off="unlimited"),
        number("system.team_limits.geo_scans_per_minute_per_team", "Geo scans per minute per team", 10, 600, 10, 60),
        number("system.team_limits.environment_scans_per_minute_per_team", "Environment scans per minute per team", 10, 600, 10, 60),
        # 0 = not allowed: the game is told so in its own words ("chunk_loading_turtles": false), see game_json
        number("system.team_limits.chunk_loading_turtles_per_team", "Max chunk-loading turtles per team", 0, 50, 1, 4),
        choice("system.backups", "Backups", {"off": "Off", "play": "After hours of play", "daily": "At set times each day"}, "play"),
        number("system.backup_hours", "Backup every (hours of play)", 1, 48, 1, 1, when=when("backups", "play")),
        choice("system.backups_per_day", "Backups a day", {str(n): str(n) for n in BACKUPS_PER_DAY}, "1", when=when("backups", "daily")),
        choice("system.backup_at", "First backup at", {time: time for time in CLOCK}, "04:00", when=when("backups", "daily")),
        # on or off, and no more: the game keeps the maps up to date by itself, a player of each team a minute
        # (mod 2.42.0). A setup from before, which said "play" or "real" and a number of hours, reads as on (known)
        choice("system.map_pull", "The app fetches the map", {"on": "Yes", "off": "Never"}, "on"),
        flag("system.scheduled_downtime", "Scheduled downtime", False),
        choice("system.downtime_at", "Downtime starts at", {time: time for time in CLOCK}, "04:00", when=when("scheduled_downtime", True)),
        number("system.downtime_hours", "Downtime lasts (hours)", 1, 12, 1, 1, when=when("scheduled_downtime", True)),
    ]),
    ("network", "Network", [
        number("network.port", "Game port", 1024, 65535, 1, 25565),
        number("network.api.api_requests_per_minute_per_team", "Requests a minute, per team", 60, 6000, 60, 600),
        number("network.api.api_requests_per_minute_per_computer", "Requests a minute, per computer", 10, 600, 10, 60),
        number("network.api.api_storage_mb_per_team", "Stored data per team (MB)", 100, 10000, 100, 1000),
        number("network.websockets.websocket_connections_per_team", "Live connections per team", 1, 64, 1, 8),
        number("network.websockets.websockets_per_computer", "Live connections per computer", 1, 16, 1, 4),
        number("network.websockets.websocket_messages_per_second", "Messages a second, per connection", 1, 60, 1, 10),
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
        "scan_free_radius", "scan_max_radius",
        "record_position_seconds", "stat_snapshot_minutes"]),
    ("teams", "Teams", [
        "alliances", "alliance_changing", "max_players_per_team", "new_players", "team_switching", "team_switching_limit", "friendly_fire",
        "daily_declarations", "player_daily_post_limit",
        "defeated_players", "defeated_players_join", "name", "players", "claimed_chunks_per_team"]),
    ("world", "World", [
        "world_name", "seed", "difficulty", "starving_to_death", "afk_starves", "player_starting_resources", "village_waystones_kept", "spawning", "team_spawn_distance", "random_spawn_distance",
        "pregeneration_radius", "player_start_type", "insomnia_days", "sleeping_percentage", "commands", "command_vote_percent", "host_commands"]),
    ("victory", "Victory", [
        "conditions", "length_days", "tiebreak", "score_goal", "complete_kill", "wonder_random_build", "wonder_hold_days",
        "flags_for_victory", "flag_return_seconds", "players_carry_flags", "regicide_rule", "regent_headcount",
        "tradeable_technologies", "complete_tech_tree", "exodus_after_days", "exodus_colonists", "exodus_ship",
        "allied_victory", "joint_winners", "sudden_death_grace_minutes", "forfeit_days",
        "player_lives", "team_lives", "lives_drain", "buying_lives"]),
    ("mod", "Mod", [
        "turtle_fuel_limit", "advanced_turtle_fuel_limit", "computer_disk_kb", "advanced_computer_disk_kb", "capturable_turtles", "pocket_computers",
        "colonies_for_difficulty", "mob_difficulty_cap", "difficulty_per_day",
        "no_colony_explosions", "mob_explosions", "players_harm_colonists", "enemy_colony_entry", "colony_drain", "colony_drain_kills",
        "potion_of_trespass", "trespass_potions_per_team",
        "hive_officers", "officers_enchant_equipment", "host_record_access", "afk_seconds",
        "raids", "raid_difficulty", "raid_nights_average", "raid_nights_minimum", "max_raiders",
        "raiders_break_blocks", "raiders_break_doors", "raid_protected_mods", "raid_protected_blocks",
        "raid_types", *(f"{raid}_{rule}" for raid in RAID_DEFAULTS for rule in RAID_RULES)]),
    ("network", "Network and upkeep", [
        "port", "api_requests_per_minute_per_team", "api_requests_per_minute_per_computer", "api_storage_mb_per_team",
        "websocket_connections_per_team", "websockets_per_computer", "websocket_messages_per_second", "websocket_message_kb",
        "backups", "backup_hours", "backups_per_day", "backup_at", "map_pull",
        "scheduled_downtime", "downtime_at", "downtime_hours"]),
]
SECTIONS: list[tuple[str, str, list[Field]]] = [(section, label, [FIELDS[name] for name in names]) for section, label, names in LAYOUT]
SECTION_IDS = [section for section, _, _ in LAYOUT]
assert sorted(SIZE + [name for _, _, names in LAYOUT for name in names]) == sorted(FIELDS), "every setting is on one page, once"
# A page's settings are in groups: each of these starts one, a box with this name over it.
HEADINGS = {"view_distance": "World and chunks", "computer_ms_per_tick": "Computers and turtles", "geo_scanners_per_team": "Scanners",
            "alliances": "Team rules", "player_daily_post_limit": "Player Social Media Limits", "defeated_players": "Defeated teams", "claimed_chunks_per_team": "Land",
            "world_name": "The world", "spawning": "Spawning", "insomnia_days": "Sleep", "commands": "Commands",
            "conditions": "Ways to win", "allied_victory": "Allied victory", "forfeit_days": "Forfeit", "player_lives": "Lives",
            "turtle_fuel_limit": "Computers and Turtles", "colonies_for_difficulty": "Colony difficulty",
            "no_colony_explosions": "Colony protection", "hive_officers": "HiveCraft", "record_position_seconds": "Game record", "raids": "Raids", "raid_types": "Raid types",
            "port": "Joining the game", "api_requests_per_minute_per_team": "Computers asking this app",
            "websocket_connections_per_team": "Computers staying connected to this app",
            "backups": "Backups", "map_pull": "The map", "scheduled_downtime": "Daily downtime"}
# What a page is for, in a line or two over its settings; a page not here needs no introduction.
INTROS = {
    "network": "How players reach the game, how much the computers players build in it may use this app, and the upkeep the game does "
               "by itself. The starting values suit most games: if you are not sure, leave this page as it is and Continue.",
}

# What each setting is, in a line: the Description column of the Set up game page. A Field's own `help`
# is added after it, and then the page adds what its present value means (SAYS).
DESCRIPTIONS: dict[str, str] = {
    "max_players": "How many players the game has room for, across all teams.",
    "max_starting_spectators": "How many people may join only to watch, on top of the players. They take no part in the game.",
    "view_distance": "How far each player is sent the world, in chunks. Costs memory for every player online.",
    "simulation_distance": "How far around each player the world keeps running: crops, mobs, machines. Costs tick time for every player online.",
    "max_hives": "How many hives the game may have at once. Never fewer than the teams that may have one.",
    "active_chunks_per_team": "Claimed chunks a team may keep running while none of its players is near. Only a team's leader can claim chunks and keep them loaded.",
    "max_active_citizens": "How many of a hive's citizens work at once; the rest wait their turn.",
    "record_position_seconds": "How often the app keeps where every player is, for the game's record. The game says where they are every five seconds, so nothing shorter than that is kept.",
    "stat_snapshot_minutes": "How often the app writes down every team's score and every player's statistics: the points of the Score page's graph, and of the record.",
    "afk_seconds": "How long a player stands idle (no moving, turning or clicking) before they count as away from their keyboard. Team Automations may set their own AFK time limits.",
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
    "chunk_loading_turtles_per_team": "How many of a team's turtles may keep the chunk they are in running. Counted on top of a team's active chunks. A team at the limit can craft no more. A chunk-loading turtle captured by another team still counts for the team it was taken from. To capture an enemy turtle it has to be mined, then placed in the capturing team's HiveMind with an RC Module installed.",
    "village_waystones_kept": "How many of the waystones that villages are made with are kept, in a hundred. One that is not kept leaves a single Waystone Fragment where it stood; three fragments make a waystone, and nothing else does. Which villages keep theirs follows from the seed. Wild waystones outside villages are not thinned.",
    "pregeneration_radius": "How far around each spawn the world is made before play starts, so exploring there does not slow the game: round the middle of each team's zone where teams have zones of their own, round the world's spawn otherwise. Nobody can move until it is done.",
    "max_players_per_team": "The most players one team may have.",
    "new_players": "Which team someone joining for the first time is put in, unless a place is kept for them.",
    "team_switching": "Whether players may move to another team during the game.",
    "team_switching_limit": "What limits a switch.",
    "alliances": "Whether teams may be allied.",
    "alliance_changing": "Whether alliances can be made and broken during the game.",
    "friendly_fire": "Whether players can hurt others of their own team.",
    "daily_declarations": "How many declarations one team may make in a day of the world. A declaration is a line a team says to everyone, made on the Events page once two thirds of the team vote for it. One that fails its vote does not count.",
    "player_daily_post_limit": "How many posts one player may put on the Social page in a day of the world. A photo or video kept in the player's own reel is not a post, and does not count.",
    "defeated_players": "What becomes of a team's players once the team is out of the game.",
    "defeated_players_join": "Which team a defeated player is moved to.",
    "name": "What the team of defeated players is called.",
    "players": "What the Defeated team's players may do.",
    "claimed_chunks_per_team": "How many chunks one team may claim as its own. Only its leader can claim. Claiming costs the server nothing.",
    "world_name": "The world's name, as the game and this app show it.",
    "seed": "The seed the world is made from.",
    "difficulty": "Minecraft's own difficulty.",
    "player_start_type": "When players are let go at the start of the game.",
    "spawning": "Where players first appear.",
    "team_spawn_distance": "How far apart the teams' own zones are.",
    "random_spawn_distance": "The farthest from the world's spawn a player can be put at their start. Each is put somewhere at random inside that distance.",
    "player_starting_resources": "What each player starts the game holding.",
    "commands": "Whether players may vote to have a command run in the game, and who must agree to one. A player calls a vote with /hivecraft vote call <command>, and the rest answer /hivecraft vote yes or no.",
    "command_vote_percent": "The share of votes a command needs to be run.",
    "host_commands": "Whether the host may run commands in the game alone, with no vote.",
    "starving_to_death": "Whether hunger can take a player's last health.",
    "afk_starves": "Whether a player who is away from their keyboard goes on getting hungry. How long a player stands idle before they count as away is the Global AFK Detection Time (the Mod page, under HiveCraft).",
    "insomnia_days": "How long a player can go without sleeping before phantoms come for them.",
    "sleeping_percentage": "The share of players who must be in bed for the night to pass.",
    "player_lives": "How many times each player may die before they are out.",
    "team_lives": "Lives a team keeps in a stockpile, shared among its players.",
    "lives_drain": "Which lives a death takes first.",
    "buying_lives": "Whether lives can be traded during the game.",
    "forfeit_days": "How long a team has to found its colony. A team must found its hive first: a woken HiveMind gives the team land, and its colony can only be founded on that land. A team with no colony by then forfeits.",
    "conditions": "What wins the game: more than one can be on, and none is a game with no winner. Once it is won the world stays open, so players can keep a copy.",
    "length_days": "How many days the game lasts under a time limit.",
    "tiebreak": "What decides between teams level when time runs out.",
    "score_goal": "The score a team must reach to win.",
    "complete_kill": "What it takes to put a team out of a deathmatch.",
    "wonder_random_build": "Whether each team is given a build order for its wonder at random.",
    "wonder_hold_days": "How long a finished wonder must stand before it wins.",
    "flags_for_victory": "How many flags a team must capture to win.",
    "flag_return_seconds": "How long a player must stand at, or carry, their own team's flag for it to go back to its place.",
    "players_carry_flags": "Who may carry a flag.",
    "regicide_rule": "What it takes to defeat a team. Each team starts with a regent, a special citizen of its colony, who must be assassinated.",
    "regent_headcount": "How many of a team's regents must be killed before the team is defeated.",
    "tradeable_technologies": "Whether teams can trade the technologies they have researched.",
    "complete_tech_tree": "How much of the technology tree a team must research to win.",
    "exodus_after_days": "How many days into the game the ship arrives. Until then nobody can leave.",
    "exodus_colonists": "How many of its colonists a team must get aboard the ship to win.",
    "exodus_ship": "Where the ship comes down when it arrives.",
    "allied_victory": "Whether allied teams win together.",
    "joint_winners": "How one winner is found among allied teams that would win together.",
    "sudden_death_grace_minutes": "How long teams have to get ready before sudden death begins.",
    "turtle_fuel_limit": "The most fuel a turtle can hold.",
    "advanced_turtle_fuel_limit": "The most fuel an advanced turtle can hold.",
    "computer_disk_kb": "How much a computer can store.",
    "advanced_computer_disk_kb": "How much an advanced computer can store.",
    "host_record_access": "The app keeps a record of the whole game for its wrap-up: where every player was, what each did, every kill and death with its place, and how each team's map grew. It is locked until the game ends. On, the host may open it before then, for debugging: it can break the game, since it shows where everyone is, so the host is warned each time and every player is told in chat that it was opened. Fixed once the world is created.",
    "capturable_turtles": "Whether a team can take another team's turtles for its own.",
    "pocket_computers": "Whether pocket computers are in the game. Each player may have one: nobody else can carry it, and they can craft another only once it is destroyed or used up in a recipe. One kept in a chest is still theirs.",
    "colonies_for_difficulty": "Mob difficulty starts to rise once this many teams have founded a colony.",
    "mob_difficulty_cap": "The highest mob difficulty can rise to. It follows the town hall of the most advanced colony: level 1 runs from 0 to 15, level 2 to 30, level 3 to 45, level 4 to 60 and level 5 to 80, the top of the scale. A cap holds it below that.",
    "difficulty_per_day": "How much mob difficulty rises each day.",
    "raids": "Whether colonies are raided at all.",
    "raid_difficulty": "How hard raids on colonies are, as a multiple of the usual.",
    "raid_nights_average": "How many nights pass between one raid on a colony and the next, on average.",
    "raid_nights_minimum": "The fewest nights a colony is left alone after a raid. No more than the average.",
    "max_raiders": "The most raiders one raid can bring. Raids grow with the colony, up to this.",
    "raiders_break_blocks": "Whether raiders can break through walls and other blocks to get in.",
    "raiders_break_doors": "Whether raiders can break down doors.",
    "raid_protected_mods": "Raiders never break a block or door from one of these mods, whatever the two settings above say: the machines and computers a base cannot work without. Mod ids, separated by commas.",
    "raid_protected_blocks": "Single blocks and doors raiders never break, beside the mods above. Block ids, separated by commas, as in minecraft:iron_door.",
    "raid_types": "Which kinds of raid can come, each with its own rules beside it, starting as the pack sends it. Untick one and it is never sent; with none ticked there are no raids.",
    **{f"{raid}_mobs": f"The mobs a {RAID_TYPES[raid]} raid is made of. Untick one and its place in the raid is left empty." for raid in RAID_DEFAULTS},
    **{f"{raid}_level": f"The colony raid level from which a {RAID_TYPES[raid]} raid can be sent. A colony's raid level rises as it grows." for raid in RAID_DEFAULTS},
    **{f"{raid}_weight": f"How often a {RAID_TYPES[raid]} raid is the one sent, against the other raids a colony is ready for: twice the weight, twice as often." for raid in RAID_DEFAULTS},
    **{f"{raid}_by_day": f"Whether a {RAID_TYPES[raid]} raid can come by day as well as by night." for raid in RAID_DEFAULTS},
    "hive_officers": "Hive Officers: how many of a team's MineColonies citizens may be upgraded to Officers. Officers are advanced citizens; they count among the hive's active citizens.",
    "officers_enchant_equipment": "Whether the equipment Officers carry can be enchanted.",
    "no_colony_explosions": "Whether explosions are stopped inside a colony's borders.",
    "mob_explosions": "Whether mobs that explode, such as creepers, can still do so inside a colony.",
    "players_harm_colonists": "Whether players can hurt and kill colonists.",
    "enemy_colony_entry": "What happens to a player who walks into the colony of a team theirs is not allied with.",
    "colony_drain": "How fast health and experience drain from a player inside an enemy colony: 1 is slow, 10 is quick.",
    "colony_drain_kills": "Whether the drain can take a player's last health.",
    "potion_of_trespass": "Whether the Potion of Trespass can be crafted. A player who drinks one can enter an enemy colony for a while, without being drained or sent out. It can be on while entering is allowed, when it has nothing to do: entering can be changed later.",
    "trespass_potions_per_team": "The most Potions of Trespass a team may hold in its inventories at once, all its players together.",
    "port": "The number at the end of the address players join on, as in my.server.address:25565. At 25565, Minecraft's own, they need not type it. Change it only if something else on this machine already uses that number; your router has to let it through for players outside your home.",
    "api_requests_per_minute_per_team": "A computer in the game can ask this app to keep or fetch data; each time it asks is one request. This is how many a minute all of one team's computers may make together. Past it, their requests are refused until the minute is up, so one team cannot slow the app for the rest.",
    "api_requests_per_minute_per_computer": "How many requests a minute a single computer may make, so one runaway program cannot use up its whole team's share.",
    "api_storage_mb_per_team": "How much data a team's computers may keep in this app. A full team has to delete something before it can keep more.",
    "websocket_connections_per_team": "A live connection stays open between a computer and this app, so each can send the other a message at once, without the computer asking again and again. This is how many one team may have open together.",
    "websockets_per_computer": "How many live connections a single computer may have open at once.",
    "websocket_messages_per_second": "How many messages a second one live connection may carry. More than that are dropped.",
    "websocket_message_kb": "The biggest single message a live connection may carry. 128 KB is a few pages of text.",
    "backups": "Whether the game saves a copy of the world by itself, to go back to if something goes wrong, and when.",
    "backup_hours": "How many hours of play pass between one backup and the next. Time with nobody playing does not count.",
    "backups_per_day": "How many backups are taken each day, spread evenly through it.",
    "backup_at": "The time of the day's first backup, by the clock of the machine the game runs on.",
    "map_pull": "Whether this app fetches the map from the game. Each player's own JourneyMap is fetched, from their own game while they are online, and kept up to date by itself: every minute one player of each team is asked for what changed, each in turn. It makes the team's map on the app's Map page.",
    "scheduled_downtime": "Whether the game closes for a while at the same time every day, so nobody can play then: a nightly break, for example.",
    "downtime_at": "When the daily downtime begins, by the clock of the machine the game runs on.",
    "downtime_hours": "How long the game stays closed each day.",
}
assert set(DESCRIPTIONS) == set(FIELDS), "every setting has a description"

# What a setting's present value means, by the value as text ("true", "0", a choice's own word): the page
# adds it to the description, so the words change as the value does. For a "many", what each option is.
SAYS: dict[str, dict[str, str]] = {
    "max_starting_spectators": {"0": "Now 0: spectators are not allowed."},
    "chunk_loading_turtles_per_team": {"0": "Now 0: turtles may not load chunks."},
    "geo_scanners_per_team": {"0": "Now 0: a team may have any number of geo scanners. Its scans a minute still hold."},
    "environment_detectors_per_team": {"0": "Now 0: a team may have any number of environment detectors. Its scans a minute still hold."},
    "difficulty": {"normal": "Normal: mobs hit as hard as usual.", "hard": "Hard: mobs hit harder, and zombies break down doors."},
    "starving_to_death": {"true": "On: a player with no food left dies of hunger.", "false": "Off: hunger stops at half a heart."},
    "afk_starves": {"true": "On: a player who is away gets hungry like any other.", "false": "Off: a player who is away gets no hungrier, and hunger does not hurt them, until they are back."},
    "player_starting_resources": {
        "minimal": "Minimal: nothing at all.",
        "standard": "Standard: a backpack, 3 iron ingots, a stone pickaxe, a stone sword and a selfie camera, and a few each, at random, of torches, planks, logs, apples and bread.",
        "generous": "Generous: a fuller kit, for a quicker start. Not written yet: the standard kit is given.",
        "quickstart": "Quickstart: enough to found a hive straight away. Not written yet: the standard kit is given."},
    "spawning": {"teams": "Each team starts in a zone of its own, the zones evenly round the world's spawn, and its players come back to life there until they sleep in a bed.",
                 "shared": "Everyone starts together, at the world's spawn.",
                 "random": "Every player starts somewhere of their own, at random, no farther from the world's spawn than the setting below."},
    "player_start_type": {
        "equal": "Equal: nobody can move until the spawn zones are generated and every starting player has been online, so all start together. Starting players are ticked on the Teams page.",
        "any": "Any: players can move as soon as the spawn zones are generated. Whoever joins later starts behind."},
    "insomnia_days": {"0": "Now 0: phantoms never come."},
    "commands": {"off": "Off: players cannot vote for a command.",
                 "online_vote": "A command runs once enough of the players online vote for it.",
                 "player_vote": "A command runs once enough of all the game's players vote for it, online or not.",
                 "starting_vote": "A command runs once enough of the starting players vote for it, online or not. Starting players are ticked on the Teams page; whoever joined later has no vote."},
    "host_commands": {"true": "On: the host can run any command, whenever they like.", "false": "Off: the host has no commands of their own."},
    "new_players": {"smallest": "They are put in the team with the fewest players.", "choose": "They pick their own team.",
                    "host": "They wait until the host picks a team for them.", "random": "They are put in a team at random."},
    "team_switching": {"off": "Off: a player stays in their team all game.", "limited": "Limited: a player may switch, but only as the setting below allows.",
                       "on": "On: a player may switch whenever they like."},
    "team_switching_limit": {"losing_team": "To a losing team: a player may move only to a team that is behind their own.",
                             "host": "When the host decides: a player moves only when the host moves them."},
    "alliance_changing": {"true": "On: teams can ally, and break alliances, as the game goes.",
                          "false": "Off: the starting alliances stand all game, and no new ones can be made."},
    "friendly_fire": {"true": "On: teammates can hurt each other.", "false": "Off: teammates cannot hurt each other."},
    "defeated_players": {"defeated_team": "They are moved to one team of all the defeated.", "reassign": "They are moved to a team still in the game."},
    "defeated_players_join": {"losing": "They join the team that is furthest behind of those still in the game.", "smallest": "They join the team with the fewest players.",
                              "choose": "They pick their own team.", "host": "They wait until the host picks a team for them.",
                              "random": "They join a team at random."},
    "players": {"spectate": "Watch: they can only look on.", "play": "Play on: they keep playing, with no team to win for."},
    "daily_declarations": {"0": "Now 0: a team may make any number in a day."},
    "player_daily_post_limit": {"0": "Now 0: a player may post any number in a day."},
    "player_lives": {"0": "Now 0: players have unlimited lives."},
    "team_lives": {"0": "Now 0: teams have no stockpile."},
    "lives_drain": {"team_first": "A death takes one from the team's stockpile while it has any, then the player's own.",
                    "team_last": "A death takes one of the player's own lives while they have any, then one from the team's stockpile."},
    "buying_lives": {"true": "On: lives can be traded.", "false": "Off: lives stay with whoever started the game with them."},
    "forfeit_days": {"0": "Now 0: there is no limit."},
    "mob_difficulty_cap": {"0": "Now 0: no cap, so it can rise to 80."},
    "max_raiders": {"0": "Now 0: no limit: a raid is as big as the colony makes it."},
    "trespass_potions_per_team": {"0": "Now 0: a team may hold any number."},
    "conditions": {
        "time_limit": "The game ends after a set number of days; the tiebreakers decide who has won.",
        "score": "The first team to reach the score set wins.",
        "deathmatch": "The last team standing wins.",
        "wonder": "The first team to build its wonder, and keep it standing, wins.",
        "capture_the_flag": "A team wins by capturing other teams' flags.",
        "regicide": "Each team starts with a regent, a special citizen of its colony. A team whose regents are assassinated is defeated; the last team with one wins.",
        "technology": "The first team to finish its research wins.",
        "exodus": "A ship arrives after a set number of days. The first team to get enough of its colonists aboard leaves the world, and wins."},
    "exodus_ship": {"spawn": "At spawn: every team knows where the ship will be, and how far it has to bring its colonists.",
                    "random": "At a random place: nobody knows where until it lands, and the race begins from there."},
    "tradeable_technologies": {"true": "On: a team can trade a technology it has researched to another team.",
                               "false": "Off: every team must research its technologies itself."},
    "complete_tech_tree": {"true": "On: a team must research every technology in the tree.",
                           "false": "Off: reaching the last technology is enough, by any path."},
    "raids": {"true": "On: colonies are raided.", "false": "Off: no colony is ever raided."},
    "raiders_break_blocks": {"true": "On: raiders can break their way in.", "false": "Off: walls keep raiders out."},
    "raiders_break_doors": {"true": "On: raiders can break doors down.", "false": "Off: a closed door stops raiders."},
    "no_colony_explosions": {"true": "On: nothing explodes inside a colony.", "false": "Off: TNT and the like explode inside a colony as anywhere else."},
    "mob_explosions": {"true": "On: creepers and other mobs explode inside a colony.", "false": "Off: mobs cannot explode inside a colony; TNT and the like still can."},
    "players_harm_colonists": {"true": "On: colonists can be hurt and killed by players.", "false": "Off: players cannot hurt colonists."},
    "enemy_colony_entry": {"on": "Allowed: players can walk into any colony.",
                           "drain": "Allowed, with a drain: a player inside an enemy colony loses health and experience while there.",
                           "off": "Not allowed: a player who enters an enemy colony is teleported out."},
    "colony_drain_kills": {"true": "On: a player who stays is drained to death.", "false": "Off: the drain stops at half a heart."},
    "officers_enchant_equipment": {"true": "On: Officers' equipment can be enchanted.", "false": "Off: Officers' equipment cannot be enchanted."},
    "raid_types": {
        "shamble": "Zombies, joined by husks in a second wave. The first raid a young colony sees.",
        "crawl": "Spiders and cave spiders, in one wave: they come over walls.",
        "volley": "Skeletons, joined by strays in a second wave: archers, from range.",
        "patrol": "Pillagers, joined by vindicators in a second wave.",
        "sappers": "Creepers, then creepers and zombies: they blow their way in where explosions are allowed.",
        "horde": "Three waves of everything: zombies, skeletons, spiders, witches and vindicators. For a grown colony."},
    **{f"{raid}_by_day": {"true": "On: it can come by day as well.", "false": "Off: it comes at night only."} for raid in RAID_DEFAULTS},
    "potion_of_trespass": {"true": "On: the potion can be made and used.", "false": "Off: the potion cannot be made, so there is no way round the rule above."},
    "complete_kill": {"true": "On: a team is out only once its hive is destroyed and every one of its colonists is dead.",
                      "false": "Off: a team is out as soon as its hive is destroyed."},
    "wonder_random_build": {"true": "On: each team gets a random build order for its wonder; some need a certain biome or the like.",
                            "false": "Off: every team builds the same wonder."},
    "wonder_hold_days": {"0": "Now 0: a wonder wins the moment it is finished."},
    "flag_return_seconds": {"0": "Now 0: a flag goes back the moment its own team touches it."},
    "players_carry_flags": {"true": "On: players and colonists can carry flags.", "false": "Off: only colonists can carry flags."},
    "regicide_rule": {"bloodline": "Bloodline: the regent and every one of their descendants must be killed.",
                      "headcount": "Headcount: a set number of the team's regents must be killed."},
    "tiebreak": {"score_population": "The higher score wins; if level, the bigger population.",
                 "population_score": "The bigger population wins; if level, the higher score."},
    "allied_victory": {"true": "On: allied teams share a win.", "false": "Off: one team wins alone, even among allies."},
    "joint_winners": {"score": "The allied team with the most points wins.", "sudden_death": "The allied teams fight it out."},
    "host_record_access": {"true": "On: the host can open the record while the game runs, and every player is told each time.", "false": "Off: nobody sees the record until the game has ended."},
    "capturable_turtles": {"true": "On: a turtle can be captured by another team.", "false": "Off: a turtle always stays its team's."},
    "pocket_computers": {"true": "On: one for each player.", "false": "Off: none can be crafted, picked up or carried."},
    "backups": {"off": "Off: the world is never backed up by itself.", "play": "A backup is taken after every so many hours of play.",
                "daily": "Backups are taken at set times every day."},
    "map_pull": {"on": "The maps are fetched, and kept up to date as the players play.", "off": "Never: the app shows no maps."},
    "scheduled_downtime": {"true": "On: the game stops for a while every day.", "false": "Off: the game runs whenever the server does."},
}
assert set(SAYS) <= set(FIELDS)
assert all(set(SAYS[f.id]) == {"true", "false"} for f in FIELDS.values() if f.kind == "flag" and f.id != "alliances"), "every switch says what on and off mean"
assert all(set(SAYS[f.id]) == set(f.options) for f in FIELDS.values() if f.id in SAYS and f.kind in ("choice", "many"))
assert all(f.id in SAYS for f in FIELDS.values() if f.kind == "choice" and f.id not in ("backups_per_day", "backup_at", "downtime_at")), "every choice says what each of its values means"


def described(f: Field) -> str:
    return f"{DESCRIPTIONS[f.id]} {f.help}".strip()


# The settings a host can change today while the world runs, in the app (livesettings.py) and nowhere else:
# the mod's numbers (world/SystemSettings.java) less the ones it locks once the game has started.
# tests/test_setup.py reads the mod's source and fails when this disagrees with it.
LIVE = {"view_distance", "simulation_distance", "active_chunks_per_team", "max_active_citizens", "computer_ms_per_tick",
        "computers_per_team", "turtles_per_team", "geo_scanners_per_team", "environment_detectors_per_team",
        "geo_scans_per_minute_per_team", "environment_scans_per_minute_per_team"}
# The settings a host is meant to be able to change once the world is created: the Changeable column of the
# Set up game page. The rule: what teams and players build, plan or program against is fixed (who is in the
# game and how it is won, the world itself, what a turtle or scanner can do); what only tunes how the game
# runs, or how hard it is, can be changed. This is the design. The mod applies LIVE of it today; nothing
# else reaches a world that is already running yet.
CHANGEABLE = LIVE | {
    "max_players", "max_starting_spectators", "new_players", "daily_declarations", "player_daily_post_limit",
    "difficulty", "starving_to_death", "afk_starves", "afk_seconds", "record_position_seconds", "stat_snapshot_minutes", "insomnia_days", "sleeping_percentage",
    "mob_difficulty_cap", "difficulty_per_day", "raid_difficulty",
    "enemy_colony_entry", "colony_drain", "colony_drain_kills", "potion_of_trespass", "trespass_potions_per_team",
    "raids", "raid_types", *(f"{raid}_{rule}" for raid in RAID_DEFAULTS for rule in RAID_RULES), "raid_nights_average", "raid_nights_minimum", "max_raiders", "raiders_break_blocks", "raiders_break_doors",
    "port", "api_requests_per_minute_per_team", "api_requests_per_minute_per_computer", "api_storage_mb_per_team",
    "websocket_connections_per_team", "websockets_per_computer", "websocket_messages_per_second", "websocket_message_kb",
    "backups", "backup_hours", "backups_per_day", "backup_at", "map_pull",
    "scheduled_downtime", "downtime_at", "downtime_hours",
}
assert LIVE <= CHANGEABLE <= set(FIELDS)
# The changeable settings the app keeps by itself, reading the submitted setup each time (events.py): a
# change counts from then on with nothing sent to the game. Left out of the setup's stamp like LIVE, so
# changing one does not hold the game.
APP = {"daily_declarations", "player_daily_post_limit", "record_position_seconds", "stat_snapshot_minutes"}
assert APP <= CHANGEABLE - LIVE
# The settings the app keeps by itself and the game is never told: left out of the setup the game reads, and
# so of its stamp. FIXED of them cannot be changed once a world is paired with the app (submit_setup).
UNTOLD = {"host_record_access"}
FIXED = {"host_record_access"}
assert not UNTOLD & CHANGEABLE and FIXED <= UNTOLD
# written by game_json itself, from other fields, and not straight from their own value
DERIVED = {"tiebreak", "backup_at", "backups_per_day"}
# a team's own files, kept by teamfiles.py: the team names each by its id there and its file name
TEAM_FILES = ["flag", "anthem", "war_cry"]


def default_team(index: int) -> dict:
    colour = COLOURS[index]
    return {"name": f"Team {colour.replace('_', ' ').title()}", "colour": colour, "leader": "", "reserved_for": [], "hive": True, "alliance": 0,
            "flag": None, "anthem": None, "war_cry": None}


def defaults() -> dict:
    values = {f.id: list(f.start) if isinstance(f.start, list) else f.start for f in FIELDS.values()}
    values["teams"] = [default_team(0)]
    values["alliance_names"] = []
    values["defeated_team"] = {"flag": None, "war_cry": None}  # the Defeated team's own files; its name and the rest are settings
    values["starting_players"] = []  # the players the game waits for at its start, where players may move is Equal
    return values


def known(choices: dict) -> dict:
    """A setup that was saved, with what has since stopped being a setting left out and what is new at its
    start: a draft or a preset from before the settings changed still opens."""
    start = defaults()
    values = start | {key: value for key, value in choices.items() if key in start}
    for f in FIELDS.values():  # a value the setting can no longer have goes back to its start
        value = values[f.id]
        if f.kind == "choice" and value not in f.options:
            values[f.id] = f.start
        elif f.kind in ("many", "picks"):
            values[f.id] = [option for option in f.options if isinstance(value, list) and option in value]
        elif f.kind == "list" and not isinstance(value, list):
            values[f.id] = list(f.start)
        elif f.kind == "number" and not (isinstance(value, (int, float)) and not isinstance(value, bool) and f.low <= value <= f.high
                                         and abs(round((value - f.low) / f.step) * f.step + f.low - value) < 1e-6):
            values[f.id] = f.start
    values["teams"] = [default_team(index) | {k: v for k, v in team.items() if k in default_team(index)}
                       for index, team in enumerate(values["teams"][:MAX_TEAMS])]
    if not isinstance(values["defeated_team"], dict):
        values["defeated_team"] = start["defeated_team"]
    if not isinstance(values["starting_players"], list):
        values["starting_players"] = []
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


def file_of(file: Any, what: str, problems: list[str]) -> dict | None:
    """A team's file as it is kept: the id teamfiles.py gave it and its name, or nothing."""
    if file is None:
        return None
    if not (isinstance(file, dict) and isinstance(file.get("id"), int) and not isinstance(file.get("id"), bool)
            and isinstance(file.get("name"), str) and len(file["name"]) <= 100):
        problems.append(f"{what} is a file uploaded to the app (its id and name), or nothing.")
        return None
    return {"id": file["id"], "name": file["name"]}


def checked(sent: dict) -> dict:
    """The values sent, laid over the defaults and put right in type. Raises 422 naming everything wrong."""
    problems: list[str] = []
    values = defaults()
    for key, value in sent.items():
        if key in ("teams", "alliance_names", "defeated_team", "starting_players"):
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
        elif f.kind in ("many", "picks"):
            if not isinstance(value, list) or any(v not in f.options for v in value):
                problems.append(f"{f.label}: a list from {', '.join(f.options)} is needed.")
            else:
                values[key] = [option for option in f.options if option in value]
        elif f.kind == "list":
            if isinstance(value, str):
                value = [part.strip() for part in value.split(",") if part.strip()]
            if not isinstance(value, list) or not all(isinstance(entry, str) for entry in value) or len(value) > MOST_LISTED:
                problems.append(f"{f.label}: a list of {MOST_LISTED} entries at most is needed.")
            else:
                entries = list(dict.fromkeys(entry.strip().lower() for entry in value))
                wrong = [entry for entry in entries if not re.match(f.pattern, entry)]
                if wrong:
                    shape = "a mod's id, as in mekanism" if f.pattern == MOD_ID else "a block's id, as in minecraft:iron_door"
                    problems.append(f'{f.label}: "{wrong[0]}" is not {shape}.')
                else:
                    values[key] = entries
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
    if values["raid_nights_minimum"] > values["raid_nights_average"]:
        problems.append("Nights between raids: the least cannot be more than the average.")
    if 0 < values["max_raiders"] < FEWEST_RAIDERS:
        problems.append(f"Most raiders in a raid: 0 for no limit, or {FEWEST_RAIDERS} at least.")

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
                entry[kind] = file_of(entry[kind], f"{what}: its {kind.replace('_', ' ')}", problems)
            values["teams"].append(entry)
        hive_teams = sum(1 for team in values["teams"] if team["hive"] is True)
        values["max_hives"] = max(values["max_hives"], hive_teams, 1)

    starting = names_of(sent.get("starting_players", []), "Starting players", problems)
    values["starting_players"] = list({name.lower(): name for name in starting}.values())  # each once, whatever its capitals

    defeated = sent.get("defeated_team", values["defeated_team"])
    if not isinstance(defeated, dict):
        problems.append("The Defeated team: its flag and war cry are needed, or nothing for each.")
    else:
        values["defeated_team"] = {kind: file_of(defeated.get(kind), f"The Defeated team: its {kind.replace('_', ' ')}", problems) for kind in ("flag", "war_cry")}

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
        if f.id in DERIVED or f.id in UNTOLD or not applies(f, values):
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
    raids = setup["hivecraft"].get("raids", {})
    rules = raids.pop("raid_rules", {})  # each raid's own settings, by the raid: only the raids that can come
    if "raid_types" in raids:
        raids["raid_rules"] = {raid: {"mobs": rules[f"{raid}_mobs"], "min_colony_level": rules[f"{raid}_level"],
                                      "weight": rules[f"{raid}_weight"], "by_day": rules[f"{raid}_by_day"]} for raid in raids["raid_types"]}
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
    teams["starting_players"] = values["starting_players"]  # who an Equal start waits for
    if "defeated_team" in teams:  # a team like no other: black, led by whoever joins it first, no hive, no alliance, no anthem
        teams["defeated_team"] |= {"hive": False, "colour": "black", "leader": "first_to_join"}
        teams["defeated_team"] |= {kind: file for kind, file in values["defeated_team"].items() if file}

    world["seed"] = world["seed"] or "random"
    world |= {"game_mode": "survival", "seed_biases": {}, "world_type": "default", "generate_structures": True,
              "bonus_chest": False, "data_packs": False, "experiments": False}
    setup["hivecraft"]["rare_drop_percent"] = RARE_DROP_PERCENT
    return setup


def stamp_of(values: dict) -> str:
    """A setup's stamp: a short word that is the same for the same setup and changes when any of it does
    that a world has to be restarted for. The game keeps the stamp of the setup it runs and sends it with
    its heartbeat (game.py). The settings a running world is handed as they change (LIVE, livesettings.py)
    and the ones the app keeps by itself (APP) are left out: changing one does not hold the game."""
    setup = game_json(values)
    for name in LIVE | APP:
        *parents, last = FIELDS[name].path.split(".")
        into = setup
        for part in parents:
            into = into.get(part, {})
        into.pop(last, None)
    return hashlib.sha256(json.dumps(setup, sort_keys=True).encode()).hexdigest()[:16]


def submitted_number(db: Session, name: str) -> int:
    """A number of the submitted setup (its starting value while none is submitted): for the settings the app
    alone acts on, such as how often it keeps the record's positions."""
    row = db.get(GameSetup, 1)
    return int(known(json.loads(row.submitted) if row is not None and row.submitted else {})[name])


def submitted_stamp(db: Session) -> str | None:
    """The stamp of the setup the host has submitted, or None while there is none."""
    row = db.get(GameSetup, 1)
    return stamp_of(known(json.loads(row.submitted))) if row is not None and row.submitted else None


# ---------------------------------------------------------------- the routes


class FormField(BaseModel):
    id: str = Described(description="The setting's name, as it is sent and saved.")
    kind: str = Described(description='"number", "choice" (one of options), "many" (a list from options, each shown in a row of its own with the settings that hang on it beside it) or "picks" (a list from options, shown as tick boxes in one row), "flag" (true or false), "text", or "list" (a list of ids, which may be sent as text separated by commas).')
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
    live: bool = Described(description="Whether the game can already change it while the world runs, from the host's home page in the app (PUT /api/game/settings). The rest of what is changeable is not applied to a running world yet.")
    heading: str | None = Described(description="Where it starts a group of settings on its page: the name of the box the group is in, or empty for a group with only a faint line above it. Null = it carries on the group before it.")


class FormSection(BaseModel):
    id: str
    label: str
    intro: str = Described(description="What the page is for, in a line or two over its settings; empty where it needs none.")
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
    choices: dict = Described(description='The draft: every setting by its id, with "teams" (a list of name, colour, leader, reserved_for, hive, alliance, flag, anthem, war_cry), "alliance_names" (the starting alliances; a team\'s alliance is the number of one, from 1, or 0) "defeated_team" (the flag and war cry of the team of the defeated) and "starting_players" (the Minecraft names of the players the game waits for at its start).')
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
                     changeable=f.id in CHANGEABLE, live=f.id in LIVE, heading=HEADINGS.get(f.id))


@router.get("/setup/form", response_model=Form, summary="The settings a game's setup is made of")
def form() -> Form:
    """For the app's Set up game page: every setting the host can choose, with its kind, range, words and
    starting value, when it applies, what each of its values means, and whether it can be changed once the
    world is created. First the size of the game, then the pages in order. The page is built from this;
    nothing is read or changed."""
    sections = [FormSection(id=section, label=label, intro=INTROS.get(section, ""), fields=[form_field(f) for f in fields]) for section, label, fields in SECTIONS]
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
                        409: {"description": "No draft has been saved, a page of it has not been approved, or it changes a setting that is fixed once a world is paired with the app (the game record's host access)."},
                        503: {"description": "The database is not answering."}})
def submit_setup(db: Session = Depends(session), who: Login = Depends(host)) -> Saved:
    """For the host: makes the saved draft the setup a game is given, replacing the one submitted before.
    This is the only way a game is set up. Every page has to be approved first (PUT /api/game/setup). Nothing
    is sent to a game: the game asks for the submitted setup when a world is created (GET
    /api/game/pairing/setup), and a world that already exists takes it when it next starts: until then
    its game is held, unless all that differs is settings a running world can be handed (GET
    /api/game/settings), which are then sent to it as orders, as PUT /api/game/settings does.
    Needs the host's login."""
    row = row_of(db)
    if row is None:
        raise HTTPException(status_code=409, detail="Save the setup first: there is no draft to submit.")
    waiting = [label for section, label, _ in LAYOUT if section not in json.loads(row.approved or "[]")]
    if waiting:
        raise HTTPException(status_code=409, detail=f"Not approved yet: {', '.join(waiting)}.")
    before = known(json.loads(row.submitted)) if row.submitted else None
    if before is not None:
        draft = known(json.loads(row.choices))
        stuck = [FIELDS[name].label for name in sorted(FIXED) if draft[name] != before[name]]
        if stuck and link_of(db).world_id:
            raise HTTPException(status_code=409, detail=f"Fixed once the world is created, and cannot be changed now: {', '.join(stuck)}.")
    row.submitted = row.choices
    row.submitted_at = now()
    try:
        after = known(json.loads(row.submitted))
        if before is not None and stamp_of(before) == stamp_of(after):
            from .livesettings import send  # which is built on this module

            send(db, link_of(db), who, before, after)
        db.commit()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return saved_of(row)


@router.delete("/setup/draft", response_model=Saved, summary="Delete the draft of the game's setup",
               responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, 503: {"description": "The database is not answering."}})
def delete_draft(db: Session = Depends(session), who: Login = Depends(host)) -> Saved:
    """For the host: throws the draft away. Where a setup has been submitted, the draft goes back to being
    that setup, every page approved; where none has, nothing is left and the page starts from the starting
    values again. What a game is given is not touched. Needs the host's login."""
    row = row_of(db)
    if row is not None:
        if row.submitted:
            row.choices, row.saved_at, row.approved = row.submitted, row.submitted_at, json.dumps(SECTION_IDS)
        else:
            db.delete(row)
            row = None
        try:
            db.commit()
        except SQLAlchemyError as problem:
            raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return saved_of(row)


@router.delete("/setup/submitted", response_model=Saved, summary="Delete the submitted setup: a game is given none",
               responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, 503: {"description": "The database is not answering."}})
def delete_submitted(db: Session = Depends(session), who: Login = Depends(host)) -> Saved:
    """For the host: takes back the setup that was submitted, so a game asking for one is given none (GET
    /api/game/pairing/setup) until another is submitted. A draft that was changed since stays, as a draft;
    a draft that is the submitted setup itself goes with it. A world that was already created keeps the
    setup it has. Needs the host's login."""
    row = row_of(db)
    if row is not None and row.submitted:
        if row.submitted == row.choices:
            db.delete(row)
            row = None
        else:
            row.submitted = row.submitted_at = None
        try:
            db.commit()
        except SQLAlchemyError as problem:
            raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return saved_of(row)


class SummaryRow(BaseModel):
    id: str = Described(description="The setting's id.")
    label: str
    value: str = Described(description='Its value in words: "Yes", "No", a choice\'s own words, a number, a list joined with commas.')
    help: str = Described(description="What the setting is, in a line or two.")
    changeable: bool = Described(description="Whether the host can still change it now the world is created.")


class SummarySection(BaseModel):
    id: str
    label: str
    rows: list[SummaryRow]


class SummaryTeam(BaseModel):
    name: str = Described(description="What the team is called now: the name the game last sent, which the team's leader may have changed since the setup was submitted.")
    was: str | None = Described(default=None, description="The name the setup gave it, where the team has been renamed since; null = it has the setup's name.")
    colour: str
    hive: bool = Described(description="Whether the team may have a hive.")
    alliance: str | None = Described(description="The starting alliance it is in, or null.")


class Summary(BaseModel):
    submitted: bool = Described(description="Whether the host has submitted a setup: false = there is nothing to show yet.")
    world_name: str | None
    submitted_at: datetime | None
    teams: list[SummaryTeam]
    sections: list[SummarySection] = Described(description="The settings that apply, page by page as the host set them, each in words. The world's seed is never given.")


HIDDEN = {"seed"}  # never shown to a player: with it the whole world can be read outside the game


def words(f: Field, value: Any) -> str:
    if f.kind == "flag":
        return "Yes" if value else "No"
    if f.kind == "choice":
        return f.options.get(value, str(value))
    if f.kind in ("many", "picks"):
        return ", ".join(f.options.get(one, str(one)) for one in value) or "None"
    if f.kind == "list":
        return ", ".join(str(one) for one in value) or "None"
    if f.kind == "number":
        if f.off and value == 0:
            return f.off.capitalize()
        return f"{value:g}"
    return str(value) or "Not set"


def summary_of(row: GameSetup | None, link: GameLink | None = None) -> Summary:
    if row is None or not row.submitted:
        return Summary(submitted=False, world_name=None, submitted_at=None, teams=[], sections=[])
    values = known(json.loads(row.submitted))

    def line(f: Field) -> SummaryRow:
        return SummaryRow(id=f.id, label=f.label, value=words(f, values[f.id]), help=described(f), changeable=f.id in CHANGEABLE)

    sections = [SummarySection(id="size", label="Size", rows=[line(FIELDS[name]) for name in SIZE])]
    sections += [SummarySection(id=section, label=label, rows=[line(f) for f in fields if f.id not in HIDDEN and applies(f, values)]) for section, label, fields in SECTIONS]
    names = values["alliance_names"]
    # a team renamed in the game (PUT /api/game/teams/{team}/name) is shown by its name now, with the setup's
    # name beside it: the setup itself keeps the old one, as changing it would hold the game for a restart
    now_called = {team["team"]: team["name"] for team in (json.loads(link.roster) if link is not None and link.roster else [])}

    def called(number: int, team: dict) -> SummaryTeam:
        name = now_called.get(number, team["name"])
        return SummaryTeam(name=name, was=team["name"] if name != team["name"] else None, colour=team["colour"], hive=bool(team["hive"]),
                           alliance=names[team["alliance"] - 1] if values["alliances"] and 0 < team["alliance"] <= len(names) else None)

    teams = [called(number, team) for number, team in enumerate(values["teams"], start=1)]
    return Summary(submitted=True, world_name=values["world_name"], submitted_at=aware(row.submitted_at), teams=teams, sections=sections)


@router.get("/setup/summary", response_model=Summary, summary="The game's setup in words, for anyone logged in",
            responses={401: {"description": "Nobody is logged in."}, 503: {"description": "The database is not answering."}})
def setup_summary(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Summary:
    """For anyone logged in, player or host: the setup the host submitted, as the game is played by it: the
    teams, and every setting that applies, page by page, each with its value in words and what it is. This
    is the Score page's View Game Config. A team renamed since is given by its name now, with the setup's
    name in "was". The world's seed is left out. Nothing is changed by asking."""
    return summary_of(row_of(db), link_of(db))


@router.get("/setup/summary/invite/{token}", response_model=Summary, summary="The game's setup in words, for whoever holds an invite link",
            responses={404: {"description": "The invite link does not work: it was used, replaced, or has run out."}, 503: {"description": "The database is not answering."}})
def invite_summary(token: str, db: Session = Depends(session)) -> Summary:
    """For the invite page, before its player has a login: the same as GET /api/game/setup/summary, let in
    by the word in the invite link, so a player sees the game they are invited to before they join it.
    Nothing is changed by asking, and the link is not used up."""
    from .auth import invited

    try:
        invited(db, token)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return summary_of(row_of(db))


class ForGame(BaseModel):
    saved: bool = Described(description="Whether the host has submitted a setup in the app. False = setup is null.")
    setup: dict | None = Described(description="The setup as the game keeps it in a world: system, teams, network, world, win_conditions, hivecraft.")
    stamp: str | None = Described(description="The setup's stamp: a short word that changes whenever the setup does. The game keeps it with the setup it runs and sends it with each heartbeat (POST /api/game/heartbeat), which is how a change made in the app since is noticed. Null with no setup.")


@router.get("/pairing/setup", response_model=ForGame, summary="The saved setup, as the game reads it",
            responses={401: {"description": "The key sent is not this app's pairing key."},
                       503: {"description": "The database is not answering."}})
def setup_for_game(link: GameLink = Depends(keyed), db: Session = Depends(session)) -> ForGame:
    """For whoever holds the pairing key ("Authorization: Bearer <key>"): the setup the host submitted in the
    app (never the draft), in the JSON the game keeps in a world. A world is created from it and from nothing else: cli.py
    server-setup asks for it to set a dedicated server up, and the game's Host Game screen to create a
    world on the host's own PC. A world that is running asks again each time it starts, and takes the
    setup given as its own: that is how a setup changed in the app reaches a world (its "stamp" is what the
    heartbeat is checked against). A team's flag, anthem and war cry are named in it by id and file name:
    each is fetched with GET /api/game/pairing/files/{id}. Nothing is changed by asking."""
    row = row_of(db)
    if row is None or not row.submitted:
        return ForGame(saved=False, setup=None, stamp=None)
    values = known(json.loads(row.submitted))
    return ForGame(saved=True, setup=game_json(values), stamp=stamp_of(values))
