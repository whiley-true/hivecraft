# What we said we would come back to

Everything the repo notes as to build, finish, decide, measure or check later, gathered on 2026-12-07 from
the docs (`v2.md`, `multiplayer.md`, `record-later.md`, `module-ideas.txt`, `benchmarking.md`,
`upgrading-minecraft.md`), the three READMEs, and the comments in the app, the mod and the pack. Each line
names where it is written, so the detail is one click away. Lines marked "Added" were raised later and may be
noted only here. When one of these is done, strike it here and in its source.

Contents: [the HiveMind and its modules](#1-the-hivemind-and-its-modules) · [winning and losing](#2-winning-losing-and-scores) ·
[teams, alliances, diplomacy](#3-teams-alliances-and-diplomacy) · [coordinates, maps, waypoints](#4-coordinates-maps-and-waypoints) ·
[setup settings nothing acts on](#5-setup-settings-that-nothing-acts-on-yet) · [the record](#6-the-games-record-and-wrap-up) ·
[social and cameras](#7-social-and-cameras) · [app and hosting](#8-the-app-logins-and-hosting) ·
[performance](#9-performance-and-measuring) · [mod and pack](#10-the-mod-and-the-pack) ·
[open design questions](#11-open-design-questions) · [built but never seen in a game](#12-built-but-never-seen-in-a-running-game)

## 1. The HiveMind and its modules

The blocks, items, recipes, waking, power and fitting exist (mod 2.24.0). Of the rules, one HiveMind to a
team, whose it is, and confirming it are built (mod 2.84.0, 2026-12-10), and so is the first unlock gate, behind a
founded hive (mod 2.85.0). The rest are not.

| To do | Where it is noted |
| --- | --- |
| ~~One HiveMind to a team, and whose a HiveMind is~~ (mod 2.84.0: a team whose hive stands confirms no second; only its team fits modules or reads them off it) | `mod/README.md` The HiveMind; `docs/v2.md` |
| ~~Confirming a HiveMind with a right click: from then it cannot be moved or broken~~ (mod 2.84.0, asked twice). Left: the game modes that let an enemy break it, which wait for the ways to win; and a check in a game of what breaks a block with no break event (a Create drill or contraption, Mekanism's Digital Miner) | `mod/README.md` The HiveMind; `docs/v2.md` |
| The hive's origin and boundary, set at confirming; how the land grows; the land shown to players | `docs/v2.md`; `mod/README.md` Hive land |
| The HiveMind's health, for an enemy to beat down | `docs/v2.md`; `docs/module-ideas.txt` |
| The HiveMind's own screen; the team's colour on the block; fitted modules shown on it | `mod/README.md` |
| A use for its nine item slots (nothing reads them) | `mod/README.md`; `hive/HiveMindBlockEntity.java` |
| A peripheral so computers can read the HiveMind | `mod/README.md` |
| **The host's decisions of 2026-12-11.** Built in mod 2.86.0 and the app on 2026-12-13: (1), (2), (3) and (4) below; (6) and (7) needed nothing. Since mod 2.87.0 (the host, 2026-12-13): the rest of what Tombstone brings beside its graves is out too, its marbles and decorative graves with it (2.88.0), and the last of it but the graves players leave, the grave key and the flying carpet (2.89.0); Apotheosis' gems, sigils and gem cutting table are out and no gem drops (2.89.0), with the salvaging table and the upgrade templates made without gem dust; the salvaging table stays, and the gem cutting table stays until the host decides; a team whose hive an enemy breaks is defeated; and any defeat holds the game, frozen, until the host resumes it (`/hivecraft resume`, or freezing and unfreezing in the app), which is "for now". Left: a client shows the cracks from what it is told of the hive, which no player has seen. Not built: (5), (8) and (9). As decided: (1) The share of village waystones kept becomes a setting of the game's setup, half unless changed (it is in the mod's settings file today). (2) The strange tablet and the Tablet of Guard go out, with all of Corail Tombstone's magic; every Apotheosis table and both enchantment libraries go out. (3) The Waystone Fragment is to be a little smaller than a block, as a waystone is, and look like a chipped piece of one. (4) In a deathmatch an enemy breaks a HiveMind: a diamond pickaxe and two minutes of mining. (5) Normal computers and turtles are bound to the hive, advanced ones are not: normal turtles work only inside the boundary and advanced ones can leave it (to settle for computers: the boundary, or only a founded hive). (6) A team's own waystone needs no hive. (7) Flying and jetpacking are free. (8) Counted or held, each in `pack/unlock_gates.xlsx`: Mekanism's chunk loading counted, the Seismic Vibrator behind Survey and counted, the projector and the Interdiction Matrix behind Security (one a team, a run time, a price for a kill), mob farms behind Presence with an owner and a team mate online, the player detector filtered to its team with an unlock for everyone, the RS Bridge's crafts behind Crafting, a Backpack module of its own. (9) The hive's boundary, loosely: a hive claims 9 chunks across, its colony must be built inside them and is set to those 9 when founded, and the boundary then grows as the colony does; still being refined. Added 2026-12-11 | `pack/unlock_gates.xlsx`; `pack/module_unlocks.xlsx` |
| **The modules and their unlocks are being redone** (the host, 2026-12-11): the tree is not approved, and the teleporter, the Entangloporter, the Digital Miner, the Nucleosynthesizer and the waystone unlocks wait for it. The working list is `pack/module_unlocks.xlsx` (written by `pack/tools/modules.py`): the 21 modules in the game and the 2 proposed, everything tied to a module or a founded hive so far, the pack's blocks and items that could be unlocks, and the synergies and upgrades. Added 2026-12-11 | `pack/module_unlocks.xlsx`; `docs/module-ideas.txt`; `docs/module-tree.html` |
| **The unlock gates.** One table of when a team may have what, a family of blocks and items at a time: Free, behind a founded hive, behind a module, out, or to decide; with how each is enforced, whether it is decided and built, and the ways round to check. Gates are on placing and using, never on a recipe alone. Started 2026-12-10 with 43 families (19 decided, 10 proposed, 14 open; 211 of the pack's 2,456 blocks and items named); the mod's locks and the app's Modules page are to be written from it, not beside it. Added 2026-12-10 | `pack/unlock_gates.xlsx`; `pack/tools/gates.py` |
| ~~**Computers, turtles and Refined Storage behind a founded hive**~~ (built in mod 2.85.0, `hive/HiveGate`, with the deployer rule: a machine places one only on the hive land of a team with a hive, counted against that team). Left: a Refined Storage controller standing from before works on, a computer no team is written down for is not kept off, and a deployer has not been tried in a game. As decided: So that a team builds its hive first. A computer, a turtle and a Refined Storage controller are craftable, found and carried at any time (the HiveMind's Computer Component takes two computers), and are not placed until the team's HiveMind is confirmed; one standing from before does not switch on. The item is left alone, so a team can stock up and place the lot once it founds. Needed first, and built in mod 2.84.0: one HiveMind to a team, and confirming it. A pocket computer does not open before then. Proposed with it: a Create deployer places one only on the land of a team with a hive. Added 2026-12-10 | `pack/unlock_gates.xlsx` (Behind a founded hive); `world/RemovedBlocks.java` (the refusal to copy) |
| **ComputerCraft held to the hive, far beyond placing.** Noted 2026-12-10 by the host: ComputerCraft is to be modified extensively so that it cannot be used without the hive. Placing and switching on are gated already (mod 2.85.0); what is to come is inside the computer: functions and APIs that unlock with the hive and its modules (peripheral calls, turtle movement and digging, rednet and modems, HTTP, disk space), so that what a program can do follows what the team has fitted. To design: which function sits behind which module, how a locked call fails (an error a program can catch), and whether a computer off the hive's land runs at all. Added 2026-12-10 | this list; `hive/HiveGate.java`; `mixin/ServerComputerMixin.java`; `compat/ComputerLimits.java` |
| **What every module unlocks.** All 21 can be made and fitted and do nothing; the app's Modules page only says what each will be for | `hive/HiveModule.java`; `frontend/src/pages/Modules.vue`; `docs/v2.md` |
| The app holding a team to its modules in the API, not only in the UI | `docs/v2.md` |
| The module tree (which module needs which): a proposal only. The game knows just Automation's RC and Crafting | `docs/module-tree.html`; `docs/module-ideas.txt`; `HiveModule.requires()` |
| Keeping the advanced turtle behind the RC module (why RC's recipe was changed) | `docs/v2.md` 2026-12-05 |
| Recipe unlocks by tier or by module; synergies; either/or pairs; upgrades. Talked through and "left out for now" | `docs/module-ideas.txt`; `docs/v2.md` |
| A Backpack module of its own (undecided) | `docs/module-ideas.txt` |
| The Presence module and the powered mannequin (keeps mobs spawning in chunks nobody is in). Scoped, nothing built, recipes not designed | `docs/module-ideas.txt` |
| Magic module: automated enchanting and brewing "will need" it | `docs/v2.md` |
| Which of v1's services the HiveMind replaces (status, inventories, force-loaded chunks, backpack settings, item icons were left behind) | `docs/v2.md` |
| The hive tier in the sidebar is 0 or 1 "of 6 for now" | `frontend/src/status.ts`; `docs/v2.md` |
| The AR Controller is a place holder: it knows who placed it and cannot draw on glasses | `mod/.../ar/ArControllerPeripheral.java`; `mod/README.md` |
| **Hive autocrafting in the app.** Since mod 2.78.0 a player cannot order a craft in Refined Storage (grids refuse it; the wireless grids, autocrafting monitors and autocrafting upgrade are out of the game), so the app is the only way to. Nothing in it does yet: a page (behind the Crafting module) listing the patterns the hive's autocrafters know and what each would take, ordering through the team's RS Bridge (`craftItem`, `craftFluid`, `craftChemical`), and showing, and cancelling, the jobs running. Added 2026-12-08 | `mod/README.md` Blocks out of play; `hive_setup.js` point 22; `backend/app/teams.py` (Crafting's parts) |
| **The RS Bridge's craft methods tied to a HiveMind.** Any computer with an RS Bridge can order crafts today: Advanced Peripherals 0.8.2a's `craftItem`, `craftFluid` and `craftChemical` start Refined Storage jobs directly, past the grid refusal. To refuse them unless the bridge's network is the team's, with a HiveMind that has the Crafting module, so only the hive (and the app through it) orders crafts. Added 2026-12-08 | `mod/README.md` Blocks out of play (2.78.0); `mixin/RsGridAutocraftingMixin.java` |
| **The Colony Bridge's place in the game.** It is built and ported from v1 (a peripheral that changes a colony: hiring, settings, work orders, minimum stock; Advanced Peripherals' Colony Integrator only reads one), but anyone can craft it. Still to set: which module or pair unlocks it (Tier 3, or Colony + Crafting, in the proposals), whether its owner rule should be the team's HiveMind rather than colony standing, and whether the app drives it. Never seen in a running game. Added 2026-12-08 | `mod/README.md` The Colony Bridge; `docs/module-ideas.txt` recipe unlocks |
| **Mekanism's Antiprotonic Nucleosynthesizer as an unlock.** Its antimatter transmutation is late-game: to lock it behind a module, by refusing its placing or use (not its recipe: autocrafters fire no crafting event, so recipe locks leak) until the team's HiveMind has the module. Which module is to be decided. Added 2026-12-08 | this list |
| **Teleportation rules: decided 2026-12-10; the waystone half built in mod 2.85.0 and the pack, the rest to build.** Built: no stone in the Nether or the End, fewer in the wild (40 chunks apart), villages thinned to fragments (half kept, a setting of the mod), the wild stone's diamond pickaxe, 30 seconds, 2 fragments and silk touch, 3 fragments to a waystone and nothing else, two looks, sharestones, portstones and warp plates gone, and the cost (1 level per 80 blocks, at most 60, no cooldown, no warp between dimensions). Not built: everything of **Mekanism** below (teleporter to teleporter only is so already; public frequencies off and a frequency by team need work inside Mekanism), and what is listed as still open. Not seen in a game: any of it; the refusal of a warp between dimensions is written as Waystones' config asks and has not been tried. As decided: Every teleport starts at a block a player walked to; nothing carried teleports. **Waystones**: none generate in the Nether or the End; fewer in the wild (`chunksBetweenWildWaystones`), and village ones thinned as their chunks generate (a chance seeded by the world, the share kept a setting), each one taken out leaving a single **Waystone Fragment** block where it stood. A wild waystone takes a diamond pickaxe and 30 seconds to mine and drops 2 fragments; silk touch takes it whole, as a new stone: nobody who had activated it can warp to it once it is placed again. 3 fragments make a waystone and nothing else does. One look for wild stones and one for a team's own; the other styles, sharestones, portstones and warp plates go. Anyone who touches a stone may warp to it, a rival included: kept, as its risk. **Cost**: one rate by distance for every stone, a little above today's, the 27-level cap raised; no cooldown, fatigue, decay or topping up; no warp between dimensions. **Mekanism**: teleporter to teleporter only, paid in energy, public frequencies off, a frequency belonging to the team and not to the player who made it, and whoever stands on a team's teleporter rides it (kept; to check that a private one does carry them). New games only: no pass over a world already made. Still open: the two unlocks (one that keeps other teams out of stones inside a team's hive or colony land, one that finds other teams' unprotected stones from afar), whether a team's own stone needs a founded hive or a limit per team, which module unlocks the teleporter, the Recall module, and the numbers | `pack/unlock_gates.xlsx` (Teleporting); `server/config/waystones-common.toml`; `docs/module-ideas.txt` |
| **The Interdiction Matrix has none of the projector's rules.** MFFS's Interdiction Matrix warns, blocks, takes the items of, or kills any player in its zone who lacks the right card. The projector is held to one a team, a run time, and being beaten down by hits; the matrix is held to nothing. Nothing in the mod names it, no team limit counts it, and a kill costs it no Fortron (`interdictionMatrixKillEnergy = 0`). To decide: behind the Security module, one a team, the projector's run time, a price for a kill, and whether its confiscating and killing modules stay in the pack at all. Added 2026-12-09 | `server/config/mffs-common.toml`; `compat/ForceFieldLimits.java`; `world/TeamLimits.java` |
| **Mekanism's Digital Miner as an unlock.** It takes chosen blocks out of a 32-block radius (`digital_miner.maxRadius`) with no hole and no turtle, so it passes both the rule that turtles work only inside the hive's boundary and the geo scanner's limits, and leaves a mining turtle little to do. To decide: which module (Automation, or Survey + Energy), and whether it reaches only the hive's land. Added 2026-12-09 | `server/config/mekanism/general.toml`; `docs/module-ideas.txt` ground rules |
| **Mekanism's Seismic Vibrator and Seismic Reader as an unlock.** A reader beside a running vibrator shows every block in the column below. Geo scanners are counted per team and held to scans a minute; these are held to nothing. To decide: behind Survey, counted like a scanner, or out. Added 2026-12-09 | `world/TeamLimits.java` (geo scanners); `pack/mod_blocks.xlsx`; `pack/mod_items.xlsx` |
| **Mekanism's Quantum Entangloporter.** Every one on a frequency shares items, fluids, chemicals, energy and heat, at any distance and across dimensions, and a public frequency is open to every team, as the teleporter's is. To decide with the teleportation rules: public frequencies off, and a module (Transit, or Storage + Energy). Added 2026-12-09 | `server/config/mekanism/general.toml` `quantum_entangloporter`; `pack/mod_blocks.xlsx` |
| **Mob farms with nobody there.** Mob Grinding Utils' Entity Spawner (a mob from an egg sample, for solid experience), its Dreadful and Delightful Dirt, and Utilitarian's cursed grrass (`cursedEarthEnabled = true`) spawn mobs with no player near, and the Mob Masher kills as a player would, for experience and full loot. That is what the Presence module and its mannequin are to be the price of, and experience is what the Energized Anvil and Table, Waystones and Recall are paid in. To check: whether the soils spawn in a force-loaded chunk with nobody near (the Entity Spawner is a block entity, so it does). To decide: behind Presence (or Magic), counted per team, or out. Added 2026-12-09 | `docs/module-ideas.txt` Presence; `server/config/utilitarian-server.toml`; `server/config/mob_grinding_utils-server.toml` |
| **Apotheosis' tables and the enchantment libraries behind Magic.** The Reforging and Augmenting Tables reroll and raise a gear's affixes, and the Enchantment Library and Library of Alexandria pool enchantment levels to take out as higher books. Anyone can make them today, while the Energized Table, Stand and Anvil are proposed as Magic's. To decide whether Magic unlocks these too. Added 2026-12-09 | `docs/module-ideas.txt` recipe unlocks; `pack/mod_blocks.xlsx` |
| **Flying and blinking.** What lifts a player over a wall or a field: Mekanism's jetpack and armored jetpack, the MekaSuit's gravitational modulator (creative flight) and jetpack and elytra units, the HDPE elytra and vanilla's, and Corail Tombstone's flying carpet (a mount flown the way its rider looks). None is held to a module or to a place. The Meka-Tool's teleport is out (decided 2026-12-10, with the teleportation rules). To decide: which are unlocks, and whether any works inside another team's land. Added 2026-12-09 | `server/config/mekanism/gear.toml`; `pack/mod_items.xlsx` |
| ~~**More that teleports**~~ (built in mod 2.85.0 and `hive_setup.js` point 24: recipes removed, hidden, and deleted wherever one turns up; the strange tablet stays, since the Tablet of Guard is made from it). As decided: Out: Waystones' warp stone and its warp, return and bound scrolls; Corail Tombstone's tablets (Recall, Home, Assistance, Cupidity, the lost tablet; each has its own `allow_...` switch); MineColonies' two colony teleport scrolls; Mekanism's portable teleporter and the Meka-Tool's teleport. Kept: graves, and a grave key once enchanted. Still open: Advanced Peripherals' end automata core, which teleports a turtle | `pack/unlock_gates.xlsx` (Teleporting); `pack/mod_items.xlsx` (type Teleport); `server/config/tombstone-server.toml` |
| **Corail Tombstone's magic.** Besides graves it brings a voodoo poppet and a receptacle of soul (each stops its holder's next death), a scroll that makes its reader unhurtable one second in five, a scroll that keeps experience, books that repair, recycle or soulbind gear, and perks bought with Knowledge of Death. Nothing in the pack limits any of it, and several undo what lives, death and the forfeit are to mean. To decide: which stay (`allow_voodoo_poppet` and its kin switch them off one by one), and whether Magic unlocks them. Added 2026-12-09 | `pack/mod_items.xlsx` (Corail Tombstone, type Magic) |
| **Creative-only items nothing takes out.** MineColonies' eighteen raider spawn eggs, Sophisticated Backpacks' two infinity upgrades, MFFS's Infinite Power Card (hidden only) and Refined Storage's debug stick have no recipe, but nothing deletes one that turns up, as the mod does for the creative items of Create, Mekanism and Refined Storage. Mob Grinding Utils goes further: its GM chicken feed makes a spawn egg of any swabbed mob in survival. Added 2026-12-09 | `pack/mod_items.xlsx` (Creative column); `world/RemovedBlocks.java` |

## 2. Winning, losing and scores

| To do | Where it is noted |
| --- | --- |
| **Every way to win.** Regicide, deathmatch, exodus, score, wonder and the time limit are settings only: "nothing in the game acts on it yet". Each way's own settings, and how alliances count, are to be designed | `docs/v2.md` Win; 2026-12-05 Exodus |
| Exodus: what the ship is and how it is generated, how a colonist boards, whether boarding can be fought over | `docs/v2.md` |
| What defeats a team. Built (mod 2.87.0): a hive broken by an enemy in a deathmatch, beside the host's command; and for now any defeat holds the game until the host resumes it. Not built: a regent killed, no hive in time, and what the game does after a defeat other than stop | `mod/.../world/Teams.java`; `Countdowns.java` |
| The forfeit for a team with no hive after so many days: counted and shown, not carried out | `docs/v2.md`; `Countdowns.java` |
| The game has no end of its own: the host ends it on the Record page | `docs/record-later.md` |
| Switching to a losing team "waits for a score" | `docs/v2.md` |
| Host-set score weights (constants in `scores.py` today) | `docs/v2.md` 2.50.0 |
| Lives: buying lives ("to come") | `docs/v2.md` World |

## 3. Teams, alliances and diplomacy

| To do | Where it is noted |
| --- | --- |
| What an alliance is for beyond FTB allies: colony entry, allied victory, shared waypoints | `docs/v2.md`; `world/TeamAlliances.java` |
| The Diplomacy module: waypoints for allies and for everyone wait for it; so do sharing maps between allied teams | `backend/app/waypoints.py`; `docs/v2.md`; memory of 2026-12-05 |
| **One grave style a team.** Corail Tombstone has six grave styles (simple, normal, cross, tombstone, Subaraki's, original) in five marbles (dark, white, blue, green, carmine), and each player picks their own (`favorite_grave` and `favorite_grave_marble` in their own `tombstone-client.toml`). To set one style (and marble) per team instead, so a grave shows whose team died there: the game would choose it when the team is made (or the host or leader in the app), and the mod would make every grave of a team's player in that style, whatever the player's own setting. Added 2026-12-08 | `server/config/tombstone-client.toml`; `pack/mod_blocks.xlsx` (the six grave blocks) |
| What a team shares of itself by diplomacy or intel, to be told on the Events timeline | `backend/app/events.py`; `frontend/src/pages/Events.vue` |
| Whether another team may see a team's chest and modules ("settles for now that no other team sees them") | `docs/v2.md` 2026-12-05 |
| Hive Officers: officers per team and enchantable equipment are settings only; the game knows no officer | `docs/v2.md` 2026-12-04 |
| Entering a non-allied team's colony, its drain and the Potion of Trespass are changeable in the app since 2026-12-07, but the world takes them only when it restarts: handing them to a running game at once (as `LIVE` settings are) is not built | `backend/app/setup.py` `CHANGEABLE`; `colony/ColonyRules.java` |
| A chunk-loading turtle over the team's number that already stands is left to load | `mod/README.md` Whose a turtle is |
| An explosion still breaks a raid-protected block where explosions are allowed | `mod/README.md` The setup's raids |
| **Player detectors and team filtering** (noted 2026-12-07): Advanced Peripherals' player detector hands any team's computer the names (and with them the positions) of every player in range, and the setup leaves player detectors unlimited. Since 2.74.0 a player's name tag and JourneyMap radar show their own team mates only, so a detector undoes that. To decide: filter what it returns to the computer's own team (and allies?), give other teams' players as "a player of another team" with no name, or limit or price detectors like geo scanners | `mod/README.md` name tags; `docs/v2.md` 2026-12-07 |
| Other places a player's name still reaches other teams: the Tab list, chat and its death messages, join and leave messages, the spectator teleport menu, FTB Chunks' large map (depending on its setting) | `docs/v2.md` 2026-12-07 |
| **Mekanism's chunk loading is counted nowhere.** `allowChunkloading = true`, so a Dimensional Stabilizer, and any machine with an Anchor Upgrade, keeps chunks loaded. Neither counts against `active_chunks_per_team` or the team's chunk-loading turtles, and the mod knows of neither. To decide: off in Mekanism's config, or counted with the team's loaded chunks. Added 2026-12-09 | `server/config/mekanism/general.toml`; `mod/README.md` Claims, and chunks kept loaded |
| **Mekanism's own locks against a raid.** A Personal Chest or Barrel, and any machine its owner sets to private at a Security Desk, opens for its owner only. Not checked: whether another team can open or break one where the setup lets a raid break blocks, and whether that should hold. Added 2026-12-09 | `mod/README.md` The setup's raids; `pack/mod_blocks.xlsx` |

## 4. Coordinates, maps and waypoints

| To do | Where it is noted |
| --- | --- |
| Hive-relative coordinates: one origin per hive, translated at the API edge, for players, the UI and in-game Lua | `docs/multiplayer.md` |
| How v1 gives turtles their position, and making that relative | `docs/multiplayer.md` Still open |
| A streamer mask in the main UI; what players see before their hive is placed; cross-hive interactions with no shared coordinates | `docs/multiplayer.md` Still open |
| Other mods that print positions, not looked at: MineColonies' screens, Waystones, Jade, ComputerCraft's `gps`, chat and death messages, our own packages | `docs/multiplayer.md` |
| Checking in game exactly what `reducedDebugInfo` still shows | `docs/multiplayer.md` |
| The position popout as designed: linked by a one-time in-game code, pushed over a websocket, with a "do not stream" warning (today it polls ten times a second) | `docs/multiplayer.md` |
| Alliance and global waypoints (after Diplomacy) | `docs/v2.md`; `backend/app/waypoints.py` |
| The Nether and the End on the Map page: only the overworld is sent, so only it can be claimed in | `docs/v2.md` 2.66.0, 2.67.0 |
| View timelapse (the game played back over the map): a disabled button, "Coming later" | `frontend/src/pages/Events.vue` |
| FTB Chunks' own screen shows its config's numbers, not the setup's (noticed and left alone) | `docs/v2.md` 2.66.0 |

## 5. Setup settings that nothing acts on yet

The Set up game page records these; the game does not read them, or reads only part.

| Setting | Where it is noted |
| --- | --- |
| Seed biases: a disabled **Use Bias** button, "Coming later" | `frontend/src/pages/Setup.vue`; `docs/v2.md` |
| Starting resources: the lists for Minimal, Standard, Generous, Quickstart are "to come" | `docs/v2.md` World |
| Changeable settings: the mod applies eleven to a running world (`LIVE`); "the rest reach no running world yet" | `README.md` Setting up a game |
| Colony page: suggested MineColonies settings, none changeable and none in the setup's JSON | `docs/v2.md` Colony |
| `hivecraft.officers` (see Hive Officers above) | `docs/v2.md` 2.48.0 |
| Max hives is "an estimate for now: what a hive costs is still being measured" | `mod/.../lang/en_us.json`; `docs/v2.md` |
| The Network page's app limits per team (requests, stored data, websockets): written to the setup with "?" for impact, enforced by nothing until team keys exist | `docs/v2.md` Network |

## 6. The game's record and wrap-up

To add **once the first hive is founded** (`docs/record-later.md`):

- **Hive growth**: citizens, buildings and levels, happiness, and the day each was reached, per team.
- **Raids**: each raid as a record (day, kind, raiders, length, deaths, repelled or not).
- **Automation**: computers and turtles per team over time; blocks mined by turtle against by hand, and fuel
  burned; Mekanism power generated and stored, with "first to a megawatt"; scans and app requests per team.

Known gaps kept on purpose or still open: MekaSuit flight by gravitational modulator is not counted as a
jetpack; who a photo shows is worked out from a view cone, not the picture. Decided against (do not ask
again): team chest contents over time, chat statistics, items picked up and dropped, beds slept in.

## 7. Social and cameras

| To do | Where it is noted |
| --- | --- |
| The drawing tools, clip recording, viewfinder and photo screen are compiled only: no test opens a game's window | `docs/v2.md` 2.56.0, 2.59.0 |
| Game tests not covering: a spawner making a mob, an orb being picked up | `gametest/EventTests.java` |
| Capping experience where teams farm (partly answered by "earned" experience in 2.51.0); a limit on how often a team may declare (answered by Daily Declarations) | `docs/v2.md` 2.50.0 Open |

## 8. The app, logins and hosting

| To do | Where it is noted |
| --- | --- |
| **Team keys**: players' tools using the app's API with a key of their team | `README.md` Not there yet; `docs/v2.md` |
| Opening the app beyond the host's machine safely (a second port; keys over plain HTTP) | `docs/v2.md`; `README.md` |
| The player's own home page: "empty until their own pages are built" | `frontend/src/pages/Home.vue`; `README.md` |
| The website: the wiki is written to be built into it, and nothing builds it. The wiki itself is one stub page | `README.md`; `wiki/index.md` |
| A published image, so `run_cli start` downloads instead of building | `README.md` |
| The latest-version check is a stub: nothing publishes a version | `tools/common.py`; `README.md` |
| **Configure world** in the CLI menu: "not built yet" | `cli.py`; `README.md` |
| Backups do not cover a dedicated server's world (they follow `GAME_DIR/saves`) | `README.md` |
| The game's data: the mod is to send it over HTTP so the app never reads the instance's folder | `README.md`; `docs/v2.md` |
| Changing a game under way from the app for flags and anthems at setup (carried over only on the Team page) | `docs/v2.md` 2.19.0, 2.20.0 |
| The app assumes one process (positions held in memory) | `docs/v2.md` View Location |
| Nothing has been run on a real Linux or macOS machine | `README.md` Other systems |

## 9. Performance and measuring

| To do | Where it is noted |
| --- | --- |
| **A stress-test session** (noted 2026-12-01): simulated games under load, so the recommendations cover every setting | `docs/v2.md` System |
| Measuring the running game with spark: agreed, not built | `docs/v2.md` |
| Still not measured: citizens (max active citizens is a first guess), scanners' free radius, real players, environment scans in a world full of entities, settings in combination, energy bookkeeping, what computers add to the tick, `computer_threads` | `docs/benchmarking.md` |
| A fake-player command in our own mod, to benchmark players | `docs/benchmarking.md` |
| A second machine to measure on | `docs/benchmarking.md` |
| Settings whose impact shows "?" or "first guess" | `backend/app/performance.py`; `README.md` |

## 10. The mod and the pack

| To do | Where it is noted |
| --- | --- |
| **Upgrading Minecraft** past 1.21.1: waiting on Mekanism, Create, MineColonies and Advanced Peripherals. Look again when one publishes a 26.x build; then port the mod, the KubeJS scripts and the configs | `docs/upgrading-minecraft.md` |
| MFFS energy is "not tuned yet"; the force-field numbers are first values never played | `pack/README.md`; `docs/v2.md` |
| `mccustomraids-raids.json` is "a draft to tune" | `pack/README.md` |
| ~~Creative items~~ (every one taken out by the mod, 2.77.0 to 2.82.0) and RS fluid storage are only hidden: "until the mod takes them out of the game". RS fluid storage is still only hidden; so is a blaze burner already fed a creative cake (it keeps its heat) | `hive_setup.js` points 17, 18; `world/RemovedBlocks.java` |
| The module list is written out twice more (`MODULES` in `backend/app/teams.py`, `mod/tools/hivemind_assets.py`): a new module needs each | `docs/v2.md` |
| The world itself: v2's seed can still be changed until a world matters | `docs/v2.md` The world |

## 11. Open design questions

From `docs/module-ideas.txt`, `docs/v2.md` and `docs/multiplayer.md`:

- What the hive's boundary is, and how big.
- The HiveMind's health, and whether an enemy can read a team's modules off the block.
- What the HiveMind's item slots are for.
- Whether Backpack is its own module; whether Diplomacy at tier 5 is too late for alliances.
- Crafting has no synergy; Storage has one.
- Where Presence sits in the tree, what it needs, and its recipes (22 modules breaks the 6-5-4-3-2-1 shape).
- Whether synergies show as expandable points on the tree, and whether costs are paid in the app or at the block.
- Scoring: 100 a module, "maybe about 25 a synergy".
- Known catch: autocrafters fire no crafting event, so recipe locks on items leak (module locks are safe).

## 12. Built but never seen in a running game

The docs mark these "not yet seen in a running game", "not played" or "not tried". They pass tests or
compile; someone has to play them.

- The one-page Host Game screen; a world frozen and unfrozen from the app; both restarts for a changed setup.
- Coordinate hiding (the mixins and `reducedDebugInfo`) and both HUD counters (difficulty, forfeit).
- Map: Refresh pulling every team mate's map (2.65.0), claims and the chunk grid (2.66.0), waypoints put back
  after JourneyMap resets (2.66.1), topography tiles (2.67.0).
- JourneyMap's teleport removed (2.63.0); Nature's Compass in a real hand (2.64.0).
- Recipes: the HiveMind's components with advanced circuits (2.68.0), the soul lantern and sculk catalyst
  (2.69.0), the pocket computers with a diamond battery, osmium needing an iron pickaxe.
- The record and wrap-up (2.70.0, 2.71.0), and no advancements (2.73.0).
- One pocket computer a player (2.54.0); votes with a real player's game answering.
- The cameras' viewfinder, photo screen, drawing tools and clips.
- The HiveMind's look (no client has drawn the models), cables and pipes on its sides, and its wired network.
- Force fields: game tests pass on a test server; none of it has been played.
- The founded-hive gate (2.85.0): a team with no hive placing a computer, a turtle or a controller, opening a pocket
  computer, a deployer on hive land, and a computer from before staying off. Game tests pass; not played.
- Waystones (2.85.0 and the pack): a new world's wild stones all mossy and in the overworld only, villages thinned to
  fragments, mining a wild stone, a waystone from three fragments, the new cost, a warp between dimensions refused,
  and no recipe or item of what was taken out. The recipe removals have not been run in a game at all.
- The HiveMind's rules (2.84.0): confirming by two clicks, one to a team, another team told only whose it is, and
  no cracks when a team's hive is mined. Game tests pass; no player has done it.
- The Cardboard Box's lists (`hive_cardboard_box.js`, 2026-12-09): the tag loads on a server, but no box has been
  tried on a HiveMind, a hut, a grave or a counted block in a game.
- Colony-driven difficulty: the read works on a trial server; a change of difficulty has not been seen.
