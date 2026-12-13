"""Writes unlock_gates.xlsx: when a team may have what, by family of block and item.

    python tools/gates.py mod_blocks.xlsx mod_items.xlsx unlock_gates.xlsx

mod_blocks.xlsx and mod_items.xlsx say what the pack holds; this says when a team may use it. The rules are
written here, in GATES, a family at a time (the 1,700 blocks are a few dozen families once colours and
tiers are folded together), and the ids each family covers are looked up in the two lists, so run
blocks.py and items.py first when a jar has changed. A family whose pattern finds nothing is named on the
way out, and so is an id two families claim. Needs openpyxl. Reads only.

A gate is one of:
    Free           no rule: anyone, from the first day
    Hive founded   craftable, found and carried at any time; not placed or used until the team's HiveMind
                   is confirmed
    Module: X      as Hive founded, and the team's HiveMind must have module X fitted
    Out            taken out of the game
    To decide      a rule is wanted and none is settled; the Rule column holds what is proposed

Gates are on placing and using, never on a recipe alone: autocrafters fire no crafting event, so a recipe
lock leaks (docs/module-ideas.txt, Known catch).

Sheets: Gates (a row a family: its gate, its rule, how it is or will be enforced, whether that is decided
and built, and the ways round still to check); Covered (every block and item a family names); Summary
(families by gate and by state, and how much of the pack no family names yet, which is Free until one does).
"""
from __future__ import annotations

import re
import sys
from collections import Counter

from openpyxl import Workbook, load_workbook
from openpyxl.styles import Alignment, Font, PatternFill
from openpyxl.utils import get_column_letter

COLOUR = r"(?:white|orange|magenta|light_blue|yellow|lime|pink|light_gray|gray|cyan|purple|blue|brown|green|red|black)"

# How far a rule has got. DECIDED: the host said so, on the day named. PROPOSED: written down, not yet agreed.
DECIDED = "Decided 2026-12-10"
DECIDED11 = "Decided 2026-12-11"
WAITS = "Waits for the new module tree"  # the host, 2026-12-11: a module, which one when the tree is redone
PROPOSED = "Proposed"
OPEN = "Open"

NOT_BUILT = "Not built"
PART_BUILT = "Part built"
BUILT = "Built"

PLACE_LOCK = ("The mod, to build: placing refused and a standing one kept off, by the team's HiveMind, in the manner of "
              "world/RemovedBlocks but with the item left alone.")

# (section, family, pattern on the whole id or None for a thing not in the lists, gate, rule, enforced by,
#  decided, built, ways round and what is still to check)
GATES = [
    # ---- The hive itself ------------------------------------------------------------------------------
    ("The hive", "The HiveMind and its four components", r"hivecraft:hivemind(_\w+_component)?",
     "Free",
     "Made before a team has a hive, so never gated. A component is crafted by a player's hand alone. One HiveMind to a "
     "team, confirmed with a right click: every Hive founded gate below reads that, so it is built first.",
     "The mod: hive/HandCraftedRecipe; hive/HiveLands and hive/HiveMindBlock for one to a team, confirming (asked "
     "twice), only its team fitting modules, and not being broken, blown up or moved (mod 2.84.0).",
     DECIDED, BUILT,
     "To check in a game: what breaks a block with no break event (a Create drill or contraption, Mekanism's Digital "
     "Miner). Pistons, explosions, the Wither and the Cardboard Box are refused. In a deathmatch an enemy breaks a "
     "hive, with a diamond pickaxe and two minutes of mining (the host, 2026-12-11; mod 2.86.0): it is destroyed, not "
     "dropped, everyone is told, and its team is defeated, which for now holds the game until the host resumes it "
     "(/hivecraft resume, or freezing and unfreezing in the app; mod 2.87.0)."),
    ("The hive", "Module casings and the 21 modules", r"hivecraft:(advanced_)?module_casing|hivecraft:\w+_module",
     "Hive founded",
     "A module is fitted to a confirmed HiveMind, stays there, and needs the modules before it in the tree. The tree "
     "(docs/module-ideas.txt) is a proposal: the game knows only that Automation needs RC and Crafting.",
     "The mod: HiveMindBlockEntity checks HiveModule.requires() at fitting (built for the one rule).",
     PROPOSED, PART_BUILT,
     "The list of modules is written out three times (HiveModule, backend/app/teams.py, mod/tools/hivemind_assets.py)."),

    # ---- Behind a founded hive ------------------------------------------------------------------------
    ("Behind a founded hive", "Computers", r"computercraft:computer_(normal|advanced)",
     "Hive founded",
     "Craftable, found and carried at any time (the HiveMind Computer Component takes two). Not placed until the team's "
     "HiveMind is confirmed; one standing from before does not switch on. To build (the host, 2026-12-11): normal "
     "computers are bound to the hive and advanced ones are not; whether that is its boundary or only its being "
     "founded is to settle.",
     "The mod: hive/HiveGate (2.85.0). Placing refused for a team with no hive, the item left alone. One written down against a team with no "
     "hive does not switch on (mixin/ServerComputerMixin).",
     DECIDED, BUILT,
     "A Create deployer, or anything else that is no player, places one only on the hive land of a team with a hive, "
     "where it is counted against that team (decided 2026-12-10). A computer no team is written down for (placed in "
     "creative, or where the setup has no limit on computers) is not kept off. Mekanism's Cardboard Box already "
     "refuses counted computers (hive_cardboard_box.js). To check in a game: a deployer placing one."),
    ("Behind a founded hive", "Turtles", r"computercraft:turtle_(normal|advanced)",
     "Hive founded",
     "As computers. Our silk mining and recharging turtles are advanced turtles, so they follow. Normal turtles work "
     "only inside the hive's boundary; advanced turtles can leave it (the host, 2026-12-11).",
     "The mod: hive/HiveGate (2.85.0). Placing refused for a team with no hive, the item left alone. As computers.",
     DECIDED, BUILT,
     "A turtle placing a turtle, or a deployer: only on the hive land of a team with a hive, and counted against it. "
     "The boundary rule itself is not built."),
    ("Behind a founded hive", "Refined Storage controller", rf"refinedstorage:({COLOUR}_)?controller",
     "Hive founded",
     "Craftable and carried; not placed until the team's HiveMind is confirmed. A network does nothing without one, so "
     "the other 300 Refined Storage blocks need no rule of their own.",
     "The mod: hive/HiveGate (2.85.0). Placing refused for a team with no hive, the item left alone. Every colour of controller.",
     DECIDED, BUILT,
     "A controller standing from before works on: nothing switches it off. Whether any Refined Storage block works "
     "with no controller (a disk interface, a portable grid: the creative one is out already)."),
    ("Behind a founded hive", "Pocket computers", r"computercraft:pocket_computer_(normal|advanced)",
     "Hive founded",
     "Never placed, so the rule is that one does not open until the team's HiveMind is confirmed. One a player already "
     "(world/PocketLimit).",
     "The mod: hive/HiveGate (2.85.0). The item's use is refused for a player whose team has no hive.",
     DECIDED, BUILT, "To check in a game: that nothing else opens one (a key, a curio slot)."),

    # ---- Teleporting ----------------------------------------------------------------------------------
    ("Teleporting", "Wild waystones", r"waystones:mossy_waystone",
     "Free",
     "The early network, for anyone who walks to one. Overworld only: none generate in the Nether or the End. Fewer in "
     "the wild, and villages thinned as their chunks generate (a chance seeded by the world, the share kept a setting): "
     "a village waystone taken out leaves one Waystone Fragment block where it stood. Mined with a diamond pickaxe in "
     "30 seconds for 2 fragments. Silk touch takes it whole, as a new stone: where it stood is forgotten by everyone who "
     "had activated it, and placed again it is known to nobody until touched. Every wild stone is mossy, so it is "
     "told from a team's own at a glance. New games only: no pass over a world already made.",
     "Config: pack/config/waystones-common.toml (overworld only, 40 chunks between wild stones where it was 25, every "
     "one mossy). The mod: compat/WaystoneRules (2.85.0): the thinning at chunk generation (the setup's Village waystones kept, on the World page since "
     "2026-12-13; 50 in a hundred unless changed), the fragment drop, the mining time (wild_mining_seconds), a silk-touched stone made "
     "new, and the needs_diamond_tool tag.",
     DECIDED, BUILT,
     "Waystones keeps a silk-touched stone's name and who knew it: the mod tells it the stone was broken, and the item "
     "carries nothing. A kept village stone is made mossy, so it is a new stone with a new name. Anything less than a "
     "diamond pickaxe breaks a wild stone for nothing, in the same 30 seconds. Not seen in a generated world: game "
     "tests only. The public network can be mined out, near a rival on purpose: accepted."),
    ("Teleporting", "Waystone Fragment (new, ours)", None,
     "Free",
     "A block. Left where a thinned village waystone stood (1) and dropped by a mined wild waystone (2). Three make a "
     "waystone, which is the only recipe for one.",
     "The mod: compat/WaystoneRules and hivecraft:waystone_from_fragments (2.85.0), by hand only as the HiveMind's "
     "components are. Pack: every recipe of Waystones' own removed (hive_setup.js, point 24).",
     DECIDED, BUILT,
     "Fragments are what limits a team's own waystones, so a limit per team is held back until a game shows it is needed. "
     "Smaller than a block and drawn as a chipped piece of a waystone since mod 2.86.0."),
    ("Teleporting", "A team's own waystone", r"waystones:waystone",
     "To decide",
     "Made from 3 fragments and from nothing else. Anyone who touches a waystone may warp to it afterwards, a rival "
     "included: that is Waystones' own way and is kept, as the stone's risk. Two unlocks to come: the first keeps "
     "other teams from activating or arriving at a stone inside the team's hive or colony land (proposed: Security); "
     "the second shows another team's unprotected stones and lets them be attuned to from afar (proposed: Survey). "
     "Arriving inside another team's land stays refused either way. Placing one needs no founded hive (the host, "
     "2026-12-11); which modules the two unlocks hang from waits for the new tree.",
     "Pack: Waystones' own recipes removed (hive_setup.js, point 24; built). The mod, to build: the two unlocks.",
     PROPOSED, PART_BUILT,
     "restrictedWaystones = [\"PLAYER\"] today: only its owner edits a player's stone, which a team's stone may need widened."),
    ("Teleporting", "What a warp costs", None,
     "Free",
     "One rate by distance for wild stones and a team's own, a little above today's 1 level per 100 blocks, with the "
     "cap (27 levels) raised so a long trip still costs. No cooldown, no fatigue, no decay or topping up. No warp "
     "between dimensions by waystone: that is the teleporter's, paid in energy. Numbers to tune after a played game.",
     "Config: pack/config/waystones-common.toml warpRequirements: 1 level per 80 blocks (0.0125 a block, where it was "
     "0.01), at most 60 levels, a warp to another dimension refused, cooldowns off. First numbers.",
     DECIDED, BUILT,
     "Not seen in a game: that Waystones reads the refusal as written. Experience is free to a team with a mob farm, so this leans on the mob farm rule (Late game, below)."),
    ("Teleporting", "Other waystone styles", r"waystones:(sandy|blackstone|deepslate|end_stone)_waystone",
     "Out",
     "Two looks only: the wild one and a team's own. The rest lose their recipes and never generate.",
     "Config: wildWaystoneStyle = MOSSY. Pack: recipes removed and hidden (hive_setup.js, point 24).",
     DECIDED, BUILT, "One that turns up is not deleted, and can be placed: it works as any waystone."),
    ("Teleporting", "Sharestones", rf"waystones:({COLOUR}_)?sharestone",
     "Out",
     "Every sharestone of a colour is linked to every other, whichever team placed it.",
     "Pack: recipes removed and hidden (hive_setup.js, point 24). The mod: world/RemovedBlocks (2.85.0): not placed, "
     "and the item deleted.",
     DECIDED, BUILT, ""),
    ("Teleporting", "Portstones", rf"waystones:({COLOUR}_)?portstone",
     "Out",
     "A one-way teleport to any waystone its user knows.",
     "Pack: recipes removed and hidden (hive_setup.js, point 24). The mod: world/RemovedBlocks (2.85.0): not placed, "
     "and the item deleted.",
     DECIDED, BUILT, ""),
    ("Teleporting", "Warp plates and their shards",
     r"waystones:(warp_plate|attuned_shard|crumbling_attuned_shard|dormant_shard|deepslate_shard|warp_dust)",
     "Out",
     "Plate to plate for nothing (the config multiplies a plate's cost by 0): the Mekanism teleporter with no energy "
     "bill. Warp dust has no use once the waystone's own recipe is gone.",
     "Pack: recipes removed and hidden (hive_setup.js, point 24). The mod: world/RemovedBlocks (2.85.0): not placed, "
     "and the item deleted.",
     DECIDED, BUILT, ""),
    ("Teleporting", "Waystones' scrolls and the warp stone",
     r"waystones:(warp_scroll|return_scroll|bound_scroll|blank_scroll|warp_stone)",
     "Out",
     "Every teleport starts at a block a player walked to: nothing carried teleports, so none is a way out of a fight.",
     "Pack: recipes removed and hidden (hive_setup.js, point 24). The mod: world/RemovedBlocks (2.85.0; deleted where "
     "one turns up: village and structure loot).",
     DECIDED, BUILT,
     "The inventory button is off already (inventoryButton = \"\"). Loot tables that hold a scroll."),
    ("Teleporting", "Corail Tombstone's tablets",
     r"tombstone:(tablet_of_(recall|home|assistance|cupidity)|lost_tablet)",
     "Out",
     "Recall, Home, Assistance (to another player), Cupidity and the lost tablet. The strange tablet they are made "
     "from stays: the Tablet of Guard, which is kept, is made from it too.",
     "Config: pack/config/tombstone-server.toml, each tablet's own allow_ switch. Pack: recipes removed and hidden "
     "(hive_setup.js, point 24). The mod: world/RemovedBlocks (2.85.0), deleted where one turns up.",
     DECIDED, BUILT,
     "Tablets in loot or from Tombstone's own rewards are deleted as a player takes them."),
    ("Teleporting", "Graves and the grave key", r"tombstone:grave_key",
     "Free",
     "Graves stay as they are, and an enchanted key still takes its owner to the grave.",
     "Nothing to do.", DECIDED, BUILT, ""),
    ("Teleporting", "MineColonies' teleport scrolls", r"minecolonies:scroll_(tp|area_tp)",
     "Out",
     "The colony teleport scroll and the one that takes everyone near its reader.",
     "Pack: the items hidden, and the enchanter's own recipes replaced with removals (hive_setup.js, point 24). The "
     "mod: reading one does nothing, and one that turns up is deleted (world/RemovedBlocks, 2.85.0).",
     DECIDED, BUILT,
     "Scrolls in MineColonies' own loot and rewards."),
    ("Teleporting", "Mekanism teleporter", r"mekanism:(teleporter|teleporter_frame|teleportation_core)",
     "To decide",
     "The one teleport that is not a waystone: teleporter to teleporter, paid in energy by distance and by dimension. "
     "Public frequencies off, and a frequency belongs to the team, not to the player who made it: any of the team links "
     "a teleporter to it, and nobody else does. Anyone who stands on a team's teleporter rides it, a rival included: "
     "kept, as its risk. "
     "Which module unlocks it waits for the new module tree (the host, 2026-12-11; it was proposed as Recall + Energy).",
     "Config: mekanism/general.toml (teleporter costs). The mod, to build: public frequencies refused, frequencies held "
     "by team, and the module.",
     DECIDED, NOT_BUILT,
     "To check: that a private or trusted teleporter does carry whoever stands on it."),
    ("Teleporting", "Portable teleporter and the Meka-Tool's teleport",
     r"mekanism:(portable_teleporter|module_teleportation_unit)",
     "Out",
     "Teleporting from the hand: to any teleporter, or to the block looked at.",
     "Pack: recipes removed and hidden (hive_setup.js, point 24). The mod: world/RemovedBlocks (2.85.0), deleted "
     "where one turns up.",
     DECIDED, BUILT, "A teleportation unit already fitted to a Meka-Tool stays in it: new games only."),
    ("Teleporting", "Quantum Entangloporter", r"mekanism:quantum_entangloporter",
     "To decide",
     "Items, fluids, chemicals, energy and heat shared at any distance and across dimensions. Behind a module (the "
     "host, 2026-12-11), which one when the tree is redone; public frequencies off.",
     "The mod, to build.", WAITS, NOT_BUILT, ""),
    ("Teleporting", "A turtle's teleport", r"advancedperipherals:(overpowered_)?end_automata_core",
     "To decide",
     "Advanced Peripherals' end automata core teleports its turtle. Normal turtles stay inside the hive's boundary; "
     "advanced turtles can leave it (the host, 2026-12-11), so the core is no longer against the rule. Whether it "
     "hangs from a module is open.",
     "The mod, to build, or nothing.", OPEN, NOT_BUILT, ""),
    ("Teleporting", "Flying and gliding",
     r"mekanism:(jetpack|jetpack_armored|hdpe_elytra|module_jetpack_unit|module_elytra_unit|module_gravitational_modulating_unit)"
     r"|tombstone:flying_carpet",
     "Free",
     "What lifts a player over a wall or a field. Flying and jetpacking are fine (the host, 2026-12-11): no module and "
     "no place holds them.",
     "Nothing to do.", DECIDED11, BUILT,
     "Vanilla's elytra is in no list here."),
    ("Teleporting", "Teleports already off", None,
     "Out",
     "JourneyMap's teleport (mod 2.63.0) and Nature's Compass's (allowTeleport = false).",
     "mixin/JourneyMapNoTeleportMixin; config/naturescompass-common.toml.", DECIDED, BUILT, ""),

    # ---- Late game, still to decide (docs/future-work.md, section 1) ----------------------------------
    ("Late game", "Digital Miner", r"mekanism:digital_miner",
     "To decide",
     "Takes chosen blocks out of a 32-block radius with no hole and no turtle. Behind a module, which one when the "
     "tree is redone, and it reaches only inside the hive's boundary (the host, 2026-12-11).",
     "The mod, to build.", WAITS, NOT_BUILT, "The boundary itself is still being refined."),
    ("Late game", "Seismic Vibrator and Reader", r"mekanism:(seismic_vibrator|seismic_reader)",
     "Module: Survey",
     "Shows every block in the column below. Behind Survey, and counted per team as geo scanners are (the host, "
     "2026-12-11).",
     "The mod, to build: world/TeamLimits and the module.", DECIDED11, NOT_BUILT, "Survey's place in the new tree."),
    ("Late game", "Antiprotonic Nucleosynthesizer", r"mekanism:antiprotonic_nucleosynthesizer",
     "To decide",
     "Antimatter transmutation. A module, which one when the tree is redone (the host, 2026-12-11).",
     "The mod, to build.", WAITS, NOT_BUILT, ""),
    ("Late game", "Mekanism's chunk loading", r"mekanism:(dimensional_stabilizer|upgrade_anchor)",
     "Free",
     "Stays, and is counted against the team's loaded chunks (the host, 2026-12-11), as its claimed chunks kept loaded "
     "and its chunk-loading turtles are.",
     "The mod, to build: world/TeamLimits or compat/FtbClaims.", DECIDED11, NOT_BUILT,
     "Whose a stabilizer is: Mekanism knows its owner, a player."),
    ("Late game", "Mob farms with nobody there",
     r"mob_grinding_utils:(entity_spawner|saw|dreadful_dirt|delightful_dirt|gm_chicken_feed(_cursed)?)|utilitarian:cursed_grrass",
     "Module: Presence",
     "Mobs spawned with no player near and killed as a player would, for experience and full loot. Experience is what "
     "waystones, the Energized machines and Recall are paid in. Behind Presence (the host, 2026-12-11): every placed "
     "spawner keeps who placed it, and so its team, and runs only while that team has a player online, as well as "
     "needing its own items.",
     "The mod, to build: the owner kept on placing, the check as it spawns, and the Presence module, which is not in "
     "the game.", DECIDED11, NOT_BUILT,
     "Whether the soils spawn in a force-loaded chunk with nobody near."),
    ("Late game", "Apotheosis' tables and the enchantment libraries",
     r"apotheosis:(reforging_table|simple_reforging_table|augmenting_table)|apothic_enchanting:(ender_)?library",
     "Out",
     "Reroll and raise a gear's affixes; pool enchantment levels. Out, every Apotheosis table and both libraries (the "
     "host, 2026-12-11).",
     "Pack: recipes removed and hidden (hive_setup.js, point 25). The mod: world/RemovedBlocks (2.86.0): not placed, "
     "and the item deleted.", DECIDED11, BUILT,
     "The salvaging table stays (the host, 2026-12-13): it turns unwanted gear into its material, a golden helmet into "
     "1 to 3 gold ingots. Gems are out altogether (mod 2.89.0; hive_setup.js, point 26): none drops, the gem, its dust "
     "and slate, every sigil and the gem cutting table are gone, and the salvaging table and the upgrade templates are "
     "made with flint and deepslate instead. Sockets still show on gear that has them. Our Energized Enchanting Table reads the fifteen bookshelf "
     "places a vanilla table does and never a library, so it is as it was."),
    ("Late game", "Corail Tombstone's magic",
     r"tombstone:(voodoo_poppet|receptacle_of_soul|receptacle_of_familiar|tablet_of_guard|magic_scroll|readable_scroll"
     r"|scroll_of_\w+|book_of_\w+)",
     "Out",
     "A poppet and a receptacle that each stop a death, a scroll of intangibility, a scroll that keeps experience, "
     "books that repair, recycle or soulbind. Several undo what lives, death and the forfeit are to mean. All of it "
     "out (the host, 2026-12-11), the Tablet of Guard and the strange tablet with it. Graves and the grave key stay.",
     "Config: pack/config/tombstone-server.toml, every allow_ switch off but the grave key's. Pack: recipes removed and "
     "hidden (hive_setup.js, point 25). The mod: world/RemovedBlocks (2.86.0 and 2.87.0), deleted where one turns up.",
     DECIDED11, BUILT,
     "The strange tablet and strange scroll go too, and since 2026-12-13 the rest Tombstone brings beside its graves "
     "(dusts, smoke ball, seeker rod, gemstones, ankh, bone scepter and needle, flute, fishing rod, bag of seeds, "
     "impregnated diamond, gifts), and its marbles and decorative graves with the memorial plaque (mod 2.88.0), though this row's pattern "
     "does not name them. Since mod 2.89.0 all that stays is the graves players leave, the grave key (an ender pearl "
     "enchants it) and the flying carpet. Tombstone may still grow thornveil by a grave: it cannot be picked up or placed."),
    ("Late game", "Force Field Projector", r"mffs:projector",
     "Module: Security",
     "One a team, a run time and beaten down by hits already. Behind Security (the host, 2026-12-11).",
     "compat/ForceFieldLimits (built); the module to build.", DECIDED11, PART_BUILT, "Security's place in the new tree."),
    ("Late game", "Interdiction Matrix", r"mffs:interdiction_matrix",
     "Module: Security",
     "Warns, blocks, takes the items of or kills a player in its zone, and is held to nothing. Behind Security, one a "
     "team, the projector's run time, and a price in Fortron for a kill (the host, 2026-12-11).",
     "The mod, to build: world/TeamLimits, compat/ForceFieldLimits. Config: mffs-common.toml interdictionMatrixKillEnergy.",
     DECIDED11, NOT_BUILT, "The price itself is not set."),
    ("Late game", "Player Detector", r"advancedperipherals:player_detector",
     "To decide",
     "Hands a computer the name and place of every player in range, which undoes name tags hidden from other teams. "
     "Filtered to the computer's own team; an unlock then lets it see every player in range (the host, 2026-12-11). "
     "Which module the unlock hangs from waits for the new tree.",
     "The mod, to build.", DECIDED11, NOT_BUILT, "Whether allies count as the team."),

    # ---- Our own machines, and what the Crafting module is made of ------------------------------------
    ("Our machines", "Refined Storage autocrafting", rf"refinedstorage:({COLOUR}_)?(autocrafter|autocrafter_manager)|refinedstorage:pattern_grid",
     "Module: Crafting",
     "Autocrafting stays, as the Crafting module's parts; crafts are ordered through the app alone.",
     "mixin/RsGridAutocraftingMixin (grids refuse an order: built). The module's hold on placing: to build.",
     PROPOSED, PART_BUILT,
     "Any computer with an RS Bridge can still order crafts (craftItem, craftFluid, craftChemical)."),
    ("Our machines", "RS Bridge", r"advancedperipherals:rs_bridge",
     "Module: Crafting",
     "Its craft methods are refused unless the bridge's network is the team's, with a HiveMind that has Crafting (the "
     "host, 2026-12-11).",
     "The mod, to build.", DECIDED11, NOT_BUILT, ""),
    ("Our machines", "Energized Enchanting Table and Brewing Stand", r"hivecraft:energized_(enchanting_table|brewing_stand)",
     "Module: Magic",
     "One a team and only at home already.",
     "hive/HiveLands (built); the module to build.", PROPOSED, PART_BUILT, ""),
    ("Our machines", "Energized Anvil", r"hivecraft:energized_anvil",
     "Module: Magic",
     "Proposed with Inventory as a pair (docs/module-ideas.txt).",
     "The mod, to build.", PROPOSED, NOT_BUILT, ""),
    ("Our machines", "Colony Bridge", r"hivecraft:colony_bridge",
     "Module: Colony",
     "Proposed with Crafting as a pair. Open: its owner by the team's HiveMind, not colony standing.",
     "The mod, to build.", PROPOSED, NOT_BUILT, ""),
    ("Our machines", "AR Controller", r"hivecraft:ar_controller",
     "Module: AR", "A place holder today.", "The mod, to build.", PROPOSED, NOT_BUILT, ""),
    ("Our machines", "Backpack Manager and Backpack Link", r"hivecraft:(backpack_manager|backpack_link)",
     "Module: Backpack",
     "A Backpack module of its own (the host, 2026-12-11), perhaps as a step on another branch of the tree: Inventory "
     "already gives players more room.",
     "The mod, to build: the module is not in the game.", DECIDED11, NOT_BUILT, "Inventory's recipe takes the Backpack Manager today."),
    ("Our machines", "Recharging turtle", r"hivecraft:recharger",
     "Module: RC", "Proposed with Energy as a pair.", "The mod, to build.", PROPOSED, NOT_BUILT, ""),
    ("Our machines", "Silk mining turtle", r"hivecraft:silk_pickaxe",
     "Module: RC", "Proposed with Magic as a pair.", "The mod, to build.", PROPOSED, NOT_BUILT, ""),
]

HEAD = Font(bold=True, color="FFFFFF")
HEAD_FILL = PatternFill("solid", fgColor="305496")
WRAP = Alignment(wrap_text=True, vertical="top")
GATE_FILL = {
    "Free": "E2EFDA",
    "Hive founded": "FFF2CC",
    "Module": "DDEBF7",
    "Out": "F8CBAD",
    "To decide": "D9D9D9",
}


def listed(path: str, sheets: tuple[str, str], kind: str) -> list[tuple[str, str, str, str, str]]:
    """Every row of a list's two sheets as (mod, name, id, kind, 'In play' or 'Removed already')."""
    book = load_workbook(path, read_only=True)
    rows = []
    for sheet, state in zip(sheets, ("In play", "Removed already")):
        for row in list(book[sheet].iter_rows(values_only=True))[1:]:
            if row and row[2]:
                rows.append((row[0], row[1], row[2], kind, state))
    return rows


def fill_for(gate: str) -> PatternFill:
    return PatternFill("solid", fgColor=GATE_FILL["Module" if gate.startswith("Module") else gate])


def main(blocks: str, items: str, out: str) -> None:
    things = listed(blocks, ("Blocks", "Removed"), "Block") + listed(items, ("Items", "Removed"), "Item")
    claimed: dict[str, str] = {}
    covered = []
    table = []
    for section, family, pattern, gate, rule, by, decided, built, round_ in GATES:
        found = [t for t in things if pattern and re.fullmatch(pattern, t[2])]
        if pattern and not found:
            print(f"nothing matches {family}: {pattern}")
        for mod, name, ident, kind, state in found:
            if ident in claimed:
                print(f"{ident} is claimed by {claimed[ident]} and by {family}")
            claimed[ident] = family
            covered.append((section, family, gate, kind, mod, name, ident, state))
        table.append((section, family, gate, rule, sum(t[3] == "Block" for t in found), sum(t[3] == "Item" for t in found),
                      by, decided, built, round_))

    book = Workbook()

    def sheet(name: str, columns: list[tuple[str, int]], first: bool = False):
        page = book.active if first else book.create_sheet()
        page.title = name
        page.append([c for c, _ in columns])
        for i, (_, width) in enumerate(columns, 1):
            cell = page.cell(row=1, column=i)
            cell.font, cell.fill, cell.alignment = HEAD, HEAD_FILL, WRAP
            page.column_dimensions[get_column_letter(i)].width = width
        page.freeze_panes = "A2"
        return page

    gates = sheet("Gates", [("Section", 20), ("Family", 34), ("Gate", 18), ("The rule", 80), ("Blocks", 8), ("Items", 8),
                            ("Enforced by", 60), ("Decided", 20), ("Built", 12), ("Ways round, and still to check", 60)], first=True)
    for row in table:
        gates.append(row)
        for cell in gates[gates.max_row]:
            cell.alignment = WRAP
        gates.cell(row=gates.max_row, column=3).fill = fill_for(row[2])
    gates.auto_filter.ref = gates.dimensions

    cover = sheet("Covered", [("Section", 20), ("Family", 34), ("Gate", 18), ("Kind", 8), ("Mod", 30), ("Name", 40),
                              ("Id", 50), ("In the lists as", 18)])
    for row in covered:
        cover.append(row)
        cover.cell(row=cover.max_row, column=3).fill = fill_for(row[2])
    cover.auto_filter.ref = cover.dimensions

    summary = sheet("Summary", [("What", 70), ("How many", 12)])
    by_gate = Counter("Module" if row[2].startswith("Module") else row[2] for row in table)
    for gate, label in (("Free", "Families that are Free"), ("Hive founded", "Families behind a founded hive"),
                        ("Module", "Families behind a module"), ("Out", "Families taken out"),
                        ("To decide", "Families still to decide")):
        summary.append((label, by_gate[gate]))
    summary.append(("Families decided by the host", sum(row[7].startswith("Decided") for row in table)))
    summary.append(("Families proposed, not yet agreed", sum(row[7] == PROPOSED for row in table)))
    summary.append(("Families waiting for the new module tree", sum(row[7] == WAITS for row in table)))
    summary.append(("Families open", sum(row[7] == OPEN for row in table)))
    summary.append(("Families built", sum(row[8] == BUILT for row in table)))
    summary.append(("Families part built", sum(row[8] == PART_BUILT for row in table)))
    summary.append(("Families not built", sum(row[8] == NOT_BUILT for row in table)))
    in_play = [t for t in things if t[4] == "In play"]
    summary.append(("Blocks in play a family names", sum(t[3] == "Block" and t[2] in claimed for t in in_play)))
    summary.append(("Blocks in play no family names (Free until one does)", sum(t[3] == "Block" and t[2] not in claimed for t in in_play)))
    summary.append(("Items in play a family names", sum(t[3] == "Item" and t[2] in claimed for t in in_play)))
    summary.append(("Items in play no family names (Free until one does)", sum(t[3] == "Item" and t[2] not in claimed for t in in_play)))

    book.save(out)
    print(f"{len(table)} families, {len(covered)} blocks and items covered -> {out}")


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
