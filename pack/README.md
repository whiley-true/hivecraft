# pack

The modpack side of HiveCraft: what ships with the pack besides the mod jars, and the lists that say
which jars and which settings those are. The one jar of our own is `hivecraft-<version>.jar`, built
from `mod/` in this repo (see `mod/README.md`): no transfers through a ComputerCraft network, disk space by
computer kind, the silk mining turtle, the recharging turtle, wake timers for sleeping computers, flat turtles switched on again by the dock that charges them, a salvaging table that pipes and computers can work, the Energized Anvil, Energized Enchanting Table and Energized Brewing Stand (repair, rename, enchant and brew by computer, on FE and liquid experience), the Backpack Manager with its Backpack Link upgrade, the Colony Bridge, the crates (four- and nine-slot wooden boxes) and
the status file the app reads. No Hive Mind.

```
kubejs/server_scripts/hive_setup.js     the main KubeJS script: game-data dump, Enhanced Celestials
                                        announcements off, game rules, the pack's
                                        recipes (Apothic Spawners' own are untouched: a spawner runs with no player
                                        nearby for a nether star), the redstone peripherals taken out of play, creative items,
                                        Refined Storage fluid storage, its wireless grids and autocrafting monitors, and Mekanism's QIO uncraftable and hidden, the CC item-moving
                                        check, the no-late-game-drops filter on monster deaths (diamond gear gets through rarely), the colony-driven
                                        difficulty (Improved Mobs' value set from the town hall level once a minute). The Chunky pregeneration it
                                        used to start is the mod's now
kubejs/server_scripts/hive_chunk_analysis.js   the block tag `hivecraft:chunk_analysis` (ores, spawners, ancient city blocks, bedrock)
                                        an analysing turtle hands to its Geo Scanner (tempTurtle/analyse)
kubejs/server_scripts/hive_cardboard_box.js    what Mekanism's Cardboard Box may not pick up: a blacklist (block ids, or `@mod`
                                        for all of a mod's blocks) and a whitelist of exceptions, put on Mekanism's block tag
                                        `mekanism:cardboard_blacklist`. The box moves a block with no break or place event, so
                                        without it a boxed block passed the team limits and the home-only rule: ours (but the
                                        crates and the glass), the force field machines, colony huts, graves, waystones, the
                                        counted computers, turtles and scanners, and boss and trial spawners are refused
kubejs/assets/journeymap/lang/          replaces JourneyMap's "map saved" chat line, which printed the save path
config/improvedmobs/common.toml         the pack's Improved Mobs config (no steal, fly, guardian mounts,
                                        neutral aggression or enchanting; block-break protection for the
                                        hive, colony, rails and storage mods, and the force field machines)
config/improvedmobs/client.toml         Improved Mobs' own difficulty display off: the mod draws the counter, and only
                                        once a colony exists
config/improvedmobs/equipment.json      the agreed mob gear table (proposed_equipment.json without its notes)
config/computercraft-server.toml        CC: Tweaked server config with pushItems/pullItems/pushFluid/pullFluid
                                        disabled: computers look, Refined Storage and Mekanism carry. The
                                        wT: HiveCraft mod closes the same door in Advanced Peripherals: its
                                        transfers reach a side of the block or the player, never a
                                        peripheral on the network
config/hivecraft-common.toml            written by the mod at first launch, not shipped: disk space for
                                        normal (500000 bytes) and advanced (1000000) computers, and what the
                                        energized anvil and table charge (fe_per_level 1000, xp_mb_per_point 20) and
                                        the energized brewing stand (fe_per_brew 2000, besides its blaze powder)
config/advancedperipherals/world.toml   givePlayerBookOnJoin = false: no Advanced Peripherals book in a new player's
                                        inventory; the rest as the instance has it
config/advancedperipherals/peripherals.toml  enableNBTStorage = false: the NBT Storage block is no peripheral (its
                                        recipe is removed and the item hidden by hive_setup.js); and the two
                                        settings the instance already had, allowSaddleTurtleCapturePlayer = false
                                        and chatBoxPreventRunCommand = true; playerDetMaxRange = 256, so a player
                                        detector reaches 256 blocks and not across dimensions (that needs -1)
config/mffs-common.toml                 giveGuidebookOnFirstJoin = false: no Modular Force Field System book in a new
                                        player's inventory. The rest, its energy costs included, is left as the
                                        mod has it and written by the game at first launch
config/naturescompass-common.toml       allowTeleport = false: Nature's Compass moves nobody to the biome it found,
                                        operator or not; the rest as the mod writes it
config/minecolonies-common.toml         generatesupplyloot = false: no supply ships or camps in loot chests
config/waystones-common.toml            teleporting, 2026-12-10: every generated stone mossy, in the overworld only, 40
                                        chunks apart; a warp costs 1 level per 80 blocks up to 60, none crosses
                                        dimensions, no cooldowns
config/tombstone-server.toml            the tablets of Recall, Home, Assistance and Cupidity and the lost tablet off, and
                                        since 2026-12-13 all of its magic: every switch but the grave key's
config/minecolonies-server.toml         as the dev instance has it; allowinfinitecolonies = false is what limits a
                                        player to one colony (and one supply ship or camp)
config/mccustomraids-common.toml        Custom Raids on MineColonies' raid timing, 1.5x difficulty
config/mccustomraids-raids.json         starter raid set: shamble, crawl, volley, patrol, sappers, horde, unlocked by
                                        colony raid level 1 / 3 / 6 / 10 / 15 / 25, night only. A draft to tune
config/improvedmobs/equipment-notes.md  the rules behind equipment.json and every cut from the generated table
config_list.xlsx                        Mods (jars, installed and latest versions, sides, host vs joiner),
                                        SP Config / MP Config (every setting the pack sets on purpose, and why)
removed_advancements.xlsx               every advancement the mod takes out of the game (2.73.0: all that have anything to
                                        show), by mod and by the tab it was on, with what it said; and which of them
                                        had been earned in the dev world
mod_blocks.xlsx                         every block the pack's mods add (1,714 of 26 mods on 2026-12-09), by mod: its name,
                                        id, type, what it is used for, and what this pack does to it. Blocks holds those
                                        in play (1,640), Removed those the pack takes out of play (74) and how; both mark
                                        creative-only blocks in a Creative column; a Mods sheet counts both by mod
tools/blocks.py                         writes mod_blocks.xlsx from the game-data dump; run it again when a jar changes and
                                        the world has loaded once: python tools/blocks.py
                                        <instance>/minecraft/local/hive-game-data.json mod_blocks.xlsx
mod_items.xlsx                          every item the pack's mods add that is not a block's own item (845 of 25 mods on
                                        2026-12-09), by mod: its name, id, type, what it is used for, its stack size, whether a
                                        recipe in the dump makes it, and what this pack does to it. Items holds those in play
                                        (816), Removed those the pack takes out of play (29) and how; both mark creative-only
                                        items in a Creative column; a Mods sheet counts both by mod
tools/items.py                          writes mod_items.xlsx from the game-data dump; run it again when a jar changes and
                                        the world has loaded once: python tools/items.py
                                        <instance>/minecraft/local/hive-game-data.json mod_items.xlsx
unlock_gates.xlsx                       when a team may have what, a family of blocks and items at a time (43 families on
                                        2026-12-10): Free, behind a founded hive, behind a module, out, or to decide. Gates
                                        holds each family's rule, how it is or will be enforced, whether it is decided and
                                        built, and the ways round still to check; Covered every block and item a family
                                        names; Summary the counts. What no family names is Free
module_unlocks.xlsx                     the working list for redoing the modules: every module in the game or proposed,
                                        what each is marked to unlock, what in the pack could be an unlock, and the
                                        synergies and upgrades. Written by tools/modules.py (python tools/modules.py
                                        module_unlocks.xlsx); the tables are in the script
tools/gates.py                          writes unlock_gates.xlsx from the rules written in it (GATES) and the ids in the two
                                        lists above; run it after blocks.py and items.py, and after a rule changes:
                                        python tools/gates.py mod_blocks.xlsx mod_items.xlsx unlock_gates.xlsx
tools/advancements.py                   writes removed_advancements.xlsx from the game's jar and a mods folder; run it
                                        again when a jar changes: python tools/advancements.py <instance>/minecraft/mods
                                        <minecraft-client.jar> removed_advancements.xlsx
tools/depcheck.py                       offline check of every jar's declared dependency ranges (jar-in-jar
                                        included) against what is in a mods folder; run it before a launch:
                                        python -I tools/depcheck.py <instance>/minecraft/mods
```

Install: copy `kubejs/` and `config/` over the instance's `minecraft/` folder (delete KubeJS's example
`client_scripts/main.js` and `startup_scripts/main.js` if they are there, or leave them, they only print), put
`hivecraft-<version>.jar` (built in `mod/` with `gradlew build`) in `mods/`, start the world, run
`/hivesetup` once as an operator. It reports every step in chat and writes `local/hive-game-data.json`
for the API. Everything `/hivesetup` does also runs on every world load, so a world created with the
script already in place needs no command; `/hivedump` no longer exists.

What `/hivesetup` removes, and why, is in the header of `hive_setup.js`.

Difficulty: nothing until a colony is founded, then a band per town hall level (1: 0-15, 2: 15-30, 3: 30-45,
4: 45-60, 5: 60-80) that drifts up half a point per colony day and jumps to the next floor on an upgrade.
`HIVE_DIFFICULTY` at the top of section 3d holds the numbers. Improved Mobs' own clock is off in the shipped
config, so without the script the difficulty stays where it was last set.
Until 2026-12-02 the script asked Improved Mobs for its difficulty by level, which Improved Mobs 1.16.0 does not
take (it keeps it by server), so nothing was ever set, on a PC or a server, and the log said "NOT applied" once
a minute. It now asks by server; a failure is logged when it starts and when it changes, not every minute.
Seen on a trial server: the read works. A change of difficulty, which needs a colony, has not been seen.

The game-data dump is not kept here: the game writes `<instance>/minecraft/local/hive-game-data.json` on every
world load and the API imports it from there.

## The HiveCraft instance

The one instance to play: `HiveCraft` in Prism, made 2026-11-11 as a copy of `HiveCraft - Base` without its
world, JourneyMap data, waypoints, backups, logs or world files under `local/`, with the old `hivecraft`
0.6.0 jar replaced by the slim 1.2.0 one and this folder's `kubejs/` and `config/` laid over it. NeoForge
21.1.265, CC: Tweaked 1.121.0, Advanced Peripherals 0.8.2a, 99 jars; `tools/depcheck.py` reports no dependency problems. `HiveCraft - Base` and
`HiveCraft - Base - Backup` (the mod-era instances, with the day-30 test world) were left as they were.

Since 2026-11-18 the instance holds `hivecraft` 1.4.1 (the crates, and the upgrade slot fix) and Trash Cans 1.1.2 with SuperMartijn642's
Core Lib and Config Lib: 101 jars, `tools/depcheck.py` still clean. `config_list.xlsx` lists them.
Since 2026-11-19 it holds `hivecraft` 1.7.1 (the recharging turtle; both of our turtles advanced only, without
the ponder prompt, their upgrade locked in the turtle's screen; wake timers, so a turtle with no work switches
itself off and is switched on again later; the Backpack Manager and the Backpack Link); still 101 jars.
Since 2026-11-21 it holds `hivecraft` 1.8.0 (the AR Controller, a place holder; a peripheral casing in the
Backpack Manager's recipe where the chest was); still 101 jars.
Since 2026-11-22 it holds `hivecraft` 1.9.0 (the small crate, a single slot; the inventories file's player vitals,
item details and backpack link marks); still 101 jars, `tools/depcheck.py` clean.
Since 2026-11-24 it holds `hivecraft` 1.15.0 (a turtle that ran flat on a Turtle Dock is switched on again once the dock
has charged it; Apotheosis' salvaging table keeps its grid, so pipes fill it with what can be salvaged, a computer
behind a wired modem calls `salvageGrid()`, a redstone pulse salvages once and a signal left on salvages every
second, and pipes take the output; the Energized Anvil and Energized Enchanting Table, which repair, rename, apply
books and enchant for a computer, paid in FE and liquid experience); still 101 jars.
Since 2026-11-25 it holds `hivecraft` 1.16.0 (the Energized Brewing Stand: three bottles on the left, an ingredient on
top, blaze powder at the back, three outputs on the right, and a computer's `brew()` brews every bottle the ingredient
does something to, for FE and blaze powder, one powder for twenty brews); still 101 jars.
Since 2026-11-25 it holds `hivecraft` 1.17.0 (the inventories file carries every stack's NBT data, each backpack
upgrade's settings and the player's experience bar and points; backpack upgrade settings the app asks for in
`local/hive-backpack-settings.json` are set on the upgrade in the game and reported back); still 101 jars.
Since 2026-11-28 it holds `hivecraft` 1.18.0 (reinforced glass: a clear block in a steel frame with the blast
resistance of bedrock, which a wither and the dragon leave standing too); still 101 jars.
Since 2026-11-28 it holds `hivecraft` 1.19.0 (the icon export draws every mob as well as every item, for the app's
pictures of what a player killed); still 101 jars.

Since 2026-12-05 a pocket computer takes a diamond battery (CC: Battery, any charge): `hive_setup.js` removes
CC: Tweaked's two recipes and adds `hive:pocket_computer_normal` and `hive:pocket_computer_advanced`, the same
shapes with the battery in place of the top middle stone or gold ingot. CC: Tweaked's upgrade of a pocket
computer to an advanced one is kept. The mod holds each player to one pocket computer (mod/README.md), and
a pocket computer needs no power, so the recipe is where it costs. Not loaded in a game yet: `/hivesetup`
reports both recipes once it has been.

Since 2026-12-06 osmium needs an iron pickaxe: `hive_setup.js` (header point 20) moves Mekanism's osmium ore
and deepslate osmium ore from `minecraft:needs_stone_tool` to `minecraft:needs_iron_tool`. A stone pickaxe
breaks the ore and drops nothing. It is a tag, so ore in a world already generated follows it after a restart
or `/reload`, and osmium already mined is untouched. Not loaded in a game yet: the log line
`[hive] tools: 2 ores need an iron pickaxe` says it applied.

Recipes the mod adds (they are in its jar, not in `hive_setup.js`): the small crate (2×2 slots), two wooden
trapdoors over a 2×2 of planks; reinforced glass, four steel ingots at the corners and five glass panes in a plus,
making four (any `c:ingots/steel`, which is Mekanism's); the crate (3×3 slots), three wooden trapdoors
over a 3×2 of planks; the recharging turtle, a new
advanced turtle with a weak automata core and a diamond battery (it needs CC: Battery and Advanced Peripherals,
both in the pack); the Backpack Link, a backpack upgrade (gold, eye of ender, gold / iron, upgrade base, iron /
redstone block, advanced wireless modem (the ender modem), redstone block), and the Backpack Manager that works a linked backpack for a
computer (iron, leather, iron / redstone, peripheral casing, redstone / iron, wired modem, iron; it takes a memory card);
the AR Controller, a place holder peripheral for the glasses to come (glass pane, spyglass, glass pane / redstone, peripheral casing, redstone / iron, wired modem, iron);
the Energized Anvil (iron, anvil, iron / redstone block, peripheral casing, redstone block / iron, wired modem, iron) and the Energized Enchanting Table
(diamond, enchanting table, diamond / redstone block, peripheral casing, redstone block / obsidian, wired modem, obsidian) and the Energized Brewing Stand (blaze rod, brewing stand, blaze rod / redstone block, peripheral casing,
redstone block / cobblestone, wired modem, cobblestone), worked by a computer;
the Colony Bridge and the silk mining turtle as `mod/README.md` has them. They reach the app's catalog with the next game-data dump, which
the game writes when the world loads.

Advanced Peripherals' `allowSaddleTurtleCapturePlayer = false` and `chatBoxPreventRunCommand = true` lived
only in the instance until 2026-12-01; the shipped `peripherals.toml` carries them now.

## Force fields (the HiveCraft v2 instance)

Since 2026-12-01 the `HiveCraft v2` instance holds Modular Force Field System 5.4.44 (`mffs-5.4.44.jar`,
from Modrinth; code MIT, assets all rights reserved; it needs nothing else) and `hivecraft` 2.14.0: 102
jars, `tools/depcheck.py` clean. What the pack does with it:

- `hive_setup.js` (header point 19) removes MFFS's own steel, the steel compound and the ingot smelted from
  it, and hides both: every MFFS recipe takes `#c:ingots/steel`, so Mekanism's steel builds all of it. The
  Infinite Power Card is hidden with the other creative items.
- `config/mffs-common.toml` keeps the guide book out of new players' inventories.
- `config/improvedmobs/common.toml` has `mffs` in the block-break list, so mobs cannot dig up a projector.
- The mod makes a hit on a field cost the projector Fortron, holds a breached projector off for two
  minutes, gives every projector a run time of ten minutes with ten to recharge, lets a team place one
  projector, and gives the machines computer methods (`mod/README.md`); its numbers are in
  `config/hivecraft-common.toml`, which the mod writes itself.

Energy is as MFFS ships it: 400 FE for 1 Fortron, up to 200 Fortron a tick from one coercion deriver. Not
tuned yet. The mod's part passes its game tests on a test server; none of it has been played.

Since 2026-12-13 the `HiveCraft v2` instance and the server folder hold `hivecraft` 2.89.0 (2.88.0, 2.87.0 and 2.86.0 earlier that day, 2.85.0 on 2026-12-10), with this folder's
`hive_setup.js`, `waystones-common.toml` and `tombstone-server.toml` laid over both (2.84.0 earlier that day, 2.83.0 on 2026-12-07, 2.82.0, 2.81.0, 2.80.0, 2.79.0, 2.78.0 and 2.77.0 earlier that day, 2.76.0 and 2.75.0 the day before, 2.68.0 to 2.74.0 earlier that day, 2.63.0 to 2.67.0 the day before, 2.62.0 the day before that, 2.36.0 to 2.61.0 earlier that day, 2.35.0 the day before that): still 102 jars
in the instance (98 on the server, without the four that only a game's window can load), `tools/depcheck.py`
clean on both. What that jar does with the pack's own settings, each time a world with a setup starts:

- `config/mccustomraids-raids.json` is written again from the game's setup (which raids can come, and each
  one's mobs, colony raid level, weight and whether it comes by day) and Custom Raids told to read it. The
  file as the pack ships it is kept beside it the first time, as `mccustomraids-raids.hivecraft-base.json`,
  and every writing starts from that copy: change the pack's raids in the shipped file, and delete the
  copy in an instance or a server that already has one, or the old raids stay.
- `config/minecolonies-server.toml` and `config/mccustomraids-common.toml` have their raid settings set
  from the setup (raids on or off, difficulty, nights between raids, the most raiders, breaking blocks and
  doors). The values shipped here are what a world with no setup keeps.
- Nothing else shipped here is touched. The mod's own numbers are in `config/hivecraft-common.toml`, which
  it writes itself; it has gained `energized.enchanting_tables_per_team`, `brewing_stands_per_team` and
  `hivemind.land_chunks`, which `config_list.xlsx` lists.

Since 2026-12-08 Railcraft Reborn is out of the pack: Create's trains do the railway work (CC: Tweaked reads and
drives their stations, signals and observers), and Mekanism covers its steam power, tanks and steel. The jar and its
three `railcraft-*.toml` files are gone from the `HiveCraft v2` instance and the server folder: 101 jars in the
instance, 97 on the server, `tools/depcheck.py` clean on both. `hive_setup.js` lost everything that undid
Railcraft (its seasons, its tin, lead and zinc ores, its second steel, bronze and brass and its plates and dusts,
its chest loot, the `hive:rail` recipe that put back the vanilla rail recipe it took away, and maxEntityCramming
100); a world that had that game rule keeps 100 until `/gamerule maxEntityCramming 24`. Steel comes from Mekanism's
metallurgic infuser only. A world that held Railcraft blocks loses them when it next loads.

To bring a server up to the instance: `python cli.py server-setup` (it copies the instance's jars, less
the game's window only ones, and lays its `config/`, `kubejs/` and `defaultconfigs/` over the server's).
