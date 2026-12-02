---
title: Mod changes
order: 30
category: Wiki pages (temp)
---

# Mod changes

HiveCraft is Minecraft 1.21.1 with about a hundred mods, and it changes how some of them behave. This page
lists what is installed and every change a player may trip over: recipes that differ, items that are gone,
and rules the mods do not have on their own.

> HiveCraft is being rebuilt, so not everything here is in the game yet. Each table has a **Now** column:
> **In** means the pack already does it, **To come** means it waits for HiveCraft's own mod to be rebuilt.

## The short version

- Rails can be made from iron again.
- Computers and turtles run on batteries.
- A ComputerCraft network cannot move items or fluids. Computers look; pipes and Refined Storage carry.
- Creative-only items are gone.
- Refined Storage has no fluid storage disks or blocks.
- Tin, lead and zinc each come from one ore, and each metal is one item, whichever mod made it.
- Monsters get harder as your colony grows, not as days pass.
- Force fields can be beaten down: every hit costs their owner power.

## Installed mods

The mods you will play with. Libraries and behind-the-scenes fixes are left out.

| Kind | Mods |
| --- | --- |
| Machines and power | Mekanism, Mekanism Generators, Create |
| Defence | Modular Force Field System |
| Storage | Refined Storage (with its Mekanism, Curios and JEI add-ons and Quartz Arsenal), Sophisticated Backpacks, Trash Cans |
| Computers | CC: Tweaked, Advanced Peripherals, CC: Battery, Tom's Peripherals, CC:C Bridge |
| Colony | MineColonies (with Structurize, Domum Ornamentum and Multi-Piston), Custom Raids for MineColonies, Towntalk |
| Rails | Railcraft Reborn |
| Enchanting and loot | Apotheosis, Apothic Enchanting, Apothic Spawners, Mob Grinding Utils |
| Monsters and nights | Improved Mobs, Enhanced Celestials |
| World | Towns and Towers, ChoiceTheorem's Overhauled Village, Villages and Pillages, Underground Villages, Repurposed Structures |
| Travel and death | Waystones, Nature's Compass, Corail Tombstone, Comforts |
| Handy | JEI, Jade, AppleSkin, FTB Ultimine, FTB Chunks and Teams, Inventory Tweaks, Mouse Tweaks, Crafting Tweaks, Controlling, Utilitarian, Just Zoom, Patchouli |
| Speed and looks | Sodium, Iris, Lithium, ModernFix, FerriteCore, Entity Culling, More Culling, ImmediatelyFast, Dynamic FPS, Clumps |

## Recipes

| Change | Detail | Now |
| --- | --- | --- |
| Rails from iron | 6 iron ingots around a stick make 16 rails. Railcraft takes this recipe away; HiveCraft puts it back. | In |
| Rails from osmium | Mekanism's recipe is kept: 6 osmium ingots around a stick make 24 rails. | In |
| Bronze needs a machine | Railcraft's crafting-table bronze (1 tin and 3 copper) is gone. Make bronze in Mekanism's Metallurgic Infuser. | In |
| Brass needs a machine | Railcraft's crafting-table brass (1 zinc and 3 copper) is gone. Make brass with Create. | In |
| One ore per metal | Railcraft's tin, lead and zinc ores do not generate. Tin and lead come from Mekanism's ores, zinc from Create's. | In |
| Force field machines need Mekanism steel | Modular Force Field System's own steel (iron and coal on a crafting table, then smelted) is gone. Its machines are built from Mekanism's steel. | In |
| One item per metal | Steel, bronze and the coal, charcoal, obsidian and sulfur dusts are always Mekanism's. Brass and the iron, copper, gold and brass sheets are always Create's. Railcraft's machines give those instead of its own copies, so storage never holds two kinds of the same thing. | In |

## Items taken out

Items here cannot be crafted and do not show in JEI.

| Gone | Why | Now |
| --- | --- | --- |
| Every creative-only item: Modular Force Field System's Infinite Power Card; Create's Creative Motor, Creative Crate, Creative Fluid Tank, Creative Blaze Cake and Creative Worldshaper; Mekanism's Creative Energy Cube, Bin, Fluid Tank and Chemical Tank; Railcraft's Creative Locomotive; Refined Storage's Creative Controller, storage disks and blocks, grids and Range Upgrade. | They give endless power, items or fluid. HiveCraft is survival only. | In, as hidden. Removed for good: to come |
| Refined Storage fluid storage: the 64B, 256B, 1024B and 4096B Fluid Storage Parts, Disks and Blocks. | Fluids are kept in tanks. Refined Storage can still move fluids and can still see a tank through an External Storage. | In, as uncraftable and hidden. Removed for good: to come |
| Tom's Peripherals' Redstone Port and CC:C Bridge's RedRouter. | Redstone is done one way: the Redstone Relay and a computer's own sides. | In |
| Railcraft's tin, lead and zinc ores, raw metals, ingots, nuggets and blocks. | See "One ore per metal" above. | In |
| Modular Force Field System's Steel Compound and Steel Ingot. | Steel is Mekanism's. | In |

## Computers and turtles

| Change | Detail | Now |
| --- | --- | --- |
| Batteries | A computer or turtle needs a charged CC: Battery battery to run. When the battery is flat it switches off. A Turtle Dock charges the turtle standing on it. | In |
| Nothing moves through a network | `pushItems`, `pullItems`, `pushFluid` and `pullFluid` are switched off. A computer on a wired network can still list what an inventory or tank holds. | In |
| Advanced Peripherals moves things one block only | Its RS Bridge and Inventory Manager can move items to the block touching one of their sides, or to their player, and never to something further along the network. | To come |
| Disk space | A normal computer or turtle has 500,000 bytes, an advanced one 1,000,000. | To come |
| Flat turtles wake up | A turtle that ran flat on a Turtle Dock switches itself back on once the dock has charged it. | To come |
| Sleeping | A computer can ask to be switched on again after a number of seconds, then shut down, so it uses no battery while it has nothing to do. | To come |

## Force fields

Force fields come from Modular Force Field System. A **Coercion Deriver** turns power into Fortron, a
**Fortron Capacitor** stores and shares it, and a **Projector** spends it to hold a field. The mod's own
guide book explains how to build one: craft it from a book and an iron ingot.

> None of this has been played yet, only tested on a test server. The numbers are first values and may change.

| Change | Detail | Now |
| --- | --- | --- |
| Fields are expensive | 400 FE makes 1 Fortron. A small field costs 5 Fortron a tick, a large one with many modules hundreds, so thousands to tens of thousands of FE every tick. | In |
| Fields can be hit | A field block still cannot be broken, but hitting it costs the projector Fortron: 1,000 for each point of damage. A sword hit of 7 costs 7,000 Fortron, which is 2.8 million FE. Hit as your swing recharges: fast clicking does a fifth of the damage. | In |
| Arrows and explosions count | An arrow costs its damage, like a hit. An explosion near a field costs 10,000 Fortron for each point of its power: 30,000 for a creeper, 40,000 for TNT. | In |
| Monsters hit fields | A monster that is after someone behind a field walks up to it and hits it once a second. A creeper blows up against it. Spiders climb onto the field and seldom hit it. Whether MineColonies raiders and guards do too is still to be checked. | In |
| A beaten field falls | A projector that cannot pay for a hit is emptied and switches off, and its field drops. It stays off for 2 minutes: nothing switches it back on sooner. A projector holds 500,000 Fortron, more with capacity modules. | In |
| No field runs for ever | A projector can be switched on for 10 minutes. Time switched off gives the time back, all of it in 10 minutes. Switch it off early and you can switch it on again at once, for what is left. Use it all and it stays off until it has recharged in full. | In |
| One projector per team | A team can have one projector placed. A player in no team counts alone. Only a player can place one, not a turtle. | In |
| Computers work the machines | A computer beside a projector, capacitor or deriver, or a wired modem on one, can read and switch it. See below. | In |
| Monsters cannot dig up the machines | Projectors and the other force field machines are protected like other machines. | In |
| No guide book on joining | The force field guide book is not put in a new player's inventory. | In |

What a computer can call on a force field machine:

| Method | On | What you get |
| --- | --- | --- |
| `isActive()` | all three machines | Whether it is running. A projector that is recharging or was beaten down is not. |
| `setActive(true)` or `setActive(false)` | all three machines | Switches it on or off. A redstone signal keeps a machine on whatever you set. Neither switches on a projector that is recharging or was beaten down. |
| `getFortron()` and `getFortronCapacity()` | all three machines | The Fortron it holds, and the most it can hold. |
| `getFrequency()` | all three machines | The frequency it shares Fortron on. |
| `getFortronCost()` | projector and capacitor | The Fortron it uses each tick while running. |
| `getFieldSize()` | projector | How many blocks its field is made of. |
| `getRunTime()` | projector | How many seconds the field lasts on the Fortron the projector holds now, with nothing coming in and nobody hitting it. |
| `getRunTimeLeft()` | projector | How many seconds it can still be switched on before it has to recharge. 0 while it recharges. |
| `getLockTime()` | projector | How many seconds until it can be switched on again, after running out or being beaten down. 0 when it can be now. |

The machines are named `mffs:projector`, `mffs:fortron_capacitor` and `mffs:coercion_deriver` on a network.

## HiveCraft's own blocks and items

None of these are in the game until HiveCraft's mod is rebuilt.

| Thing | What it is | Now |
| --- | --- | --- |
| Small Crate | A wooden box with 4 slots (2 by 2), for where a barrel would hoard too much. Two wooden trapdoors over a 2 by 2 of planks. | To come |
| Medium Crate | The same with 9 slots (3 by 3). Three wooden trapdoors over a 3 by 2 of planks. | To come |
| Advanced Silk Mining Turtle | A new advanced turtle and a silk touch diamond pickaxe. What it digs drops as silk touch drops it. The pickaxe cannot be taken off. | To come |
| Advanced Recharging Turtle | A new advanced turtle, a weak automata core and a diamond battery. It swaps the batteries of other computers and turtles. | To come |
| Energized Anvil, Enchanting Table and Brewing Stand | Repair, rename, enchant and brew by computer, paid for in power and liquid experience (the brewing stand: power and blaze powder). | To come |
| Backpack Link and Backpack Manager | Lets a computer put items into and take items out of a player's linked backpack. | To come |
| Colony Bridge | Lets a computer change things in a MineColonies colony: hire and fire, hut settings, build orders. | To come |
| Reinforced Glass | Glass in a steel frame that no explosion breaks, the wither and the dragon included. | To come |
| Salvaging table | Apotheosis' table keeps its grid, so pipes can fill it and a computer or redstone signal can run it. | To come |

Crates reach pipes and turtles from every side, and a comparator reads how full they are. There is no
single-slot crate and no crate called plain "Crate": the 4-slot one is the Small Crate.

## Monsters

| Change | Detail | Now |
| --- | --- | --- |
| Difficulty follows your colony | Improved Mobs' difficulty stays at nothing until a colony is founded. Each town hall level then sets a band, and the difficulty creeps up inside it day by day. | In |
| No late-game drops | Monsters may wear netherite, but never drop it, nor Create's netherite backtank or Mekanism's scuba gear. Diamond gear drops a fifth as often as it otherwise would. | In |
| Tamer Improved Mobs | Monsters do not steal from chests, ride flying or water mounts, or carry enchanted gear. Neutral mobs stay neutral. | In |
| Protected blocks | Monsters cannot break computers, machines, rails, storage or colony blocks. | In |
| Hunted colonists | Zombies, skeletons and pillagers go after MineColonies citizens. | In |

## The world

| Change | Detail | Now |
| --- | --- | --- |
| Quiet lunar events | Enhanced Celestials' blood moons and the rest still happen, without the chat announcements. | In |
| No snow piling up | Snow stays one layer deep. | In |
| Stacked carts | Railcraft blows up a pile of minecarts. The pile has to reach 100 carts before it does, not 24. | In |
| One colony each | A player can found one colony and use one supply ship or camp. Supply ships and camps are not found in loot chests. | In |
| Spawners | A spawner can be made to run with no player nearby, for a nether star. This is Apothic Spawners' own rule, left as it is. | In |
| No coordinates | Nobody sees real coordinates. F3 leaves out your position, JourneyMap's full map shows "Unknown Location" for you and the biome and block under the mouse, and the location line beside its minimap is empty. | In |
| One map | The map is JourneyMap's, on J. FTB Chunks stays for claiming chunks and keeping them loaded; its map, minimap and waypoints are off. | In |
| No waypoints yet | JourneyMap's waypoints are off altogether: none can be set, seen or shared, dying leaves no death point, and a right click on the map offers neither a waypoint nor Chat Position. HiveCraft's own waypoints are to come. | In |
| Mobs on the map from further off | JourneyMap shows mobs from 50% further away than its settings say: 96 blocks across and 24 up and down unless you changed them. | In |
| No NBT Storage | Advanced Peripherals' NBT Storage block cannot be crafted, is hidden from JEI, and is no longer a peripheral: a computer cannot read or write one. | In |
| No guide book on joining | Advanced Peripherals no longer puts its book in a new player's inventory. | In |
| Always multiplayer | A world is open to other players from the moment its host is in it, on the port chosen at setup. | In |
| Counters | Top left of the screen: the time left to found a hive, while there is any, and the monsters' difficulty once it has risen above 0. | In |
