"""Waypoints: places a player marks on the app's Map page, for themself, for their team, or for everyone.

A waypoint is a name, a colour and an icon at a block of a dimension (x and z: the map is seen from above).
A personal one is its maker's alone; a team's is seen, and can be changed and deleted, by everyone on that
team, and stays the team's when its maker leaves; a global one is seen by every player, and is its maker's
to change. One can only be set where the map shown to its maker has a tile: on what their team (or, on no
team, they themself) has explored. Waypoints belong to the world the app is paired with, as teams do.

Categories: a waypoint may be put in one. A player keeps up to 8 of their own, for their personal
waypoints; a team has up to 6, for its waypoints, which its leader sets. Two of a team's six are built in
and cannot be renamed or deleted: "Waystones", the waystones its players have found in the game (the game
says which with its heartbeat, "waystones"), and "Deaths", where its players died (the game's own events,
events.py: a death is seen by the team its player was on, and by that player). Neither is a waypoint
anyone set: they are shown beside them.

What a player sees is theirs to choose (MapView): a waypoint, a waystone or a whole category can be hidden,
and the deaths shown can be the whole team's or some players', with or without when each was. It is kept
here, not in the browser, because the game follows it: the answer to every heartbeat lists the waypoints
with who has each hidden ("waypoints": "hidden_for"), the deaths with whom each is shown to ("deaths") and
the waystones each player has hidden ("waystones_hidden"), and the game shows each player's JourneyMap
accordingly. A waypoint a player makes in JourneyMap itself is not touched, and does not come to the app.

The host is on no team and sets none: they see every team's and the global ones (not the personal ones) and
may delete those. Waypoints for allies wait for the Diplomacy module.
"""

import json
import re
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, ConfigDict, Field, ValidationError
from sqlalchemy import DateTime, Integer, String, Text, func, or_, select, update
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, signed_in
from .db import Base, aware, now, session
from .events import GameEvent
from .game import link_of
from .maps import DIMENSION, DOWN, FARTHEST, IN, TILE_BLOCKS, MapTile, TeamTile, broken, places, roster_of
from .teams import leads

router = APIRouter(prefix="/api/game/waypoints", tags=["maps"])

# a waypoint's colours, as the Map page draws them (frontend/src/components/map/shared.ts) and the game is told them
COLOURS = {"red": 0xE5484D, "orange": 0xF08C2E, "yellow": 0xE9C62B, "green": 0x3FB265, "aqua": 0x2FB9C9, "blue": 0x3F7FE8, "purple": 0x9B59D0, "white": 0xF4F5F7}
# and its icons, by the names the Map page draws them under (WaypointIcon.vue) and the game is told
ICONS = ("pin", "house", "mine", "skull", "star", "flag", "portal", "chest")
MOST = 100  # waypoints a player may keep for themself, and a team for itself
MOST_GLOBAL = 20  # and global ones a player may have set
OWN_CATEGORIES = 8  # categories a player keeps for themself
TEAM_CATEGORIES = 6  # and a team has, the two built in among them
BUILT_IN = {"waystones": "Waystones", "deaths": "Deaths"}  # a team's own two: hidden from view, never renamed or deleted
MOST_DEATHS = 200  # deaths of a world the Map page and the game are told of: the latest
MOST_WAYSTONES = 500
CATEGORY_KEY = r"^(c[0-9]{1,9}|waystones|deaths)$"


class Waypoint(Base):
    __tablename__ = "waypoint"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    scope: Mapped[str] = mapped_column(String(10))  # "personal", "team" or "global"
    owner: Mapped[str] = mapped_column(String(16))  # who made it, by name in lower case: whose it is while personal or global
    made_by: Mapped[str] = mapped_column(String(16))  # their name as they logged in
    team: Mapped[int | None] = mapped_column(Integer)  # the team it belongs to; null for a personal or global one
    name: Mapped[str] = mapped_column(String(40))
    colour: Mapped[str] = mapped_column(String(10))
    icon: Mapped[str] = mapped_column(String(12), default="pin", server_default="pin")
    category: Mapped[int | None] = mapped_column(Integer)  # the category it is in (Category.id); null = none
    dimension: Mapped[str] = mapped_column(String(40))
    x: Mapped[int] = mapped_column(Integer)
    z: Mapped[int] = mapped_column(Integer)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class Category(Base):
    """A category waypoints are put in: a player's own, or a team's. The two built in are not rows."""

    __tablename__ = "waypoint_category"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    scope: Mapped[str] = mapped_column(String(10))  # "personal" or "team"
    owner: Mapped[str] = mapped_column(String(16))  # who made it, by name in lower case: whose it is while personal
    team: Mapped[int | None] = mapped_column(Integer)  # the team it belongs to; null for a personal one
    name: Mapped[str] = mapped_column(String(24))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class MapView(Base):
    """What one player has chosen to see on the map of one world."""

    __tablename__ = "map_view"

    world_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    player: Mapped[str] = mapped_column(String(16), primary_key=True)  # the name in lower case
    chosen: Mapped[str] = mapped_column(Text)  # a View, as JSON


class Waystones(Base):
    """The waystones of a world, as the game last sent them."""

    __tablename__ = "waystone_list"

    world_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    told: Mapped[str] = mapped_column(Text)  # a list of Waystone, as JSON
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class Waystone(BaseModel):
    """A waystone as a heartbeat says it."""

    model_config = ConfigDict(populate_by_name=True)

    id: str = Field(min_length=1, max_length=64)
    name: str = Field(default="", max_length=80)
    dimension: str = Field(min_length=1, max_length=80)
    x: int
    y: int = 64
    z: int
    everyones: bool = Field(default=False, alias="global")
    known_by: list[str] = Field(default=[], max_length=200)


class NewWaypoint(BaseModel):
    name: str = Field(min_length=1, max_length=40, description="What it is called.")
    scope: str = Field(pattern="^(personal|team|global)$", description='"personal": the maker\'s alone; "team": for everyone on the maker\'s team; "global": for every player.')
    colour: str = Field(default="red", description="Its colour on the map: red, orange, yellow, green, aqua, blue, purple or white.")
    icon: str = Field(default="pin", description="Its icon on the map: pin, house, mine, skull, star, flag, portal or chest.")
    category: int | None = Field(default=None, description="The number of the category it is put in: one of the maker's own for a personal waypoint, one of the team's for a team's. Null = none; a global waypoint has none.")
    dimension: str = Field(default="overworld", pattern=DIMENSION, description='The dimension, as the map names it: "overworld".')
    x: int = Field(ge=-FARTHEST * TILE_BLOCKS, le=FARTHEST * TILE_BLOCKS, description="The block's x: west to east.")
    z: int = Field(ge=-FARTHEST * TILE_BLOCKS, le=FARTHEST * TILE_BLOCKS, description="The block's z: north to south.")


class Changed(BaseModel):
    name: str | None = Field(default=None, min_length=1, max_length=40, description="What it is called now. Left out, its name is kept.")
    scope: str | None = Field(default=None, pattern="^(personal|team|global)$", description='Whom it is for now: "personal", "team" or "global". Only its maker changes this. Left out, it is kept.')
    colour: str | None = Field(default=None, description="Its colour now. Left out, it is kept.")
    icon: str | None = Field(default=None, description="Its icon now. Left out, it is kept.")
    category: int | None = Field(default=None, description="The number of the category it is put in now; null takes it out of its category. Left out, it is kept, unless whom the waypoint is for changes: it is then in none.")


class WaypointOut(BaseModel):
    id: int = Field(description="Its number, to change and delete it by.")
    name: str = Field(description="What it is called.")
    scope: str = Field(description='"personal", "team" or "global".')
    team: int | None = Field(description="The number of the team it belongs to; null for a personal or global one.")
    made_by: str = Field(description="The Minecraft name of the player who set it.")
    colour: str = Field(description="Its colour on the map.")
    icon: str = Field(description="Its icon on the map: pin, house, mine, skull, star, flag, portal or chest.")
    category: int | None = Field(description="The number of the category it is in; null = none.")
    dimension: str = Field(description="The dimension it is in.")
    x: int = Field(description="The block's x.")
    z: int = Field(description="The block's z.")
    created_at: datetime = Field(description="When it was set.")
    may_edit: bool = Field(description="Whether the one asking may rename it and change its colour, icon and category: its maker for a personal or global one, anyone on the team for a team's.")
    may_move: bool = Field(description="Whether the one asking may change whom it is for: its maker.")
    may_delete: bool = Field(description="Whether the one asking may delete it: whoever may change it, and the host for a team's or a global one.")


class CategoryOut(BaseModel):
    key: str = Field(description='What it is hidden by (PUT /api/game/waypoints/view): "c" and its number, or "waystones" or "deaths" for the two built in.')
    id: int | None = Field(description="Its number, to rename and delete it by; null for the two built in.")
    name: str = Field(description="What it is called.")
    scope: str = Field(description='"personal": the asker\'s own; "team": their team\'s.')
    team: int | None = Field(description="The number of the team it belongs to; null for a personal one.")
    built_in: bool = Field(description="Whether it is one of a team's two that cannot be renamed or deleted, only hidden: Waystones and Deaths.")
    may_edit: bool = Field(description="Whether the one asking may rename and delete it: its maker for a personal one, the team's leader for a team's; nobody for the two built in.")


class WaystoneOut(BaseModel):
    id: str = Field(description="Its own id, as the game gave it: it is hidden by this.")
    name: str = Field(description="What it is called in the game.")
    dimension: str = Field(description='The dimension it is in, as the map names it: "overworld".')
    x: int = Field(description="The block's x.")
    z: int = Field(description="The block's z.")
    everyones: bool = Field(description="Whether it is a global waystone: every player has it, found or not.")


class DeathOut(BaseModel):
    id: int = Field(description="The number of the event that told it.")
    player: str = Field(description="The Minecraft name of the player who died.")
    dimension: str = Field(description='The dimension they died in, as the map names it: "overworld".')
    x: int = Field(description="The block's x.")
    z: int = Field(description="The block's z.")
    at: datetime = Field(description="When it happened.")
    day: int | None = Field(description="The day of the world it happened on; null where the game had not said.")
    time: int | None = Field(description="The ticks into that day: 0 is six in the morning.")


class View(BaseModel):
    hidden_waypoints: list[int] = Field(default=[], max_length=500, description="The numbers of the waypoints the player has hidden, one by one.")
    hidden_categories: list[str] = Field(default=[], max_length=40, description='The categories hidden, each by its key ("c12", "waystones", "deaths"): everything in one is hidden.')
    hidden_waystones: list[str] = Field(default=[], max_length=MOST_WAYSTONES, description="The ids of the waystones hidden, one by one.")
    deaths_players: list[str] | None = Field(default=None, max_length=50, description="Whose deaths are shown, by Minecraft name: null = everyone's on the team; an empty list = nobody's. It decides nothing while the Deaths category is hidden.")
    deaths_stamps: bool = Field(default=False, description="Whether a death's label says when it was, after who died.")


class Waypoints(BaseModel):
    waypoints: list[WaypointOut] = Field(description="The waypoints the one asking may see, oldest first, those they have hidden too.")
    categories: list[CategoryOut] = Field(description="The categories the one asking has: their own, then their team's with its two built in. The host is given every team's.")
    waystones: list[WaystoneOut] = Field(description='The waystones the one asking has: the global ones, and those they or anyone on their team has found in the game. Empty until the game says them (a mod that sends "waystones").')
    deaths: list[DeathOut] = Field(description="Where the players of the asker's team died (their own alone, on no team), the latest 200 of the world at most, oldest first. None for the host.")
    view: View = Field(description="What the one asking has chosen to see.")
    may_set_team_categories: bool = Field(description="Whether the one asking may make, rename and delete their team's categories: they lead it.")
    icons: list[str] = Field(description="The icons a waypoint may have.")


class NewCategory(BaseModel):
    name: str = Field(min_length=1, max_length=24, description="What it is called.")
    scope: str = Field(default="personal", pattern="^(personal|team)$", description='"personal": the maker\'s own, for their personal waypoints; "team": their team\'s, which only its leader makes.')


class Renamed(BaseModel):
    name: str = Field(min_length=1, max_length=24, description="What it is called now.")


class Deleted(BaseModel):
    status: str = Field(description='Always "ok".')


def tidy(name: str, what: str) -> str:
    name = re.sub(r"\s+", " ", name).strip()
    if not name:
        raise HTTPException(status_code=422, detail=f"A {what} needs a name.")
    return name


def plain(dimension: str) -> str:
    """A dimension as the map names it: the game's "minecraft:overworld" is its "overworld"."""
    return dimension.removeprefix("minecraft:").replace(":", "_").lower()[:40]


def team_of(db: Session, who: Login) -> int | None:
    """The playing team whoever asks is on, as the game last said; None for the host and a player on none."""
    return None if who.role == "host" else places(roster_of(db)).get(who.username.lower())


def may_edit(row: Waypoint, who: Login, team: int | None) -> bool:
    if who.role != "player":
        return False
    return (team is not None and row.team == team) if row.scope == "team" else row.owner == who.username.lower()


def out(row: Waypoint, who: Login, team: int | None) -> WaypointOut:
    mine = may_edit(row, who, team)
    return WaypointOut(id=row.id, name=row.name, scope=row.scope, team=row.team, made_by=row.made_by, colour=row.colour, icon=row.icon or "pin",
                       category=row.category, dimension=row.dimension, x=row.x, z=row.z, created_at=aware(row.created_at),
                       may_edit=mine, may_move=who.role == "player" and row.owner == who.username.lower(),
                       may_delete=mine or (who.role == "host" and row.scope != "personal"))


def category_out(row: Category, who: Login, leader: bool) -> CategoryOut:
    return CategoryOut(key=f"c{row.id}", id=row.id, name=row.name, scope=row.scope, team=row.team, built_in=False,
                       may_edit=who.role == "player" and (leader if row.scope == "team" else row.owner == who.username.lower()))


def built_in(team: int) -> list[CategoryOut]:
    return [CategoryOut(key=key, id=None, name=name, scope="team", team=team, built_in=True, may_edit=False) for key, name in BUILT_IN.items()]


# --- what each player has chosen to see ---

def view_of(row: MapView | None) -> View:
    try:
        return View.model_validate_json(row.chosen) if row is not None else View()
    except ValidationError:
        return View()


def views(db: Session, world: str) -> dict[str, View]:
    """What each player of a world has chosen to see, by name in lower case: those who have chosen anything."""
    return {row.player: view_of(row) for row in db.scalars(select(MapView).where(MapView.world_id == world)).all()}


def hides(view: View, row: Waypoint) -> bool:
    return row.id in view.hidden_waypoints or (row.category is not None and f"c{row.category}" in view.hidden_categories)


# --- the waystones and the deaths, which nobody set ---

def waystones_of(db: Session, world: str) -> list[Waystone]:
    row = db.get(Waystones, world)
    try:
        return [Waystone.model_validate(one) for one in json.loads(row.told)] if row is not None else []
    except (ValueError, ValidationError):
        return []


def keep_waystones(db: Session, world: str, told: list[dict]) -> None:
    """Keeps the waystones a heartbeat carries, in place of those kept before (not committed). One that
    cannot be read is passed over."""
    kept = []
    for one in told[:MOST_WAYSTONES]:
        try:
            kept.append(Waystone.model_validate(one).model_dump())
        except ValidationError:
            continue
    row = db.get(Waystones, world)
    if row is None:
        row = Waystones(world_id=world)
        db.add(row)
    row.told, row.updated_at = json.dumps(kept), now()


def mates(teams: list[dict], team: int | None, me: str) -> set[str]:
    """The players of a team, by name in lower case; a player on none is alone."""
    return {me} if team is None else {player["name"].lower() for one in teams if one["team"] == team for player in one["players"]}


def found(stone: Waystone, among: set[str]) -> bool:
    return stone.everyones or any(name.lower() in among for name in stone.known_by)


def deaths_of(db: Session, world: str) -> list[GameEvent]:
    """The deaths of a world the game said the place of, the latest, oldest first."""
    rows = db.scalars(select(GameEvent).where(GameEvent.world_id == world, GameEvent.kind == "death", GameEvent.x.is_not(None), GameEvent.z.is_not(None), GameEvent.player.is_not(None))
                      .order_by(GameEvent.id.desc()).limit(MOST_DEATHS)).all()
    return list(reversed(rows))


def shows_death(view: View, player: str) -> bool:
    if "deaths" in view.hidden_categories:
        return False
    return view.deaths_players is None or player.lower() in {name.lower() for name in view.deaths_players}


def when(row: GameEvent) -> str:
    """When a death was, as the world counts: "Day 3, 14:20". A day begins at six in the morning."""
    if row.day is None:
        return aware(row.at).strftime("%Y-%m-%d %H:%M")
    ticks = row.time or 0
    return f"Day {row.day}, {(ticks // 1000 + 6) % 24:02d}:{ticks % 1000 * 60 // 1000:02d}"


# --- what the game is told with a heartbeat's answer ---

def listed(db: Session, world: str | None) -> list[dict]:
    """Every waypoint of a world, as the game is told them with a heartbeat's answer (game.Accepted.waypoints)."""
    if world is None:
        return []
    rows = db.scalars(select(Waypoint).where(Waypoint.world_id == world).order_by(Waypoint.id)).all()
    names = {id_: name for id_, name in db.execute(select(Category.id, Category.name).where(Category.world_id == world)).all()}
    chosen = views(db, world)
    return [{"id": row.id, "name": row.name, "rgb": COLOURS.get(row.colour, COLOURS["red"]), "dimension": row.dimension, "x": row.x, "z": row.z,
             "scope": row.scope, "owner": row.owner, "team": row.team, "icon": row.icon or "pin", "category": names.get(row.category),
             "hidden_for": sorted(player for player, view in chosen.items() if hides(view, row))} for row in rows]


def deaths_listed(db: Session, world: str | None, teams: list[dict]) -> list[dict]:
    """The deaths of a world, each with whom it is shown to, as the game is told them (game.Accepted.deaths)."""
    if world is None:
        return []
    chosen = views(db, world)
    told = []
    for row in deaths_of(db, world):
        dead = row.player.lower()
        among = mates(teams, row.team if row.team and row.team > 0 else None, dead) | {dead}  # the team they died on, and they themself
        to = sorted(player for player in among if shows_death(chosen.get(player, View()), dead))
        if not to:
            continue
        told.append({"id": row.id, "player": row.player, "dimension": row.dimension, "x": row.x, "y": row.y, "z": row.z,
                     "name": row.player, "name_stamped": f"{row.player} ({when(row)})", "show_to": to,
                     "stamped_for": [player for player in to if chosen.get(player, View()).deaths_stamps]})
    return told


def waystones_hidden(db: Session, world: str | None) -> dict[str, list[str]]:
    """The waystones each player has hidden, by name in lower case: every one of the world's where they have
    hidden the category (game.Accepted.waystones_hidden). A player who has hidden none is left out."""
    if world is None:
        return {}
    stones = [stone.id for stone in waystones_of(db, world)]
    hidden = {}
    for player, view in views(db, world).items():
        theirs = stones if "waystones" in view.hidden_categories else [id_ for id_ in stones if id_ in view.hidden_waystones]
        if theirs:
            hidden[player] = theirs
    return hidden


# --- the routes ---

@router.get("", response_model=Waypoints, summary="The waypoints the one asking may see, with their categories, waystones and deaths", responses={**IN, **DOWN})
def waypoints(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Waypoints:
    """For a player: their own personal waypoints, those of the team they are on now and the global ones,
    in the world the app is paired with; their categories (their own, and their team's with its two built
    in); the waystones they or their team have found in the game; where their team's players died; and
    what they have chosen to see of all that ("view": what is hidden is still listed, so it can be shown
    again). For the host: every team's waypoints and the global ones, nobody's personal ones, every team's
    categories and every waystone, and no deaths. Nothing while no world is paired."""
    try:
        world = link_of(db).world_id
        if world is None:
            return Waypoints(waypoints=[], categories=[], waystones=[], deaths=[], view=View(), may_set_team_categories=False, icons=list(ICONS))
        teams = roster_of(db)
        me, team = who.username.lower(), team_of(db, who)
        if who.role == "host":
            seen = Waypoint.scope != "personal"
            sorts = Category.scope == "team"
        else:
            mine = (Waypoint.scope == "personal") & (Waypoint.owner == me)
            seen = or_(mine, Waypoint.scope == "global") if team is None else or_(mine, Waypoint.scope == "global", (Waypoint.scope == "team") & (Waypoint.team == team))
            own = (Category.scope == "personal") & (Category.owner == me)
            sorts = own if team is None else or_(own, (Category.scope == "team") & (Category.team == team))
        rows = db.scalars(select(Waypoint).where(Waypoint.world_id == world, seen).order_by(Waypoint.id)).all()
        kinds = db.scalars(select(Category).where(Category.world_id == world, sorts).order_by(Category.scope, Category.id)).all()
        stones = waystones_of(db, world)
        died = [] if who.role == "host" else deaths_of(db, world)
        view = View() if who.role == "host" else view_of(db.get(MapView, (world, me)))
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    leader = who.role == "player" and team is not None and leads(teams, who, team)
    among = mates(teams, team, me)
    categories = [category_out(row, who, leader) for row in kinds]
    if who.role == "host":
        for one in teams:
            categories += built_in(one["team"]) if one["team"] > 0 else []
    elif team is not None:
        categories += built_in(team)
    return Waypoints(
        waypoints=[out(row, who, team) for row in rows], categories=categories,
        waystones=[WaystoneOut(id=stone.id, name=stone.name or "Waystone", dimension=plain(stone.dimension), x=stone.x, z=stone.z, everyones=stone.everyones)
                   for stone in stones if who.role == "host" or found(stone, among)],
        deaths=[DeathOut(id=row.id, player=row.player, dimension=plain(row.dimension or "overworld"), x=row.x, z=row.z, at=aware(row.at), day=row.day, time=row.time)
                for row in died if row.player.lower() == me or (team is not None and row.team == team)],
        view=view, may_set_team_categories=leader, icons=list(ICONS))


def category_for(db: Session, world: str, number: int | None, scope: str, owner: str, team: int | None) -> int | None:
    """The category a waypoint is put in, checked: one of its owner's own for a personal waypoint, one of the team's for a team's."""
    if number is None:
        return None
    if scope == "global":
        raise HTTPException(status_code=409, detail="A global waypoint is in no category.")
    row = db.get(Category, number)
    fits = row is not None and row.world_id == world and row.scope == scope and (row.team == team if scope == "team" else row.owner == owner)
    if not fits:
        raise HTTPException(status_code=409, detail="That category is not one of yours." if scope == "personal" else "That category is not one of the team's.")
    return number


def room_for(db: Session, world: str, scope: str, owner: str, team: int | None) -> None:
    """A 409 where there are as many waypoints of this sort already as there may be."""
    theirs = {"team": (Waypoint.scope == "team") & (Waypoint.team == team), "personal": (Waypoint.scope == "personal") & (Waypoint.owner == owner),
              "global": (Waypoint.scope == "global") & (Waypoint.owner == owner)}[scope]
    most = MOST_GLOBAL if scope == "global" else MOST
    if db.scalar(select(func.count()).select_from(Waypoint).where(Waypoint.world_id == world, theirs)) >= most:
        raise HTTPException(status_code=409, detail=f"There are {most} already: delete one first.")


@router.post("", response_model=WaypointOut, summary="Set a waypoint, for oneself, one's team or everyone",
             responses={**IN, **DOWN, 403: {"description": "The host is on no team and sets no waypoints."},
                        409: {"description": "It cannot be set: no world is paired, the player is on no team (for a team's), the place is not on the map shown to them, the category is not one it can be in, or there are as many already as there may be (100 of one's own, 100 of a team's, 20 global ones of one's own). detail says which."}})
def set_waypoint(new: NewWaypoint, db: Session = Depends(session), who: Login = Depends(signed_in)) -> WaypointOut:
    """For a player: marks a block of the map with a name, a colour and an icon, for themself ("personal"),
    for everyone on the team they are on ("team") or for every player ("global"). The place must be on the
    map the app shows them: a tile of their team's map covers it, or of their own while they are on no team.
    So a waypoint is only ever set on what has been explored. It may be put in a category: one of the
    player's own for a personal waypoint, one of the team's for a team's. A player keeps 100 at most for
    themself and 20 global ones, and a team 100. The game shows it in the JourneyMap of whoever it is for,
    within a few seconds while they are playing."""
    if who.role != "player":
        raise HTTPException(status_code=403, detail="The host is on no team and sets no waypoints.")
    if new.colour not in COLOURS:
        raise HTTPException(status_code=422, detail="That is not a waypoint's colour: " + ", ".join(COLOURS) + ".")
    if new.icon not in ICONS:
        raise HTTPException(status_code=422, detail="That is not a waypoint's icon: " + ", ".join(ICONS) + ".")
    name = tidy(new.name, "waypoint")
    me = who.username.lower()
    try:
        world = link_of(db).world_id
        if world is None:
            raise HTTPException(status_code=409, detail="The app is paired with no world: there is no map to mark.")
        team = team_of(db, who)
        if new.scope == "team" and team is None:
            raise HTTPException(status_code=409, detail="You are on no team: set a personal waypoint.")
        tile = (new.dimension, new.x // TILE_BLOCKS, new.z // TILE_BLOCKS)
        if team is None:
            explored = db.scalar(select(func.count()).select_from(MapTile).where(MapTile.world_id == world, MapTile.player == me, MapTile.dimension == tile[0], MapTile.x == tile[1], MapTile.z == tile[2]))
        else:
            explored = db.scalar(select(func.count()).select_from(TeamTile).where(TeamTile.world_id == world, TeamTile.team == team, TeamTile.dimension == tile[0], TeamTile.x == tile[1], TeamTile.z == tile[2]))
        if not explored:
            raise HTTPException(status_code=409, detail="That place is not on your map yet: a waypoint is set on what has been explored.")
        its = team if new.scope == "team" else None
        category = category_for(db, world, new.category, new.scope, me, its)
        room_for(db, world, new.scope, me, its)
        row = Waypoint(world_id=world, scope=new.scope, owner=me, made_by=who.username, team=its,
                       name=name, colour=new.colour, icon=new.icon, category=category, dimension=new.dimension, x=new.x, z=new.z, created_at=now())
        db.add(row)
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return out(row, who, team)


def sought(db: Session, number: int, who: Login) -> tuple[Waypoint, int | None]:
    """A waypoint the one asking may see, and the team they are on: a 404 for any other."""
    row = db.get(Waypoint, number)
    team = team_of(db, who)
    gone = row is None or row.world_id != link_of(db).world_id
    if not gone and row.scope == "personal":
        gone = who.role == "host" or row.owner != who.username.lower()
    if gone:
        raise HTTPException(status_code=404, detail="There is no such waypoint.")
    return row, team


@router.patch("/{number}", response_model=WaypointOut, summary="Rename a waypoint, or change its colour, icon, category or whom it is for",
              responses={**IN, **DOWN, 403: {"description": "It is not theirs to change."}, 404: {"description": "There is no such waypoint."},
                         409: {"description": "It cannot be changed so: the player is on no team (for a team's), the category is not one it can be in, or there are as many of that sort already as there may be. detail says which."}})
def change_waypoint(number: int, changed: Changed, db: Session = Depends(session), who: Login = Depends(signed_in)) -> WaypointOut:
    """For a player: changes what is given of a waypoint, and keeps the rest. A personal or global one is
    changed by its maker; a team's by anyone on that team now. Whom it is for ("scope") is changed only by
    its maker: made the team's it belongs to the team they are on now, and made global every player sees
    it. Its category must fit whom it is for (one of its maker's own for a personal one, one of the team's
    for a team's, none for a global one); when whom it is for changes and no category is given, it is in
    none. One that the asker may not see is answered as if it were not there. The game shows the change
    within a few seconds."""
    given = changed.model_fields_set
    try:
        row, team = sought(db, number, who)
        if not may_edit(row, who, team):
            raise HTTPException(status_code=403, detail="That waypoint is another team's." if row.scope == "team" else "Only the player who set that waypoint changes it.")
        if changed.colour is not None and changed.colour not in COLOURS:
            raise HTTPException(status_code=422, detail="That is not a waypoint's colour: " + ", ".join(COLOURS) + ".")
        if changed.icon is not None and changed.icon not in ICONS:
            raise HTTPException(status_code=422, detail="That is not a waypoint's icon: " + ", ".join(ICONS) + ".")
        name = tidy(changed.name, "waypoint") if changed.name is not None else row.name
        scope, its, category = row.scope, row.team, row.category
        if changed.scope is not None and changed.scope != row.scope:
            if row.owner != who.username.lower():
                raise HTTPException(status_code=403, detail="Only the player who set a waypoint changes whom it is for.")
            if changed.scope == "team" and team is None:
                raise HTTPException(status_code=409, detail="You are on no team: it cannot be made a team's.")
            scope, its, category = changed.scope, team if changed.scope == "team" else None, None
            room_for(db, row.world_id, scope, row.owner, its)
        if "category" in given:
            category = category_for(db, row.world_id, changed.category, scope, row.owner, its)
        row.name, row.scope, row.team, row.category = name, scope, its, category
        row.colour, row.icon = changed.colour or row.colour, changed.icon or row.icon or "pin"
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return out(row, who, team)


@router.delete("/{number}", response_model=Deleted, summary="Delete a waypoint",
               responses={**IN, **DOWN, 403: {"description": "It is not theirs to delete."}, 404: {"description": "There is no such waypoint."}})
def delete_waypoint(number: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Deleted:
    """A personal waypoint is deleted by the player who set it; a team's by anyone on that team now, or the
    host; a global one by the player who set it, or the host. One that the asker may not see is answered
    as if it were not there."""
    try:
        row, team = sought(db, number, who)
        if who.role != "host" and not may_edit(row, who, team):
            raise HTTPException(status_code=403, detail="That waypoint is another team's." if row.scope == "team" else "Only the player who set that waypoint, and the host, delete it.")
        db.delete(row)
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return Deleted(status="ok")


# --- categories ---

def taken(db: Session, world: str, scope: str, owner: str, team: int | None, name: str, but: int | None = None) -> None:
    """A 409 where the player, or the team, has a category of this name already."""
    theirs = (Category.team == team) if scope == "team" else (Category.owner == owner)
    names = {held.lower() for id_, held in db.execute(select(Category.id, Category.name).where(Category.world_id == world, Category.scope == scope, theirs)).all() if id_ != but}
    if scope == "team":
        names |= {held.lower() for held in BUILT_IN.values()}
    if name.lower() in names:
        raise HTTPException(status_code=409, detail=f'There is a category called "{name}" already.')


@router.post("/categories", response_model=CategoryOut, summary="Make a category for waypoints, one's own or one's team's",
             responses={**IN, **DOWN, 403: {"description": "The host makes none; a team's is made by its leader."},
                        409: {"description": "It cannot be made: no world is paired, there is one of that name already, or there are as many already as there may be (8 of one's own; 6 of a team's, its two built in among them). detail says which."}})
def make_category(new: NewCategory, db: Session = Depends(session), who: Login = Depends(signed_in)) -> CategoryOut:
    """For a player: makes a category to put waypoints in. "personal" is the player's own, for their
    personal waypoints: 8 at most. "team" is their team's, for its waypoints, and only the team's leader
    makes one: a team has 6 at most, and two of those are built in (Waystones and Deaths), so 4 of its
    own."""
    if who.role != "player":
        raise HTTPException(status_code=403, detail="The host keeps no waypoints, and no categories.")
    name = tidy(new.name, "category")
    me = who.username.lower()
    try:
        world = link_of(db).world_id
        if world is None:
            raise HTTPException(status_code=409, detail="The app is paired with no world.")
        team = team_of(db, who) if new.scope == "team" else None
        if new.scope == "team" and (team is None or not leads(roster_of(db), who, team)):
            raise HTTPException(status_code=403, detail="Only the team's leader makes its categories.")
        theirs = (Category.team == team) if new.scope == "team" else (Category.owner == me)
        held = db.scalar(select(func.count()).select_from(Category).where(Category.world_id == world, Category.scope == new.scope, theirs))
        if new.scope == "team" and held + len(BUILT_IN) >= TEAM_CATEGORIES:
            raise HTTPException(status_code=409, detail=f"A team has {TEAM_CATEGORIES} categories at most, Waystones and Deaths among them: delete one first.")
        if new.scope == "personal" and held >= OWN_CATEGORIES:
            raise HTTPException(status_code=409, detail=f"You have {OWN_CATEGORIES} categories already: delete one first.")
        taken(db, world, new.scope, me, team, name)
        row = Category(world_id=world, scope=new.scope, owner=me, team=team, name=name, created_at=now())
        db.add(row)
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return category_out(row, who, new.scope == "team")


def category_sought(db: Session, number: int, who: Login) -> Category:
    """A category the one asking may rename and delete: a 404 for one they do not have, a 403 for a team's they do not lead."""
    row = db.get(Category, number)
    me = who.username.lower()
    team = team_of(db, who)
    theirs = row is not None and row.world_id == link_of(db).world_id and who.role == "player" and (row.owner == me if row.scope == "personal" else team is not None and row.team == team)
    if not theirs:
        raise HTTPException(status_code=404, detail="There is no such category.")
    if row.scope == "team" and not leads(roster_of(db), who, team):
        raise HTTPException(status_code=403, detail="Only the team's leader changes its categories.")
    return row


CATEGORY_REFUSALS = {**IN, **DOWN, 403: {"description": "It is a team's, and the one asking does not lead the team."}, 404: {"description": "The one asking has no such category. The two built in have no number, and are never changed."}}


@router.patch("/categories/{number}", response_model=CategoryOut, summary="Rename a category",
              responses={**CATEGORY_REFUSALS, 409: {"description": "There is one of that name already."}})
def rename_category(number: int, renamed: Renamed, db: Session = Depends(session), who: Login = Depends(signed_in)) -> CategoryOut:
    """For the player whose category it is, or the leader of the team whose it is: gives it another name.
    The waypoints in it stay in it. A team's two built in (Waystones and Deaths) are not renamed."""
    name = tidy(renamed.name, "category")
    try:
        row = category_sought(db, number, who)
        taken(db, row.world_id, row.scope, row.owner, row.team, name, but=row.id)
        row.name = name
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return category_out(row, who, row.scope == "team")


@router.delete("/categories/{number}", response_model=Deleted, summary="Delete a category", responses=CATEGORY_REFUSALS)
def delete_category(number: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Deleted:
    """For the player whose category it is, or the leader of the team whose it is: the category goes, and
    the waypoints that were in it are kept, in none. A team's two built in (Waystones and Deaths) are not
    deleted: each player hides them from their own view (PUT /api/game/waypoints/view)."""
    try:
        row = category_sought(db, number, who)
        db.execute(update(Waypoint).where(Waypoint.world_id == row.world_id, Waypoint.category == row.id).values(category=None))
        db.delete(row)
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return Deleted(status="ok")


# --- the view ---

@router.put("/view", response_model=View, summary="Choose what one sees on the map: what is hidden, and whose deaths",
            responses={**IN, **DOWN, 403: {"description": "The host has no view of their own."}, 409: {"description": "The app is paired with no world."},
                       422: {"description": "A category's key is not one, or a list is too long."}})
def choose_view(view: View, db: Session = Depends(session), who: Login = Depends(signed_in)) -> View:
    """For a player: what they see on the map, in place of what they chose before. Waypoints and waystones
    are hidden one by one, or a whole category at once (its key: "c" and its number, "waystones",
    "deaths"); the deaths shown are everyone's on the team (deaths_players null) or those of the players
    named, with or without when each was. The Map page hides what is hidden, and so does the game: within
    a few seconds the player's own JourneyMap no longer shows it, on its map or on screen. Hidden things
    stay listed (GET /api/game/waypoints), to be shown again."""
    if who.role != "player":
        raise HTTPException(status_code=403, detail="The host has no map of their own, and hides nothing on it.")
    if any(not re.match(CATEGORY_KEY, key) for key in view.hidden_categories) or any(len(id_) > 64 for id_ in view.hidden_waystones) or any(len(name) > 16 for name in view.deaths_players or []):
        raise HTTPException(status_code=422, detail="That is not something to hide: a category is hidden by its key.")
    view = View(hidden_waypoints=sorted(set(view.hidden_waypoints)), hidden_categories=sorted(set(view.hidden_categories)), hidden_waystones=sorted(set(view.hidden_waystones)),
                deaths_players=None if view.deaths_players is None else sorted({name.lower() for name in view.deaths_players}), deaths_stamps=view.deaths_stamps)
    try:
        world = link_of(db).world_id
        if world is None:
            raise HTTPException(status_code=409, detail="The app is paired with no world.")
        row = db.get(MapView, (world, who.username.lower()))
        if row is None:
            row = MapView(world_id=world, player=who.username.lower())
            db.add(row)
        row.chosen = view.model_dump_json()
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return view
