"""Managing the game's teams from the app.

The game decides who is on which team, and the app cannot reach into it: the game calls the app, never the
other way. So a change asked for here is an order. It is kept, handed to the game in the answer to its next
heartbeat (POST /api/game/heartbeat, every five seconds), carried out there by the same rules as the game's
own /hivecraft commands, and the game says how it went with the heartbeat after. An order is "waiting" until
then, and "done" or "refused" after, with what the game said. One the game has not answered in a minute is
refused: the game stopped.

Who may ask for what follows the setup the host submitted, and the teams as the game last sent them:

    the host            anything
    a player            moves themself to a team: with no team, where new players pick their own (or the
                        defeated do); from a team, where the setup has switching on
    a team's leader     hands the lead to another of the team's players; renames the team; offers another team an alliance,
                        withdraws an offer and leaves an alliance, where the setup has alliances and lets
                        them change

A player is known in the game by their Minecraft name, which is the name they log in to the app with. The
game checks every order again by its own rules (room on the team, a team that is out), so an order the app
takes can still be refused there.
"""

import json
from datetime import datetime, timedelta

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import DateTime, String, Text, select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import PLAYER_NAME, Login, host, signed_in
from .db import Base, aware, now, session
from .game import ONLINE_WITHIN, Chest, GameLink, OrderResult, link_of

router = APIRouter(prefix="/api/game/teams", tags=["teams"])

# how long the game has to answer an order: a dozen heartbeats
ORDER_LASTS = timedelta(seconds=60)
# how many of the latest orders are listed
LISTED = 50


class TeamOrder(Base):
    """One change to the teams asked for in the app, and how it went in the game."""

    __tablename__ = "team_order"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64))  # the world it was asked of: no other is given it
    kind: Mapped[str] = mapped_column(String(20))
    body: Mapped[str] = mapped_column(Text)  # what the game is handed, less the id, as JSON
    asked_by: Mapped[str] = mapped_column(String(40))
    asked_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    status: Mapped[str] = mapped_column(String(10))  # waiting, done or refused
    message: Mapped[str | None] = mapped_column(Text)
    settled_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


class Order(BaseModel):
    id: int = Field(description="The order's number.")
    kind: str = Field(description='What was asked: "move", "spectate", "leader", "ally_offer", "ally_withdraw", "ally_leave", "ally_set", "defeat" or "restore"; "rename", the new name of a team (PUT /api/game/teams/{team}/name); "claim", "unclaim", "load" or "unload", chunks claimed or kept loaded from the Map page (POST /api/game/teams/{team}/claims); or "setting", a setting of the world changed by the host (PUT /api/game/settings).')
    status: str = Field(description='"waiting": the game has not said yet (it is handed the order with its next heartbeat, within five seconds). "done": the game carried it out. "refused": it did not; message says why.')
    message: str | None = Field(description="What the game said of it; null while it waits.")
    asked_by: str = Field(description="Who asked, by the name they are logged in with.")
    asked_at: datetime
    settled_at: datetime | None = Field(description="When the game said how it went; null while it waits.")


class Orders(BaseModel):
    orders: list[Order] = Field(description="The latest orders, newest first: all of them for the host, a player's own for a player.")


class PlayerNamed(BaseModel):
    player: str = Field(pattern=PLAYER_NAME, description="A Minecraft name.")


class TeamNumbered(BaseModel):
    team: int = Field(ge=1, le=5, description="The number of the team the alliance is offered to.")


class AllianceNamed(BaseModel):
    alliance: str = Field(min_length=1, max_length=40, pattern=r"^[^\s].*$", description="The alliance's name. Teams with the same one are allied.")


class TeamNamed(BaseModel):
    name: str = Field(min_length=1, max_length=40, description="What the team is to be called: 40 letters at most, as in the setup. Spaces around it are dropped.")


class Mine(BaseModel):
    role: str = Field(description='"host" or "player".')
    team: int | None = Field(description="The number of the team the game has the caller on; null on none (a spectator, someone yet to join, or a host who does not play).")
    leader: bool = Field(description="Whether the caller leads that team.")
    may_join: bool = Field(description="Whether the caller, on no team, may pick one (POST /api/game/teams/{team}/players with their own name).")
    may_switch: bool = Field(description="Whether the caller, on a team, may move themself to another.")
    may_ally: bool = Field(description="Whether the caller may offer and leave alliances for their team: they lead it, and the setup has alliances that can change.")
    may_hand_over: bool = Field(description="Whether the caller may name another of their team's players its leader: they lead it.")
    manages: bool = Field(description="Whether the caller may do everything else: move anyone, make spectators, name leaders, set alliances, defeat and restore teams. The host.")
    alliances: bool = Field(description="Whether the submitted setup has alliances at all: with none, no team can be allied and a page shows nothing of them.")


class ChestNow(BaseModel):
    team: int = Field(description="The team's number.")
    name: str = Field(description="What the team is called.")
    chest: Chest | None = Field(description="What is in the team's chest: one store, whichever of its team chests is opened. Null while the game has sent none.")


class Component(BaseModel):
    count: int = Field(description="How many the recipe takes.")
    item: str = Field(description='The item\'s id, "minecraft:compass", or a tag of items any of which will do, "#c:ingots/steel".')
    name: str = Field(description="What the game calls it.")


class Casing(BaseModel):
    name: str = Field(description='"Module Casing" or "Advanced Module Casing".')
    advanced: bool = Field(description="Whether it is the casing the advanced modules are built on.")
    components: list[Component] = Field(description="What its recipe takes.")


class HivePart(BaseModel):
    id: str = Field(description='The component\'s id: "power", "computer", "storage" or "peripheral".')
    name: str = Field(description="What the game calls it.")
    what: str = Field(description="What it is to a HiveMind, in a line.")
    made: bool | None = Field(description="Whether the team has made it: one of its players crafted it, or the team was seen to hold one, or its hive is founded. Null = not known: the game has not said (it is older than mod 2.43.0, or has said nothing of this team).")
    components: list[Component] = Field(description="What its recipe takes.")


class Module(BaseModel):
    id: str = Field(description='The module\'s id: "rc".')
    name: str = Field(description="What it is called, without \"HiveMind\" and \"Module\".")
    advanced: bool = Field(description="Whether it is built on the advanced casing: it reaches beyond the hive's boundary, or builds on another module.")
    requires: list[str] = Field(description="The ids of the modules that must be fitted before it can be.")
    what: str = Field(description="What it is for, in a line.")
    components: list[Component] = Field(description="What its recipe takes: the casing it is built on and the parts that make it this module.")
    fitted: bool = Field(description="Whether the team has fitted it to its HiveMind. A fitted module cannot be taken out again.")


class HiveCard(BaseModel):
    team: int = Field(description="The team's number.")
    name: str = Field(description="What the team is called.")
    known: bool = Field(description="Whether the game has said anything of this team's hive. False = founded is false and no module is fitted only because nothing is known.")
    founded: bool = Field(description="Whether the team has woken a HiveMind of its own.")
    modules: list[Module] = Field(description="Every module there is, basic ones first, each with whether the team has fitted it.")
    hivemind: list[Component] = Field(description="What the HiveMind's own recipe takes: its four components among them.")
    parts: list[HivePart] = Field(description="The HiveMind's four components, each with what its recipe takes and whether the team has made it: those not made are what the team still has to craft before it can make a HiveMind.")
    casings: list[Casing] = Field(description="The two casings modules are built on, each with what its recipe takes: every module's own components begin with one of them.")


# what each module's recipe takes besides its casing, and each casing's, as the mod's recipes have them
# (mod/src/main/resources/data/hivecraft/recipe; tests/test_teams.py holds the two together): count, item, name
CASING = (1, "hivecraft:module_casing", "Module Casing")
ADVANCED_CASING = (1, "hivecraft:advanced_module_casing", "Advanced Module Casing")
CASINGS = {
    "module_casing": [(4, "#c:ingots/steel", "Steel Ingot"), (3, "hivecraft:reinforced_glass", "Reinforced Glass"),
                      (1, "mekanism:advanced_control_circuit", "Advanced Control Circuit"), (1, "computercraft:wired_modem", "Wired Modem")],
    "advanced_module_casing": [(1, "hivecraft:module_casing", "Module Casing"), (4, "#c:ingots/gold", "Gold Ingot"), (2, "mekanism:alloy_reinforced", "Reinforced Alloy"),
                               (1, "mekanism:elite_control_circuit", "Elite Control Circuit"), (1, "#c:ender_pearls", "Ender Pearl")],
}
GLASS = (2, "hivecraft:reinforced_glass", "Reinforced Glass")
CIRCUIT = (1, "mekanism:advanced_control_circuit", "Advanced Control Circuit")
# the HiveMind's four components, as the mod has them (HiveMind.COMPONENTS, lang/en_us.json): id, name, what, what its recipe takes
HIVE_PARTS = [
    ("power", "HiveMind Power Component", "Powers a HiveMind",
     [GLASS, CIRCUIT, (2, "minecraft:lava_bucket", "Lava Bucket"), (1, "advancedperipherals:energy_detector", "Energy Detector"), (3, "mekanismgenerators:heat_generator", "Heat Generator")]),
    ("computer", "HiveMind Computer Component", "A HiveMind's thinking",
     [GLASS, CIRCUIT, (2, "computercraft:wired_modem_full", "Wired Modem (full block)"), (1, "computercraft:monitor_advanced", "Advanced Monitor"),
      (2, "computercraft:computer_normal", "Computer"), (1, "computercraft:computer_advanced", "Advanced Computer")]),
    ("storage", "HiveMind Storage Component", "A HiveMind's memory",
     [GLASS, CIRCUIT, (1, "#refinedstorage:crafting_grids", "Crafting Grid"), (1, "#refinedstorage:controllers", "Controller"), (1, "advancedperipherals:rs_bridge", "RS Bridge"),
      (2, "refinedstorage:64k_storage_disk", "64k Storage Disk"), (1, "refinedstorage:disk_drive", "Disk Drive")]),
    ("peripheral", "HiveMind Peripheral Component", "A HiveMind's senses",
     [GLASS, CIRCUIT, (1, "advancedperipherals:block_reader", "Block Reader"), (1, "advancedperipherals:player_detector", "Player Detector"), (1, "advancedperipherals:chat_box", "Chat Box"),
      (1, "advancedperipherals:geo_scanner", "Geo Scanner"), (1, "advancedperipherals:colony_integrator", "Colony Integrator"), (1, "advancedperipherals:environment_detector", "Environment Detector")]),
]
HIVEMIND = [(1, "hivecraft:hivemind_power_component", "HiveMind Power Component"), (1, "hivecraft:hivemind_computer_component", "HiveMind Computer Component"),
            (1, "hivecraft:hivemind_storage_component", "HiveMind Storage Component"), (1, "hivecraft:hivemind_peripheral_component", "HiveMind Peripheral Component"),
            GLASS, (1, "computercraft:wireless_modem_advanced", "Ender Modem"), (1, "minecraft:soul_lantern", "Soul Lantern"), (1, "minecraft:sculk_catalyst", "Sculk Catalyst")]
PARTS = {
    "rc": [(1, "computercraft:turtle_normal", "Turtle"), (2, "computercraft:wireless_modem_normal", "Wireless Modem")],
    "chat": [(1, "advancedperipherals:chat_box", "Chat Box"), (2, "computercraft:speaker", "Speaker")],
    "player": [(1, "advancedperipherals:player_detector", "Player Detector"), (2, "minecraft:observer", "Observer")],
    "inventory": [(1, "hivecraft:backpack_manager", "Backpack Manager"), (2, "advancedperipherals:inventory_manager", "Inventory Manager")],
    "storage": [(1, "advancedperipherals:rs_bridge", "RS Bridge"), (2, "#refinedstorage:exporters", "Exporter")],
    "crafting": [(1, "#refinedstorage:pattern_grids", "Pattern Grid"), (2, "#refinedstorage:autocrafters", "Autocrafter")],
    "energy": [(1, "advancedperipherals:energy_detector", "Energy Detector"), (2, "mekanism:energy_tablet", "Energy Tablet")],
    "colony": [(1, "advancedperipherals:colony_integrator", "Colony Integrator"), (2, "minecolonies:clipboard", "Clipboard")],
    "survey": [(1, "advancedperipherals:geo_scanner", "Geo Scanner"), (2, "minecraft:map", "Empty Map")],
    "mapping": [(1, "minecraft:cartography_table", "Cartography Table"), (2, "minecraft:spyglass", "Spyglass")],
    "transit": [(1, "create:track_station", "Train Station"), (2, "minecraft:detector_rail", "Detector Rail")],
    "audio": [(1, "computercraft:speaker", "Speaker"), (2, "minecraft:note_block", "Note Block")],
    "magic": [(1, "minecraft:enchanting_table", "Enchanting Table"), (2, "minecraft:brewing_stand", "Brewing Stand")],
    "gps": [(1, "computercraft:wireless_modem_advanced", "Ender Modem"), (2, "minecraft:compass", "Compass")],
    "ar": [(1, "advancedperipherals:smart_glasses", "Smart Glasses"), (2, "computercraft:monitor_advanced", "Advanced Monitor")],
    "automation": [(1, "create:mechanical_arm", "Mechanical Arm"), (2, "minecraft:clock", "Clock")],
    "security": [(1, "advancedperipherals:environment_detector", "Environment Detector"), (2, "mffs:focus_matrix", "Focus Matrix")],
    "api": [(1, "computercraft:pocket_computer_advanced", "Advanced Pocket Computer"), (2, "minecraft:writable_book", "Book and Quill")],
    "diplomacy": [(1, "minecraft:lectern", "Lectern"), (2, "minecraft:emerald", "Emerald")],
    "recall": [(1, "mekanism:teleportation_core", "Teleportation Core"), (2, "minecraft:ender_eye", "Eye of Ender")],
    "relay": [(1, "minecraft:bell", "Bell"), (2, "minecraft:sculk_sensor", "Sculk Sensor")],
}


def components(parts: list[tuple[int, str, str]]) -> list[Component]:
    return [Component(count=count, item=item, name=name) for count, item, name in parts]


# every module a HiveMind takes, as the mod names them (HiveModule, lang/en_us.json): id, name, advanced, requires, what it is for
MODULES = [
    ("rc", "RC", False, [], "Remote control of your team's turtles"),
    ("chat", "Chat", False, [], "Chat features, and free chat inside the hive's boundary"),
    ("player", "Player", False, [], "Player features, and free detection of friendly players inside the hive's boundary"),
    ("inventory", "Inventory", False, [], "Work on your players' inventories and backpacks"),
    ("storage", "Storage", False, [], "Move and export what is in the hive's storage"),
    ("crafting", "Crafting", False, [], "Crafting at the hive"),
    ("energy", "Energy", False, [], "Watch the hive's power"),
    ("colony", "Colony", False, [], "Citizens, requests and what the builders need"),
    ("survey", "Survey", False, [], "A map of what your scanners and turtles have found"),
    ("mapping", "Mapping", False, [], "Plot masks of chunks and blocks from the hive"),
    ("transit", "Transit", False, [], "Your trains: where they are and where they go"),
    ("audio", "Audio", False, [], "Sound at the hive through its speakers: announcements, alarms and music"),
    ("magic", "Magic", False, [], "Needed for automated enchanting and brewing"),
    ("gps", "GPS", True, [], "Positions from the hive, and from a GPS satellite"),
    ("ar", "AR", True, [], "Work on your players' smart glasses"),
    ("automation", "Automation", True, ["rc", "crafting"], "Farms and workflows at the hive"),
    ("security", "Security", True, [], "Enemies inside the hive's boundary, raid alerts and force fields"),
    ("api", "API", True, [], "A key of your team's for building your own tools"),
    ("diplomacy", "Diplomacy", True, [], "Alliances and trade with other teams"),
    ("recall", "Recall", True, [], "Return to the HiveMind, paid for in experience"),
    ("relay", "Relay", True, [], "Alerts sent outside the game"),
]

REFUSALS = {401: {"description": "Nobody is logged in."},
            403: {"description": "Whoever is logged in may not ask for this: detail says who may."},
            404: {"description": "The game has no team of that number."},
            409: {"description": "It cannot be asked now: the game is not running, has no teams, or its setup does not allow it. detail says which."},
            503: {"description": "The database is not answering."}}


# ---------------------------------------------------------------- what is known of the game


def rules_of(db: Session) -> dict:
    """The "teams" section of the submitted setup, as the game is given it; empty with none submitted."""
    from .setup import game_json, known, row_of

    row = row_of(db)
    if row is None or not row.submitted:
        return {}
    return game_json(known(json.loads(row.submitted))).get("teams", {})


def switching(rules: dict) -> str:
    """"on", "off", "host" (only the host moves a player) or "losing" (to a losing team only)."""
    how = rules.get("team_switching", "off")
    if how != "limited":
        return how
    return "host" if rules.get("team_switching_limit") == "host" else "losing"


def new_pick(rules: dict) -> bool:
    """Whether someone on no team may pick one: new players do, or the players of a defeated team do."""
    return rules.get("new_players") == "choose" or (
        rules.get("defeated_players") == "reassign" and rules.get("defeated_players_join") == "choose")


def alliances_change(rules: dict) -> bool:
    return bool(rules.get("alliances")) and rules.get("alliance_changing", True) is not False


def running(db: Session) -> tuple[GameLink, list[dict]]:
    """The link and the teams of a game that is running now, or a 409."""
    link = link_of(db)
    if link.world_id is None or link.last_heard_at is None or now() - aware(link.last_heard_at) > ONLINE_WITHIN:
        raise HTTPException(status_code=409, detail="The game is not running.")
    if not link.roster:
        raise HTTPException(status_code=409, detail="The game has no teams.")
    return link, json.loads(link.roster)


def team_of(teams: list[dict], number: int) -> dict:
    for team in teams:
        if team["team"] == number:
            return team
    raise HTTPException(status_code=404, detail=f"The game has no team {number}.")


def place_of(teams: list[dict], name: str) -> tuple[dict | None, bool]:
    """The team the game has a player of this name on, and whether they lead it."""
    for team in teams:
        for player in team["players"]:
            if player["name"].lower() == name.lower():
                return team, team.get("leader") == player["id"]
    return None, False


def leads(teams: list[dict], who: Login, number: int) -> bool:
    team, leader = place_of(teams, who.username)
    return team is not None and team["team"] == number and leader


def holding_of(db: Session, who: Login, number: int) -> tuple[dict, dict | None]:
    """A team as the game last sent it, and what it has, for the host or one of the team's own players: a
    403 for anyone else, a 404 for a team the game has not."""
    link = link_of(db)
    teams = json.loads(link.roster) if link.roster else []
    if who.role != "host":
        own, _ = place_of(teams, who.username)
        if own is None or own["team"] != number:
            raise HTTPException(status_code=403, detail="Only a team's own players, and the host, see this.")
    team = team_of(teams, number)
    if number == 0:
        raise HTTPException(status_code=404, detail="The team of the defeated has no hive and no chest.")
    for holding in json.loads(link.holdings) if link.holdings else []:
        if holding["team"] == number:
            return team, holding
    return team, None


# ---------------------------------------------------------------- the orders


def shown(row: TeamOrder) -> Order:
    return Order(id=row.id, kind=row.kind, status=row.status, message=row.message, asked_by=row.asked_by,
                 asked_at=aware(row.asked_at), settled_at=aware(row.settled_at) if row.settled_at else None)


def lapse(db: Session) -> None:
    """Refuses the orders the game has not answered in time (not committed)."""
    for row in db.scalars(select(TeamOrder).where(TeamOrder.status == "waiting")):
        if now() - aware(row.asked_at) > ORDER_LASTS:
            row.status, row.message, row.settled_at = "refused", "The game did not answer.", now()


def settle(db: Session, world_id: str, results: list[OrderResult]) -> None:
    """Takes what the game says of the orders it was handed (not committed). One it says twice is kept as first said."""
    for result in results:
        row = db.get(TeamOrder, result.id)
        if row is not None and row.world_id == world_id and row.status == "waiting":
            row.status, row.message, row.settled_at = "done" if result.ok else "refused", result.message, now()


def waiting(db: Session, world_id: str) -> list[dict]:
    """The orders the game is handed with a heartbeat's answer: this world's, still waiting, oldest first."""
    lapse(db)
    rows = db.scalars(select(TeamOrder).where(TeamOrder.status == "waiting", TeamOrder.world_id == world_id).order_by(TeamOrder.id))
    return [{"id": row.id, "kind": row.kind} | json.loads(row.body) for row in rows]


def order(db: Session, link: GameLink, who: Login, kind: str, **body) -> Order:
    row = TeamOrder(world_id=link.world_id, kind=kind, body=json.dumps(body), asked_by=who.username, asked_at=now(), status="waiting")
    try:
        db.add(row)
        db.commit()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return shown(row)


# ---------------------------------------------------------------- the routes


@router.get("/mine", response_model=Mine, summary="What whoever is logged in may do with the teams",
            responses={401: REFUSALS[401], 503: REFUSALS[503]})
def mine(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Mine:
    """For anyone logged in: the team the game has them on, whether they lead it, and which of the changes
    under /api/game/teams they may ask for, by the submitted setup and the teams as the game last sent
    them, and whether the setup has alliances. A page shows only the buttons these allow. All the "may"s
    are false while the game has sent no teams. The game may still refuse what is allowed here (a full team)."""
    link = link_of(db)
    teams = json.loads(link.roster) if link.roster else []
    rules = rules_of(db)
    team, leader = place_of(teams, who.username)
    playing = team is not None and team["team"] > 0
    return Mine(role=who.role, team=team["team"] if team else None, leader=leader,
                may_join=bool(teams) and team is None and new_pick(rules),
                may_switch=playing and switching(rules) == "on",
                may_ally=playing and leader and alliances_change(rules),
                may_hand_over=playing and leader, manages=who.role == "host", alliances=bool(rules.get("alliances")))


@router.get("/orders", response_model=Orders, summary="The changes asked for, and how each went",
            responses={401: REFUSALS[401], 503: REFUSALS[503]})
def orders(db: Session = Depends(session), who: Login = Depends(signed_in)) -> Orders:
    """For anyone logged in: the latest 50 orders, newest first, each with whether the game has carried it
    out. The host sees everyone's; a player sees their own."""
    try:
        lapse(db)
        db.commit()
        rows = select(TeamOrder).order_by(TeamOrder.id.desc()).limit(LISTED)
        if who.role != "host":
            rows = rows.where(TeamOrder.asked_by == who.username)
        return Orders(orders=[shown(row) for row in db.scalars(rows)])
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem


@router.get("/orders/{order_id}", response_model=Order, summary="One change asked for, and how it went",
            responses={401: REFUSALS[401], 404: {"description": "There is no such order, or it is another player's."}, 503: REFUSALS[503]})
def one_order(order_id: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Order:
    """For whoever asked, and the host: one order, to ask again until it is no longer "waiting". The game
    answers within two heartbeats, ten seconds; after a minute without an answer it is refused."""
    try:
        lapse(db)
        db.commit()
        row = db.get(TeamOrder, order_id)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    if row is None or (who.role != "host" and row.asked_by != who.username):
        raise HTTPException(status_code=404, detail="There is no such order.")
    return shown(row)


SEEN = {401: REFUSALS[401], 403: {"description": "Whoever is logged in is neither the host nor on this team."}, 404: REFUSALS[404], 503: REFUSALS[503]}


@router.get("/{team}/chest", response_model=ChestNow, summary="What is in a team's chest", responses=SEEN)
def chest(team: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> ChestNow:
    """For the players of the team of this number, and the host: what the team keeps in its team chests, slot
    by slot, as the game last sent it with its heartbeat (within five seconds while the game runs). It is
    only shown: nothing is moved from the app. A team's chest is never shown to another team."""
    found, holding = holding_of(db, who, team)
    return ChestNow(team=team, name=found["name"], chest=holding["chest"] if holding else None)


# what a team may have only so many of, as the mod names each kind (TeamLimits.Kind) and as it is shown
LIMITED = {"chest": "Team chests", "projector": "Force field projectors", "enchanting_table": "Energized Enchanting Tables", "brewing_stand": "Energized Brewing Stands",
           "computer": "Computers (all kinds)", "turtle": "Turtles (all kinds)", "geo_scanner": "Geo Scanners",
           "environment_detector": "Environment Detectors", "pocket_computer": "Pocket computers (one a player)", "trespass_potion": "Potions of Trespass"}


class LimitNow(BaseModel):
    kind: str = Field(description='What is limited: "computer", "turtle", "chest".')
    name: str = Field(description="What it is called.")
    count: int = Field(description="How many the team has placed that count against it.")
    limit: int | None = Field(description="How many it may have; null = any number.")


class LimitsNow(BaseModel):
    team: int = Field(description="The team's number.")
    name: str = Field(description="What the team is called.")
    limits: list[LimitNow] | None = Field(description='Everything the team may have only so many of, with how many it has: first its hive ("hivemind": 1 once founded, of 1; "hive_components": how many of the HiveMind\'s four components it has made, where the game says; "modules": how many of the modules there are it has fitted), then what it has placed, kind by kind. Null while the game has said nothing of this team.')
    counted: bool = Field(description="Whether the game has said how many of each placed thing the team has. False = only the hive's lines are there: the game is older than mod 2.45.0, or has not been restarted since it was updated.")


@router.get("/{team}/limits", response_model=LimitsNow, summary="What a team has of the things it may have only so many of", responses=SEEN)
def limits(team: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> LimitsNow:
    """For the players of the team of this number, and the host: every kind of thing a team is limited in
    (team chests, force field projectors, energized tables and stands, computers, turtles, geo scanners and
    environment detectors), with how many the team has placed and how many it may, as the game last sent
    them with its heartbeat. What counts is what a player of the team placed: a thing that is gone is
    struck off the next time the team places one of its kind. Computers and turtles are each counted
    together, normal and advanced: the limit is on both. Potions of Trespass (since mod 2.46.0) are counted
    where they are held: on the team's players, in their backpacks and in its team chest. Pocket computers
    are one to a player (since mod 2.54.0): the line says how many of the team's players have theirs, of
    how many players, and is left out where the setup has pocket computers off. Before those come the hive's own: the one
    HiveMind, its four components, and the modules fitted. Never shown to another team."""
    found, holding = holding_of(db, who, team)
    if holding is None:
        return LimitsNow(team=team, name=found["name"], limits=None, counted=False)
    hive = holding["hive"]
    rows = [LimitNow(kind="hivemind", name="HiveMind", count=1 if hive["founded"] else 0, limit=1)]
    if hive.get("components") is not None:
        rows.append(LimitNow(kind="hive_components", name="HiveMind components made", count=len(hive["components"]), limit=len(HIVE_PARTS)))
    rows.append(LimitNow(kind="modules", name="Modules fitted", count=len(set(hive["modules"])), limit=len(MODULES)))
    said = holding.get("limits")
    rows += [LimitNow(kind=each["kind"], name=LIMITED.get(each["kind"], each["kind"].replace("_", " ").capitalize()), count=each["count"], limit=each["limit"] or None) for each in said or []]
    return LimitsNow(team=team, name=found["name"], limits=rows, counted=said is not None)


@router.get("/{team}/hive", response_model=HiveCard, summary="A team's hive and its modules", responses=SEEN)
def hive(team: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> HiveCard:
    """For the players of the team of this number, and the host: whether the team has founded its hive (woken
    a HiveMind), and every module there is with whether the team has fitted it, as the game last sent it
    with its heartbeat; and for each module what its recipe takes ("components"), with the two casings'
    own recipes ("casings"); and the HiveMind's own recipe ("hivemind") with its four components ("parts"),
    each with its recipe and whether the team has made it yet. A team's hive is never shown to another team."""
    found, holding = holding_of(db, who, team)
    fitted = set(holding["hive"]["modules"]) if holding else set()
    made = holding["hive"].get("components") if holding else None
    return HiveCard(team=team, name=found["name"], known=holding is not None, founded=bool(holding and holding["hive"]["founded"]),
                    modules=[Module(id=id_, name=name, advanced=advanced, requires=requires, what=what, fitted=id_ in fitted,
                                            components=components([ADVANCED_CASING if advanced else CASING] + PARTS[id_]))
                             for id_, name, advanced, requires, what in MODULES],
                    hivemind=components(HIVEMIND),
                    parts=[HivePart(id=id_, name=name, what=what, made=None if made is None else id_ in made, components=components(parts)) for id_, name, what, parts in HIVE_PARTS],
                    casings=[Casing(name="Module Casing", advanced=False, components=components(CASINGS["module_casing"])),
                             Casing(name="Advanced Module Casing", advanced=True, components=components(CASINGS["advanced_module_casing"]))])


@router.post("/{team}/players", response_model=Order, summary="Put a player on a team", responses=REFUSALS)
def move(team: int, body: PlayerNamed, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Order:
    """Moves a player to the team of this number, off whichever they were on. The host may move anyone, to
    any team, the team of the defeated (0) too. A player may move only themself: with no team, where the
    setup has new players pick their own (or the players of a defeated team); from one team to another,
    where the setup has team switching on. Where switching is limited, only the host moves them. The game
    still refuses a full team, and one that is out of the game. Answers with the order, waiting."""
    link, teams = running(db)
    target = team_of(teams, team)
    by_host = who.role == "host"
    if not by_host:
        if body.player.lower() != who.username.lower():
            raise HTTPException(status_code=403, detail="Only the host moves another player.")
        if team == 0:
            raise HTTPException(status_code=403, detail="Only the host puts a player on the team of the defeated.")
        rules = rules_of(db)
        now_on, _ = place_of(teams, who.username)
        if now_on is None:
            if not new_pick(rules):
                raise HTTPException(status_code=403, detail="This game puts you on a team: you do not pick one.")
        elif now_on["team"] == 0:
            raise HTTPException(status_code=403, detail="Your team is defeated: only the host moves you.")
        elif switching(rules) != "on":
            why = {"off": "This game has team switching off.", "host": "In this game only the host moves a player to another team.",
                   "losing": "In this game a player may switch only to a losing team, and no team is losing yet."}
            raise HTTPException(status_code=403, detail=why[switching(rules)])
    if target.get("defeated"):
        raise HTTPException(status_code=409, detail=f'{target["name"]} is out of the game.')
    return order(db, link, who, "move", player=body.player, team=team, by="host" if by_host else "player")


@router.post("/spectators", response_model=Order, summary="Make a player a spectator", responses={code: said for code, said in REFUSALS.items() if code != 404})
def spectate(body: PlayerNamed, db: Session = Depends(session), who: Login = Depends(host)) -> Order:
    """For the host: takes a player off their team to watch the game. The game refuses where the setup has
    no room for another spectator. Answers with the order, waiting."""
    link, _ = running(db)
    return order(db, link, who, "spectate", player=body.player)


@router.put("/{team}/leader", response_model=Order, summary="Name a team's leader", responses=REFUSALS)
def lead(team: int, body: PlayerNamed, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Order:
    """Names one of a team's players its leader: the one who makes and leaves its alliances. For the host,
    and for the team's present leader, who hands the lead over. The player must be on the team. Answers
    with the order, waiting."""
    link, teams = running(db)
    target = team_of(teams, team)
    if who.role != "host" and not leads(teams, who, team):
        raise HTTPException(status_code=403, detail="Only the host or the team's leader names its leader.")
    if not any(player["name"].lower() == body.player.lower() for player in target["players"]):
        raise HTTPException(status_code=409, detail=f'{body.player} is not on {target["name"]}.')
    return order(db, link, who, "leader", player=body.player, team=team)


@router.put("/{team}/name", response_model=Order, summary="Rename a team",
            responses=REFUSALS | {422: {"description": "The name is empty, longer than 40 letters, or has a letter that cannot be shown."}})
def rename(team: int, body: TeamNamed, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Order:
    """For the team's leader, and the host: gives the team of this number a new name, by the setup's own
    rule for one (not empty, 40 letters at most) and no other team's name, whatever its capitals. Not the
    team of the defeated. The game renames it and says so with its next heartbeat: the teams (GET
    /api/game/teams) have the new name from then, and the timeline (GET /api/game/events) a "rename"
    event. The submitted setup keeps the name the host gave: changing it there would hold the game for a
    restart. A game whose mod does not know the order refuses it. Answers with the order, waiting."""
    link, teams = running(db)
    target = team_of(teams, team)
    if team == 0:
        raise HTTPException(status_code=409, detail="The team of the defeated is not renamed here.")
    if who.role != "host" and not leads(teams, who, team):
        raise HTTPException(status_code=403, detail="Only the host or the team's leader renames it.")
    name = body.name.strip()
    if not name or not name.isprintable():
        raise HTTPException(status_code=422, detail="A team needs a name of 40 letters at most.")
    if name == target["name"]:
        raise HTTPException(status_code=409, detail=f"The team is called {name} already.")
    if any(other["team"] != team and other["name"].strip().lower() == name.lower() for other in teams):
        raise HTTPException(status_code=409, detail=f"Another team is called {name}.")
    return order(db, link, who, "rename", team=team, name=name)


def changing(db: Session, teams: list[dict], who: Login, team: int) -> None:
    """Lets through only the leader of this team, in a game whose alliances can change."""
    if not leads(teams, who, team):
        raise HTTPException(status_code=403, detail="Only the team's leader makes and leaves its alliances.")
    rules = rules_of(db)
    if not rules.get("alliances"):
        raise HTTPException(status_code=409, detail="This game has no alliances.")
    if not alliances_change(rules):
        raise HTTPException(status_code=409, detail="In this game alliances cannot change.")


@router.post("/{team}/alliance/offers", response_model=Order, summary="Offer another team an alliance", responses=REFUSALS)
def offer(team: int, body: TeamNumbered, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Order:
    """For the leader of the team of this number, where the setup has alliances that can change: offers
    another team an alliance. When each of two teams has offered the other they are allied, so this is
    also how an offer is taken up (a team's "offers", in GET /api/game/teams, are the teams that have
    offered it one). Not for the host, who sets alliances outright (PUT /api/game/teams/{team}/alliance).
    Answers with the order, waiting."""
    link, teams = running(db)
    mine_, other = team_of(teams, team), team_of(teams, body.team)
    changing(db, teams, who, team)
    if team == body.team or team == 0:
        raise HTTPException(status_code=409, detail="A team allies with another team.")
    for one in (mine_, other):
        if one.get("defeated"):
            raise HTTPException(status_code=409, detail=f'{one["name"]} is out of the game.')
    return order(db, link, who, "ally_offer", team=team, to=body.team)


@router.delete("/{team}/alliance/offers/{to}", response_model=Order, summary="Withdraw an offer of an alliance", responses=REFUSALS)
def withdraw(team: int, to: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Order:
    """For the leader of the team of this number, where the setup has alliances that can change: takes back
    the offer of an alliance the team made the team numbered "to", which that team has not taken up (the
    team is among the other's "offers", in GET /api/game/teams). 409 where there is no such offer. Needs
    mod 2.39.0: an older game refuses the order. Answers with the order, waiting."""
    link, teams = running(db)
    team_of(teams, team)
    other = team_of(teams, to)
    changing(db, teams, who, team)
    if team not in other.get("offers", []):
        raise HTTPException(status_code=409, detail=f'Your team has made {other["name"]} no offer.')
    return order(db, link, who, "ally_withdraw", team=team, to=to)


@router.delete("/{team}/alliance/offers/from/{other}", response_model=Order, summary="Refuse an alliance another team has offered", responses=REFUSALS)
def refuse(team: int, other: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Order:
    """For the leader of the team of this number, where the setup has alliances that can change: refuses
    the alliance the team numbered "other" has offered theirs (that team is among this one's "offers", in
    GET /api/game/teams). The offer is taken back, as if the team that made it had withdrawn it; it may
    offer again. 409 where there is no such offer. Answers with the order, waiting."""
    link, teams = running(db)
    mine_ = team_of(teams, team)
    theirs = team_of(teams, other)
    changing(db, teams, who, team)
    if other not in mine_.get("offers", []):
        raise HTTPException(status_code=409, detail=f'{theirs["name"]} has made your team no offer.')
    return order(db, link, who, "ally_withdraw", team=other, to=team)


@router.delete("/{team}/alliance", response_model=Order, summary="Take a team out of its alliance", responses=REFUSALS)
def leave(team: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Order:
    """Takes the team of this number out of its alliance; a team left alone in an alliance is then in none.
    For the team's leader, where the setup has alliances that can change, and for the host whatever the
    setup says of changing. Answers with the order, waiting."""
    link, teams = running(db)
    target = team_of(teams, team)
    if who.role == "host":
        if not rules_of(db).get("alliances"):
            raise HTTPException(status_code=409, detail="This game has no alliances.")
    else:
        changing(db, teams, who, team)
    if not target.get("alliance"):
        raise HTTPException(status_code=409, detail=f'{target["name"]} is in no alliance.')
    return order(db, link, who, "ally_set" if who.role == "host" else "ally_leave", team=team, **({"alliance": None} if who.role == "host" else {}))


@router.put("/{team}/alliance", response_model=Order, summary="Put a team in an alliance", responses=REFUSALS)
def ally(team: int, body: AllianceNamed, db: Session = Depends(session), who: Login = Depends(host)) -> Order:
    """For the host: puts the team of this number in the alliance of this name, out of any it was in,
    whatever the setup says of alliances changing. Teams given the same name are allied; a name no team
    has starts a new alliance. Not the team of the defeated. Answers with the order, waiting."""
    link, teams = running(db)
    team_of(teams, team)
    if team == 0:
        raise HTTPException(status_code=409, detail="The team of the defeated is in no alliance.")
    if not rules_of(db).get("alliances"):
        raise HTTPException(status_code=409, detail="This game has no alliances.")
    return order(db, link, who, "ally_set", team=team, alliance=body.alliance.strip())


@router.post("/{team}/defeat", response_model=Order, summary="Put a team out of the game", responses=REFUSALS)
def defeat(team: int, db: Session = Depends(session), who: Login = Depends(host)) -> Order:
    """For the host: the team of this number is defeated. Its players go where the setup sends the
    defeated, it leaves its alliance, and it takes no more players. Not the team of the defeated itself.
    Answers with the order, waiting."""
    link, teams = running(db)
    target = team_of(teams, team)
    if team == 0 or target.get("defeated"):
        raise HTTPException(status_code=409, detail=f'{target["name"]} is out of the game already.')
    return order(db, link, who, "defeat", team=team)


@router.post("/{team}/restore", response_model=Order, summary="Let a defeated team back into the game", responses=REFUSALS)
def restore(team: int, db: Session = Depends(session), who: Login = Depends(host)) -> Order:
    """For the host: a defeated team is in the game again and takes players. The players it had stay where
    they went when it fell; the host moves them back. Answers with the order, waiting."""
    link, teams = running(db)
    target = team_of(teams, team)
    if not target.get("defeated"):
        raise HTTPException(status_code=409, detail=f'{target["name"]} is not defeated.')
    return order(db, link, who, "restore", team=team)
