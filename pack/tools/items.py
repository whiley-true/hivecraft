"""Writes mod_items.xlsx: every item the pack's mods add that is not a block, by mod, with what each is for.

    python -I tools/items.py <instance>/minecraft/local/hive-game-data.json mod_items.xlsx

The partner of blocks.py: a block's own item is on mod_blocks.xlsx (its "Has an item" column), so this
lists the rest: materials, tools, armour, food, upgrades, cards, buckets and everything else carried and
never placed. The items, their names and the recipes come from the game's own registry, as hive_setup.js
dumps it on every world load, so run it again after a jar changes and the world has been loaded once. The
descriptions are written here, by family of item: an item no rule knows is listed with "?" and named on
the way out, so a mod update that adds items shows up as work to do here. Needs openpyxl. Reads only.

Sheets: Mods (each mod, with how many of its items are in play and how many removed); Items (every item
in play); Removed (every item the pack takes out of play: a NOTES rule that starts "Removed from play",
with how it is taken out). Both item sheets say whether a recipe in the dump makes the item, and have a
Creative column, TRUE for a creative-only item.
"""
from __future__ import annotations

import json
import re
import sys
from collections import Counter

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill
from openpyxl.utils import get_column_letter

# What each mod is, in the order the sheet lists them: (mod id, name, what its items are in this pack)
MODS = [
    ("hivecraft", "wT: HiveCraft (our mod)", "The HiveMind's modules and casings, the cameras, the Potion of Trespass, the Backpack Link and our two turtle upgrades."),
    ("computercraft", "CC: Tweaked", "Pocket computers, floppy disks and what a printer prints."),
    ("advancedperipherals", "Advanced Peripherals", "Smart glasses and their modules, turtle upgrade cores, the memory card and the chunk controller."),
    ("toms_peripherals", "Tom's Peripherals", "The GPU chip and the hand-held keyboard."),
    ("mekanism", "Mekanism", "Ore processing steps, alloys and circuits, machine upgrades, and its gear: the jetpack, the MekaSuit and Meka-Tool with their units, the portable teleporter."),
    ("mekanismgenerators", "Mekanism Generators", "Reactor fuel in buckets, turbine and solar parts, two MekaSuit units."),
    ("refinedstorage", "Refined Storage", "Storage disks and their parts, processors, upgrades, patterns and cards."),
    ("refinedstorage_mekanism_integration", "Refined Storage Mekanism Integration", "Chemical storage disks and their parts."),
    ("refinedstorage_quartz_arsenal", "Refined Storage Quartz Arsenal", "The wireless crafting grid. Out of play: storage is reached through the app."),
    ("create", "Create", "Alloys, sheets and mechanisms, crushed ores, filters and schedules, schematics, and wearable and hand tools."),
    ("minecolonies", "MineColonies", "Colony tools and scrolls, the cooks' food and its ingredients, raiders' gear and spawn eggs."),
    ("structurize", "Structurize", "MineColonies' building tools: the build, scan, shape and tag tools."),
    ("mffs", "Modular Force Field System", "The modes that shape a force field, the modules that change it or arm an Interdiction Matrix, and its cards."),
    ("apotheosis", "Apotheosis", "Gems, the materials salvaged from affixed gear, sigils and smithing templates."),
    ("apothic_enchanting", "Apothic Enchanting", "Tomes, ender leads and the rare ingredients of the higher shelves."),
    ("mob_grinding_utils", "Mob Grinding Utils", "Upgrades for its fans, masher and spawner, mob swabs and chicken feed, and solid experience."),
    ("sophisticatedbackpacks", "Sophisticated Backpacks", "The backpacks themselves (worn items that can be placed) and their upgrades."),
    ("sophisticatedcore", "Sophisticated Core", "Sophisticated Backpacks' library: its bucket of experience."),
    ("waystones", "Waystones", "Warp stones, scrolls and shards: teleporting without standing at a waystone."),
    ("tombstone", "Corail Tombstone", "The grave key and a long list of magic: tablets that teleport, scrolls that give effects, books that work on gear, a flying carpet."),
    ("utilitarian", "Utilitarian", "Tiny coal, a trowel and the restraining order."),
    ("naturescompass", "Nature's Compass", "The compass that finds a biome."),
    ("patchouli", "Patchouli", "The guide book item other mods' manuals are made of."),
    ("ftblibrary", "FTB Library", "An icon the FTB mods draw in their screens."),
    ("directorscamera", "Director's Camera", "The camera for recording camera paths."),
]

# A name for the few items the game's own list names badly or not at all
NAMES = {
    "apotheosis:gem": "Gem", "apotheosis:potion_charm": "Potion Charm", "mffs:redstone_torch_off": "Redstone Torch (off)",
    "tombstone:grave_plate": "Memorial Plaque", "tombstone:tablet_of_assistance": "Tablet of Assistance", "tombstone:readable_scroll": "Readable Scroll",
}

M, T, A, F, U, C, B, X = "Material", "Tool", "Armour", "Food", "Upgrade", "Crafting part", "Bucket", "Technical"
ORE, WPN, TP, MAGIC, CARD, DISK, EGG, HIVE = "Ore processing", "Weapon", "Teleport", "Magic", "Card", "Storage disk", "Spawn egg", "Hive module"
BUCKET = (B, "A bucket of the fluid: carries it by hand between tanks. The fluid itself is piped and stored in tanks.")

# MekaSuit and Meka-Tool units, each fitted at a Modification Station
UNITS = {
    "energy_unit": "more energy held (any MekaSuit piece or the Meka-Tool)",
    "color_modulation_unit": "the suit's colour",
    "laser_dissipation_unit": "less damage from lasers",
    "radiation_shielding_unit": "radiation protection, so the suit stands in for a hazmat suit",
    "excavation_escalation_unit": "Meka-Tool: digs faster",
    "attack_amplification_unit": "Meka-Tool: hits harder",
    "farming_unit": "Meka-Tool: works as a hoe, a shovel for paths and an axe for stripping",
    "shearing_unit": "Meka-Tool: works as shears",
    "silk_touch_unit": "Meka-Tool: silk touch",
    "fortune_unit": "Meka-Tool: fortune (the Ore Refinement Unit)",
    "blasting_unit": "Meka-Tool: digs an area at once",
    "vein_mining_unit": "Meka-Tool: mines a whole vein at once",
    "teleportation_unit": "Meka-Tool: teleports its holder to the block looked at (up to 100 blocks in this pack's config)",
    "electrolytic_breathing_unit": "helmet: breathing under water, and makes hydrogen for a jetpack unit",
    "inhalation_purification_unit": "helmet: clears potion effects",
    "vision_enhancement_unit": "helmet: night vision",
    "nutritional_injection_unit": "helmet: feeds the wearer from nutritional paste",
    "dosimeter_unit": "helmet: shows the wearer's radiation dose",
    "geiger_unit": "helmet: shows the radiation around",
    "jetpack_unit": "bodyarmor: a jetpack, burning hydrogen",
    "charge_distribution_unit": "bodyarmor: shares energy between the suit's pieces and charges held items",
    "gravitational_modulating_unit": "bodyarmor: creative-style flight, for a great deal of energy",
    "elytra_unit": "bodyarmor: glides like an elytra, with a boost",
    "locomotive_boosting_unit": "pants: runs faster",
    "gyroscopic_stabilization_unit": "pants: full digging speed off the ground and under water",
    "hydrostatic_repulsor_unit": "pants: swims faster and walks freely under water",
    "motorized_servo_unit": "pants: sneaks faster and more quietly",
    "hydraulic_propulsion_unit": "boots: jumps higher and steps up a block",
    "magnetic_attraction_unit": "boots: pulls nearby items to the wearer",
    "frost_walker_unit": "boots: frost walker",
    "soul_surfer_unit": "boots: walks fast on soul sand and soul soil",
    "geothermal_generator_unit": "pants: charges the suit from heat, standing in lava or on fire",
    "solar_recharging_unit": "helmet: charges the suit in sunlight",
}

# (pattern on the item's path, type, description): the first that matches wins.
RULES: dict[str, list[tuple[str, str, str]]] = {
    "hivecraft": [
        ("advanced_module_casing", C, "The casing every advanced HiveMind module is built on."),
        ("module_casing", C, "The casing every basic HiveMind module is built on."),
        ("_module$", HIVE, "A HiveMind module: fitted into the team's HiveMind, where it stays, to unlock that part of the hive and its page in the app. Some need other modules fitted first."),
        ("backpack_link", U, "A Sophisticated Backpacks upgrade: links the backpack to a Backpack Manager, so a computer can work it."),
        ("digital_camera", T, "Takes a photo from arm's length for the app's Social page."),
        ("selfie_stick", T, "Makes a selfie camera with a digital camera; sticks added to it make it reach further."),
        ("selfie_camera", T, "A camera on a stick: takes a photo of its holder from a few blocks away, for the app's Social page."),
        ("potion_of_trespass", "Potion", "Gives the Trespass effect: its drinker may walk in another team's colony without the drain or being put back outside."),
        ("recharger", "Turtle upgrade", "The part that makes an advanced turtle a recharging turtle: one a dock can charge with FE, and the mod switches on again once charged."),
        ("silk_pickaxe", "Turtle upgrade", "The tool of the silk mining turtle: what the turtle digs drops as silk touch drops it."),
    ],
    "computercraft": [
        ("pocket_computer_normal", "Computer", "A computer held in the hand, with one upgrade slot (a modem, a speaker)."),
        ("pocket_computer_advanced", "Computer", "A pocket computer with a colour screen and more disk space."),
        ("treasure_disk", DISK, "A floppy disk that comes with a program on it. Found, never crafted."),
        ("disk", DISK, "A floppy disk: files carried between computers through a disk drive."),
        ("printed_", "Printout", "What a printer prints: a page, a stack of pages, or pages bound as a book."),
    ],
    "advancedperipherals": [
        ("chunk_controller", "Turtle upgrade", "Fitted to a turtle, keeps the chunk the turtle is in loaded as it moves."),
        ("computer_tool", T, "A wrench with no use yet (the mod says so itself)."),
        ("overpowered_.*automata_core", "Turtle upgrade", "A stronger version of its automata core, which can break in use."),
        ("weak_automata_core", "Turtle upgrade", "Fitted to a turtle: lets it dig and use with a tool from its inventory, look at the blocks and items around it, pick items up, and refuel from charged items."),
        ("husbandry_automata_core", "Turtle upgrade", "A weak automata core that also handles animals: looks at them, uses items on them, picks one up and puts it down."),
        ("end_automata_core", "Turtle upgrade", "A weak automata core that also teleports the turtle to points it saved, in one dimension."),
        ("smart_glasses_interface", U, "Lets a player open the smart glasses they are wearing without taking them off."),
        ("smart_glasses_netherite", "Computer", "Smart glasses with more armour."),
        ("smart_glasses", "Computer", "A computer worn on the head: takes peripherals and modules, and draws on its wearer's view."),
        ("smart_chestplate", A, "A chestplate with arms the smart glasses can work. No recipe makes it in this pack."),
        ("hotkey_module", U, "Smart glasses module: hands a chosen key press to the glasses' computer as an event."),
        ("nightvision_module", U, "Smart glasses module: night vision."),
        ("overlay_module", U, "Smart glasses module: lets programs draw on the wearer's view."),
        ("keyboard", T, "Bound to a computer, types into it from a distance; also hands key presses to smart glasses."),
        ("memory_card", CARD, "Holds one player's leave for an Inventory Manager to reach their inventory. Our Backpack Manager takes one too."),
    ],
    "toms_peripherals": [
        ("gpu_chip_raw", C, "The unbaked GPU chip: smelted into the chip."),
        ("gpu_chip", C, "The chip in the GPU block's recipe."),
        ("laser_pointer", T, "A hand-held pointer for Tom's monitors."),
        ("portable_keyboard", T, "A keyboard in the hand: bound to a Portable Keyboard Dongle, types into that computer from a distance."),
    ],
    "mekanism": [
        ("_control_circuit", C, "A control circuit: the part that sets a machine's tier in its recipe (basic, advanced, elite, ultimate). Our HiveMind's components take advanced ones."),
        ("_tier_installer", U, "Used on a machine, bin, tank or energy cube: raises it one tier where it stands, keeping its contents."),
        ("alloy_", M, "A tier alloy from the Metallurgic Infuser (infused, reinforced, atomic): raises a pipe or cable a tier where it lies, and goes into higher circuits."),
        ("atomic_disassembler", T, "A powered multi-tool: pickaxe, axe, shovel and weapon in one, with fast modes and vein mining of ores and logs."),
        ("meka_tool", T, "The top multi-tool: takes units at a Modification Station (silk touch, fortune, vein mining, area digging, teleporting)."),
        ("mekasuit_", A, "A piece of the MekaSuit: powered armour that takes damage as energy, and takes units at a Modification Station (flight, jetpack, night vision, speed and more)."),
        ("module_base", C, "The base every MekaSuit and Meka-Tool unit is made from."),
        ("module_(.*)", U, "A unit for the MekaSuit or Meka-Tool, fitted at a Modification Station: {unit}."),
        ("jetpack_armored", A, "A jetpack with the protection of a chestplate."),
        ("jetpack", A, "Worn on the chest: flies on hydrogen, with a hover mode."),
        ("hdpe_elytra", A, "An elytra reinforced with plastic sheet: tougher than the vanilla one. Made from HDPE sheet and an elytra."),
        ("free_runners", A, "Boots that take fall damage as energy and step up a full block (armored: with a boot's protection)."),
        ("hazmat_", A, "A piece of the hazmat suit: the whole set keeps radiation out."),
        ("scuba_mask", A, "Worn with a scuba tank: breathing under water."),
        ("scuba_tank", A, "A tank of oxygen worn on the chest: with the mask, breathing under water."),
        ("canteen", T, "Holds nutritional paste to drink on the move."),
        ("electric_bow", WPN, "A bow that needs no durability, only energy, and can set its arrows alight."),
        ("flamethrower", WPN, "Burns hydrogen: a stream of fire that damages, sets alight and can smelt what it breaks."),
        ("portable_teleporter", TP, "A teleporter in the hand: takes its holder to any Teleporter on a frequency they may use, for energy."),
        ("portable_qio_dashboard", T, "A hand-held screen onto a QIO storage network."),
        ("qio_drive", DISK, "A drive of Mekanism's QIO storage network, of use only in a QIO Drive Array."),
        ("teleportation_core", C, "The part in every Mekanism teleporter's recipe, and the Quantum Entangloporter's."),
        ("electrolytic_core", C, "The part in the Electrolytic Separator's recipe."),
        ("energy_tablet", C, "A small battery: charges in a machine or cube, and goes into the recipes of powered things."),
        ("configuration_card", CARD, "Copies one machine's side and filter settings onto another of its kind."),
        ("configurator", T, "Mekanism's wrench: sets which side of a machine takes what, rotates and picks up machines, empties a tank."),
        ("crafting_formula", CARD, "Holds one crafting recipe for the Formulaic Assemblicator."),
        ("dictionary", T, "Shows the tags of the block or item it is used on."),
        ("dosimeter", T, "Shows how much radiation its holder has taken."),
        ("geiger_counter", T, "Shows the radiation where its holder stands."),
        ("gauge_dropper", T, "Moves small amounts of fluid or chemical in and out of a machine's tanks by hand, and empties them."),
        ("network_reader", T, "Used on a pipe or cable: tells what the network holds and carries."),
        ("seismic_reader", T, "Beside a running Seismic Vibrator, shows every block in the column below, down to bedrock."),
        ("robit", T, "A small helper that lives on a Chargepad: follows its owner, picks up items, and carries a crafting table, furnace and anvil."),
        ("upgrade_anchor", U, "Machine upgrade: keeps the machine's chunk loaded (the Digital Miner takes it)."),
        ("upgrade_speed", U, "Machine upgrade: works faster, for more energy. Up to eight."),
        ("upgrade_energy", U, "Machine upgrade: uses less energy and holds more. Up to eight."),
        ("upgrade_chemical", U, "Machine upgrade: uses less of the chemical a machine is fed. Up to eight."),
        ("upgrade_filter", U, "Machine upgrade for the Electric Pump: pumps heavy water from water."),
        ("upgrade_muffling", U, "Machine upgrade: makes the machine quieter. Up to four."),
        ("upgrade_stone_generator", U, "Machine upgrade for the Digital Miner: fills what it mined with cobblestone."),
        ("_bucket", *BUCKET),
        ("clump_", ORE, "A clump: ore purified with oxygen in the Purification Chamber (3x). Crushed into dirty dust."),
        ("crystal_", ORE, "A crystal: from slurry in the Chemical Crystallizer (5x). Injected into shards."),
        ("shard_", ORE, "A shard: ore injected with hydrogen chloride in the Chemical Injection Chamber (4x). Purified into clumps."),
        ("dirty_dust_", ORE, "Dirty dust: a crushed clump. Enriched into clean dust."),
        ("dirty_netherite_scrap", ORE, "From ancient debris in the Enrichment Chamber; crushed and smelted on the way to netherite."),
        ("raw_", ORE, "The raw ore as it drops: osmium, tin, lead, uranium. Smelted, or fed to the ore processing machines for more."),
        ("dust_(coal|charcoal|sulfur|fluorite|lithium|quartz|diamond|emerald|lapis_lazuli|obsidian|refined_obsidian|netherite|steel|bronze)", M, "A dust of that material, from the Crusher or the Enrichment Chamber: an ingredient (sulfur for acid, coal for steel's carbon, diamond and obsidian for the higher alloys), or smelted back."),
        ("dust_", ORE, "Clean metal dust: the end of every ore processing line. Smelted into an ingot."),
        ("ingot_refined_", M, "A refined ingot from the Osmium Compressor: glowstone or obsidian, for the higher machines and tools."),
        ("ingot_", M, "A metal ingot: osmium, tin, lead, uranium, and the alloys steel and bronze. Steel and osmium are in most Mekanism recipes."),
        ("nugget_", M, "A ninth of the ingot."),
        ("enriched_", M, "An enriched material from the Enrichment Chamber: worth eight times the plain one in a Metallurgic Infuser (carbon, redstone, diamond, obsidian, tin, gold)."),
        ("pellet_antimatter", M, "Antimatter in a pellet, from the Supercritical Phase Shifter: for the top-tier gear and the Antiprotonic Nucleosynthesizer."),
        ("pellet_(plutonium|polonium)", M, "A pellet made from fission reactor waste: plutonium and polonium go into the SPS, the MekaSuit and its units."),
        ("reprocessed_fissile_fragment", M, "Reprocessed reactor fuel, on the way back to fissile fuel."),
        ("yellow_cake_uranium", M, "Yellow cake: uranium on the way to fission fuel."),
        ("fluorite_gem", M, "Fluorite, mined: made into hydrofluoric acid for uranium processing."),
        ("salt", M, "Salt: from the world or from evaporated brine. Made into brine and on to chlorine and sodium."),
        ("sawdust", M, "From the Precision Sawmill. Makes paper, and four make a Cardboard Box."),
        ("bio_fuel", M, "Crushed plants: fuel for the Bio-Generator, and the start of ethene."),
        ("substrate", M, "From bio fuel and water in a Pressurized Reaction Chamber: the start of plastic."),
        ("hdpe_", M, "Plastic (HDPE): pellet, sheet, rod and stick. For the top-tier gear and plastic blocks."),
        ("dye_base", M, "The base the Painting Machine's pigments are made into dye with."),
    ],
    "mekanismgenerators": [
        ("_bucket", *BUCKET),
        ("hohlraum", M, "Filled with D-T fuel and put in a Fusion Reactor: what the laser ignites."),
        ("module_(.*)", U, "A unit for the MekaSuit, fitted at a Modification Station: {unit}."),
        ("solar_panel", C, "The part solar generators are made from."),
        ("turbine_blade", C, "A blade of the Industrial Turbine: fitted to its rotor, two a rotor block."),
    ],
    "refinedstorage": [
        ("creative_wireless|^wireless_", T, "A grid or autocrafting monitor carried in the hand, reaching the network through a wireless transmitter."),
        (r"creative_range_upgrade", U, "A range upgrade with no limit. Creative only."),
        (r"fluid_storage_disk", DISK, "A disk that stores fluid in a Disk Drive."),
        (r"fluid_storage_part", C, "The part a fluid storage disk or block of that size is made from."),
        (r"storage_disk", DISK, "A disk that stores items in a Disk Drive: 1k, 4k, 16k or 64k items."),
        (r"storage_part", C, "The part a storage disk or block of that size is made from."),
        ("storage_housing", C, "The empty case of a storage disk."),
        ("raw_.*processor", C, "An unbaked processor: smelted into the processor."),
        ("processor_binding", C, "The binding in every processor's recipe."),
        ("processor", C, "A processor (basic, improved, advanced): the part that sets how advanced a device is in its recipe."),
        ("construction_core|destruction_core", C, "A core: construction for what puts things out (exporter, constructor), destruction for what takes things in (importer, destructor)."),
        ("quartz_enriched_", M, "Quartz enriched iron or copper: the metal every Refined Storage recipe starts from."),
        ("silicon", M, "Smelted from quartz: goes into processors."),
        ("autocrafting_upgrade", U, "Device upgrade: an exporter, constructor or interface orders a craft of what it is missing."),
        ("fortune_._upgrade", U, "Destructor upgrade: breaks blocks with fortune."),
        ("silk_touch_upgrade", U, "Destructor upgrade: breaks blocks with silk touch."),
        ("range_upgrade", U, "Wireless transmitter upgrade: reaches further."),
        ("regulator_upgrade", U, "Exporter or importer upgrade: keeps a set amount in the inventory it faces."),
        ("speed_upgrade", U, "Device upgrade: works faster, for more energy."),
        ("stack_upgrade", U, "Device upgrade: moves a whole stack at a time."),
        ("^upgrade$", C, "The blank every upgrade is made from."),
        ("pattern", CARD, "Holds one recipe, written at a Pattern Grid, for an Autocrafter to make."),
        ("configuration_card", CARD, "Copies one device's settings and upgrades onto another."),
        ("network_card", CARD, "Bound to a Network Receiver and put in a Network Transmitter: joins the two."),
        ("fallback_security_card", CARD, "Security card for everyone no other card names."),
        ("security_card", CARD, "Bound to a player and put in a Security Manager: sets what that player may do on the network."),
        ("wrench", T, "Rotates and picks up Refined Storage devices."),
        ("debug_stick", X, "A developer's tool. No recipe."),
    ],
    "refinedstorage_mekanism_integration": [
        ("chemical_storage_disk", DISK, "A disk that stores Mekanism chemicals in a Disk Drive (64 to 8192 buckets)."),
        ("chemical_storage_part", C, "The part a chemical storage disk or block of that size is made from."),
    ],
    "refinedstorage_quartz_arsenal": [("wireless_crafting_grid", T, "A crafting grid carried in the hand, reaching the network through a wireless transmitter.")],
    "create": [
        ("andesite_alloy", M, "Andesite and iron or zinc: the metal of every early Create machine."),
        ("brass_hand", C, "The hand in the Deployer's and Mechanical Arm's recipes."),
        ("(brass|zinc)_(ingot|nugget)|copper_nugget|^raw_zinc$", M, "Zinc, mined, and brass, mixed from copper and zinc with heat: the metals of Create's middle and later machines."),
        ("unprocessed_obsidian_sheet", X, "A sturdy sheet part-way through its sequenced assembly."),
        ("_sheet$", M, "A metal sheet from the Mechanical Press: a part of most Create recipes."),
        ("incomplete_", X, "The item part-way through its sequenced assembly. Never kept."),
        ("precision_mechanism", C, "Built by sequenced assembly from a golden sheet: the part of Create's later machines. Our Automation module takes one."),
        ("electron_tube", C, "Polished rose quartz in a tube: the part of Create's logic and logistics blocks."),
        ("transmitter", C, "The part in the recipes of redstone links and the logistics blocks that talk to each other."),
        ("propeller", C, "The part in the Encased Fan's recipe."),
        ("whisk", C, "The part in the Mechanical Mixer's recipe."),
        ("(polished_)?rose_quartz", M, "Rose quartz, and it polished with sand paper: for electron tubes and the redstone blocks."),
        ("crushed_raw_", ORE, "Crushed ore from the Millstone or Crushing Wheels: washed or smelted into nuggets, for more than smelting the ore gives. Those of metals no mod in the pack has (aluminum, nickel, platinum, quicksilver, silver) are never made."),
        ("powdered_obsidian", M, "Crushed obsidian: for the sturdy sheet."),
        ("cinder_flour", M, "Crushed netherrack: for blaze cakes and netherrack."),
        ("wheat_flour|^dough$", "Food ingredient", "Flour milled from wheat, and dough from flour and water: baked into bread."),
        ("pulp", M, "Pressed from sugar cane or bamboo, into cardboard."),
        ("cardboard_package|rare_.*_package", X, "A package as a Packager wraps it: holds items on their way through Create's logistics, opened by breaking or unpacking it. The rare ones are packages in other looks."),
        ("cardboard_(helmet|chestplate|leggings|boots)", A, "Armour made of cardboard: almost no protection; a full set lets a sneaking player hide as a box."),
        ("cardboard_sword", WPN, "A sword of cardboard: almost no damage, a strong knockback."),
        ("^cardboard$", M, "Pressed from pulp: for packages and the cardboard gear."),
        ("blaze_cake_base", "Food ingredient", "The cake before it is filled with lava at a Spout."),
        ("creative_blaze_cake", M, "Sets a Blaze Burner to full heat for ever. Creative only."),
        ("blaze_cake", M, "Fed to a Blaze Burner: superheats it for a while, for the recipes that need the most heat."),
        ("bar_of_chocolate|chocolate_glazed_berries|honeyed_apple|sweet_roll|builders_tea", F, "A food or drink from Create's kitchen: made with the Spout, the Mixer or the Press."),
        ("(chocolate|honey)_bucket", *BUCKET),
        ("experience_nugget", M, "A nugget of experience: from mobs Create's machines kill and from some crushing; used for the experience it holds."),
        ("tree_fertilizer", M, "Used on a sapling: grows the tree at once, whatever is in its way."),
        ("copper_backtank|netherite_backtank", A, "A tank of pressurised air worn on the back, filled by rotation when placed. Feeds the diving helmet and the potato cannon, and lengthens the reach of an Extendo Grip."),
        ("diving_helmet", A, "With a backtank: breathing under water (netherite: and in lava, with the full set)."),
        ("diving_boots", A, "Heavy boots: walk on the sea bed instead of swimming (netherite: and across lava)."),
        ("goggles", A, "Engineer's Goggles: show the speed, stress and contents of Create's blocks when looked at."),
        ("extendo_grip", T, "Held in the off hand: reaches several blocks further."),
        ("potato_cannon", WPN, "Fires potatoes and other food, on air from a backtank."),
        ("wand_of_symmetry", T, "Mirrors what its holder builds across a plane they set."),
        ("handheld_worldshaper", T, "Builds and clears terrain at a distance, without cost. Creative only."),
        ("wrench", T, "Create's wrench: rotates and picks up its blocks, and sets them through a radial menu."),
        ("super_glue", T, "Glues blocks together so they move as one contraption."),
        ("sand_paper", T, "Polishes an item held in the other hand (rose quartz), or by a Deployer."),
        ("linked_controller", T, "A hand-held remote: its buttons switch redstone links at a distance."),
        ("minecart_coupling", T, "Couples two minecarts into a train."),
        ("minecart_contraption", X, "A minecart with a contraption on it, picked up whole. Never crafted."),
        ("crafter_slot_cover", C, "Covers one Mechanical Crafter in a grid, to leave that slot empty."),
        ("crafting_blueprint", T, "Hung on a wall: holds recipes, and crafts one from its holder's inventory at a click."),
        ("attribute_filter|package_filter|^filter$", CARD, "A filter: set in a funnel, an arm, a deployer and the like to say which items (by list, by attribute, or by a package's address) it takes."),
        ("schedule", CARD, "A train's timetable: given to a conductor, it sends the train from station to station."),
        ("shopping_list", CARD, "Written by a Stock Ticker's shop: handed over to pay for and send what it lists."),
        ("empty_schematic|schematic_and_quill|^schematic$", T, "Schematics: the quill saves a build to a file, the table writes a saved one onto an empty schematic, and a Schematicannon builds it."),
        ("chromatic_compound|refined_radiance|shadow_steel", M, "A leftover of older Create versions. No recipe makes or takes it."),
    ],
    "minecolonies": [
        ("egg$", EGG, "A spawn egg for one of MineColonies' raiders. No recipe: creative only."),
        ("supplychestdeployer", T, "Places the supply ship a colony can start from."),
        ("supplycampdeployer", T, "Places the supply camp a colony can start from."),
        ("scepterguard", T, "Sets a guard's post or patrol points."),
        ("scepterlumberjack", T, "Marks the area a forester may cut in."),
        ("scepterbeekeeper", T, "Marks the hives a beekeeper tends."),
        ("scepterpermission", T, "Lets a colony's owner set who may use single blocks in it."),
        ("scan_analyzer", T, "Counts the blocks in a scanned build."),
        ("build_goggles", A, "Worn: shows where the colony's buildings and their work will go."),
        ("clipboard", T, "Lists every open request of the colony's citizens, in the hand."),
        ("resourcescroll", T, "Bound to a builder's hut: lists what the builder still needs for the build."),
        ("colonymap", T, "A map that shows the colony's buildings."),
        ("questlog", T, "Lists the colony's quests."),
        ("banner_rally_guards", T, "Calls the colony's guards to its holder, or to where it is planted."),
        ("assistanthammer", T, "A hammer in iron, gold and diamond: MineColonies' tool for the builder's assistant."),
        ("sifter_mesh", C, "The mesh in a Sifter's hut: the better it is, the better what the sifter finds."),
        ("large_.*bottle", "Food ingredient", "A large bottle, empty or filled with water, milk or soy milk: an ingredient in the colony's kitchens."),
        ("scroll_tp", TP, "Teleports its reader to the colony's town hall. One use; it can fail."),
        ("scroll_area_tp", TP, "Teleports its reader and everyone near them to the colony's town hall. One use; it can fail."),
        ("scroll_buff", MAGIC, "Gives regeneration to players near its reader. One use."),
        ("scroll_guard_help", MAGIC, "Calls guards of the colony to its reader for a while. One use."),
        ("scroll_highlight", MAGIC, "Makes a building's worker glow, to find them. One use."),
        ("ancienttome", M, "Dropped by raiders and found by citizens: spent at the Enchanter's and in the colony's research."),
        ("magicpotion", M, "Made by the Alchemist: an ingredient of the colony's higher recipes and research."),
        ("mistletoe", M, "Gathered by the Alchemist from leaves: for the magic potion."),
        ("compost", M, "Made in a Compost Barrel: bone meal for the colony's farmers, and for composted dirt."),
        ("adventure_token", X, "Stands for a monster met on a citizen's expedition, in the colony's recipes. Never held."),
        ("firearrow", WPN, "An arrow raiders shoot: sets what it hits alight."),
        ("chiefsword|iron_scimitar|pharaoscepter|spear", WPN, "A raider's weapon, dropped by raiders."),
        ("pirate_|plate_armor_", A, "Armour: the pirate sets drop from pirate raiders; plate armour is made in the colony's smithy, a step above iron."),
        ("santa_hat", A, "A hat citizens wear in December."),
        ("dough|batter|butter|cornmeal|creamcheese|soysauce|raw_noodle|raw_pumpkin_pie|chicken_broth", "Food ingredient", "An ingredient the colony's cooks make on the way to a dish."),
        (".*", F, "A dish from the colony's kitchens: cooked by its cooks from the farmers' crops, eaten by citizens (better homes want better food) and by players."),
    ],
    "structurize": [
        ("sceptergold", T, "The Build Tool: places a building's hut, or a decoration, from the colony's style packs."),
        ("sceptersteel", T, "The Scan Tool: saves a build as a schematic."),
        ("sceptertag", T, "The Tag Tool: tags spots in a schematic for the building to refer to."),
        ("shapetool", T, "The Shape Tool: has a builder fill or clear a shape."),
        ("caliper", T, "Measures the distance between two blocks."),
    ],
    "mffs": [
        ("_mode$", "Field mode", "Sets the shape of a projector's force field: cube, sphere, cylinder, pyramid, tube, or a custom shape saved from blocks in the world."),
        ("anti_personnel_module", U, "Interdiction Matrix module: kills every player in its zone who lacks the right."),
        ("anti_hostile_module", U, "Interdiction Matrix module: kills every hostile mob in its zone."),
        ("anti_friendly_module", U, "Interdiction Matrix module: kills every friendly mob in its zone."),
        ("anti_spawn_module", U, "Interdiction Matrix module: stops mobs spawning in its zone."),
        ("confiscation_module", U, "Interdiction Matrix module: takes the items of intruders in its zone."),
        ("warn_module", U, "Interdiction Matrix module: warns intruders who come near its zone."),
        ("block_access_module", U, "Interdiction Matrix module: stops intruders using blocks in its zone."),
        ("block_alter_module", U, "Interdiction Matrix module: stops intruders placing or breaking blocks in its zone."),
        ("disintegration_module", U, "Projector module: breaks the blocks where the field would stand, instead of projecting it."),
        ("collection_module", U, "Projector module: collects what a disintegration module breaks."),
        ("stabilization_module", U, "Projector module: builds the field's shape out of real blocks from a chest beside the projector."),
        ("shock_module", U, "Projector module: touching the field hurts."),
        ("sponge_module", U, "Projector module: clears fluids out of the field's space."),
        ("fusion_module", U, "Projector module: joins overlapping fields of one frequency."),
        ("dome_module", U, "Projector module: leaves off the lower half of the field."),
        ("inverter_module", U, "Projector module: fills the space the shape leaves out instead of the shape."),
        ("camouflage_module", U, "Projector module: makes the field look like a block."),
        ("glow_module", U, "Projector module: the field gives light."),
        ("silence_module", U, "Projector module: the field makes no sound."),
        ("reinforcement_module", U, "Projector module: a wither cannot break the field."),
        ("rotation_module|scale_module|translation_module", U, "Projector module: turns, enlarges or moves the field from its projector."),
        ("capacity_module", U, "Machine upgrade: holds more Fortron."),
        ("speed_module", U, "Machine upgrade: works faster (a Coercion Deriver makes more Fortron, a projector builds its field sooner)."),
        ("focus_matrix", C, "The part in most MFFS recipes. Our Security module and several proposed synergies take it."),
        ("battery", M, "An FE battery a Coercion Deriver can draw from."),
        ("infinite_power_card", CARD, "Put in a capacitor for endless Fortron. Creative only."),
        ("frequency_card", CARD, "Carries a frequency between machines: those on one frequency share Fortron."),
        ("id_card", CARD, "Names a player to a Biometric Identifier, with the rights it gives them: pass through the field, use blocks, bypass the Interdiction Matrix."),
        ("blank_card", CARD, "The blank the other cards are made from."),
        ("remote_controller", T, "Linked to a machine, opens its screen from a distance."),
        ("steel_compound|steel_ingot", M, "MFFS's own steel: a compound of iron and coal, smelted into an ingot."),
        ("redstone_torch_off", X, "The unlit torch picture of the machines' screens. Never held."),
    ],
    "apotheosis": [
        ("boss_summoner", T, "Used on the ground: summons an Apotheosis boss there."),
        ("_material$", M, "A rarity material (common to mythic), salvaged from affixed gear at the Salvaging Table: spent at the Reforging Table to reroll gear to that rarity."),
        ("gem_dust", M, "From a gem crushed on an anvil: spent at the Reforging and Gem Cutting Tables."),
        ("gem_fused_slate", M, "Gem dust on deepslate: an ingredient of sigils and the tables."),
        ("^gem$", "Gem", "A gem, in one of many kinds and purities: set into a socket of a weapon, tool or armour piece at a smithing table, for the bonus it carries."),
        ("smithing_template", U, "A smithing template that raises a piece of gear a material tier (to iron, to gold, to diamond), keeping its affixes and enchantments."),
        ("potion_charm", "Charm", "A charm made from a potion: gives that effect while carried and switched on, wearing out as it does."),
        ("sigil_of_socketing", U, "Used on gear at a smithing table: adds a socket."),
        ("sigil_of_withdrawal", U, "Used on gear at a smithing table: takes its gems out whole."),
        ("sigil_of_unnaming", U, "Used on affixed gear at a smithing table: takes off the name its affixes gave it."),
        ("sigil_of_", U, "A sigil spent at the Augmenting Table: enhancement raises an affix, rebirth rerolls one. (The Sigil of Malice has no recipe in this pack.)"),
    ],
    "apothic_enchanting": [
        ("improved_scrap_tome|extraction_tome", MAGIC, "On an anvil with enchanted gear: takes every enchantment off onto a book (the scrapping tomes destroy the gear, the Tome of Extraction keeps it)."),
        ("scrap_tome", MAGIC, "On an anvil with enchanted gear: takes half its enchantments onto a book and destroys the gear."),
        ("_tome$", MAGIC, "A book for the enchanting table that takes only the enchantments of one kind of gear (helmets, weapons, pickaxes and so on), so the table offers those."),
        ("flimsy_ender_lead", T, "Picks up an animal to carry and put down elsewhere."),
        ("occult_ender_lead", T, "Picks up most mobs to carry, and can set a mob spawner to the mob it holds."),
        ("ender_lead", T, "Picks up most mobs to carry and put down elsewhere."),
        ("inert_trident", M, "A trident without its power: infused at an enchanting table into a trident."),
        ("infused_breath", M, "Dragon's breath infused at an enchanting table: an ingredient of the highest shelves."),
        ("prismatic_web", M, "On an anvil with gear: takes its curses off."),
        ("warden_tendril", M, "Dropped by a warden: an ingredient of the sculk shelves."),
    ],
    "mob_grinding_utils": [
        ("absorption_upgrade", U, "Absorption Hopper upgrade: a wider reach, up to six."),
        ("fan_upgrade", U, "Mob Fan upgrade: a wider, taller or longer push."),
        ("saw_upgrade", U, "Mob Masher upgrade: sharpness, looting, fire aspect, smite, bane of arthropods or beheading for what it kills."),
        ("spawner_upgrade", U, "Entity Spawner upgrade: a wider or taller space to spawn in."),
        ("xp_solidifier_upgrade", U, "XP Solidifier upgrade: works faster."),
        ("fluid_xp_bucket", *BUCKET),
        ("mob_swab_used", M, "A swab that holds a mob's sample: made into GM chicken feed, for a spawn egg of that mob."),
        ("mob_swab", T, "Used on a mob: takes a sample of it."),
        ("gm_chicken_feed_cursed", M, "Fed to a chicken: the chicken is used up and lays a Rotten Egg."),
        ("nutritious_chicken_feed", M, "Fed to a chicken: the chicken is used up and lays a Golden Egg."),
        ("gm_chicken_feed", M, "Made from a used swab. Fed to a chicken: the chicken is used up and lays the spawn egg of the swabbed mob."),
        ("rotten_egg", T, "Thrown on grass, dirt or farmland: turns a 5x5 patch into Dreadful Dirt, which spawns monsters."),
        ("golden_egg", T, "Thrown on grass, dirt or farmland: turns a 5x5 patch into Delightful Dirt, which spawns animals."),
        ("solid_xp_mould_blank", C, "The blank an XP mould is made from."),
        ("solid_xp_mould", C, "The mould in an XP Solidifier: sets the shape of what it makes."),
        ("solid_xp_baby", F, "A jelly baby of solid experience: eaten for the experience it holds. The Entity Spawner's fuel."),
        ("monocle", A, "A monocle to wear. The mod says nothing of what it does."),
        ("null_sword", X, "The sword the Mob Masher strikes with. Never held."),
    ],
    "sophisticatedbackpacks": [
        ("backpack$", "Backpack", "A backpack: worn on the back or carried, opened anywhere, and can be set down as a block. Copper to netherite hold more and take more upgrades."),
        ("upgrade_base", C, "The base every backpack upgrade is made from."),
        ("stack_upgrade|stack_downgrade", U, "Backpack upgrade: every slot holds several times a stack (a downgrade, less)."),
        ("survival_infinity_upgrade|infinity_upgrade", U, "Backpack upgrade: an endless supply from the backpack. No recipe makes either in this pack; the plain one is marked for admins."),
        ("everlasting_upgrade", U, "Backpack upgrade: the dropped backpack cannot be destroyed and never despawns."),
        ("inception_upgrade", U, "Backpack upgrade: backpacks go inside this backpack, and their upgrades still work."),
        ("pickup_upgrade", U, "Backpack upgrade: picked-up items go into the backpack (advanced: by a larger filter)."),
        ("magnet_upgrade", U, "Backpack upgrade: pulls nearby items and experience into the backpack."),
        ("filter_upgrade", U, "Backpack upgrade: says what may go in or out when the backpack is a block with pipes on it."),
        ("deposit_upgrade", U, "Backpack upgrade: sneak-click a chest to empty the backpack's matching items into it."),
        ("restock_upgrade", U, "Backpack upgrade: sneak-click a chest to refill the backpack from it."),
        ("refill_upgrade", U, "Backpack upgrade: keeps the stacks in its holder's hotbar topped up from the backpack."),
        ("void_upgrade", U, "Backpack upgrade: destroys chosen items as they come in, or what overflows."),
        ("compacting_upgrade", U, "Backpack upgrade: presses items into their block form (nuggets to ingots, ingots to blocks) as they come in."),
        ("feeding_upgrade", U, "Backpack upgrade: feeds its wearer from the food in the backpack."),
        ("tool_swapper_upgrade", U, "Backpack upgrade: swaps the right tool or weapon into its wearer's hand."),
        ("auto_(smelting|smoking|blasting)_upgrade", U, "Backpack upgrade: a furnace, smoker or blast furnace in a tab that feeds itself from the backpack."),
        ("(smelting|smoking|blasting)_upgrade", U, "Backpack upgrade: a furnace, smoker or blast furnace in a tab."),
        ("crafting_upgrade", U, "Backpack upgrade: a crafting table in a tab."),
        ("stonecutter_upgrade", U, "Backpack upgrade: a stonecutter in a tab."),
        ("smithing_upgrade", U, "Backpack upgrade: a smithing table in a tab."),
        ("anvil_upgrade", U, "Backpack upgrade: an anvil in a tab."),
        ("alchemy_upgrade", U, "Backpack upgrade: uses the potions in the backpack on its wearer when they are needed (advanced: by more rules)."),
        ("jukebox_upgrade", U, "Backpack upgrade: plays a music disc from the backpack."),
        ("xp_pump_upgrade", U, "Backpack upgrade: moves experience between its wearer and a tank upgrade."),
        ("tank_upgrade", U, "Backpack upgrade: a fluid tank in place of some slots."),
        ("pump_upgrade", U, "Backpack upgrade: fills or empties its tank from the world or from blocks beside it."),
        ("battery_upgrade", U, "Backpack upgrade: an FE battery in place of some slots, charging items in the backpack."),
    ],
    "sophisticatedcore": [("xp_bucket", *BUCKET)],
    "waystones": [
        ("warp_stone", TP, "Held and used: teleports its holder to any waystone they have activated, then cools down. Not used up."),
        ("warp_scroll", TP, "Read once: teleports its reader to any waystone they have activated."),
        ("return_scroll", TP, "Read once: teleports its reader back to a waystone."),
        ("bound_scroll", TP, "A scroll bound to one waystone: read once, teleports its reader there, activated or not."),
        ("blank_scroll", C, "Used on a waystone to bind it: becomes a bound scroll."),
        ("warp_dust", M, "The ingredient of every Waystones recipe."),
        ("crumbling_attuned_shard", TP, "An attuned shard that is used up by its next teleport."),
        ("attuned_shard", TP, "A shard tuned to one warp plate: put in another plate, that plate teleports to the first."),
        ("dormant_shard", C, "Put in a warp plate to tune it to that plate."),
        ("deepslate_shard", C, "Put in a warp plate to lock it."),
    ],
    "tombstone": [
        (r"^advancement_\d+", X, "A picture for one of Corail Tombstone's advancements. Never held."),
        ("grave_key", TP, "Given to a player when they die: shows where their grave is, opens it, and once enchanted teleports them to it."),
        ("tablet_of_recall", TP, "Teleports its user to the decorative grave it was bound to. The ancient one takes nearby creatures too."),
        ("tablet_of_home", TP, "Teleports its user to their respawn point. The ancient one takes nearby creatures too."),
        ("tablet_of_assistance", TP, "Teleports its user to another player. The ancient one invites players to its user instead."),
        ("tablet_of_cupidity", TP, "Teleports its user to a place with treasure, and danger."),
        ("lost_tablet", TP, "Fished up: once woken it teleports its user to a far-off structure."),
        ("tablet_of_guard", MAGIC, "Calls a spectral wolf to guard the place for a while."),
        ("strange_tablet", C, "The blank magic tablets are made from, by combining in the inventory."),
        ("strange_scroll", C, "The blank magic scrolls are made from, by combining in the inventory."),
        ("scroll_of_knowledge", MAGIC, "Stores its reader's experience to take back later, less a share lost."),
        ("scroll_of_unstable_intangibility", MAGIC, "For a time, its reader cannot be hurt for one second in every five."),
        ("scroll_of_preservation", MAGIC, "For a time, its reader keeps their good effects through a death."),
        ("scroll_of_", MAGIC, "A magic scroll: read for the effect it is named for, for a time (feather falling, water breathing and free swimming, true sight in dark and fog, longer reach, resistance to frost or lightning, purification of bad effects, projectiles turned back, good effects shared with allies)."),
        ("magic_scroll|readable_scroll", MAGIC, "A scroll found or given rather than made: an enchanted magic scroll, or one with a story to read."),
        ("flying_carpet", "Mount", "A carpet its rider flies, through air or water, the way they look."),
        ("voodoo_poppet", MAGIC, "Carried: stops its holder's next death."),
        ("receptacle_of_soul", MAGIC, "Holds a soul caught at a decorative grave: carried, it stops its holder dying, once."),
        ("receptacle_of_familiar", MAGIC, "Catches the soul of its owner's dead pet, to bring it back."),
        ("gemstone_of_", MAGIC, "A rare gemstone, used once: familiar brings a dead pet back, merchant betters a villager's trades, prayer resets the ankh's wait, guardian calls a Grave Guardian."),
        ("ankh_of_prayer", T, "Used on a decorative grave to pray: earns Knowledge of Death, which buys Tombstone's perks. Waits between prayers."),
        ("book_of_recycling", MAGIC, "With a grave soul: takes an item apart into what it was crafted from."),
        ("book_of_repairing", MAGIC, "With a grave soul: repairs an item fully."),
        ("book_of_soulbound", MAGIC, "With a grave soul: gives an item Soulbound, so it stays with its owner through death."),
        ("book_of_magic_impregnation", MAGIC, "With a grave soul: makes a scroll or tablet an enchanted (stronger, longer) one."),
        ("book_of_scribe", MAGIC, "With a grave soul: copies a magic scroll several times."),
        ("book_of_disenchantment", MAGIC, "With a grave soul: takes the enchantments off an item."),
        ("book_of_oblivion", MAGIC, "Resets its reader's Tombstone perks."),
        ("dust_of_vanishing", MAGIC, "Thrown down: its user vanishes in smoke from the eyes of mobs and is set a few steps back."),
        ("dust_of_frost", MAGIC, "Thrown down: a wall of powder snow, and its user is set a few steps back."),
        ("smoke_ball", T, "Makes smoke. Nothing else."),
        ("bone_needle", T, "Used on a creature: binds its kind to the needle, for the magic that needs one."),
        ("bone_scepter", T, "Tells its owner's undead servants to stay where they are."),
        ("seeker_rod", T, "Points its holder to places that hold Tombstone's secrets."),
        ("ritual_flute", T, "A flute for Tombstone's rituals."),
        ("fishing_rod_of_misadventure", T, "A fishing rod with bad luck: what catches the lost tablets."),
        ("grave_plate", C, "The plaque that puts a name on a decorative grave."),
        ("grave_dust|essence_of_undeath|impregnated_diamond", M, "An ingredient of Tombstone's graves, scrolls, tablets and receptacles: grave dust from graves, essence of undeath from thornveil, the impregnated diamond made with them."),
        ("bag_of_seeds", M, "A bag with seeds in it."),
        ("lollipop", F, "A Halloween sweet: a random good effect."),
        ("christmas_hat", A, "A hat traded from a Grave Guardian at Christmas: a little luck and speed."),
        ("gift", X, "A seasonal or reward parcel: a Christmas gift, a villager's gift to deliver, the reward for Tombstone's advancements."),
    ],
    "utilitarian": [
        ("tiny_(coal|charcoal)", M, "An eighth of a coal: smelts one item."),
        ("trowel", T, "Places a random block from its holder's hotbar."),
        ("restraining_order", T, "Carried: wandering traders do not come to its holder."),
    ],
    "naturescompass": [("naturescompass", T, "Searches for a biome and points to it.")],
    "patchouli": [("guide_book", "Book", "The book other mods' in-game manuals are: its data says which manual it is.")],
    "ftblibrary": [("icon_item", X, "A picture the FTB mods draw in their screens. Never held.")],
    "directorscamera": [("directors_camera", T, "Records a camera path to play back as a cutscene.")],
}

MOVES = "Nothing holds it to a module or a place yet"
NOTES = [  # (pattern on the whole id, the pack's own rule about it)
    (r"^hivecraft:\w+_module$", "Can be made and fitted; nothing in the game acts on a module yet (docs/future-work.md, the HiveMind and its modules)."),
    (r"^hivecraft:potion_of_trespass", "Counted against the team's limit of Potions of Trespass, wherever its players carry them."),
    (r"^hivecraft:selfie_camera", "In every starting kit but the minimal one."),
    (r"^hivecraft:(recharger|silk_pickaxe)", "On advanced turtles only. The turtle is made whole in a crafting grid; this item is the upgrade it carries."),
    (r"^computercraft:pocket_computer", "One a player, where the setup has pocket computers on; made by a player's hand only, with a diamond battery (hive_setup.js, point 5)."),
    (r"^advancedperipherals:chunk_controller", "A turtle fitted with one counts against the team's chunk-loading turtles, and none works where the setup turns them off."),
    (r"^advancedperipherals:weak_automata_core", "In the recipe of our recharging turtle."),
    (r"^advancedperipherals:(overpowered_)?end_automata_core", MOVES + " (docs/future-work.md, Teleportation rules): it teleports a turtle."),
    (r"^advancedperipherals:smart_glasses", "Used up in our AR module's recipe; the AR Controller that is to draw on them is a place holder."),
    (r"^create:(creative_blaze_cake|handheld_worldshaper)$", "Removed from play: hidden by hive_setup.js (point 17), cannot be used, and the mod deletes the item wherever a player has it (world/RemovedBlocks)."),
    (r"^create:powdered_obsidian$", "Removed from play: Mekanism's obsidian dust is the pack's one, so no recipe makes this and it is hidden (hive_setup.js, point 16)."),
    (r"^create:netherite_backtank$", "Never dropped by a monster (hive_setup.js, point 8)."),
    (r"^mekanism:scuba_(mask|tank)$", "Never dropped by a monster (hive_setup.js, point 8)."),
    (r"^refinedstorage\w*:creative_", "Removed from play: hidden by hive_setup.js (point 17), and the mod deletes the item wherever a player has it (world/RemovedBlocks)."),
    (r"^refinedstorage:(wireless_grid|wireless_autocrafting_monitor)$|^refinedstorage_quartz_arsenal:wireless_crafting_grid$", "Removed from play: no recipe, hidden by hive_setup.js (point 22), does not open, and the mod deletes the item wherever a player has it (world/RemovedBlocks)."),
    (r"^refinedstorage:autocrafting_upgrade$", "Removed from play: no recipe, hidden by hive_setup.js (point 22), fits no upgrade slot, and the mod deletes the item wherever a player has it (world/RemovedBlocks)."),
    (r"^refinedstorage:\d+b_fluid_storage_(part|disk)$", "Removed from play: no recipe, and hidden by hive_setup.js (point 18). The mod does not delete one already in a world."),
    (r"^refinedstorage:pattern$", "Written at a Pattern Grid; crafts are ordered from the HiveCraft app, not from a grid."),
    (r"^mekanism:portable_qio_dashboard$", "Removed from play: no recipe, hidden by hive_setup.js (point 21), does not open, and the mod deletes the item wherever a player has it (world/RemovedBlocks)."),
    (r"^mekanism:qio_drive_", "Removed from play: no recipe, and hidden by hive_setup.js (point 21). Of use only in a drive array, which cannot be placed."),
    (r"^mekanism:(portable_teleporter|module_teleportation_unit)$", "Removed from play (decided 2026-12-10: every teleport starts at a block a player walked to): no recipe, hidden by hive_setup.js (point 24), and the mod deletes the item wherever a player has it (world/RemovedBlocks)."),
    (r"^minecolonies:scroll_(tp|area_tp)$", "Removed from play (decided 2026-12-10: every teleport starts at a block a player walked to): no recipe, hidden by hive_setup.js (point 24), and the mod deletes the item wherever a player has it (world/RemovedBlocks). The enchanter's own recipes are replaced with removals."),
    (r"^hivecraft:waystone_fragment$", "Left where a thinned village waystone stood, and dropped (2) by a wild waystone mined with a diamond pickaxe. Three make a waystone, by hand only, and nothing else does."),
    (r"^waystones:(\w+_)?(sharestone|portstone)$|^waystones:(warp_plate|warp_dust|dormant_shard|deepslate_shard|blank_scroll)$", "Removed from play (decided 2026-12-10: every teleport starts at a block a player walked to): no recipe, hidden by hive_setup.js (point 24), and the mod deletes the item wherever a player has it (world/RemovedBlocks)."),
    (r"^waystones:(sandy|blackstone|deepslate|end_stone)_waystone$", "No recipe and hidden (hive_setup.js, point 24), and never generated."),
    (r"^waystones:(mossy_)?waystone$", "No recipe of Waystones' own: a waystone is made of 3 Waystone Fragments, by hand only (compat/WaystoneRules)."),
    (r"^mekanism:(jetpack|jetpack_armored|hdpe_elytra|meka_tool)$", MOVES + " (docs/future-work.md, Flying and blinking)."),
    (r"^mekanism:module_(gravitational_modulating|jetpack|elytra|teleportation)_unit$", MOVES + " (docs/future-work.md, Flying and blinking)."),
    (r"^mekanism:upgrade_anchor$", "Counted nowhere: it loads a chunk outside the team's limit (docs/future-work.md, Mekanism's chunk loading)."),
    (r"^mekanism:seismic_reader$", "Held to nothing, where geo scanners are counted and limited (docs/future-work.md, the Seismic Vibrator)."),
    (r"^mekanism:sawdust$", "Four make a Cardboard Box, which refuses the blocks hive_cardboard_box.js lists."),
    (r"^mffs:(steel_compound|steel_ingot)$", "Removed from play: no recipe, and hidden by hive_setup.js (point 19). Mekanism's steel makes every MFFS recipe."),
    (r"^mffs:infinite_power_card$", "Creative only: hidden, and no recipe makes it (hive_setup.js, point 17). The mod does not take it out."),
    (r"^mffs:(anti_personnel|confiscation|anti_hostile|anti_friendly|anti_spawn|warn|block_access|block_alter)_module$", "The Interdiction Matrix it arms is held to none of the projector's rules (docs/future-work.md)."),
    (r"^minecolonies:scroll_(tp|area_tp)$", MOVES + " (docs/future-work.md, Teleportation rules)."),
    (r"^minecolonies:supply(chest|camp)deployer$", "One a player (allowinfinitecolonies = false), and never in loot chests (generatesupplyloot = false)."),
    (r"^mob_grinding_utils:(rotten_egg|golden_egg|gm_chicken_feed|mob_swab|spawner_upgrade|saw_upgrade)", "Part of a mob farm that runs with nobody there (docs/future-work.md, Mob farms)."),
    (r"^sophisticatedcore:xp_bucket$", "Hidden from the recipe viewer: the pack's liquid experience is Mob Grinding Utils'."),
    (r"^sophisticatedbackpacks:(survival_)?infinity_upgrade$", "Creative only: no recipe makes it. Nothing in the pack hides it or takes it out."),
    (r"^tombstone:(tablet_of_(recall|home|assistance|cupidity)|lost_tablet)$", "Removed from play (decided 2026-12-10: every teleport starts at a block a player walked to): no recipe, hidden by hive_setup.js (point 24), and the mod deletes the item wherever a player has it (world/RemovedBlocks). Switched off in tombstone-server.toml too."),
    (r"^tombstone:grave_key$", "Kept: once enchanted it still takes its owner to the grave."),
    (r"^tombstone:(grave_dust|essence_of_undeath|thornveil|abandoned_grave)$", "Removed from play (the host, 2026-12-13): hidden by hive_setup.js (point 25), and the mod deletes the item wherever a player has it (world/RemovedBlocks). Only the graves players leave, the grave key and the flying carpet stay of Tombstone."),
    (r"^apotheosis:(gem|gem_dust|gem_fused_slate|gem_cutting_table|sigil_of_\w+)$", "Removed from play (the host, 2026-12-13: no gem functionality): no recipe, hidden by hive_setup.js (point 26), and the mod deletes the item wherever a player has it (world/RemovedBlocks). Gems no longer drop."),
    (r"^apotheosis:(iron|gold|diamond)_upgrade_smithing_template$", "Kept: its recipe takes deepslate where it took gem fused slate (hive_setup.js, point 26)."),
    (r"^tombstone:(voodoo_poppet|receptacle_of_(soul|familiar)|tablet_of_guard|strange_tablet|strange_scroll|magic_scroll|readable_scroll|scroll_of_\w+|book_of_\w+|dust_of_(frost|vanishing)|smoke_ball|seeker_rod|gemstone_of_\w+|ankh_of_prayer|bone_scepter|bone_needle|ritual_flute|fishing_rod_of_misadventure|bag_of_seeds|impregnated_diamond|lollipop|christmas_hat|christmas_gift|gift|villager_gift|\w*marble\w*|decorative_\w+|grave_plate)$", "Removed from play (decided 2026-12-11): no recipe, hidden by hive_setup.js (point 25), and the mod deletes the item wherever a player has it (world/RemovedBlocks). Switched off in tombstone-server.toml too."),
    (r"^apotheosis:(reforging_table|simple_reforging_table|augmenting_table)$|^apothic_enchanting:(ender_)?library$", "Removed from play (decided 2026-12-11): no recipe, hidden by hive_setup.js (point 25), and the mod refuses placing it and deletes the item (world/RemovedBlocks)."),
    (r"^tombstone:flying_carpet$", MOVES + " (docs/future-work.md, Flying and blinking)."),
    (r"^tombstone:(voodoo_poppet|receptacle_of_soul|scroll_of_unstable_intangibility)$", "Stops a death or a hit; nothing in the pack limits it (docs/future-work.md, Tombstone's magic)."),
    (r"^waystones:(warp_stone|warp_scroll|return_scroll|bound_scroll|attuned_shard|crumbling_attuned_shard)$", "Removed from play (decided 2026-12-10: every teleport starts at a block a player walked to): no recipe, hidden by hive_setup.js (point 24), and the mod deletes the item wherever a player has it (world/RemovedBlocks)."),
    (r"^minecolonies:\w+egg$", "Creative only: a spawn egg with no recipe. Nothing in the pack hides it."),
]

# Creative-only items whose id does not say so
CREATIVE = re.compile(r"creative|^mffs:infinite_power_card$|^sophisticatedbackpacks:infinity_upgrade$|^minecolonies:\w+egg$|^create:handheld_worldshaper$|^refinedstorage:debug_stick$")

REMOVED = "Removed from play"


def removed(note: str) -> bool:
    """Whether an item's NOTES rule takes it out of play: it goes on the Removed sheet, not on Items."""
    return note.startswith(REMOVED)


def how_removed(note: str) -> str:
    """The note without its "Removed from play" opening: "hidden by hive_setup.js ...", "no recipe ..."."""
    rest = note[len(REMOVED):].lstrip(": ")
    return rest[:1].upper() + rest[1:]


def describe(mod: str, path: str) -> tuple[str, str]:
    for pattern, kind, text in RULES.get(mod, []):
        found = re.search(pattern, path)
        if found:
            if "{unit}" in text:
                unit = UNITS.get(found.group(1))
                if unit is None:
                    return "?", "?"
                text = text.replace("{unit}", unit)
            return kind, text
    return "?", "?"


def crafted(data: dict) -> set[str]:
    """Every item id some recipe in the dump gives: whatever sits under a key named for a result or an output."""
    made: set[str] = set()

    def ids(value):
        if isinstance(value, str):
            if re.fullmatch(r"[a-z0-9_.-]+:[a-z0-9_./-]+", value):
                yield value
        elif isinstance(value, dict):
            for key, inner in value.items():
                if key in ("id", "item") and isinstance(inner, str):
                    yield inner
                elif isinstance(inner, (dict, list)):
                    yield from ids(inner)
        elif isinstance(value, list):
            for inner in value:
                yield from ids(inner)

    def walk(value):
        if isinstance(value, dict):
            for key, inner in value.items():
                if re.search(r"output|result", key):
                    made.update(ids(inner))
                else:
                    walk(inner)
        elif isinstance(value, list):
            for inner in value:
                walk(inner)

    for recipe in data["recipes"]:
        walk(recipe.get("data", {}))
    for recipe in data.get("colony_recipes", []):
        walk(recipe)
    return made


def main(dump: str, out: str) -> None:
    data = json.load(open(dump, encoding="utf8"))
    known = {mod for mod, _, _ in MODS}
    made = crafted(data)
    rows, unknown = [], []
    for item in data["items"]:
        mod, path = item["id"].split(":", 1)
        if mod == "minecraft" or item.get("block"):
            continue
        if mod not in known:
            unknown.append(item["id"])
            continue
        name = NAMES.get(item["id"]) or item["name"].strip()
        if not name or name.startswith(("item.", "tombstone.")):
            name = path.replace("_", " ").title()
        kind, text = describe(mod, path)
        if kind == "?":
            unknown.append(item["id"])
        note = next((words for pattern, words in NOTES if re.search(pattern, item["id"])), "")
        rows.append((mod, name, item["id"], kind, text, item["max_stack"], "Yes" if item["id"] in made else "No", note, bool(CREATIVE.search(item["id"]))))
    order = {mod: at for at, (mod, _, _) in enumerate(MODS)}
    rows.sort(key=lambda row: (order[row[0]], row[3], row[1], row[2]))
    title = {mod: name for mod, name, _ in MODS}
    in_play = [row for row in rows if not removed(row[7])]
    taken_out = [row for row in rows if removed(row[7])]
    counts, gone = Counter(row[0] for row in in_play), Counter(row[0] for row in taken_out)

    book = Workbook()
    head, fill = Font(bold=True, color="FFFFFF"), PatternFill("solid", fgColor="2F4F4F")
    band = PatternFill("solid", fgColor="E8EEF0")

    def sheet(name: str, columns: list[tuple[str, int]], first: bool = False):
        page = book.active if first else book.create_sheet()
        page.title = name
        page.append([column for column, _ in columns])
        for at, (_, width) in enumerate(columns, 1):
            page.column_dimensions[get_column_letter(at)].width = width
            page.cell(1, at).font, page.cell(1, at).fill = head, fill
        page.freeze_panes = "A2"
        return page

    mods = sheet("Mods", [("Mod", 36), ("Mod id", 34), ("Version", 18), ("Items", 9), ("Removed", 10), ("What its items are", 110)], first=True)
    for mod, name, what in MODS:
        if counts[mod] or gone[mod]:
            mods.append([name, mod, data["mods"].get(mod, ""), counts[mod], gone[mod], what])
    mods.append(["Total", "", "", len(in_play), len(taken_out), f"From the game's registry as dumped {data['at'][:10]} (Minecraft {data['minecraft']}). Items that are not a block's own item: those are on mod_blocks.xlsx. Mods of the pack not listed add no such items. Removed items are on the Removed sheet, not on Items. \"A recipe makes it\" is read from the dump's recipes: No also covers what is got another way (a bucket filled at a tank, loot, a trade, a drop)."])
    for cell in mods[mods.max_row]:
        cell.font = Font(bold=True)
        cell.alignment = Alignment(vertical="top", wrap_text=True)

    def fill_in(page, chosen, last_columns):
        shade, last = False, None
        for row in chosen:
            page.append([title[row[0]], *row[1:7], *last_columns(row)])
            if row[0] != last:
                shade, last = not shade, row[0]
            for cell in page[page.max_row]:
                cell.alignment = Alignment(vertical="top", wrap_text=cell.column in (5, 8))
                if shade:
                    cell.fill = band
        page.auto_filter.ref = page.dimensions

    common = [("Mod", 26), ("Item", 38), ("Id", 50), ("Type", 18), ("What it is, and what it is used for", 110), ("Stack", 7), ("A recipe makes it", 16)]
    items = sheet("Items", common + [("In this pack", 60), ("Creative", 10)])
    fill_in(items, in_play, lambda row: [row[7], row[8]])
    gone_sheet = sheet("Removed", common + [("How it is taken out", 60), ("Creative", 10)])
    fill_in(gone_sheet, taken_out, lambda row: [how_removed(row[7]), row[8]])
    book.save(out)

    print(f"{len(in_play)} items in play and {len(taken_out)} removed, of {len(counts | gone)} mods, written to {out}")
    if unknown:
        print(f"{len(unknown)} with no description, or of a mod not listed here:")
        for one in unknown:
            print("  " + one)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
