# mod

HiveCraft's own mod for v2, rebuilt one feature at a time: NeoForge 21.1.265 on Minecraft 1.21.1, Java 21.
It has the same id as v1's mod, `hivecraft`, so an instance holds one or the other, never both.

So far it does one thing: it replaces the game's title screen with one that has four buttons, under a logo
that reads HIVECRAFT. The logo is the game's own, drawn as it is, with a picture of ours over it: a sprayed
line through MINE and HIVE above. Only that picture is in this repo, never a copy of Mojang's logo.

| Button | Opens |
| --- | --- |
| Join Game | the game's server list |
| Host Game | the Host Game screen: for a host playing on their own computer |
| Options | the game's options |
| Quit Game | nothing: it closes the game |

Join Game and Host Game are full width, each with a line under the mouse saying what it is for; Options and
Quit Game sit side by side under them, as on the game's own title screen (2.20.0).

**Host Game is greyed out until the HiveCraft app answers** (2.21.0). While the title screen is up it asks
the app every two seconds whether it is well (`AppLink.ask`), and the line under the mouse says to start the
app first. Where the app answers is no longer typed in the game: it is `address` under `[app]` in
`config/hivecraft-common.toml` (`HiveConfig.appAddress`, `http://127.0.0.1:8200` to begin with), and
`cli.py` writes the port from `APP_PORT` in `.env` there whenever the app is started or the port or game
folder is changed, unless the address points at another machine. A world created from now on keeps no
address of its own and goes by that file; `/hivecraft app <address>` still gives a world its own.

Between Join Game and Host Game is a row reading "Port to look for HiveCraft on:" with a small **port box** showing the port the app is looked for on. Typing another saves it
to the same file and asks the app again at once; it is for a game the menu cannot write to. When the file
holds an address on another computer the box is locked and the line under the mouse gives the address.

It also replaces the game's Create New World screen with the Host Game screen, which the title screen's
Host Game opens directly, and changes the game's Options screen: Online and Telemetry Data are taken off.
Nothing of HiveCraft's own is on it.

## Host Game

**A game is set up in the HiveCraft app and nowhere else** (2.20.0). Until then Host Game was eight pages
of settings (Config, System, Teams, Network, World, Win, Hive, with Load in front), the app's Set up game
page asked the same things for dedicated servers, and the two had to be kept alike. The pages are gone,
with the screens behind them (the team editor, the whitelist, Determine Recommended Settings and the
reading of the computer it went by). What a setup is made of is listed once, in the app
(`backend/app/setup.py`).

Host Game is now one page (`client/HostGameScreen`):

| Part | Holds |
| --- | --- |
| Carry on with a world | only when worlds exist: the newest three (each button reads Load, the name and when it was last played), and All Worlds, the game's full list |
| Start a new game | **Pairing Key**, kept while the game is open; **Open Set up game**, which opens the app's `/setup` page in the browser; and a line that says what the app answered |
| New Game from App | at the bottom, greyed out until there is a key. It asks the app whether it is well, takes the key and has no world yet (`AppLink.ask`), then for the saved setup (`AppLink.setup`: `GET /api/game/pairing/setup`) |

What the line can say: the app already has a world (make a new key there), it does not take the key,
something answered that is not a well app, no answer, not an address, no setup is saved in the app yet, or
the setup could not be read. The longer explanation is under the mouse.

With a setup in hand the host is shown it (`client/SetupSummaryScreen`): the whitelisted players by name,
or that the whitelist is off, then the whole setup as JSON, to read or copy. Nothing can be changed there:
Back, change it in the app, and New Game from App again. The summary names the port other players join on
(`network.port`), and Create World is greyed out while that port is in use on this computer
(`HttpUtil.isPortAvailable`, looked at every second, and again as the button is pressed).

Create World writes the setup's name, difficulty and seed into the game's own create-world state, sets the
sleeping and insomnia game rules and the host's view distance from it, and keeps the JSON in the world
exactly as the app gave it (`client/AppSetup` reads out only what the game has to be told; `HostSettings`
carries it to the world). It is the same JSON a dedicated server takes from `hivecraft-server.json`
(`world/ServerSetup`), so a PC and a server are set up the same way. The setup has a part for each page of
the app's form: `system` (with `team_limits` inside it), `teams`, `network` (`port`, `api`, `websockets`),
`world`, `win_conditions`, `hivecraft`. A world set up before 2.20.0 keeps the setup it has, `network.app`
and any flags and anthems included.

Lost with the in-game pages, and not in the app yet: teams' flags and anthems (files on the host's
computer), the recommendation from the host's hardware, and the predicted impact of the Config settings.

The one-page Host Game screen compiles and is built into the jar, and has not been seen in game yet.

## Settings while the game runs

Since 2.15.0. The System numbers are defined once in the mod, in `world/SystemSettings` (the app's form repeats them, and a test holds the two alike), for a world's setup and
the server alike. Six are fixed once the game has started (`SystemSettings.LOCKED`), and have a padlock to
their right wherever they are shown: the number of hives, the block and entity scanner cooldowns, the
scanner free and max radius, and chunk-loading turtles (whether, and how many per team). The rest the host
may change while the world runs: view distance, simulation distance (no longer the world's for good),
active chunks per team, max active citizens, computer time, and the team limits.

| Who | How |
| --- | --- |
| Every player | HiveCraft Settings, top right of the game menu (`client/GameSettingsScreen`): how the server is doing now (TPS and milliseconds a tick, chunks loaded, memory), asked for once a second, and every setting, greyed out |
| The host of their own game (a Prism instance) | the same screen, with the sliders live |
| An operator of level 4 on a dedicated server | the same screen, with the sliders live |
| A dedicated server's console | `/hivecraft settings` lists them; `/hivecraft set <id> <value>` changes one (0 is off where a setting can be off) |

The server decides who the host is and refuses what is fixed (`world/LiveSettings`), whatever a player's
game asks. A change is written into the world's setup. View distance and simulation distance take effect
at once: a dedicated server is told them, and at each start too; a host's own game has them put into its
video settings, where the simulation distance is held and the view distance is the host's to move again.
The others are only recorded, like the rest of the setup, until the parts that enforce them are built. A
world that was not set up on the Host Game screen shows the starting values, and gets a setup at its first
change.

`gametest/SettingsTests` changes settings through the console's commands on the test server: a setting of
each kind, one that can be off, a value between steps, what is fixed, a value out of range, and an operator
below level 4. The screen and its packets compile and have not been seen in game.

## Every game is a multiplayer game

A world set up on the Host Game screen is opened to other players as soon as its host is in it
(`HiveCraftClient.openToPlayers`), on the setup's port, the way the game's Open to LAN opens it. The game
menu then has no Open to LAN and no longer stops the world. A world set up before there was a port gets
25565. A new world cannot be created on a port in use; a world loaded later whose port has been taken
since still starts, the host is told in chat, and Open to LAN is still in the menu.

## The start of a world, and the freeze

`world/WorldStart` holds the game on the server. A held player stands where they are (no speed, no jump,
put back if carried more than half a block), has no reach and no mining speed, so cannot mine, place, open
or hit anything (the server refuses those as well), cannot be hurt, and reads what is being waited for above
the hotbar. Spectators are left alone.

| Held | While | The world |
| --- | --- | --- |
| Any start type | the world is being pregenerated | is frozen, as `/tick freeze` does it |
| Equal only | a player the host named has never been online (`HiveWorldData` remembers everyone who has been) | is frozen |
| Any time | the HiveCraft app is not running and paired with this world | is frozen |

A frozen game stops counting how long a chunk has been asked for, so the chunks Chunky had finished with
would never be let go. While the world is frozen by the mod, `WorldStart` does that counting itself each
tick (`DistanceManager.purgeStaleTickets`, opened by the access transformer).

The players an Equal start waits for are the starting players: the ones the host ticked as starting on the
app's Set up game page (`starting_players` in the setup's teams). A world whose setup has no such list, from
before the app had it, waits as before for the whitelisted ones, each team's reserved players and each
team's leader.
Until 2.7.0 only the whitelist counted, so a player reserved on a team with the whitelist off was not
waited for.

- **Pregeneration** (`world/Pregeneration`) is Chunky's: five seconds after the server starts, the mod has
  it make a square of the Config page's Pregeneration Radius around spawn, or carry on with the task of an
  earlier run, and hears when it is done. Chunky is reached by name, not compiled against. Radius off, or
  no Chunky: the world counts as made. `hive_setup.js` no longer starts Chunky itself.
- **The app** (`world/AppLink`, 2.18.0): a game runs only while the HiveCraft app is running and paired with
  its world. The host has the app make a pairing key on its Set up game page, where it is shown once; the host types it on the Host Game screen, and
  it is kept in the world (`hivecraft.dat`, beside the app's address and the world's own id, a UUID made the
  first time it is needed), not in the setup. Every five seconds the world sends
  `POST /api/game/heartbeat` with the key as `Authorization: Bearer` and its id and name. 200: the link is
  up. 401 (not the app's key) or 409 (the app is paired with another world): down at once. No answer, or
  any other answer: down on the second miss in a row. Not heard from yet, no key, or no valid address:
  down. Nothing turns the check off.
- **HTTP/1.1 only** (2.18.1). Left to itself Java's client offers an upgrade to HTTP/2 with every request;
  the app's server has none, and then does not read a heartbeat's body and refuses it. Seen with a real
  server on 2.18.0, where every heartbeat was answered 422.
- **A setup from the app** (2.19.0; the only setup since 2.20.0). The host makes the setup on the app's
  Set up game page. A dedicated server takes it from `hivecraft-server.json` in its folder
  (`world/ServerSetup`; `cli.py server-setup --key <key>` writes the file, with the key and the app's
  address) when it has started: a world with no setup takes the file's, with the game rules a created
  world gets (sleeping percentage, insomnia, the difficulty locked), and a world with no key takes the
  file's key. A world that has either keeps its own. On a PC, **New Game from App** on the Host Game
  screen asks `GET /api/game/pairing/setup` with the key and creates the world from the answer (see Host
  Game above). Seen on a trial server: setup and key taken, paired. New Game from App has not been tried
  in game.
- **Which worlds.** Every world set up on the Host Game screen, whenever it was made (one from before 2.18.0
  has no key and is frozen until it is given one), and every world on a dedicated server, set up or not.
  A world with no setup in a player's own game is left alone, and so is the test server.
- **The host's commands**, for the player whose own game is the server (commands on or off), an operator of
  level 4, or the console: `/hivecraft app` says how the link stands, `/hivecraft app <address>` moves it,
  `/hivecraft pair <key>` gives the world a key. The line above the hotbar says which of these is needed.
  `/hivecraft`'s root no longer asks for a permission level: each command under it does.
- **Pointing the app at another world** is done in the app: Make a new key on its Set up game page replaces the
  key and lets go of the world, so the old world freezes and the next one to be given the new key is paired.
- **A dedicated server's host** is its console and any operator of level 4 (`op <name>`; `op-permission-level`
  in `server.properties` is 4 unless changed). There is no HiveCraft list of admins beside that.
- A world made before 2.6.0 has no start type in its setup: its start is not held, the app's check aside.

The hold for pregeneration has been seen in game (2.6.0). The rest has not been played yet, 2.18.0's link
to the app included: it compiles and is built into the jar, and the app's side has tests of its own
(`backend/tests/test_game.py`).

## No coordinates

No player sees real coordinates (`docs/multiplayer.md`). Three things do it:

- **F3.** `WorldRules` puts the `reducedDebugInfo` game rule on each time a world set up on the Host Game
  screen starts, so the debug screen leaves out the position, the chunk and the block looked at.
- **JourneyMap.** Its own Hide Coordinate Display switch is always on (the location on the full map reads
  "Unknown Location", and the line under the mouse keeps the biome and the block). Closed besides, because
  that switch leaves them: the Location line beside the minimap (empty, not "Unknown Location"), the Region
  line there, the text with x, y and z it puts in the chat box, Chat Position in the full map's right-click
  menu, and the location finder on the full map.
- **FTB Chunks.** Its map is not used at all (below). Should its large map or minimap be reached all the
  same, the line along the bottom of the large map keeps the biome and the block and loses the position,
  the Player Pos line under the minimap draws nothing, and the right click on the large map does nothing.

## One map, and no waypoints

The map is JourneyMap's, on J.

- **FTB Chunks** stays in the pack to claim chunks and keep them loaded; HiveCraft's own screen for that is
  still to be built, and until then FTB Chunks' claim manager opens as before. Its map, minimap and
  waypoints are off: every place that asks whether the player may use the map is told no
  (`FtbClientMixin`), the large map never opens (`FtbLargeMapMixin`), and no waypoint is ever added
  (`FtbWaypointManagerMixin`). It still builds its map data in the background.
- **JourneyMap's waypoints** are off altogether: its own Waypoints Allowed and Death Points switches always
  read off (`JourneyMapStateMixin`), so none can be set, seen, edited or shared, by key, by menu or by
  dying. The older changes to a waypoint's name and tooltip are still in place behind that.
- **Mobs** show on JourneyMap from 50% further away than the player's radar settings say
  (`JourneyMapRadarMixin`): 96 blocks across and 24 up and down on the settings it ships with.

The map mods are changed by the classes in `mixin/`, one for each place; `hivecraft.mixins.json` lists
them. They name their targets as text, so the mod builds without either jar and loads without either mod.
Every one is optional: if an update of JourneyMap (6.0.0-beta.50 today) or FTB Chunks (2101.1.23) moves a
method, that place opens again with no error, so each must be checked in game after an update. Each target
was checked against those two jars' classes on 2026-12-01; none has been seen working in game yet, because
the jar in the instance until then was built before `mixin/` existed.

Waypoints for a team, an alliance or everyone, and setting them on explored chunks only, are not built.

## Nothing moves through a ComputerCraft network

Since 2.11.0, as v1's mod had it. CC: Tweaked's own `pushItems` and `pullItems` are off in the pack's
config; Advanced Peripherals 0.8.2a can do the same and has no setting for it, so the mod closes it
(`mixin/BasePeripheralMixin`, `compat/PeripheralTargets`).

Advanced Peripherals names the far end of every item, fluid and chemical transfer with a string. One that
starts with `@` is a side of the block (`@top`), or the player on an inventory manager (a bare `@`), and is
allowed. Any other string is the name of a peripheral on the computer's network and is refused: the
program gets a Lua error that says to name a side, or the transfer finds nothing to move to.

Unlike the map changes this one is not optional. Each time a world starts the log says `Advanced
Peripherals: transfers to network peripherals are off`, or, as an error, that Advanced Peripherals is NOT
patched: look for that line after any update of Advanced Peripherals. The five methods it patches were
checked against the 0.8.2a jar on 2026-12-01; the 2.11.0 jar has not been seen in game yet.

## The counters

`world/Countdowns` sends every player two numbers once a second, and `client/HudCounters` draws them in the
top left corner. Neither is drawn with the HUD hidden or the debug screen open.

| Counter | Shown | Counts |
| --- | --- | --- |
| Found a hive within | from the start, standing at the whole time until the players are let go and counting from then, while time is left; never in a world with no limit | the days set on the World page, a day being 24000 ticks of the game running (20 minutes), as hours, minutes and seconds |
| Difficulty | once the mobs' difficulty would read more than 0.0 | the value the pack's script last set |

The difficulty is the script's (`hive_setup.js`, section 9): each minute it runs `/hivecraft difficulty
<value>`, or `/hivecraft difficulty none` while no colony exists. The command needs operator level 2. The
pack switches Improved Mobs' own display off, which showed from the first minute.

The forfeit counter only counts. Nothing happens to a team when it reaches nothing, and it does not go
away for a team that has founded its hive: the mod does not know the teams yet.

## Force fields that can be hit

Since 2.13.0, with Modular Force Field System (MFFS 5.4.44) in the pack. MFFS's field blocks cannot be
broken, and on its own nothing done to one costs anything. `compat/ForceFields` makes a hit on a field
block take Fortron from the projector that made it:

| Hit | Costs the projector |
| --- | --- |
| A player's left click on a field block (not in creative) | the player's attack damage, a fifth of it for a swing that has not recharged, times `fortron_per_damage` |
| An arrow or other projectile that lands on a field block | an arrow's damage times its speed, 4 for anything else, times `fortron_per_damage` |
| An explosion with a field block in reach (twice its power, 16 blocks at most) | its power (a creeper is 3, TNT 4) times `fortron_per_explosion_power`, once for each projector |
| A mob with a target behind the field, within 3 blocks of it, once a second | the mob's attack damage (2 if it has none) times `fortron_per_damage`; a creeper lights its fuse instead, and its blast costs as any explosion |

A projector that cannot pay the whole cost is breached: it is emptied, switched off and held off for
`breach_seconds` (120), and its field falls on the projector's next tick. No button, redstone signal or
computer brings it back before the time is over. After it, a projector held on by redstone comes back by
itself; one that was switched on by its screen or a computer has to be switched on again. A hit sounds
like a shield and throws sparks, a breach like a shield breaking.

The numbers are in `config/hivecraft-common.toml`, the mod's first settings file (`HiveConfig`), under
`[force_fields]`: `fortron_per_damage` 1000, `fortron_per_explosion_power` 10000, `mobs_hit_fields` true,
and the four below.
For scale: a projector holds 500,000 Fortron before capacity modules, a field costs 5 Fortron a tick
plus its modules (times up to 10 for a large field), and a coercion deriver makes up to 200 a tick at 400
FE each. So a sword hit of 7 is 7,000 Fortron, 2.8 million FE. These are first values, not yet played.

The mob rule reads the mob's own target (`Mob.getTarget`). MineColonies' combat AI keeps a threat table of
its own but sets that target too whenever it changes (`TargetAI.onTargetChange`, read in the 1.1.1403
jar), so its raiders and guards should count; that has not been seen in game.

## No field runs for ever

Since 2.14.0 (`compat/ForceFieldLimits`). A projector has a run time, `max_run_seconds` (600): every tick
it is switched on uses it, every tick it is off gives it back, the whole of it in `recharge_seconds`
(600). A projector switched off early can be switched on again at once, for what it has left. One that
has used it all must recharge in full first: until then it is off, and the switch, redstone and computers
do nothing. A projector left switched on comes back by itself when the time is back. `max_run_seconds` 0
takes the limit away.

The count is kept on the projector and only moves while its chunk is loaded. It counts the time the
projector is switched on, whether or not it has the Fortron to hold its field.

Two mixins into MFFS do it: `ForceFieldMachineMixin` makes a recharging or breached projector answer "not
active" in the one place MFFS asks (`FortronBlockEntity.isActive`), and `ProjectorTickMixin` counts each
tick. Both are required, like the Advanced Peripherals one: each time a world starts the log says
`Modular Force Field System: projectors have a run time and a breach time`, or, as an error, that MFFS is
NOT patched. Look for that line after an update of MFFS.

## One projector to a team

Since 2.14.0 (`compat/ForceFieldOwners`). `projectors_per_team` (1) is how many projectors a team may have
placed. Placing one more is refused with a line above the hotbar, until one of the team's own is gone.
While there is a limit only a player can place a projector, not a turtle or a machine, and a player in
creative is not counted. With one projector to a team, two cannot take turns to keep a field up for ever.

A team is the player's FTB Teams team: the party, or the player alone. HiveCraft's own teams are not
built; when they are, `world/Teams` is the one place to change. The list is in the world's
data folder as `hivecraft_force_fields.dat`. A projector that is gone is struck off the next time its
team places one, if its chunk is loaded then.

## The team chest

Since 2.22.0 (`chest/`). The mod's first block: an ender chest for a team. A player places one and it
becomes a chest of the team the player is on at that moment (`world/Teams`: the FTB Teams party, or the
player alone), and stays that team's whoever the player joins later. Every chest of a team opens the same
store, three rows of nine, and only a member of the team can open one: anyone else hears a locked chest and
is told whose it is. Anyone can break a chest, with a pickaxe and as slowly as an ender chest; it drops
itself and spills nothing, because the items are the team's (`TeamChestStorage`, in the world's data
folder as `hivecraft_team_chests.dat`) and never in the block. Only a player can place one: a chest a
turtle or a machine placed would be no team's.

A chest placed while a player is alone belongs to the player's own team of one. A player who then joins a
party cannot open it until they leave the party again; nothing in it is lost.

| Recipe (shaped, makes one) | |
| --- | --- |
| `G P G` | G: a gold ingot (`#c:ingots/gold`), P: an ender pearl (`#c:ender_pearls`) |
| `B E B` | B: any banner (`#minecraft:banners`), E: an ender chest |
| `G P G` | |

It is drawn as one dark stone chest for every team (a block model, so the lid does not swing), with a
band, a latch and a mark on the lid in the team's colour and motes of that colour around it; the item's
trim is gold. The colour is FTB Teams' colour for the team, or one worked out from the team's id without
FTB Teams, and each chest keeps the colour and name it was last placed or opened with to tell the clients
(`TeamChestBlockEntity`). The six pictures are drawn by `tools/team_chest_textures.py`.

Under `[team_chests]` in `config/hivecraft-common.toml`:

| Setting | Default | Does |
| --- | --- | --- |
| `chests_per_team` | 0 | how many chests a team may have placed; 0 is no limit. A player in creative is not held to it |
| `rows` | 3 | rows of nine slots a store shows, 1 to 6. A store always keeps 54 slots, so fewer rows hides the rest and loses nothing |
| `machines_can_fill` | false | whether hoppers, pipes and turtles may put items into a chest. They can never take any out: a machine cannot say whose it is. Off because items here do not travel without being carried, and because anyone's hopper could fill a team's store. Restart the server after changing it |

Not built: the chest does not open to everyone when its team forfeits (there is no forfeit yet), and the
team's flag is not drawn on the lid. The chest's look has not been seen in game yet: the model and
pictures load without complaint in the development client, and no more is known.

## Force field machines as peripherals

MFFS has no ComputerCraft support. `compat/ForceFieldPeripheral` adds methods through CC: Tweaked's
generic peripherals, so a computer beside a machine, or a wired modem on one, sees `mffs:projector`,
`mffs:fortron_capacitor` or `mffs:coercion_deriver`.

| Method | On | Gives or does |
| --- | --- | --- |
| `isActive()` | all three | whether it is running: switched on, or held on by redstone; never for a projector that is recharging or breached |
| `setActive(boolean)` | all three | what the button in its screen does; redstone still holds it on |
| `getFortron()`, `getFortronCapacity()` | all three | the Fortron it holds and can hold |
| `getFrequency()` | all three | the frequency it shares Fortron on |
| `getFortronCost()` | projector, capacitor | Fortron used each tick while it runs |
| `getFieldSize()` | projector | the blocks its field is made of |
| `getRunTime()` | projector | seconds the field lasts on the Fortron held now, with nothing coming in and no hits |
| `getRunTimeLeft()` | projector | seconds it may still be switched on before it must recharge; 0 while it recharges |
| `getLockTime()` | projector | seconds until it can be switched on again, after running out or a breach; 0 when it can be now |

The machines' item and fluid slots show as CC: Tweaked shows any inventory or tank; `pushItems` and the
rest are off in the pack as everywhere.

Both classes are compiled against the two mods (`compileOnly` in `build.gradle`: CC: Tweaked's API from
its own Maven, MFFS from Modrinth's), and neither is loaded unless MFFS is installed. A changed MFFS shows
as a crash on the first hit or method call, not at start, so check both after an update.

## Game tests

`gradlew runGameTestServer` in `mod/` starts a test server with MFFS and runs `gametest/ForceFieldTests`:
eight tests on a real projector with a cube field seven blocks across. On 2026-12-01 all eight passed:

| Test | Shows |
| --- | --- |
| A husk, a vindicator and a skeleton, each with a villager inside the field as its target | all three walk up to 0.3 blocks from the field and hit it once a second: 18,000 to 42,000 Fortron in 15 seconds for the husk, 70,000 for the vindicator |
| A creeper | goes off at the field: 30,000 Fortron |
| A spider | climbs on the field and seldom has it between itself and the target: one or two hits in 15 seconds, and in one run it died. The weak case |
| Breach | an explosion costing more than the projector holds switches it off; with its Fortron back and its switch on it stays off, and comes back when the two minutes are over |
| Run time | a projector out of run time goes off, cannot be switched on while it recharges, and comes back by itself after |
| Team limit | a team's second projector is refused, and allowed once the first is gone (without FTB Teams, so a player alone) |

`gametest/TeamChestTests` has four more, which passed on 2026-12-03 (the test server has no FTB Teams, so
two mock players are two teams): a team's two chests are one store that another team cannot open, and
breaking one spills nothing; with `chests_per_team` at 1 a second chest is refused until the first is
gone; machines find no chest with `machines_can_fill` off, and with it on can put in and not take out;
and the store, the chests' places and what a client is told come back from saving as they went in.

The lines to read in the output start with `[reach]`, `[breach]`, `[run time]` and `[team limit]`. Not
covered: a player's click, arrows, the computer methods, FTB Teams parties, and MineColonies' mobs. 2.14.0
is in the instance; nothing has been seen in a played game yet.
