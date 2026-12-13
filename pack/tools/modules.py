"""Writes module_unlocks.xlsx: every module there is or is proposed, what each is marked to unlock, and
what in the pack could be an unlock and is not one yet.

    python tools/modules.py module_unlocks.xlsx

This is the working list for redoing the modules and their unlocks (the host, 2026-12-11: the tree and the
unlocks are being refined, and nothing here is settled but what a row says is decided). unlock_gates.xlsx says
when a team may have what, and how the game enforces it; this says which module a thing hangs from. When a
row here is decided, write it into tools/gates.py as well. Needs openpyxl. Reads nothing: the tables are here.

Sheets: Modules (the 21 in the game and the 2 proposed, with the tree as last proposed); Marked unlocks
(everything the docs, the gates and the host have tied to a module, a pair or a founded hive); Candidates
(blocks and items of the pack that nothing is tied to yet, and where each might go: suggestions only);
Synergies and upgrades (the optional branches of docs/module-ideas.txt).
"""
from __future__ import annotations

import sys

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill
from openpyxl.utils import get_column_letter

B, A = "Basic", "Advanced"
GAME = "In the game: made and fitted, does nothing yet"
NEW = "Proposed: not in the game"

# (module, casing, state, tier as last proposed, needs as last proposed, page group, what it is for,
#  signature item above the casing, item either side, what the game does with it today)
MODULES = [
    ("Chat", B, GAME, 1, "A founded hive", "Comms", "Chat features, and free chat inside the hive's boundary.", "chat box", "speaker", ""),
    ("RC", B, GAME, 1, "A founded hive", "Work", "Remote control of the team's turtles.", "turtle", "wireless modem",
     "A turtle put into a hive with RC fitted is captured: it is that team's from then (turtle/TurtleOwners). Automation needs it fitted."),
    ("Storage", B, GAME, 1, "A founded hive", "Hive", "Move and export what is in the hive's storage.", "RS bridge", "exporter", ""),
    ("Energy", B, GAME, 1, "A founded hive", "Hive", "Watch the hive's power.", "energy detector", "energy tablet", ""),
    ("Survey", B, GAME, 1, "A founded hive", "World", "A map of what the team's scanners and turtles have found.", "geo scanner", "empty map", ""),
    ("Player", B, GAME, 1, "A founded hive", "Team", "Player features, and free detection of friendly players inside the boundary.", "player detector", "observer", ""),
    ("Audio", B, GAME, 2, "Chat", "Comms", "Sound at the hive through its speakers: announcements, alarms, music.", "speaker", "note block", ""),
    ("Colony", B, GAME, 2, "Storage", "Work", "Citizens, requests and what the builders need.", "colony integrator", "clipboard (MineColonies)", ""),
    ("Crafting", B, GAME, 2, "Storage", "Hive", "Crafting at the hive: the app is the only way to order a craft.", "pattern grid", "autocrafter",
     "Automation needs it fitted. Grids already refuse a player's craft order (mixin/RsGridAutocraftingMixin)."),
    ("Mapping", B, GAME, 2, "Survey", "World", "Plot masks of chunks and blocks from the hive.", "cartography table", "spyglass", ""),
    ("Inventory", B, GAME, 2, "Player", "Team", "Work on the team's players' inventories and backpacks.", "Backpack Manager", "inventory manager", ""),
    ("Relay", A, GAME, 3, "Audio", "Comms", "Alerts sent outside the game.", "bell", "sculk sensor", ""),
    ("Automation", A, GAME, 3, "RC + Crafting", "Work", "Farms and workflows at the hive.", "mechanical arm", "clock",
     "The one requirement the game checks: not fitted without RC and Crafting (HiveModule.requires)."),
    ("Security", A, GAME, 3, "Energy + Mapping", "World", "Enemies inside the boundary, raid alerts and force fields.", "environment detector", "focus matrix (MFFS)", ""),
    ("GPS", A, GAME, 3, "Mapping", "World", "Positions from the hive, and from a GPS satellite.", "ender modem", "compass", ""),
    ("Transit", B, GAME, 4, "Colony + Automation", "Work", "The team's trains: where they are and where they go.", "train station (Create)", "detector rail",
     "On the basic casing in the game, though the tree puts it at tier 4."),
    ("Magic", B, GAME, 4, "Automation", "Hive", "Needed for automated enchanting and brewing.", "enchanting table", "brewing stand",
     "On the basic casing in the game, though the tree puts it at tier 4."),
    ("AR", A, GAME, 4, "Inventory + GPS", "Team", "Work on the team's players' smart glasses.", "smart glasses", "advanced monitor", ""),
    ("Diplomacy", A, GAME, 5, "Relay + Transit", "Comms", "Alliances and trade with other teams.", "lectern", "emerald",
     "Waypoints for allies and for everyone, and maps shared between allies, wait for it."),
    ("Recall", A, GAME, 5, "GPS + Magic", "Team", "Return to the HiveMind, paid for in experience.", "teleportation core", "eye of ender",
     "Uses Mekanism's teleportation core, whose own teleporter is undecided."),
    ("API", A, GAME, 6, "Any 12 modules", "Apart", "A key of the team's for building its own tools.", "advanced pocket computer", "book and quill", ""),
    ("Presence", A, NEW, None, "Open (suggested: Energy + Player, or Energy + Colony)", "Work or Team",
     "The powered mannequin: stands in for a player so mobs spawn and stay in chunks nobody is in. And, the host 2026-12-11, what mob farms hang from.",
     "armor stand (suggested)", "player detector (suggested)", "Scoped in docs/module-ideas.txt; nothing built. Makes 22 modules."),
    ("Backpack", B, NEW, None, "Open (was: Inventory)", "Team",
     "The Backpack Manager and Backpack Link. The host, 2026-12-11: a module of its own, perhaps as a step on another branch of the tree.",
     "open", "open", "Inventory's recipe takes the Backpack Manager today."),
]

HOST = "Host, 2026-12-11"
HOST10 = "Host, 2026-12-10"
IDEAS = "Proposal (docs/module-ideas.txt)"
GATES = "Proposal (unlock_gates.xlsx)"

# (what, ids or the thing, hangs from, said by, built?, notes)
MARKED = [
    # behind a founded hive
    ("Computers", "computercraft:computer_normal, computer_advanced", "A founded hive", HOST10, "Built (mod 2.85.0)",
     "Not placed until the team's HiveMind is confirmed. Host 2026-12-11: normal computers are also to be bound to the hive, and advanced ones not (to settle: bound to its boundary, or only to its being founded)."),
    ("Turtles", "computercraft:turtle_normal, turtle_advanced (ours are advanced turtles)", "A founded hive", HOST10, "Built (mod 2.85.0)",
     "As computers. Host 2026-12-11: normal turtles work only inside the hive's boundary; advanced turtles can leave it."),
    ("Refined Storage controller", "refinedstorage:controller, in every colour", "A founded hive", HOST10, "Built (mod 2.85.0)", "The rest of Refined Storage does nothing without one."),
    ("Pocket computers", "computercraft:pocket_computer_normal, _advanced", "A founded hive", HOST10, "Built (mod 2.85.0)", "Does not open before then. One a player."),
    ("Module casings and every module", "hivecraft:module_casing, advanced_module_casing, *_module", "A founded hive", "The game", "Built", "A module is fitted to a confirmed HiveMind and to nothing else."),
    # decided or leaned on by the host
    ("Seismic Vibrator and Reader", "mekanism:seismic_vibrator, seismic_reader", "Survey", HOST, "Not built", "Counted per team like geo scanners."),
    ("Force Field Projector", "mffs:projector", "Security", HOST, "Part built", "One a team, a run time and beaten down by hits already; the module's hold is not."),
    ("Interdiction Matrix", "mffs:interdiction_matrix", "Security", HOST, "Not built", "One a team, the projector's run time, and a price for a kill."),
    ("Mob farms with nobody there", "mob_grinding_utils:entity_spawner, saw, dreadful_dirt, delightful_dirt, gm_chicken_feed; utilitarian:cursed_grrass", "Presence", HOST, "Not built",
     "Every placed spawner keeps its owner and so its team, and runs only while that team has a player online, as well as needing its own items."),
    ("Player Detector seeing everyone", "advancedperipherals:player_detector", "An unlock, module open", HOST, "Not built",
     "Without the unlock it tells a computer of its own team's players only; with it, of every player in range."),
    ("RS Bridge ordering crafts", "advancedperipherals:rs_bridge (craftItem, craftFluid, craftChemical)", "Crafting", HOST, "Not built",
     "Refused unless the bridge's network is the team's, with a HiveMind that has Crafting."),
    ("Backpack Manager and Backpack Link", "hivecraft:backpack_manager, backpack_link", "Backpack (new)", HOST, "Not built", "A module of its own."),
    ("Digital Miner", "mekanism:digital_miner", "Open: waits for the new tree", HOST, "Not built", "Whichever module: it is to reach only inside the hive's boundary."),
    ("Mekanism teleporter", "mekanism:teleporter, teleporter_frame, teleportation_core", "Open: waits for the new tree", HOST, "Not built", "Was proposed as Recall + Energy, or tier 5."),
    ("Quantum Entangloporter", "mekanism:quantum_entangloporter", "Open: a module, waits for the new tree", HOST, "Not built", "Was proposed as Transit, or Storage + Energy. Public frequencies off."),
    ("Antiprotonic Nucleosynthesizer", "mekanism:antiprotonic_nucleosynthesizer", "Open: waits for the new tree", HOST, "Not built", "Late-game antimatter transmutation."),
    ("A turtle's teleport", "advancedperipherals:end_automata_core, overpowered_end_automata_core", "Open", HOST, "Not built", "Advanced turtles can leave the boundary, so the core is no longer against the rules; whether it hangs from a module is open."),
    ("Keeping other teams out of your waystones", "waystones on the team's hive or colony land", "Open (was: Security)", GATES, "Not built", "Other teams cannot activate or arrive at a stone inside the team's land."),
    ("Finding other teams' waystones from afar", "another team's unprotected waystones", "Open (was: Survey)", GATES, "Not built", "Shows them, and lets them be attuned to at a distance."),
    # proposals still standing, none agreed
    ("Refined Storage autocrafting", "refinedstorage:autocrafter, autocrafter_manager, pattern_grid", "Crafting", GATES, "Part built", "They are the module's own parts. Its hold on placing them is not built."),
    ("Hive autocrafting page in the app", "the app's craft orders through the team's RS Bridge", "Crafting", "docs/future-work.md", "Not built", "The only way to order a craft since mod 2.78.0."),
    ("Energized Enchanting Table and Brewing Stand", "hivecraft:energized_enchanting_table, energized_brewing_stand", "Magic", IDEAS, "Part built", "One a team and only at home already. By tier: tier 4."),
    ("Energized Anvil", "hivecraft:energized_anvil", "Magic + Inventory", IDEAS, "Not built", "By tier: tier 4."),
    ("Colony Bridge", "hivecraft:colony_bridge", "Colony + Crafting", IDEAS, "Not built", "By tier: tier 3. Open: its owner by the team's HiveMind, not colony standing."),
    ("AR Controller", "hivecraft:ar_controller", "AR", IDEAS, "Not built", "A place holder today. By tier: tier 4."),
    ("Advanced turtle", "computercraft:turtle_advanced", "RC", IDEAS, "Not built", "Why RC's recipe takes a normal turtle (mod 2.62.0). By tier: tier 2."),
    ("Recharging turtle and dock", "hivecraft:recharger; cc_battery:turtle_dock", "RC + Energy", IDEAS, "Not built", "By tier: tier 3."),
    ("Silk mining turtle", "hivecraft:silk_pickaxe", "RC + Magic", IDEAS, "Not built", "By tier: tier 4."),
    ("Automated enchanting and brewing", "the Energized machines worked by pipes and computers", "Magic", "docs/v2.md", "Not built", ""),
    ("Waypoints for allies and for everyone; maps shared between allies", "the app's waypoints and Map page", "Diplomacy", "docs/v2.md", "Not built", ""),
    ("Recall", "returning to the HiveMind, paid in experience", "Recall", IDEAS, "Not built", ""),
    ("The team's own API key", "team keys for the app's API", "API", "docs/v2.md", "Not built", ""),
    ("The powered mannequin", "a new block of ours", "Presence", IDEAS, "Not built", "4 a team, 16 mobs each, FE by range squared."),
    ("Module casing and turtle (by tier)", "hivecraft:module_casing; computercraft:turtle_normal", "Tier 1 (3 modules)", IDEAS, "Not built", "The by-tier version of the recipe unlocks: tiers opened at 3, 6, 9 and 12 modules."),
    ("Advanced module casing (by tier)", "hivecraft:advanced_module_casing", "Tier 2 (6 modules)", IDEAS, "Not built", ""),
    # no longer unlocks
    ("Apotheosis' tables and the enchantment libraries", "apotheosis:reforging_table, simple_reforging_table, augmenting_table; apothic_enchanting:library, ender_library", "Out (was: Magic)", HOST, "Built (mod 2.86.0)", "Out of the game, and since mod 2.89.0 gems, sigils and the gem cutting table with them. The salvaging table stays: unwanted gear into its material."),
    ("Corail Tombstone's magic", "tombstone: voodoo poppet, receptacles, scrolls, books, the Tablet of Guard and the strange tablet", "Out (was: Magic, one by one)", HOST, "Built (mod 2.86.0)", "All of it out. Graves and the grave key stay."),
    ("Flying and gliding", "mekanism jetpacks, MekaSuit flight units, elytra, tombstone:flying_carpet", "Free (was: to decide)", HOST, "Nothing to build", "Flying and jetpacking are fine."),
    ("A team's own waystone", "waystones:waystone", "Free", HOST, "Built", "Needs no founded hive: three Waystone Fragments, by hand."),
    ("Wireless grid", "refinedstorage:wireless_grid", "Out (was: Storage + Energy, or tier 4)", "The pack", "Built (mod 2.78.0)", "Players reach storage through the app."),
]

# (what, ids, why it could be an unlock, where it might hang: suggestions only)
CANDIDATES = [
    # computers and peripherals
    ("Advanced computer", "computercraft:computer_advanced", "Colour, mouse and more disk; the host wants advanced computers free of the hive's bounds, which makes them the upgrade worth earning.", "RC, or a tier"),
    ("Wireless and ender modems", "computercraft:wireless_modem_normal, wireless_modem_advanced", "Rednet and GPS beyond a cable. The ender modem reaches any distance and across dimensions.", "Chat (wireless), GPS or Relay (ender)"),
    ("Chat box", "advancedperipherals:chat_box", "Lets a computer read and write chat. It is Chat's own signature item.", "Chat"),
    ("Speaker", "computercraft:speaker", "Audio's signature item.", "Audio"),
    ("Geo scanner and environment detector", "advancedperipherals:geo_scanner, environment_detector", "Counted per team already; they are what Survey and Security read.", "Survey; Security"),
    ("Inventory manager", "advancedperipherals:inventory_manager", "A computer moving items in and out of a player's inventory.", "Inventory"),
    ("Colony integrator", "advancedperipherals:colony_integrator", "A computer reading the colony.", "Colony"),
    ("Energy detector", "advancedperipherals:energy_detector", "A computer measuring and limiting power flow.", "Energy"),
    ("Block reader and redstone relay", "advancedperipherals:block_reader; computercraft:redstone_relay", "Reading any block's data, and redstone from a computer.", "Automation"),
    ("Chunk controller (chunk-loading turtles)", "advancedperipherals:chunk_controller", "Counted per team already. A turtle that keeps its own chunk loaded works far from anyone.", "Automation or Transit"),
    ("Automata cores", "advancedperipherals:weak_, husbandry_, end_automata_core and the overpowered three", "Turtles that use items on blocks, handle animals, or teleport.", "Automation; Magic (husbandry); Recall or GPS (end)"),
    ("Smart glasses", "advancedperipherals:smart_glasses", "AR's signature item.", "AR"),
    ("Tom's Peripherals: GPU, monitor, keyboard", "toms_peripherals:gpu, monitor, keyboard, portable_keyboard", "High-resolution screens and typing at a distance.", "AR, or a tier"),
    ("CC:C Bridge blocks", "cccbridge:source_block, target_block, scroller_block, animatronic_block", "Computers driving Create displays and reading them.", "Transit or Automation"),
    ("Battery chargers and turtle dock", "cc_battery:battery_charger (and tiers), turtle_dock", "What keeps turtles and pocket computers running.", "Energy, with RC"),
    # Refined Storage
    ("Refined Storage's bigger disks", "refinedstorage:64k_storage_disk and above", "Storage that scales with the team's progress.", "Storage, by tier"),
    ("Importer, exporter, interface, external storage", "refinedstorage:importer, exporter, interface, external_storage", "What joins storage to machines. Exporter is Storage's own side item.", "Storage"),
    ("Constructor and destructor", "refinedstorage:constructor, destructor", "A network placing and breaking blocks.", "Automation"),
    ("Network transmitter and receiver", "refinedstorage:network_transmitter, network_receiver", "One network across any distance and dimension, as the Entangloporter is.", "With the Entangloporter's module"),
    ("Portable grid", "refinedstorage:portable_grid", "Storage carried in the hand. The wireless grid is out; this is its cousin.", "Storage + Inventory, or out"),
    ("Security manager", "refinedstorage:security_manager", "Who may use a network.", "Security"),
    # Mekanism
    ("Induction Matrix", "mekanism:induction_casing, induction_port", "The pack's big battery.", "Energy"),
    ("Fission and fusion reactors", "mekanismgenerators:fission_reactor_casing, fusion_reactor_controller", "Late-game power, and a fission meltdown is a weapon.", "Energy, late; or Energy + Security"),
    ("SPS and antimatter", "mekanism:sps_casing", "What the Nucleosynthesizer runs on.", "With the Nucleosynthesizer"),
    ("MekaSuit and Meka-Tool", "mekanism:mekasuit_*, meka_tool, modification_station", "The strongest armour and tool in the pack; the suit shrugs off most damage.", "A late pair, such as Energy + Security"),
    ("Robit", "mekanism:robit", "A portable crafting table, furnace and anvil that follows its owner.", "Automation"),
    ("Laser", "mekanism:laser, laser_amplifier", "Breaks blocks and hurts players at range: a siege weapon.", "Security, or out"),
    ("Atomic Disassembler, flamethrower, electric bow", "mekanism:atomic_disassembler, flamethrower, electric_bow", "Powered weapons and a vein-mining tool.", "Energy, or free"),
    ("Dimensional Stabilizer and Anchor Upgrade", "mekanism:dimensional_stabilizer, upgrade_anchor", "Chunk loading. Host: counted against the team's loaded chunks.", "Counted; perhaps Automation"),
    ("Security Desk and personal storage", "mekanism:security_desk, personal_chest, personal_barrel", "Locks that only an owner opens, against a raid.", "Security"),
    ("Logistical Sorter and the Oredictionificator", "mekanism:logistical_sorter, oredictionificator", "Sorting and converting items by filter.", "Automation"),
    # Create
    ("Trains", "create:track_station, track_signal, track_observer, controls", "Transit's own subject; the station is its signature item.", "Transit"),
    ("Mechanical arm, deployer, mechanical crafter", "create:mechanical_arm, deployer, mechanical_crafter", "Automation's signature item and its kin. A deployer already places computers only on hive land.", "Automation"),
    ("Drills, saws, harvesters and moving contraptions", "create:mechanical_drill, mechanical_saw, mechanical_harvester, rope_pulley", "Tunnel bores and farms with no turtle: the Digital Miner's cheaper cousin.", "Automation, inside the boundary"),
    ("Schematicannon", "create:schematicannon", "Builds a whole structure from a schematic.", "Automation or Colony"),
    ("Packages and the stock network", "create:packager, stock_ticker, chain_conveyor", "Create's own logistics and remote ordering, beside Refined Storage.", "Storage or Transit"),
    ("Display link", "create:display_link", "Signs fed by live data.", "Chat or Audio"),
    ("Steam engine", "create:steam_engine", "Create's large power.", "Energy"),
    # force fields
    ("Force field modules and the biometric identifier", "mffs:*_module, biometric_identifier, coercion_deriver, fortron_capacitor", "What shapes and feeds a field and says who passes.", "Security"),
    # colony
    ("Barracks and guard towers", "minecolonies:blockhutbarracks, blockhutguardtower", "The colony's army.", "Colony + Security"),
    ("Enchanter and university", "minecolonies:blockhutenchanter, blockhutuniversity", "Colony research and enchanting.", "Colony; Magic"),
    ("Nether worker", "minecolonies:blockhutnetherworker", "Nether goods with no trip.", "Colony, late"),
    ("Supply camp and ship", "minecolonies:supplycampdeployer, supplychestdeployer", "A colony's quick start. A colony founded off hive land is taken down already.", "Free, or a founded hive"),
    # backpacks
    ("Backpack upgrades", "sophisticatedbackpacks: stack, magnet, everlasting, xp pump, inception, crafting upgrades", "What makes a backpack a moving base. Everlasting survives its owner's death and the void.", "Backpack (new), or Inventory"),
    ("Netherite backpack", "sophisticatedbackpacks:netherite_backpack", "The largest.", "Backpack, by tier"),
    # mobs and magic
    ("Mob Grinding Utils' killers and collectors", "mob_grinding_utils:saw, fan, absorption_hopper, xp_tap, tank", "The Mob Masher kills as a player would; the hopper gathers items and experience.", "Presence, with the spawners"),
    ("Spawners moved by silk touch", "minecraft:spawner (Apothic Spawners)", "A spawner carried home and modified.", "Presence"),
    ("Apotheosis' salvaging table", "apotheosis:salvaging_table", "Kept by the host (2026-12-13): turns unwanted gear into its material. Free today.", "Free, or Crafting"),
    # vanilla and the rest
    ("Ender chest", "minecraft:ender_chest", "A personal store reached from anywhere, safe from every raid.", "Storage or Inventory, or out"),
    ("Beacon", "minecraft:beacon", "Already the cost of the aura either/or pair.", "Magic + Player"),
    ("Nature's Compass", "naturescompass:naturescompass", "Finds any biome. Its teleport is off.", "Survey"),
    ("Team chest", "hivecraft:team_chest", "The team's shared store, counted per team. Free today.", "Free, or a founded hive"),
    ("Angel block and Utilitarian's oddities", "utilitarian:angel_block, snad, fluid_hopper, redstone_clock", "A block placed in mid-air; sand that grows cane faster.", "Free, or out"),
    ("Trash cans", "trashcans:*", "Voids items, fluids and energy.", "Free"),
]

# (kind, name, needs, what it does, cost)
BRANCHES = [
    ("Synergy", "Lean turtles", "RC + Energy", "Turtles use half the energy.", "8 energy tablets, 4 diamond batteries, 16 reinforced alloy"),
    ("Synergy", "Work songs", "Audio + Colony", "Citizens are happier while the speakers play.", "8 jukeboxes, 16 note blocks, 4 music discs"),
    ("Synergy", "Colony shelter", "Colony + Security", "No colony raid can start while the force field is up.", "16 emerald blocks, 8 focus matrices"),
    ("Synergy", "Safe ground", "Inventory + Security", "Keep your inventory when you die inside the boundary.", "4 totems of undying, 8 focus matrices"),
    ("Synergy", "Open gates", "Security + Diplomacy", "Allies pass through your force fields.", "16 emeralds, 4 focus matrices"),
    ("Synergy", "Shaped field", "Security + Mapping", "The force field follows a mask you plot.", "8 focus matrices, 16 reinforced alloy, 4 cartography tables"),
    ("Synergy", "Deep pockets", "Backpack or Inventory + Storage", "Backpacks open the hive's storage from anywhere.", "8 ender chests, 4 backpack links"),
    ("Synergy", "Long-range comms", "Chat + GPS", "The free team chat reaches players anywhere.", "8 advanced wireless modems, 4 chat boxes, 8 amethyst blocks"),
    ("Synergy", "Shared sight", "Diplomacy + GPS", "Allied players show on your map.", "16 emeralds, 8 compasses, 4 spyglasses"),
    ("Synergy", "Cheap return", "Recall + Magic", "Recall costs half the experience.", "32 bottles o' enchanting, 16 lapis blocks"),
    ("Synergy", "Open line", "API + Relay", "Higher API rate limit, and webhooks out of the game.", "4 advanced pocket computers, 16 elite control circuits"),
    ("Synergy (suggested)", "Wider presence", "Presence + Energy", "Wider range for the same FE.", "not set"),
    ("Synergy (suggested)", "One more mannequin", "Presence + Security", "One more mannequin allowed.", "not set"),
    ("Either/or", "Long-range or deep scanners", "Survey + Energy", "Scanners reach twice as far, OR see every layer down to bedrock.", "4 energy tablets, 16 reinforced alloy, 4 geo scanners"),
    ("Either/or", "Miner's or guardian aura", "Magic + Player", "Haste inside the boundary, OR Resistance inside it.", "1 beacon, 16 blaze rods, 16 gold or iron blocks"),
    ("Either/or", "Station or ally recall", "Recall + Transit, OR Recall + Diplomacy", "Recall to your stations, OR to an ally's hive.", "4 teleportation cores, and 8 track stations or 16 emeralds"),
    ("Upgrade", "Wider boundary (twice)", "Player", "One more chunk each way.", "32 reinforced glass, 16 steel blocks (doubles)"),
    ("Upgrade", "Hardened hive", "Security", "The HiveMind takes half again as much damage.", "16 obsidian, 8 reinforced alloy, 4 netherite scrap"),
    ("Upgrade", "More jobs (three times)", "Automation", "One more job per device.", "8 precision mechanisms, 4 elite control circuits (doubles)"),
    ("Upgrade", "More waypoints", "GPS", "The waypoint limit doubles.", "16 compasses, 8 lodestones"),
    ("Dropped", "Wireless charging", "RC + Energy", "Too powerful.", ""),
    ("Dropped", "Long leash", "RC + GPS", "Turtles stay inside the boundary (advanced ones may now leave: host 2026-12-11).", ""),
    ("Dropped", "Eavesdrop", "Chat + Security", "Too weak.", ""),
]

HEAD = Font(bold=True, color="FFFFFF")
HEAD_FILL = PatternFill("solid", fgColor="305496")
WRAP = Alignment(wrap_text=True, vertical="top")
FILLS = {"Host": "E2EFDA", "Proposal": "FFF2CC", "Out": "F8CBAD", "Free": "DDEBF7", GAME: "E2EFDA", NEW: "FFF2CC"}


def sheet(book: Workbook, title: str, head: list[str], rows: list[tuple], widths: list[int], colour: int | None = None) -> None:
    ws = book.create_sheet(title)
    ws.append(head)
    for cell in ws[1]:
        cell.font, cell.fill, cell.alignment = HEAD, HEAD_FILL, WRAP
    for row in rows:
        ws.append(["" if value is None else value for value in row])
        for cell in ws[ws.max_row]:
            cell.alignment = WRAP
        if colour is not None:
            text = str(row[colour])
            for start, fill in FILLS.items():
                if text.startswith(start):
                    ws.cell(ws.max_row, colour + 1).fill = PatternFill("solid", fgColor=fill)
    for index, width in enumerate(widths, start=1):
        ws.column_dimensions[get_column_letter(index)].width = width
    ws.freeze_panes = "B2"
    ws.auto_filter.ref = ws.dimensions


def main(out: str) -> None:
    book = Workbook()
    book.remove(book.active)
    sheet(book, "Modules", ["Module", "Casing", "State", "Tier (last proposed)", "Needs (last proposed)", "Page group", "What it is for",
                            "Recipe: above the casing", "Recipe: either side", "What the game does with it today"],
          MODULES, [14, 10, 30, 10, 26, 12, 50, 22, 22, 60], colour=2)
    sheet(book, "Marked unlocks", ["What", "Blocks, items or feature", "Hangs from", "Said by", "Built", "Notes"],
          MARKED, [34, 52, 28, 26, 20, 80], colour=3)
    sheet(book, "Candidates", ["What", "Blocks and items", "Why it could be an unlock", "Where it might hang (a suggestion)"],
          CANDIDATES, [38, 56, 70, 36])
    sheet(book, "Synergies and upgrades", ["Kind", "Name", "Needs", "What it does", "Cost"], BRANCHES, [18, 26, 30, 56, 52])
    book.save(out)
    print(f"{len(MODULES)} modules, {len(MARKED)} marked unlocks, {len(CANDIDATES)} candidates, {len(BRANCHES)} branches -> {out}")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "module_unlocks.xlsx")
