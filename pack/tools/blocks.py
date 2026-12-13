"""Writes mod_blocks.xlsx: every block the pack's mods add, by mod, with what each is for.

    python -I tools/blocks.py <instance>/minecraft/local/hive-game-data.json mod_blocks.xlsx

The blocks and their names come from the game's own registry, as hive_setup.js dumps it on every world
load, so run it again after a jar changes and the world has been loaded once. The descriptions are
written here, by family of block: a block no rule knows is listed with "?" and named on the way out,
so a mod update that adds blocks shows up as work to do here. Needs openpyxl. Reads only.

Sheets: Mods (each mod, with how many of its blocks are in play and how many removed); Blocks (every block in
play); Removed (every block the pack takes out of play: a NOTES rule that starts "Removed from play", with how
it is taken out). Both block sheets have a Creative column, TRUE for a creative-only block.
"""
from __future__ import annotations

import json
import re
import sys
from collections import Counter

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill
from openpyxl.utils import get_column_letter

COLOUR = r"(?:white|orange|magenta|light_blue|yellow|lime|pink|light_gray|gray|cyan|purple|blue|brown|green|red|black)"

# What each mod is, in the order the sheet lists them: (mod id, name, what it is in this pack)
MODS = [
    ("hivecraft", "wT: HiveCraft (our mod)", "The pack's own mod: the HiveMind, team storage and the machines a computer can work."),
    ("computercraft", "CC: Tweaked", "Programmable computers, turtles and their peripherals. The centre of the pack."),
    ("advancedperipherals", "Advanced Peripherals", "More peripherals for computers: scanners, detectors and bridges to other mods."),
    ("cc_battery", "CC: Battery", "FE batteries and chargers, and the dock that recharges a turtle."),
    ("toms_peripherals", "Tom's Peripherals", "A pixel-addressed monitor with GPU, a keyboard and a watchdog for computers."),
    ("cccbridge", "CC:C Bridge", "Peripherals that join CC: Tweaked computers to Create's displays and contraptions."),
    ("mekanism", "Mekanism", "Tech: ore processing, power, pipes and cables, chemicals. (Its QIO storage is out of the pack.)"),
    ("mekanismgenerators", "Mekanism Generators", "Mekanism's power plants: generators, turbine, fission and fusion reactors."),
    ("refinedstorage", "Refined Storage", "Networked item storage with grids, import/export and autocrafting."),
    ("refinedstorage_mekanism_integration", "Refined Storage Mekanism Integration", "Stores Mekanism chemicals in a Refined Storage network."),
    ("create", "Create", "Rotational power, contraptions, logistics and trains, and a large set of decorative blocks."),
    ("minecolonies", "MineColonies", "Colonies of citizens: a hut block for every building and worker, crops and colony tools."),
    ("structurize", "Structurize", "MineColonies' building library: placeholder blocks used inside schematics."),
    ("domum_ornamentum", "Domum Ornamentum", "MineColonies' decorative blocks, cut from any material at the Architect's Cutter."),
    ("multipiston", "MultiPiston", "MineColonies' piston that moves a line of blocks."),
    ("mffs", "Modular Force Field System", "Force fields powered by Fortron. Added to the pack 2026-12-01."),
    ("apotheosis", "Apotheosis", "Gear affixes and gems: the tables that reforge, salvage and socket."),
    ("apothic_enchanting", "Apothic Enchanting", "Reworked enchanting: shelves that raise an enchanting table's stats, and libraries."),
    ("mob_grinding_utils", "Mob Grinding Utils", "Mob farm parts: fans, saws, spikes, and tanks and taps for liquid experience."),
    ("sophisticatedbackpacks", "Sophisticated Backpacks", "Upgradeable backpacks, which can also be placed as blocks."),
    ("waystones", "Waystones", "Teleport stones players activate and travel between."),
    ("tombstone", "Corail Tombstone", "Graves that keep a dead player's items, with decorative graves and marble."),
    ("comforts", "Comforts", "Sleeping bags and hammocks: sleep without setting spawn, or through the day."),
    ("utilitarian", "Utilitarian", "Small utility blocks: fluid hopper, redstone clock, growth soils, trader carpets."),
    ("trashcans", "Trash Cans", "Blocks that destroy whatever is piped into them."),
    ("enhancedcelestials", "Enhanced Celestials", "Lunar events; its blocks are the meteor and space moss it leaves."),
    ("directorscamera", "Director's Camera", "Camera paths for cutscenes and recordings."),
]

# A name for the few blocks that have no item and no name in the game's own list
NAMES = {
    "minecolonies:colony_wall_banner": "Colony Banner (on a wall)",
    "tombstone:grave_cross": "Grave (cross)", "tombstone:grave_normal": "Grave (normal)", "tombstone:grave_original": "Grave (original)",
    "tombstone:grave_simple": "Grave (simple)", "tombstone:subaraki_grave": "Grave (Subaraki)", "tombstone:tombstone": "Grave (tombstone)",
    "computercraft:lectern": "Lectern (holding a pocket computer)", "mob_grinding_utils:fluid_xp": "Fluid XP",
}

FLUID = ("Fluid", "The fluid as it lies in the world when poured out. Handled in tanks and pipes; not a building block.")
M, L, P, S, D, R, O, T, W, C = "Machine", "Logistics", "Power", "Storage", "Decorative", "Redstone / control", "Ore / material", "Technical", "World", "Computer peripheral"

# (pattern on the block's path with any colour taken off, type, description): the first that matches wins.
RULES: dict[str, list[tuple[str, str, str]]] = {
    "hivecraft": [
        ("hivemind$", "Hive", "A team's hive. Placed asleep and woken with a right click; powers itself, takes cables and pipes on every side, and modules are fitted into it. Founding it unlocks the team's pages in the app."),
        ("hivemind_power_component", "Hive", "One of the HiveMind's four components (power). Crafted by hand only; used up in the HiveMind's recipe."),
        ("hivemind_computer_component", "Hive", "One of the HiveMind's four components (computer). Crafted by hand only; used up in the HiveMind's recipe."),
        ("hivemind_storage_component", "Hive", "One of the HiveMind's four components (storage). Crafted by hand only; used up in the HiveMind's recipe."),
        ("hivemind_peripheral_component", "Hive", "One of the HiveMind's four components (peripheral). Crafted by hand only; used up in the HiveMind's recipe."),
        ("team_chest", S, "Every Team Chest of a team opens the same shared store, and only its members can open it. The app's Team page shows its contents."),
        ("small_crate", S, "A wooden box of four slots (2x2). Cheap early storage that pipes and computers can read."),
        ("crate", S, "A wooden box of nine slots (3x3), the small crate's bigger brother. Cheap early storage that pipes and computers can read."),
        ("reinforced_glass", D, "Clear glass in a steel frame with the blast resistance of bedrock; a wither and the dragon leave it standing. Takes twice as long as glass to break, with any tool or none. For hive walls and windows."),
        ("energized_anvil", M, "An anvil a computer works: repairs, renames and applies books, paid in FE and liquid experience."),
        ("energized_enchanting_table", M, "An enchanting table a computer works, paid in FE and liquid experience. One per team, placed only at home."),
        ("energized_brewing_stand", M, "A brewing stand a computer works: brew() brews every bottle, for FE and blaze powder. One per team, placed only at home."),
        ("backpack_manager", C, "Works a linked Sophisticated Backpack for a computer (needs a Backpack Link upgrade in the backpack and a memory card)."),
        ("colony_bridge", C, "The write half of the Colony Integrator: a computer presses MineColonies' buttons through it (hire and fire, hut settings, upgrades and repairs, work-order priority, minimum stock, pause citizens). Works only in the colony it stands in, placed by its owner or an officer."),
        ("ar_controller", C, "Peripheral meant to draw on its owner's smart glasses. A place holder today: it only knows who placed it."),
    ],
    "computercraft": [
        ("computer_normal", "Computer", "A Lua computer. Runs programs, reads peripherals and redstone on its sides. Limited per team."),
        ("computer_advanced", "Computer", "A computer with a colour screen, mouse support and more disk space. Limited per team."),
        ("computer_command", "Computer", "Operator-only computer that can run game commands. Removed from play by the pack: hidden, and cannot be placed."),
        ("turtle_normal", "Turtle", "A computer that moves, digs, places and carries items, burning fuel. Limited per team."),
        ("turtle_advanced", "Turtle", "A turtle with a colour screen. Our silk mining and recharging turtles are advanced turtles. Limited per team."),
        ("monitor_normal", C, "A screen for a computer; several placed together make one large display."),
        ("monitor_advanced", C, "A colour, touch-sensitive screen for a computer; several make one large display."),
        ("disk_drive", C, "Reads floppy disks (files to carry between computers) and plays music discs."),
        ("printer", C, "Prints pages a program writes, using paper and ink."),
        ("speaker", C, "Plays notes, game sounds and audio a program streams to it."),
        ("redstone_relay", C, "Gives a computer six more redstone sides over a wired network. The pack's one way to do extra redstone."),
        ("wired_modem_full", C, "A full-block wired modem: joins the peripherals touching it to a cable network."),
        ("wireless_modem_normal", C, "Sends and receives rednet messages over the air, short range."),
        ("wireless_modem_advanced", C, "The ender modem: wireless messages at any range and across dimensions."),
        ("cable", C, "Networking cable that links computers and wired modems. The pack turns off item and fluid moving over it."),
        ("lectern", T, "A lectern with a pocket computer or printout on it. Removed from play by the pack: computer items can't be put on a lectern (vanilla lecterns still take books)."),
    ],
    "advancedperipherals": [
        ("block_reader", C, "Reads the data (NBT) of the block in front of it."),
        ("chat_box", C, "Lets a computer read and send chat. Running commands through it is off in the pack; also goes into the HiveMind's Peripheral Component."),
        ("colony_integrator", C, "Reads a MineColonies colony: citizens, buildings, requests, work orders."),
        ("distance_detector", C, "Measures the distance to the first block or entity along a laser line."),
        ("energy_detector", C, "Measures and limits the FE flowing through it."),
        ("fluid_detector", C, "Measures and limits the fluid flowing through it."),
        ("gas_detector", C, "Measures and limits the Mekanism chemical flowing through it."),
        ("environment_detector", C, "Reads biome, weather, light, time and scans for nearby entities. Limited per team, with its own scans a minute."),
        ("geo_scanner", C, "Scans the blocks around it for ores, and analyses a chunk. Limited per team, with its own scans a minute."),
        ("inventory_manager", C, "Reads and moves items in its owner's inventory (with a memory card). The pack allows moves only to a side of the block or to the player."),
        ("me_bridge", C, "Bridge to an Applied Energistics network. No use in this pack: AE2 is not in it, so it has no recipe and its peripheral is switched off."),
        ("rs_bridge", C, "Bridge to a Refined Storage network: list, import, export and craft from a computer. Moves only to a side of the block or to the player."),
        ("nbt_storage", C, "A block a computer wrote data into. Taken out of play by the pack: no recipe, hidden, no longer a peripheral."),
        ("peripheral_casing", "Crafting part", "The casing most peripherals are crafted from, ours included."),
        ("player_detector", C, "Reports players in range and fires events on clicks and joins. Range set to 256 blocks, same dimension only."),
        ("smart_rail", C, "A rail a computer can read and steer: the cart on it and its direction."),
    ],
    "cc_battery": [
        ("battery_charger", P, "Charges the batteries placed in it from FE; faster by tier (copper, iron, gold, diamond, netherite)."),
        ("battery_", P, "An FE battery of that tier, placed as a block or carried. The diamond one is in our recipes for the recharging turtle and pocket computers."),
        ("turtle_dock", P, "Charges the turtle parked against it from FE. Our mod switches a flat turtle back on once the dock has charged it."),
    ],
    "toms_peripherals": [
        ("gpu", C, "Drives Tom's monitor blocks pixel by pixel, with image functions. Must touch the bottom-left monitor."),
        ("monitor", C, "A high-resolution, pixel-addressed monitor block, driven by the GPU."),
        ("keyboard_dongle", C, "Receives the keys of a Portable Keyboard bound to it."),
        ("keyboard", C, "A keyboard block: types into the computer it is attached to."),
        ("redstone_port", C, "More redstone sides for a computer. Taken out of play by the pack (recipe removed, hidden): the redstone relay does this."),
        ("wdt", C, "Watch Dog Timer: restarts the attached computer if its program crashes or hangs."),
    ],
    "cccbridge": [
        ("source_block", C, "A computer writes text to it, and a Create Display Link mirrors that text onto Create displays."),
        ("target_block", C, "A Create Display Link writes onto it, so a computer can read what Create reports (stock, train times and so on)."),
        ("redrouter_block", C, "Redstone on six sides from a computer. Taken out of play by the pack (recipe removed, hidden)."),
        ("scroller_block", C, "A value players scroll on its face; a computer reads, sets and locks it."),
        ("animatronic_block", C, "A posable figure: a computer sets its face and the rotation of head, body and arms."),
    ],
    "mekanism": [
        (r"(basic|advanced|elite|ultimate)_(\w+)_factory", M, "A factory: several of one processing machine in a single block (3, 5, 7 or 9 at once by tier). Upgrade a machine with a tier installer."),
        (r"creative_", S, "Creative-only endless version. Removed from play: hidden, no recipe, and the mod refuses placing it."),
        (r"_bin$", S, "Holds a very large amount of one item (more by tier). Click to take out or put in; works with pipes."),
        (r"_chemical_tank$", S, "Holds one Mekanism chemical (gas, infusion, pigment or slurry), more by tier."),
        (r"_energy_cube$", P, "A battery block: stores FE and charges items, with each side set to in or out. More by tier."),
        (r"_fluid_tank$", S, "A portable one-block fluid tank that keeps its contents when picked up; can be used like a bucket. More by tier."),
        (r"_induction_cell$", P, "Storage cell placed inside an Induction Matrix: sets how much energy it holds."),
        (r"_induction_provider$", P, "Placed inside an Induction Matrix: sets how fast energy goes in and out."),
        (r"_logistical_transporter$", L, "Item pipe: moves items between inventories, with colour routing. Faster by tier."),
        (r"_mechanical_pipe$", L, "Fluid pipe. More throughput by tier."),
        (r"_pressurized_tube$", L, "Chemical pipe. More throughput by tier."),
        (r"_thermodynamic_conductor$", L, "Heat pipe: carries heat between heaters, boilers and evaporation plants."),
        (r"_universal_cable$", L, "Energy cable. More throughput by tier."),
        (r"^(deepslate_)?osmium_ore", O, "Osmium ore, Mekanism's main metal. Needs an iron pickaxe in this pack."),
        (r"_ore$", O, "Ore found in the world (tin, lead, uranium, fluorite). Mekanism's are the pack's tin and lead."),
        (r"^block_raw_", O, "Storage block of nine raw ore."),
        (r"^block_(bronze|steel)", O, "Storage block of nine ingots. Mekanism's is the pack's one bronze and steel."),
        (r"^block_", O, "Storage block of nine of the material (ingots, fluorite, salt, charcoal, bio fuel, refined glowstone or obsidian)."),
        ("bounding_block", T, "Invisible filler that takes up the rest of a machine bigger than one block. Never held."),
        ("antiprotonic_nucleosynthesizer", M, "End-game machine: turns items into others using antimatter and a great deal of power."),
        ("boiler_casing", "Multiblock part", "Wall block of the Thermoelectric Boiler, which turns heat and water into steam."),
        ("boiler_valve", "Multiblock part", "Port of the Thermoelectric Boiler: water in, steam out."),
        ("pressure_disperser", "Multiblock part", "Layer inside the Thermoelectric Boiler that separates water from steam."),
        ("superheating_element", "Multiblock part", "Heating element inside the Thermoelectric Boiler."),
        ("cardboard_box", S, "Picks up a block with everything in it (a chest, a spawner) to carry it elsewhere."),
        ("chargepad", P, "Charges the items of whoever stands on it."),
        ("chemical_crystallizer", M, "Turns clean slurry into crystals: a step of 5x ore processing."),
        ("chemical_dissolution_chamber", M, "Dissolves ore in sulfuric acid into slurry: the first step of 5x ore processing."),
        ("chemical_infuser", M, "Combines two chemicals into a third."),
        ("chemical_injection_chamber", M, "Injects a chemical into an item: makes shards in 4x ore processing."),
        ("chemical_oxidizer", M, "Turns an item into a chemical gas."),
        ("chemical_washer", M, "Washes dirty slurry clean with water: a step of 5x ore processing."),
        ("combiner", M, "Puts dusts back together into ore."),
        ("crusher", M, "Crushes items to dust or bio fuel: a step of 3x ore processing."),
        ("digital_miner", M, "Mines chosen blocks out of a large area without digging a hole, by filter."),
        ("dimensional_stabilizer", M, "Keeps chunks around it loaded while powered."),
        ("diversion_transporter", L, "Item pipe whose sides open or close with redstone."),
        ("restrictive_transporter", L, "Item pipe used only when no other route is free."),
        ("dynamic_tank", "Multiblock part", "Wall block of the Dynamic Tank, a fluid or chemical tank built to any size."),
        ("dynamic_valve", "Multiblock part", "Port of the Dynamic Tank."),
        ("structural_glass", "Multiblock part", "Glass that can stand in for casing in Mekanism's multiblocks, to see inside."),
        ("electric_pump", M, "Pumps fluid up from the world below it; heavy water with a filter upgrade."),
        ("fluidic_plenisher", M, "Places fluid into the world below it, filling an area."),
        ("electrolytic_separator", M, "Splits a fluid into two gases (water into hydrogen and oxygen, brine into sodium and chlorine)."),
        ("energized_smelter", M, "An electric furnace."),
        ("enrichment_chamber", M, "Turns ore into two dusts, and makes enriched materials: the first tech-tier ore doubling."),
        ("formulaic_assemblicator", M, "An automatic crafting table that follows a stored recipe."),
        ("fuelwood_heater", P, "Burns fuel to make heat."),
        ("resistive_heater", P, "Turns energy into heat."),
        ("induction_casing", "Multiblock part", "Wall block of the Induction Matrix, the big battery."),
        ("induction_port", "Multiblock part", "Energy in and out of the Induction Matrix."),
        ("industrial_alarm", R, "A light and siren set off by redstone."),
        ("isotopic_centrifuge", M, "Separates isotopes: enriches uranium for fission fuel."),
        ("laser_amplifier", M, "Stores laser energy and releases it on a condition."),
        ("laser_tractor_beam", M, "A laser that pulls in what it breaks."),
        ("laser", M, "Fires an energy beam that damages, breaks blocks and ignites a fusion reactor."),
        ("logistical_sorter", L, "Pulls items out of an inventory by filter and colours them for routing."),
        ("metallurgic_infuser", M, "Infuses items with carbon, redstone, tin and so on: makes steel, bronze and alloys. The pack's bronze comes from here."),
        ("modification_station", M, "Installs modules in the MekaSuit and Meka-Tool."),
        ("nutritional_liquifier", M, "Turns food into nutritional paste for the MekaSuit."),
        ("oredictionificator", M, "Converts an item into another mod's version of the same material."),
        ("osmium_compressor", M, "Compresses dust with osmium into refined obsidian and glowstone ingots."),
        ("painting_machine", M, "Dyes items with pigment."),
        ("pigment_extractor", M, "Extracts pigment from dyes and flowers."),
        ("pigment_mixer", M, "Mixes two pigments into a third."),
        ("personal_barrel", S, "A barrel only its owner (or those they allow) can open."),
        ("personal_chest", S, "A chest only its owner (or those they allow) can open."),
        ("precision_sawmill", M, "Saws logs into six planks with sawdust, and takes wooden items apart."),
        ("pressurized_reaction_chamber", M, "Reacts an item, a fluid and a gas: makes substrate, polonium and plastic."),
        ("purification_chamber", M, "Purifies ore with oxygen into clumps: a step of 3x ore processing."),
        ("qio_drive_array", S, "Holds QIO drives: the storage of a QIO frequency, reached from anywhere. Removed from play by the pack."),
        ("qio_dashboard", S, "A terminal to a QIO frequency, with a crafting grid. Removed from play by the pack."),
        ("qio_exporter", L, "Sends items out of a QIO frequency by filter. Removed from play by the pack."),
        ("qio_importer", L, "Pulls items into a QIO frequency by filter. Removed from play by the pack."),
        ("qio_redstone_adapter", R, "Emits redstone on how much of an item a QIO frequency holds. Removed from play by the pack."),
        ("quantum_entangloporter", L, "Shares items, fluids, chemicals, energy and heat with every other one on its frequency, at any distance."),
        ("radioactive_waste_barrel", S, "Stores nuclear waste safely and lets it slowly decay."),
        ("rotary_condensentrator", M, "Turns a gas into its liquid and back."),
        ("security_desk", R, "Sets who may use its owner's Mekanism machines."),
        ("seismic_vibrator", M, "Lets a seismic reader show the layers of blocks below it."),
        ("solar_neutron_activator", M, "Uses sunlight to make polonium and to activate chemicals."),
        ("sps_casing", "Multiblock part", "Wall block of the Supercritical Phase Shifter, which makes antimatter."),
        ("sps_port", "Multiblock part", "Port of the Supercritical Phase Shifter."),
        ("supercharged_coil", "Multiblock part", "Feeds energy into the Supercritical Phase Shifter."),
        ("steel_casing", "Crafting part", "The casing most Mekanism machines are crafted from."),
        ("teleporter_frame", "Multiblock part", "Frame of a walk-through Teleporter portal."),
        ("teleporter", M, "Teleports players between teleporters on one frequency, for energy."),
        ("thermal_evaporation_block", "Multiblock part", "Wall block of the Thermal Evaporation Plant, which makes brine and lithium from water with heat."),
        ("thermal_evaporation_controller", "Multiblock part", "Controller of the Thermal Evaporation Plant."),
        ("thermal_evaporation_valve", "Multiblock part", "Port of the Thermal Evaporation Plant."),
    ],
    "mekanismgenerators": [
        ("advanced_solar_generator", P, "A large solar generator: much more power than the basic one, by day under open sky."),
        ("solar_generator", P, "Makes a little power from sunlight."),
        ("bio_generator", P, "Burns bio fuel (crushed plants) for power."),
        ("gas_burning_generator", P, "Burns hydrogen or ethene for power."),
        ("heat_generator", P, "Burns fuel or sits by lava for power."),
        ("wind_generator", P, "Makes power from wind, more the higher it stands."),
        ("fission_reactor_casing", "Multiblock part", "Wall block of the Fission Reactor."),
        ("fission_reactor_port", "Multiblock part", "Port of the Fission Reactor: fuel and coolant in, waste and heated coolant out."),
        ("fission_reactor_logic_adapter", "Multiblock part", "Redstone control of the Fission Reactor (and a computer peripheral)."),
        ("fission_fuel_assembly", "Multiblock part", "Fuel rod column inside the Fission Reactor."),
        ("control_rod_assembly", "Multiblock part", "Caps each column of fuel assemblies in the Fission Reactor."),
        ("fusion_reactor_controller", "Multiblock part", "Controller of the Fusion Reactor."),
        ("fusion_reactor_frame", "Multiblock part", "Frame block of the Fusion Reactor."),
        ("fusion_reactor_port", "Multiblock part", "Port of the Fusion Reactor: fuel and water in, energy and steam out."),
        ("fusion_reactor_logic_adapter", "Multiblock part", "Redstone control of the Fusion Reactor."),
        ("laser_focus_matrix", "Multiblock part", "Where a laser is fired into the Fusion Reactor to ignite it."),
        ("reactor_glass", "Multiblock part", "Glass that can stand in for casing in reactors and the turbine."),
        ("turbine_casing", "Multiblock part", "Wall block of the Industrial Turbine, which turns steam into power."),
        ("turbine_valve", "Multiblock part", "Port of the Industrial Turbine: steam in, energy out."),
        ("turbine_vent", "Multiblock part", "Lets spent steam (as water) out of the Industrial Turbine."),
        ("turbine_rotor", "Multiblock part", "Rotor shaft of the Industrial Turbine; blades are fitted to it."),
        ("rotational_complex", "Multiblock part", "Sits on top of the turbine's rotor."),
        ("electromagnetic_coil", "Multiblock part", "Turns the turbine's rotation into energy."),
        ("saturating_condenser", "Multiblock part", "Turns the turbine's spent steam back into water."),
        ("superheating_element", "Multiblock part", "Heating element (registered by Generators as well as Mekanism)."),
    ],
    "refinedstorage": [
        ("creative_controller", P, "Creative-only controller that needs no power. Removed from play: hidden, no recipe, the mod refuses placing it and deletes the item wherever it turns up."),
        ("creative_", S, "Creative-only endless version. Removed from play: hidden, no recipe, the mod refuses placing it and deletes the item wherever it turns up."),
        (r"fluid_storage_block", S, "A storage block for fluids. Taken out of play by the pack: no recipe, hidden (no Refined Storage fluid storage)."),
        (r"\dk_storage_block", S, "Item storage as a block on the network, with no disk drive needed (1k, 4k, 16k or 64k items)."),
        ("autocrafter_manager", "Autocrafting", "One screen onto the patterns of every autocrafter on the network."),
        ("autocrafting_monitor", "Autocrafting", "Shows the autocrafting jobs running and lets them be cancelled. Taken out of play by the pack (crafts go through the app)."),
        ("autocrafter", "Autocrafting", "Holds patterns and crafts them on request, or pushes ingredients into the machine it faces. Crafts are ordered from the HiveCraft app (through an RS Bridge), not from a grid."),
        ("controller", P, "The heart of a network: every device connects to it and it takes the network's FE."),
        ("cable", L, "Connects network devices."),
        ("constructor", L, "Places blocks or drops items from the network into the world."),
        ("destructor", L, "Breaks the block in front of it, or picks up items, into the network."),
        ("crafting_grid", "Terminal", "A grid with a crafting table that crafts straight from the network."),
        ("pattern_grid", "Terminal", "A grid for writing autocrafting patterns."),
        ("portable_grid", "Terminal", "A grid that takes a disk and works with no network; can be carried."),
        ("grid", "Terminal", "The terminal: see, take and put in what the network stores."),
        ("storage_monitor", "Terminal", "Shows the count of one item on its face; click to take or put in."),
        ("detector", R, "Emits redstone on how much of an item the network holds."),
        ("disk_drive", S, "Holds up to eight storage disks: the network's main storage."),
        ("disk_interface", L, "Moves items between a disk and the network: for filling or emptying disks."),
        ("exporter", L, "Pushes chosen items from the network into the inventory it faces."),
        ("importer", L, "Pulls items from the inventory it faces into the network."),
        ("external_storage", S, "Makes the chest or tank it faces part of the network's storage."),
        ("interface", L, "A buffer block: keeps chosen items in stock in itself, and takes in whatever is put there."),
        ("network_receiver", L, "Receives a network from a Network Transmitter, to join two places without cable."),
        ("network_transmitter", L, "Sends its network to a Network Receiver far away or in another dimension."),
        ("relay", L, "A switch on a cable: passes the network on or cuts it by redstone."),
        ("security_manager", R, "Sets what each player may do on the network, with security cards."),
        ("wireless_transmitter", L, "Gives wireless grids range around it. Taken out of play by the pack (storage is reached through the app)."),
        ("machine_casing", "Crafting part", "The casing most Refined Storage devices are crafted from."),
    ],
    "refinedstorage_mekanism_integration": [
        ("creative_", S, "Creative-only endless chemical storage. Removed from play: hidden, no recipe, the mod refuses placing it and deletes the item wherever it turns up."),
        ("chemical_storage_block", S, "Stores Mekanism chemicals on a Refined Storage network, as a block (64 to 8192 buckets)."),
    ],
    "create": [
        (r"_window_pane$", D, "Pane form of the matching window."),
        (r"_window$", D, "A decorative window block (wood, bamboo or iron frame)."),
        (r"(framed|tiled)_glass_pane$", D, "Pane form of the matching glass."),
        (r"^(horizontal_|vertical_)?(framed|tiled)_glass$", D, "Decorative glass with a frame or tile pattern; connects to its neighbours."),
        ("framed_glass_door", D, "A glass sliding door; also opens by itself on a train at a station."),
        ("framed_glass_trapdoor", D, "A glass trapdoor."),
        ("small_rose_quartz_tiles|rose_quartz_tiles", D, "Decorative tiles of polished rose quartz."),
        ("small_bogey|large_bogey", "Trains", "A train's wheel set, placed on track with a train casing; a train is built on bogeys."),
        (r"copper_(shingle|tile)", D, "Copper roofing and tiles; oxidise like copper and can be waxed. Blocks, slabs and stairs."),
        (r"^(cut|polished_cut|small|layered)_|_pillar$", D, "Decorative stone from Create's palette: cut, polished, brick, small brick, layered and pillar forms of each stone, with slabs, stairs and walls. Made on a stonecutter."),
        ("^(asurine|crimsite|ochrum|veridium)$", W, "Stone found in large layers underground. Decorative, and crushing it gives a little zinc, iron, gold or copper."),
        ("^(limestone|scoria|scorchia)$", W, "Decorative stone: limestone and scoria form where lava meets honey or chocolate, scorchia by haunting scoria."),
        ("nixie_tube", R, "A two-character display lit by redstone strength or showing a name tag's text; also a train signal light."),
        ("postbox", L, "Receives and sends packages by train at a station, by address."),
        ("sail$", "Kinetic", "A windmill sail, dyed. Sails on a windmill bearing make rotation."),
        ("sail_frame", "Kinetic", "A sail without cloth: counts as part of a windmill at lower weight."),
        ("seat", "Contraption", "A seat for players and mobs; carries them on contraptions and trains."),
        ("andesite_table_cloth|brass_table_cloth|copper_table_cloth|table_cloth", L, "A cloth that shows items for sale: with a stock ticker it makes a shop."),
        ("toolbox", S, "A carried chest of eight item kinds that refills its owner's hotbar from nearby."),
        ("valve_handle", "Kinetic", "A hand wheel: turns a shaft slowly by a precise angle. For valves and small adjustments."),
        ("adjustable_chain_gearshift", "Kinetic", "A chain drive whose speed ratio follows redstone strength."),
        ("analog_lever", R, "A lever with sixteen strengths."),
        ("brass_block", O, "Storage block of nine brass ingots. Create's is the pack's one brass."),
        ("andesite_alloy_block|zinc_block|raw_zinc_block|industrial_iron_block|weathered_iron_block|rose_quartz_block|experience_block", O, "Storage or decorative block of the material (andesite alloy, zinc, raw zinc, industrial iron, rose quartz, experience nuggets)."),
        (r"(andesite|brass|copper)_bars", D, "Decorative metal bars."),
        (r"(andesite|brass|copper)_door", D, "A sliding metal door; also opens by itself on a train at a station."),
        (r"(andesite|brass|copper)_ladder", D, "A metal ladder; sturdier than wood on contraptions."),
        (r"(andesite|brass|copper)_scaffolding", D, "Metal scaffolding."),
        (r"(andesite|brass)_belt_funnel", T, "A funnel as it sits on a belt. Placed as a funnel; never held."),
        (r"(andesite|brass)_funnel", L, "Moves items between a belt or depot and an inventory; the brass one filters and sets amounts."),
        (r"(andesite|brass)_tunnel", L, "Covers a belt; the brass one splits and filters the items passing through."),
        (r"(andesite|brass)_encased_(large_)?cogwheel|(andesite|brass)_encased_shaft|metal_girder_encased_shaft", T, "A shaft or cogwheel with casing put round it. Made by clicking casing on; never held."),
        ("andesite_casing|brass_casing|copper_casing|railway_casing|refined_radiance_casing|shadow_steel_casing", "Crafting part", "Casing: the base most Create machines are made from, and a decorative block. Train casing starts a bogey."),
        ("basin", M, "Holds the items and fluids a mixer or press above it works on."),
        ("belt", L, "A conveyor belt between two shafts: moves items and entities. Made with a belt connector; never held."),
        ("lit_blaze_burner", D, "A blaze burner with a flame and no blaze: decorative, gives light."),
        ("blaze_burner", M, "A caught blaze that heats the basin or boiler above it when fed fuel."),
        ("bound_cardboard_block|cardboard_block", D, "A block of cardboard: decorative, and a fuel."),
        ("cart_assembler", "Contraption", "Turns the structure above it into a contraption riding a minecart."),
        ("chain_conveyor", L, "Carries packages and players along chains between conveyors, over long distances."),
        ("chocolate|honey", "Fluid", "The fluid as it lies in the world. Used in cooking recipes and to make limestone and scoria."),
        ("smart_chute", L, "A chute that filters and sets how much passes."),
        ("chute", L, "Drops items straight down (or up with a fan) between inventories."),
        ("clipboard", "Tool", "A checklist that can be hung on a wall; also copies filter settings between blocks."),
        ("clockwork_bearing", "Contraption", "Turns two structures as the hands of a clock, by the time of day."),
        ("clutch", "Kinetic", "Disconnects rotation while given redstone."),
        ("large_cogwheel", "Kinetic", "A large cogwheel: meshes with a small one to double or halve speed."),
        ("cogwheel", "Kinetic", "Passes rotation to cogwheels beside it."),
        ("content_observer", R, "The Smart Observer: emits redstone when the inventory, belt or pipe it watches holds an item matching its filter."),
        ("contraption_controls", "Contraption", "A button on a contraption that switches chosen parts of it on and off."),
        ("controller_rail", "Trains", "A powered rail for minecarts whose speed follows redstone strength."),
        ("controls", "Trains", "The driver's controls of a train; also lets a player steer other contraptions."),
        ("copper_backtank|netherite_backtank", "Tool", "A tank of pressurised air worn on the back, filled by rotation when placed. Feeds diving gear and the potato cannon. Never dropped by mobs in this pack."),
        ("copper_valve_handle", "Kinetic", "A hand wheel: turns a shaft slowly by a precise angle."),
        ("copycat_", D, "A copycat block: takes the look of whatever block is clicked onto it, as a panel, step or bars."),
        ("creative_", S, "Creative-only endless source (crate, tank, motor). Removed from play: hidden, no recipe, the mod refuses placing it and deletes the item wherever it turns up."),
        ("crushing_wheel_controller", T, "The space between two crushing wheels where items are crushed. Never held."),
        ("crushing_wheel", M, "A pair of these turning into each other crushes ores and blocks, giving more than a millstone."),
        ("mysterious_cuckoo_clock|cuckoo_clock", D, "A clock that strikes at noon and dusk."),
        ("zinc_ore", O, "Zinc ore, for brass. Create's is the pack's one zinc ore."),
        ("deployer", M, "A mechanical hand: uses an item on the block or item in front of it, as a player's right click would."),
        ("depot", L, "Holds one stack in place for a machine, arm or funnel to work on."),
        ("desk_bell", R, "A bell that gives a redstone pulse when rung."),
        ("display_board", "Display", "A split-flap board: shows text sent by a display link."),
        ("display_link", "Display", "Reads the block behind it (stock, trains, a clock, a CC:C Bridge source) and writes it to a display."),
        ("elevator_contact", "Contraption", "Marks a floor an elevator stops at, and calls it by redstone."),
        ("elevator_pulley", "Contraption", "Raises and lowers an elevator cabin between its contacts."),
        ("encased_chain_drive", "Kinetic", "Passes rotation along a row of chain drives, round corners."),
        ("encased_fan", M, "Blows items and entities; through water, fire, lava or soul fire it washes, smokes, smelts or haunts items in bulk."),
        ("encased_fluid_pipe|glass_fluid_pipe", T, "A fluid pipe with casing round it or a window in it. Made by clicking; never held."),
        ("smart_fluid_pipe", L, "A fluid pipe that lets only the filtered fluid through."),
        ("fluid_pipe", L, "Carries fluid, moved by a mechanical pump."),
        ("fluid_tank", S, "A fluid tank built to any size; with burners below and engines on it, a steam boiler."),
        ("fluid_valve", L, "Opens or shuts a fluid pipe when its shaft is turned."),
        ("factory_gauge", L, "Put on a packager: shows the stock of an item and keeps it topped up by ordering or crafting more."),
        ("fake_track", T, "Marks where track is for maps. Never held."),
        ("flywheel", D, "A large spinning wheel. Decorative."),
        ("gantry_carriage", "Contraption", "Rides along a gantry shaft, carrying a contraption."),
        ("gantry_shaft", "Contraption", "The rail a gantry carriage rides along."),
        ("gearbox", "Kinetic", "Turns rotation through 90 degrees in four directions."),
        ("sequenced_gearshift", "Kinetic", "Runs a programmed list of turns: this far, wait, back."),
        ("gearshift", "Kinetic", "Reverses rotation while given redstone."),
        ("hand_crank", "Kinetic", "Makes a little rotation while a player holds right click."),
        ("haunted_bell|peculiar_bell", D, "A decorative bell; the haunted one shows where mobs can spawn nearby."),
        ("hose_pulley", L, "Lowers a hose to fill or drain a large body of fluid."),
        ("item_drain", L, "Empties the fluid out of items passing over it (buckets, bottles)."),
        ("item_hatch", L, "Drops a player's items into the inventory behind it with one click."),
        ("item_vault", S, "Item storage built to any size, reached only by pipes, funnels and packagers."),
        ("water_wheel_structure", T, "The rest of a large water wheel. Never held."),
        ("large_water_wheel", "Kinetic", "Makes rotation from flowing water, with more force and less speed than the small one."),
        ("water_wheel", "Kinetic", "Makes rotation from flowing water."),
        ("lectern_controller", T, "A lectern holding a linked controller. Never held."),
        ("secondary_linear_chassis|linear_chassis", "Contraption", "Glues a line of blocks to a contraption."),
        ("radial_chassis", "Contraption", "Glues the blocks around it to a contraption."),
        ("mechanical_arm", L, "Picks items from chosen inputs and puts them in chosen outputs, in any order."),
        ("mechanical_bearing", "Contraption", "Turns the structure attached to it."),
        ("windmill_bearing", "Kinetic", "Turns a structure of sails into rotation: a windmill."),
        ("mechanical_crafter", M, "Crafts recipes automatically, including ones larger than 3x3, in a grid of crafters."),
        ("mechanical_drill", M, "Breaks the block in front of it; on a contraption, a tunnel bore."),
        ("mechanical_harvester", M, "On a contraption, harvests and replants crops it passes."),
        ("mechanical_mixer", M, "Mixes the contents of the basin below it: alloys, dough, potions."),
        ("mechanical_piston_head|piston_extension_pole", "Contraption", "Head and poles of a mechanical piston; poles set how far it reaches."),
        ("sticky_mechanical_piston|mechanical_piston", "Contraption", "Pushes (and, sticky, pulls) a whole structure by rotation."),
        ("mechanical_plough", M, "On a contraption, breaks non-solid blocks and tills soil."),
        ("mechanical_press", M, "Presses items into sheets, and compacts the contents of a basin."),
        ("mechanical_pump", L, "Moves fluid through pipes when turned."),
        ("mechanical_roller", M, "On a contraption, paves or fills the ground it passes: for laying roads and track beds."),
        ("mechanical_saw", M, "Cuts items like a stonecutter and fells whole trees in front of it."),
        ("metal_bracket|wooden_bracket", D, "A bracket to hold shafts, cogwheels and pipes: decorative."),
        ("metal_girder", D, "A structural girder: decorative, and holds up track."),
        ("millstone", M, "Grinds items: flour, gravel to flint, ore to crushed ore."),
        ("minecart_anchor", T, "Holds a minecart contraption in place. Never held."),
        ("nozzle", M, "On a fan, blows or sucks in every direction."),
        ("package_frogport", L, "Puts packages on and takes them off a chain conveyor, by address."),
        ("repackager", L, "Puts back together an order that arrived as several packages."),
        ("packager", L, "Packs an inventory's items into a package, and unpacks packages into it."),
        ("placard", D, "Shows an item on a wall and gives a redstone pulse when clicked with that item."),
        ("portable_fluid_interface", "Contraption", "Moves fluid between a contraption and the world while it stops alongside."),
        ("portable_storage_interface", "Contraption", "Moves items between a contraption and the world while it stops alongside."),
        ("powered_latch|powered_toggle_latch", R, "A redstone memory cell: set and reset, or toggled."),
        ("powered_shaft", T, "The shaft a steam engine turns. Never held."),
        ("pulley_magnet", T, "The end of a rope pulley's rope. Never held."),
        ("rope_pulley", "Contraption", "Raises and lowers the structure hung from it."),
        ("rope", T, "The rope of a pulley. Never held."),
        ("pulse_extender|pulse_repeater|pulse_timer", R, "Redstone timing: lengthens a pulse, delays it, or pulses on a set period."),
        ("redstone_contact", R, "Two contacts facing each other give a redstone signal: for sensing a contraption's position."),
        ("redstone_link", R, "Sends redstone wirelessly to links on the same two-item frequency."),
        ("redstone_requester", L, "On redstone, orders a set list of items from the stock network."),
        ("rose_quartz_lamp", R, "A lamp toggled by redstone that also passes a signal along a row."),
        ("rotation_speed_controller", "Kinetic", "Sets the speed of the large cogwheel on top of it to any value."),
        ("schematic_table", "Tool", "Writes a saved schematic onto an empty one."),
        ("schematicannon", M, "Builds a schematic block by block from the items given to it, fired with gunpowder."),
        ("shaft", "Kinetic", "Passes rotation in a line."),
        ("speedometer", "Kinetic", "Shows the speed of the rotation through it, and gives it as redstone."),
        ("stressometer", "Kinetic", "Shows how much of a network's stress capacity is used, and gives it as redstone."),
        ("spout", M, "Fills items below it with fluid: bottles, buckets, casting."),
        ("steam_engine", "Kinetic", "Put on a boiler (a heated fluid tank), turns steam into strong rotation."),
        ("steam_whistle_extension", T, "The upper part of a steam whistle. Never held."),
        ("steam_whistle", D, "On a boiler, whistles on redstone; its size sets the pitch."),
        ("sticker", "Contraption", "Glues the block in front of it to the contraption on redstone, and lets go again."),
        ("stock_link", L, "Joins a packager's inventory to a stock network."),
        ("stock_ticker", L, "The counter of a stock network: with a mob or player beside it, lists the stock and takes orders."),
        ("stockpile_switch", R, "The Threshold Switch: redstone on how full an inventory or tank is."),
        ("track_observer", "Trains", "Gives redstone when a train (matching a filter) passes."),
        ("track_signal", "Trains", "A train signal: splits track into blocks so trains do not collide."),
        ("track_station", "Trains", "A train station: assembles and takes apart trains, and is a stop in their schedules."),
        ("track", "Trains", "Train track, laid in straights, curves and slopes."),
        ("train_door|train_trapdoor", "Trains", "A door and trapdoor in train livery; the door opens at stations."),
        ("turntable", "Kinetic", "A turning plate that spins whatever stands on it."),
        ("weighted_ejector", L, "Throws items (and players) through the air to a set target."),
    ],
    "minecolonies": [
        ("blockhuttownhall", "Colony hut", "The Town Hall: founds the colony and manages it. Its level drives the pack's mob difficulty."),
        ("blockhutbuilder", "Colony hut", "Builder's Hut: the builder builds and upgrades every other building."),
        ("blockhutcitizen", "Colony hut", "Residence: houses citizens; more beds as it levels."),
        ("blockhuttavern", "Colony hut", "Tavern: houses four citizens and brings visitors who can be recruited."),
        ("blockhutwarehouse", "Colony hut", "Warehouse: the colony's central storage, which couriers work from."),
        ("blockhutdeliveryman", "Colony hut", "Courier's Hut: the courier carries items between the warehouse and the workers."),
        ("blockhutbarrackstower", "Colony hut", "Barracks Tower: houses the guards of a barracks."),
        ("blockhutbarracks", "Colony hut", "Barracks: a fort of guard towers; sends raids on other colonies' behalf in vanilla MineColonies."),
        ("blockhutguardtower", "Colony hut", "Guard Tower: a guard (knight, archer or druid) who patrols and widens the colony's border."),
        ("blockhutgatehouse", "Colony hut", "Gatehouse: a defended gate in the colony's walls."),
        ("blockhutarchery|blockhutcombatacademy", "Colony hut", "Training building: guards train here to raise their skills (archers at the Archery, knights at the Combat Academy)."),
        ("blockhutfield|blockhutplantationfield", "Colony hut", "A field marker: the scarecrow of a farmer's field, or a plantation's field."),
        ("blockhut(school|library|university)", "Colony hut", "Education: children learn at the School, citizens study at the Library, and the University does the colony's research."),
        ("blockhut(hospital|graveyard|mysticalsite)", "Colony hut", "Colony service: the Hospital heals citizens, the Graveyard buries and can revive them, the Mystical Site raises happiness."),
        ("blockhut(cook|kitchen)", "Colony hut", "Food: citizens eat at the cook's building, and the Kitchen cooks for it."),
        ("blockhut", "Colony hut", "The hut block of a worker's building: place it, have the builder build it, and a citizen works there (farmer, miner, forester, fisher, herders, smelter, crafters such as sawmill, blacksmith, stonemason, mechanic, and so on)."),
        ("blockminecoloniesrack", S, "A rack: the storage block of colony buildings, which workers and couriers use. Holds more than a chest."),
        ("blockstash", S, "A stash: couriers collect whatever is put in it."),
        ("blockpostbox", "Colony", "Postbox: players ask the colony for items through it."),
        ("blockwaypoint", "Colony", "A waypoint that helps citizens find their way on long or awkward paths."),
        ("blockminecolonies(named)?grave", "Colony", "The grave a dead citizen leaves, until the undertaker buries or revives them."),
        ("blockconstructiontape", "Colony", "Tape the builder puts round a building site."),
        ("barrel_block", "Colony", "Compost barrel: the composter turns plant waste into compost in it."),
        ("composted_dirt", "Colony", "Soil the florist grows flowers on."),
        ("^compost$", "Colony", "A block of compost."),
        ("colony_banner|colony_wall_banner|colonysign", D, "A banner or sign carrying the colony's flag and name."),
        ("decorationcontroller", "Colony", "Marks a decoration schematic so the builder can upgrade it."),
        ("gate_iron|gate_wood", D, "A large gate (portcullis) for colony walls."),
        (r"(simple|medium|large)quarry", "Colony hut", "A quarry the quarrier (a miner) digs out, in three sizes."),
        ("farmland|floodedfarmland", "Colony", "Colony farmland for MineColonies' crops; flooded for rice."),
        ("supplycamp|supplychest", "Colony", "The Supply Camp or Supply Ship chest that starts a colony. One per player, and none in loot chests in this pack."),
        ("sceptergold|scepterpermission|sceptersteel|caliper", T, "Registered as a block by MineColonies but used as a tool item."),
        (".*", "Crop", "A MineColonies crop as it grows on colony farmland (bell pepper, cabbage, corn, rice, tomato and the rest): food ingredients for the colony's cooks."),
    ],
    "structurize": [
        ("blocksolidsubstitution", T, "Placeholder in a schematic: becomes whatever solid ground suits where it is built."),
        ("blockfluidsubstitution", T, "Placeholder in a schematic: becomes water or lava to suit the dimension."),
        ("blocktagsubstitution", T, "Placeholder in a schematic: stands for a tagged spot the building refers to."),
        ("blocksubstitution", T, "Placeholder in a schematic: leaves whatever block is already there."),
        ("multiblock", M, "The Structurize multi-piston block."),
    ],
    "domum_ornamentum": [
        ("architectscutter", M, "The Architect's Cutter: cuts every Domum Ornamentum block from one or two materials of your choice."),
        ("floating_carpet", D, "A carpet that needs no block under it."),
        (r"brick_extra|cobblestone_extra|cactus_extra|paper_extra|wheat_extra", D, "An extra building block in a dyed or natural texture (bricks, cobblestone, cactus, paper, thatch)."),
        (r"_bricks$|_stone_bricks$|dark_brick|light_brick", D, "Coloured bricks and stone bricks (beige, brown, cream, roan, sand), with stairs."),
        (r"shingle", D, "Roof shingles cut from any material: slopes, steep slopes, flat tops and slabs."),
        (r"vanilla_.*_compat|fancy_door|fancy_trapdoors|fancy_light|panel|post|blockpillar|blockypillar|squarepillar", D, "Doors, trapdoors, fences, walls, slabs, stairs, panels, posts, pillars and lights cut from any material at the Architect's Cutter."),
        (r"paperwall", D, "A paper wall (shoji) pane in a frame of any wood."),
        (r"barreldeco", D, "A decorative barrel, standing or on its side."),
        (r"timberframe|framed|plain|crossed|_light$|gated", D, "Timber frames: a frame of one material over a centre of another, in many patterns (plain, crossed, gated, framed and so on)."),
    ],
    "multipiston": [("multipistonblock", M, "A piston that moves a line of blocks a set distance in a set direction. Used in MineColonies gates and bridges.")],
    "mffs": [
        ("coercion_deriver", P, "Turns FE into Fortron, the energy force fields run on (400 FE for 1 Fortron)."),
        ("fortron_capacitor", P, "Stores Fortron and passes it to the machines in range."),
        ("projector", M, "Projects the force field, in the shape its modules give. In this pack: one per team, ten minutes on then ten recharging, and every hit costs it Fortron."),
        ("force_field", T, "A block of the field itself. Hits on it drain the projector; one that cannot pay is breached for two minutes."),
        ("interdiction_matrix", M, "Acts on those inside its zone who lack the right card: warns, blocks, confiscates or harms."),
        ("biometric_identifier", R, "Sets which players hold which rights over a force field system."),
    ],
    "apotheosis": [
        ("simple_reforging_table", M, "Rerolls the affixes on common to rare gear."),
        ("reforging_table", M, "Rerolls the affixes on gear of any rarity."),
        ("salvaging_table", M, "Breaks affixed gear down into materials. Our mod makes it automatable: pipes fill it and a computer or redstone runs it."),
        ("gem_cutting_table", M, "Upgrades a gem's purity."),
        ("augmenting_table", M, "Rerolls or upgrades a single affix on an item."),
        ("boss_spawner", W, "Caged Invader: a spawner in generated rooms that releases an Apotheosis boss."),
    ],
    "apothic_enchanting": [
        ("ender_library", S, "A library that holds enchantments to a higher level than the basic one."),
        ("library", S, "Stores enchanted books as a pool of enchantment levels, to take out as books again."),
        ("filtering_shelf", "Enchanting shelf", "A shelf that holds books of enchantments to keep out of the table's offers."),
        ("treasure_shelf", "Enchanting shelf", "A shelf that lets the enchanting table offer treasure enchantments."),
        ("geode_shelf", "Enchanting shelf", "A shelf that raises the table's rerolls."),
        ("sightshelf", "Enchanting shelf", "A shelf that adds clues: more of an offer's enchantments are shown before choosing."),
        (".*shelf", "Enchanting shelf", "A bookshelf with its own mix of the enchanting table's stats (eterna, quanta, arcana). Sets of them unlock higher enchanting levels; some are made by infusing at the table."),
        ("prismatic_altar", M, "Combines four enchanted items into one."),
    ],
    "mob_grinding_utils": [
        ("absorption_hopper", L, "Vacuums up items and experience orbs in an area and pushes them into inventories and tanks."),
        ("dark_oak_stone", D, "A joke block: stone made of dark oak."),
        ("delightful_dirt", W, "Rapidly spawns passive animals in the light."),
        ("dreadful_dirt", W, "Rapidly spawns monsters in the dark; burns in daylight."),
        ("dragon_muffler|wither_muffler", R, "Silences the boss's death sound nearby, and can hide its bar."),
        ("ender_inhibitor", R, "Stops endermen and others teleporting within eight blocks."),
        ("entity_conveyor", L, "A conveyor that carries mobs and items sideways."),
        ("entity_spawner", M, "Spawns a mob from an egg sample, fuelled by solid experience."),
        ("fan", L, "Pushes mobs the way it faces."),
        ("fluid_xp", "Fluid", "Liquid experience as it lies in the world. Our energized machines are paid in it."),
        ("jumbo_tank", S, "A larger experience and fluid tank."),
        ("tank_sink", S, "A tank that also draws experience from the player standing on it."),
        ("tank", S, "A fluid tank, mainly for liquid experience."),
        ("saw", M, "The Mob Masher: kills mobs on it as a player would, so they drop experience and rare loot."),
        ("spikes", M, "Iron spikes that kill mobs (not counted as player kills)."),
        ("solid_xp_block", D, "A bouncy block of solid experience."),
        ("tinted_glass", D, "Glass that lets no light through and stands up to withers."),
        ("xp_tap", L, "On the side of a tank, turns liquid experience back into orbs."),
        ("xpsolidifier", M, "Turns liquid experience into solid experience sweets."),
    ],
    "sophisticatedbackpacks": [("backpack", S, "A backpack placed in the world as a block (copper to netherite hold more). Our Backpack Manager works a linked one for a computer.")],
    "waystones": [
        ("waystone", "Teleport", "A waystone: once a player activates it they can travel to it from another waystone. Stone styles differ only in look."),
        ("sharestone", "Teleport", "A sharestone: travels to every other sharestone of its colour, with no activating."),
        ("portstone", "Teleport", "A one-way stone: travel from it to any activated waystone, but never to it."),
        ("warp_plate", "Teleport", "A plate that teleports whoever stands on it to the plate it is bound to."),
    ],
    "tombstone": [
        (r"^decorative_", D, "A decorative grave: engraved with a plaque, used for praying with an ankh, and sometimes haunted."),
        (r"marble", D, "Grave marble: an explosion-resistant decorative stone (and the ingredient of decorative graves), with slabs, stairs and walls."),
        ("thornveil", W, "A plant that blooms near graves; harvested for Essence of Undeath."),
        ("abandoned_grave", W, "An abandoned grave found in the world."),
        (".*", "Grave", "The grave left where a player dies, holding their items until they come back for them. The styles differ only in look."),
    ],
    "comforts": [
        ("hammock", "Sleep", "A hammock: sleep through the day to night. Hung between two Rope and Nails."),
        ("sleeping_bag", "Sleep", "A sleeping bag: sleep anywhere without changing your spawn point."),
        ("rope_and_nail", "Sleep", "Holds one end of a hammock."),
    ],
    "utilitarian": [
        ("angel_block", "Utility", "A block that can be placed in mid-air, to build out from."),
        ("trapped_soliciting_carpet", "Utility", "A wandering trader arrives on this carpet, and it kills him."),
        ("soliciting_carpet", "Utility", "A wandering trader arrives on this carpet instead of beside the player."),
        ("no_soliciting", "Utility", "A banner that stops wandering traders arriving nearby."),
        ("no_raider_block", "Utility", "Placed in a pillager outpost, stops raiders coming back to it."),
        ("cursed_grrass", W, "Grrass struck by lightning: spawns extra mobs."),
        ("grrass|drit", W, "Joke soils that hurt to stand on; grass grows on drit, and grrass must not be struck by lightning."),
        ("snad", W, "Sand that grows sugar cane and cactus much faster (soul snad for nether plants)."),
        ("fluid_hopper", L, "A hopper for fluids."),
        ("lapis_lamp", D, "A lamp that looks lit only to the player: no real light. Inverted is on without redstone."),
        ("redstone_lamp", D, "A redstone lamp that is on until powered."),
        ("redstone_clock", R, "Pulses redstone at a set rate."),
        ("sound_muffler", "Utility", "Mutes sounds within a radius."),
        ("tps_meter", R, "Gives a redstone signal by the dimension's ticks per second."),
        ("well_behaved_dropper", L, "A dropper that drops its items in a neat, predictable way."),
    ],
    "trashcans": [
        ("item_trash_can", "Utility", "Destroys every item put or piped into it, with an optional filter."),
        ("liquid_trash_can", "Utility", "Destroys every fluid piped into it."),
        ("energy_trash_can", "Utility", "Destroys the FE sent into it."),
        ("ultimate_trash_can", "Utility", "Destroys items, fluids and energy in one block."),
    ],
    "enhancedcelestials": [
        ("meteor", W, "Meteor rock, left where a meteor lands."),
        ("space_moss", W, "Moss found on meteors: block, carpet and grass."),
    ],
    "directorscamera": [("anchor", "Utility", "Cutscene Anchor: a camera recording is made relative to it, and it can start a cutscene when a player comes near.")],
}

RAIL_TIERS = [
    ("high_speed_electric_", "High speed electric track (fastest, and powers electric locomotives; needs a clear straight run). "),
    ("high_speed_", "High speed track (carts go much faster; derail and explode on a bad curve). "),
    ("abandoned_", "Abandoned track (cheap and overgrown, slow). "), ("strap_iron_", "Strap iron track (cheap, slow early track). "),
    ("reinforced_", "Reinforced track (faster than iron, blast resistant). "), ("electric_", "Electric track (carries charge for electric locomotives). "),
    ("iron_", "Standard iron track. "),
]

NOTES = [  # (pattern on the whole id, the pack's own rule about it)
    (r"^computercraft:(computer_normal|computer_advanced|turtle_)", "Counted against the team's limit of computers or turtles."),
    (r"^advancedperipherals:(geo_scanner|environment_detector)", "Counted against the team's limit; scans a minute are limited too."),
    (r"^hivecraft:energized_(enchanting_table|brewing_stand)", "One per team; only inside the team's colony or hive land."),
    (r"^hivecraft:team_chest", "Counted against the team's limit of team chests."),
    (r"^hivecraft:hivemind$", "One to a team. Confirmed with a right click, asked twice: from then it is its team's hive, and is not broken, blown up or moved; but in a deathmatch an enemy with a diamond pickaxe mines it down in two minutes."),
    (r"^apotheosis:gem_cutting_table$", "Removed from play (the host, 2026-12-13: no gem functionality): no recipe, hidden by hive_setup.js (point 26), and the mod refuses placing it and deletes the item (world/RemovedBlocks)."),
    (r"^apotheosis:salvaging_table$", "Kept: turns unwanted gear into its material (a golden helmet into 1 to 3 gold ingots). Its recipe takes flint where it took gem dust (hive_setup.js, point 26)."),
    (r"^tombstone:thornveil$", "Removed from play (the host, 2026-12-13): the mod refuses placing it and deletes the item. Tombstone may still grow one by a grave."),
    (r"^tombstone:abandoned_grave$", "A player's own grave once it has stood long enough: the block is Tombstone's to place; its item is deleted (world/RemovedBlocks)."),
    (r"^tombstone:(\w*marble\w*|decorative_\w+)$", "Removed from play (the host, 2026-12-13): no recipe, hidden by hive_setup.js (point 25), and the mod refuses placing it and deletes the item (world/RemovedBlocks)."),
    (r"^apotheosis:(reforging_table|simple_reforging_table|augmenting_table)$|^apothic_enchanting:(ender_)?library$", "Removed from play (decided 2026-12-11): no recipe, hidden by hive_setup.js (point 25), and the mod refuses placing it and deletes the item (world/RemovedBlocks)."),
    (r"^hivecraft:waystone_fragment$", "Left where a thinned village waystone stood, and dropped (2) by a wild waystone mined with a diamond pickaxe. Three make a waystone, by hand only, and nothing else does."),
    (r"^computercraft:(computer_normal|computer_advanced|turtle_)|^refinedstorage:(\w+_)?controller$", "Waits for a founded hive: not placed until the team's HiveMind is confirmed (hive/HiveGate)."),
    (r"^waystones:(\w+_)?(sharestone|portstone)$|^waystones:warp_plate$", "Removed from play (decided 2026-12-10: every teleport starts at a block a player walked to): no recipe, hidden by hive_setup.js (point 24), and the mod refuses placing it and deletes the item (world/RemovedBlocks)."),
    (r"^waystones:mossy_waystone$", "The wild stone: every waystone the world generates, in the overworld only. A diamond pickaxe and 30 seconds for 2 Waystone Fragments; silk touch takes it whole, as a new stone (compat/WaystoneRules)."),
    (r"^waystones:waystone$", "A team's own stone: made of 3 Waystone Fragments, by hand only. A village's is made mossy or thinned to a fragment as its chunk generates."),
    (r"^waystones:(sandy|blackstone|deepslate|end_stone)_waystone$", "No recipe and hidden (hive_setup.js, point 24), and never generated: two looks only, the wild one and a team's own."),
    (r"^mffs:projector", "One per team."),
    (r"^(toms_peripherals:redstone_port|cccbridge:redrouter_block|advancedperipherals:nbt_storage)", "Removed from play by hive_setup.js."),
    (r"^refinedstorage\w*:\w*creative_", "Removed from play: hidden by hive_setup.js, and the mod refuses placing it and deletes the item (world/RemovedBlocks)."),
    (r"^refinedstorage:.*fluid_storage_block", "Removed from play by hive_setup.js."),
    (r"^mekanism:creative_(bin|chemical_tank|energy_cube|fluid_tank)$", "Removed from play: hidden by hive_setup.js (point 17), and the mod refuses placing it and deletes the item (world/RemovedBlocks)."),
    (r"^create:creative_(motor|crate|fluid_tank)$", "Removed from play: hidden by hive_setup.js (point 17), and the mod refuses placing it and deletes the item (world/RemovedBlocks)."),
    (r":creative_|^mekanism:creative|_creative_controller", "Creative only: hidden, and no recipe makes it (hive_setup.js, point 17). The mod does not take it out."),
    (r"^refinedstorage:(\w+_)?(autocrafting_monitor|wireless_transmitter)$", "Removed from play: no recipe, hidden by hive_setup.js (point 22), and the mod refuses placing it and deletes the item (world/RemovedBlocks)."),
    (r"^mekanism:qio_", "Removed from play: no recipe, hidden by hive_setup.js (point 21), and the mod refuses placing it and deletes the item (world/RemovedBlocks)."),
    (r"^advancedperipherals:me_bridge$", "Removed from play: hidden by hive_setup.js (point 23), and the mod refuses placing it and deletes the item (world/RemovedBlocks)."),
    (r"^computercraft:(computer_command|lectern)$", "Removed from play by the mod (world/RemovedBlocks: not placed, and the item deleted) and hidden by hive_setup.js."),
    (r"^mekanism:(deepslate_)?osmium_ore", "Needs an iron pickaxe (hive_setup.js, point 20)."),
    (r"^mekanism:cardboard_box$", "Refuses the blocks hive_cardboard_box.js lists: ours (but the crates and the glass), force field machines, colony huts and racks, graves, waystones, the computers, turtles and scanners a team is limited in, and boss and trial spawners."),
]


REMOVED = "Removed from play"


def removed(note: str) -> bool:
    """Whether a block's NOTES rule takes it out of play: it goes on the Removed sheet, not on Blocks."""
    return note.startswith(REMOVED)


def how_removed(note: str) -> str:
    """The note without its "Removed from play" opening: "by the mod ...", "hidden by hive_setup.js ..."."""
    rest = note[len(REMOVED):].lstrip(": ")
    return rest[:1].upper() + rest[1:]


def describe(mod: str, path: str) -> tuple[str, str]:
    bare = re.sub(rf"^{COLOUR}_|_{COLOUR}$|_{COLOUR}(?=_)", "", path)
    for pattern, kind, text in RULES.get(mod, []):
        if re.search(pattern, bare) or re.search(pattern, path):
            if "{tier}" in text:
                tier = next((words for prefix, words in RAIL_TIERS if path.startswith(prefix)), "")
                text = text.replace("{tier}", tier)
            return kind, text
    return "?", "?"


def main(dump: str, out: str) -> None:
    data = json.load(open(dump, encoding="utf8"))
    names = {}
    for item in data["items"]:
        if item.get("block"):
            names.setdefault(item["block"], item["name"])
    fluids = {fluid["id"]: fluid["name"] for fluid in data["fluids"]}
    known = {mod for mod, _, _ in MODS}
    rows, unknown = [], []
    for block in data["blocks"]:
        mod, path = block["id"].split(":", 1)
        if mod == "minecraft":
            continue
        if mod not in known:
            unknown.append(block["id"])
            continue
        held = block["id"] in names
        name = names.get(block["id"]) or NAMES.get(block["id"]) or fluids.get(block["id"]) or path.replace("_", " ").title()
        kind, text = (FLUID if block["id"] in fluids and not held and mod.startswith("mekanism") else describe(mod, path))
        if kind == "?":
            unknown.append(block["id"])
        note = next((words for pattern, words in NOTES if re.search(pattern, block["id"])), "")
        rows.append((mod, name, block["id"], kind, text, "Yes" if held else "No", note, "creative" in path))
    order = {mod: at for at, (mod, _, _) in enumerate(MODS)}
    rows.sort(key=lambda row: (order[row[0]], row[3], row[1], row[2]))
    title = {mod: name for mod, name, _ in MODS}
    in_play = [row for row in rows if not removed(row[6])]
    taken_out = [row for row in rows if removed(row[6])]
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

    mods = sheet("Mods", [("Mod", 36), ("Mod id", 34), ("Version", 18), ("Blocks", 9), ("Removed", 10), ("What it is", 100)], first=True)
    for mod, name, what in MODS:
        if counts[mod] or gone[mod]:
            mods.append([name, mod, data["mods"].get(mod, ""), counts[mod], gone[mod], what])
    mods.append(["Total", "", "", len(in_play), len(taken_out), f"From the game's registry as dumped {data['at'][:10]} (Minecraft {data['minecraft']}). Mods of the pack not listed add no blocks. Removed blocks are on the Removed sheet, not on Blocks."])
    for cell in mods[mods.max_row]:
        cell.font = Font(bold=True)

    def fill_in(page, chosen, last_columns):
        shade, last = False, None
        for row in chosen:
            page.append([title[row[0]], *row[1:6], *last_columns(row)])
            if row[0] != last:
                shade, last = not shade, row[0]
            for cell in page[page.max_row]:
                cell.alignment = Alignment(vertical="top", wrap_text=cell.column in (5, 7))
                if shade:
                    cell.fill = band
        page.auto_filter.ref = page.dimensions

    common = [("Mod", 26), ("Block", 38), ("Id", 50), ("Type", 20), ("What it is, and what it is used for", 110), ("Has an item", 11)]
    blocks = sheet("Blocks", common + [("In this pack", 52), ("Creative", 10)])
    fill_in(blocks, in_play, lambda row: [row[6], row[7]])
    gone_sheet = sheet("Removed", common + [("How it is taken out", 60), ("Creative", 10)])
    fill_in(gone_sheet, taken_out, lambda row: [how_removed(row[6]), row[7]])
    book.save(out)

    print(f"{len(in_play)} blocks in play and {len(taken_out)} removed, of {len(counts | gone)} mods, written to {out}")
    if unknown:
        print(f"{len(unknown)} with no description, or of a mod not listed here:")
        for one in unknown:
            print("  " + one)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
