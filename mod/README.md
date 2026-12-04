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
| Any time, one player | they are on no team and not a spectator, in a world with teams (The teams, below) | runs on |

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
  `POST /api/game/heartbeat` with the key as `Authorization: Bearer` and its id and name (and, since 2.25.0, its teams and their players: The teams, below). 200: the link is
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

A team is the game's team the player is on, or failing that their FTB Teams team (The teams, below). The list is in the world's
data folder as `hivecraft_force_fields.dat`. A projector that is gone is struck off the next time its
team places one, if its chunk is loaded then.

## The teams

Since 2.25.0 (`world/Teams`, `world/TeamRoster`). The game's teams are the ones the host listed when the game
was set up in the app (`teams.teams` in the world's setup), and the team of the defeated where the setup has
one. Each has a number, 1 to 5 as listed and 0 for the defeated, and an id made from that number alone
(`Teams.id`), so a team has its id before it has a player and keeps it whoever joins or leaves. Its name,
colour and whether it may have a hive are read from the setup each time the server starts. Which player is
on which team is kept in the world's data folder as `hivecraft_teams.dat`, and who is a spectator with it.

In a world with teams nobody plays without one: a player is on a team or is a spectator. A player who comes
online on neither is placed at once, and looked at again every second:

| | |
| --- | --- |
| A place kept | a player the setup keeps a place for on a team (`reserved_for`), or names as its leader, goes to that team, however full it is |
| The rule | anyone else goes by `new_players`: the team with the fewest players and of those the lowest number (`smallest`), one at random (`random`), the one they pick (`choose`) or the one the host picks (`host`) |
| The limits | only a team with room takes a new player: fewer players than `max_players_per_team`, counting the places it still keeps, while all the teams together have fewer than `max_players`, counted the same way. A place is no longer kept once its player is on any team or watching. The team of the defeated is never one a new player goes to |
| No room | with no team to go to, the player becomes a spectator if the game has room for one (`spectators`, `max_starting_spectators`) |

A player still on neither (they have yet to pick, the host has, or the game is full) is held where they
stand, exactly as the whole game is held at its start (`WorldStart`: no moving, no reach, no harm), while
the world runs on for everyone else, and reads above the hotbar what is waited for. A spectator is kept in
the game's spectator mode, and is given the world's own mode again when put on a team. Someone an operator
put in spectator mode by hand is left alone for as long as they stay in it. Everyone is told in chat when a
player is put on a team or made a spectator.

| Command | Whose | Does |
| --- | --- | --- |
| `/hivecraft join <team>` | a player on no team, where the rule is `choose` | puts them on the team of that number, if it has room |
| `/hivecraft team` | the host | lists the teams, each with its players, and the spectators |
| `/hivecraft team set <players> <team>` | the host | puts the players on the team of that number, off whichever they were on. Team 0 is the team of the defeated |
| `/hivecraft team spectate <players>` | the host | makes the players spectators |

The host is the player whose own game is the server, an operator of level 4, or the console, and is held to
the same limits: a full team is refused. There is no taking a player off every team: they go to another,
or become a spectator.

`Teams.of(player)` is what the team chest and the projector limit ask. A player on one of the game's teams
gets that team. A spectator, and every player of a world with no setup, gets what they got before:
their FTB Teams team (the party, or the player's own team of one), or without FTB Teams themselves. So a
chest or a projector placed before a player was put on a team stays with the FTB team it was placed for.

A world with teams tells the app who is on which with every heartbeat (`teams` in `POST
/api/game/heartbeat`); the app keeps the last it was told and gives it to anyone logged in (`GET
/api/game/teams`). Nothing in the app shows it yet.

Not built: what a leader is beyond having a place kept, a screen to pick a team on (it is a command),
picking from the app, the app being told who is a spectator, switching by the players themselves,
alliances, friendly fire, and moving a defeated team's players. None of the joining has been played: the
game tests cover where a player goes, not a real player coming online. FTB Teams is not told
of the game's teams, so FTB Chunks' claims are still by FTB party. A player can still make and leave FTB
parties, which changes nothing for a player who is on one of the game's teams.

## The team chest

Since 2.22.0 (`chest/`). The mod's first block: an ender chest for a team. A player places one and it
becomes a chest of the team the player is on at that moment (`world/Teams`: the game's team, or for a
player on none the FTB Teams party, or the player alone), and stays that team's whoever the player joins later. Every chest of a team opens the same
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
trim is gold. The colour is the setup's colour for a team of the game, else FTB Teams' colour for the team, or one worked out from the team's id without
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

## The Potion of Trespass

Since 2.23.0 (`potion/`). A drink that gives the Trespass effect for three minutes and leaves its bottle;
it stacks to 16. It is crafted, and dear: a glass bottle in the middle, a diamond above and below it, a
block of gold on either side and an eye of ender in each corner.

The recipe only works in a world whose setup has the potion on (`hivecraft.colony.potion_of_trespass`,
"Potion of Trespass" on the app's Mod page). In any other world, one that was not set up on the Host Game
screen included, the same ingredients make nothing. The recipe is its own type, `hivecraft:trespass_potion`
(`TrespassRecipe`: a shaped recipe that also asks the world's setup), and whatever crafts asks a recipe
whether it matches, so a crafter, a turtle and any mod's machine are held to it as a crafting table is.
A recipe viewer still lists it.

The effect is only a mark so far. The rule that keeps enemies out of a colony is not built, and neither
is the number of potions a team may hold: both will read what is here. The effect's picture is drawn by
`tools/trespass_icon.py`; the bottle is the game's own, tinted.

## The HiveMind

Since 2.24.0 (`hive/`): the blocks, items, pictures and recipes, waking a HiveMind, its power and its
sides, and fitting modules. The rules around it (one to a team, whose it is, not being broken) and
everything a module unlocks are not built. What a HiveMind is for, and what is decided about it, is in
`docs/v2.md`.

**Waking.** A HiveMind is placed asleep. A right click with an empty hand wakes it (anyone's, for now):
it lights up and stays awake. On an awake one the same click says how many modules are fitted, until it
has a screen of its own.

**Power.** An awake HiveMind powers itself: it makes `power_per_tick` FE each tick (20, weak on purpose),
keeps up to `power_buffer` (4,000), and each tick gives what it holds to whatever beside it takes power.
Power can be drawn from it and never put in. Both numbers are under `[hivemind]` in
`config/hivecraft-common.toml`.

**Sides.** Every side of a HiveMind takes a power cable, an item pipe or hopper, and a CC: Tweaked
networking cable or wired modem. Items go into nine slots that nothing uses yet: a store for whatever is
decided later, spilt when the block is broken; a module cannot be piped in. In a wired network the HiveMind
is a link like a cable, joining what is on its sides (`compat/HiveMindNetwork`, only with CC: Tweaked
installed); it is not a peripheral and has no methods yet.

**Modules.** Hold a module to an awake HiveMind and right-click: it asks, since a fitted module never
comes out, and a second click by the same player within five seconds fits it and uses the item up. One of
each kind; Automation needs RC and Crafting fitted first. A broken HiveMind drops no modules. The modules
are saved with the block and told to the clients, which do not show them yet.

| Thing | Is | Note |
| --- | --- | --- |
| HiveMind (`hivemind`) | a block | a caged plinth, a glass tank, a cap and an aerial, nearly two blocks tall. Two looks, `active=false` (asleep, how it is placed) and `active=true` (awake, light 10); a right click wakes it |
| Power, Computer, Storage and Peripheral Component (`hivemind_<name>_component`) | blocks | one casing, four faces; each faces whoever placed it |
| Module Casing, Advanced Module Casing (`module_casing`, `advanced_module_casing`) | items | gunmetal rim and gold rim |
| 20 modules (`<name>_module`, listed in `HiveModule`) | items, never placed | a hexagonal cartridge, the casing's rim, a colour and a mark each; the tooltip says what the module is for and which casing it is on |

All of them are in a creative tab of their own, HiveMind. The blocks are mined with a pickaxe, as slowly
as the team chest, drop themselves and are not moved by pistons. The HiveMind, the components and the
modules do not stack.

Recipes (all shaped, each makes one). Glass is our own reinforced glass (below). The bucket of experience is
Mob Grinding Utils' (`mob_grinding_utils:fluid_xp_bucket`), the pack's one liquid experience: Sophisticated
Core's bucket is not taken, and the pack hides it.

| Makes | Top row | Middle row | Bottom row |
| --- | --- | --- | --- |
| HiveMind | glass, ender modem, glass | Power Component, bucket of experience, Computer Component | Storage Component, spawner, Peripheral Component |
| Power Component | glass, elite control circuit, glass | lava bucket, energy detector, lava bucket | three heat generators |
| Computer Component | glass, elite control circuit, glass | wired modem (block), advanced monitor, wired modem (block) | advanced pocket computer, advanced computer, advanced pocket computer |
| Storage Component | glass, elite control circuit, glass | crafting grid, controller, RS bridge | 64k storage disk, disk drive (Refined Storage's), 64k storage disk |
| Peripheral Component | glass, elite control circuit, glass | block reader, player detector, NBT storage | geo scanner, colony integrator, environment detector |
| Module Casing | steel, glass, steel | glass, advanced control circuit, glass | steel, wired modem, steel |
| Advanced Module Casing | gold, elite control circuit, gold | reinforced alloy, Module Casing, reinforced alloy | gold, ender pearl, gold |

A module is its signature item above its casing, with the same item on either side of the casing:

| Module | Casing | Signature | Either side |
| --- | --- | --- | --- |
| RC | basic | advanced turtle | wireless modem |
| Chat | basic | chat box | speaker |
| Player | basic | player detector | observer |
| Inventory | basic | Backpack Manager (below) | inventory manager |
| Storage | basic | RS bridge | exporter |
| Crafting | basic | pattern grid | autocrafter |
| Energy | basic | energy detector | energy tablet |
| Colony | basic | colony integrator | clipboard (MineColonies) |
| Survey | basic | geo scanner | empty map |
| Transit | basic | train station (Create) | detector rail |
| Audio | basic | speaker | note block |
| Magic | basic | enchanting table | brewing stand |
| GPS | advanced | ender modem | compass |
| AR | advanced | smart glasses | advanced monitor |
| Automation | advanced | mechanical arm | clock |
| Security | advanced | environment detector | focus matrix (MFFS) |
| API | advanced | advanced pocket computer | book and quill |
| Diplomacy | advanced | lectern | emerald |
| Recall | advanced | teleportation core | eye of ender |
| Relay | advanced | bell | sculk sensor |

A recipe is only loaded when the mods its ingredients come from are installed
(`neoforge:conditions`), so the mod still starts alone. The spawner in the HiveMind's recipe is any
spawner: a recipe cannot tell a villager spawner from another, so that check waits for the code.

Every picture, model, block state, loot table, recipe and tag is written by `tools/hivemind_assets.py`
from the tables at its top: change a recipe or add a module there and run it again. The names and
tooltips are in `lang/en_us.json`, and a new module also needs its line in `HiveModule`.

Not built: one to a team and whose a HiveMind is, not being broken or moved, its screen, what each module
unlocks, the team's colour on the block, the modules shown on it, any use for the nine slots, and a
peripheral for computers. Not seen in a played game: the look (no client has drawn the models), cables
and pipes of the pack's mods on its sides, and the wired network, which no test covers because the test
server has no CC: Tweaked. The recipes' items and tags, the names and the pictures the models name were
checked against the pack's game-data dump.

## Reinforced glass

Since 2.24.0 (`hive/ReinforcedGlass`), as it was in v1: glass in a steel frame, which the HiveMind's parts
are glazed with. Steel ingots (`#c:ingots/steel`) at the four corners and five glass panes in a plus make
four. Plain glass goes with any explosion; this has bedrock's blast resistance, and the `wither_immune`
and `dragon_immune` tags keep those two off it. It joins up like glass, lets light through, is no place
for mobs to spawn, is taken down with a pickaxe and drops itself.

## The Backpack Manager

Since 2.24.0 (`backpack/`), as it was in v1, and only with CC: Tweaked and Sophisticated Backpacks
installed. Advanced Peripherals' Inventory Manager, for a backpack: it holds one memory card (right-click
it with a card bound to a player; an empty hand takes the card back) and is a peripheral of type
`backpack_manager` that reads that player's linked backpacks and moves items between one of them and the
inventory on one of its own sides. A backpack is linked by carrying the Backpack Link, a Sophisticated
Backpacks upgrade that does nothing else. The methods are listed on `BackpackManagerPeripheral`.

| Makes | Top row | Middle row | Bottom row |
| --- | --- | --- | --- |
| Backpack Manager | iron, leather, iron | redstone, peripheral casing (Advanced Peripherals), redstone | iron, wired modem, iron |
| Backpack Link | gold, eye of ender, gold | iron, upgrade base (Sophisticated Backpacks), iron | redstone block, ender modem, redstone block |

Not brought over: the app's backpack settings. v1's game tests for it came with it and pass.

## What came over from v1

Since 2.24.0 (`HiveKit`, and the packages it names). Only the app and its UI are being rebuilt for v2, so
what v1's mod added to the game is here as it was, code and pictures unchanged but for where things are
registered: v1 kept them in its mod class, v2 in `HiveKit`. All of it is built on CC: Tweaked and exists
only with that mod installed; the Colony Bridge also needs MineColonies, the recharging turtle CC: Battery,
the salvaging patch Apotheosis. The settings are under `[computers]` and `[energized]` in
`config/hivecraft-common.toml`.

| Thing | What it does |
|---|---|
| Disk space by computer kind | CC: Tweaked has one limit for every computer. `config/hivecraft-common.toml` has two: `space_normal` (500000 bytes) and `space_advanced` (1000000), for computers and turtles alike; 0 leaves a kind on CC: Tweaked's limit. A changed value reaches a computer the next time it boots. `mixin/ServerComputerMixin`, written against CC: Tweaked 1.121.0. |
| The silk mining turtle | A **new** advanced turtle (never placed, no tools) and a diamond pickaxe with silk touch, anywhere in a crafting grid, make an Advanced Silk Mining Turtle: what it digs drops as silk touch drops it. An ordinary shapeless recipe (`data/hivecraft/recipe/silk_turtle.json`), so JEI lists it. Other enchantments on the pickaxe are allowed and lost. The pickaxe **stays on**: `turtle.equipRight()` on that side fails with "The silk touch pickaxe cannot be taken off" (`mixin/TurtleEquipCommandMixin`), so `hivecraft:silk_pickaxe` never exists apart from its turtle. The turtle's left side is free for a modem or anything else. |
| The recharging turtle | A **new** advanced turtle, a weak automata core (Advanced Peripherals) and a diamond battery (CC: Battery, any charge), anywhere in a crafting grid, make an Advanced Recharging Turtle (`data/hivecraft/recipe/recharger_turtle.json`, in JEI). Core and battery are used up. The turtle carries `hivecraft:recharger` on its right side, a peripheral of type `recharger`; the left side is free for a modem. `getBattery([where])` gives a table (name, tier, energy, capacity) for the battery in the computer or turtle at `where` (`front` by default, `up`, `down`, `self`), nil when it has none. `swap([where], [slot])` changes that battery for one battery of the slot (the selected slot by default): an empty slot just takes the battery out, a device without a battery just gets one; true, or false and a reason, and nothing moves on false. Spare batteries ride in the turtle's inventory and keep their charge; CC: Battery's chargers take and give batteries through `turtle.drop` / `turtle.suck`. `turtle.equipRight()` fails with "The recharger cannot be taken off" and its slot in the turtle's screen is locked (`mixin/UpgradeSlotMixin`, the silk touch pickaxe likewise: no taking out, no swapping another item onto it); on a normal turtle it refuses to work. `turtle/RechargerPeripheral`; CC: Battery's classes are touched only in `turtle/Batteries` and `mixin/TurtleDockMixin` (written against 1.2.0), and without that mod the upgrade is no peripheral. |
| Wake timers | A computer or turtle that is off draws nothing from its CC: Battery battery, so one with no work should sleep. Every computer gets a global `hivecraft` table: `hivecraft.wakeIn(seconds)` (1 to 86400) has it switched on again that many seconds of world time from now, `hivecraft.wakeDue()` gives the seconds left (nil for no timer), `hivecraft.cancelWake()` forgets it. `wakeIn` does not switch the computer off: `os.shutdown()` comes next (the agent's `hive.sleep(seconds)` does both, after handing its runs back to the API). One timer per computer id, kept with the world (`hivecraft_wakes` in the overworld's data) and counted in game time, so it survives a restart and stands still while the world does. When due, the computer at the block it asked from is switched on if its chunk is loaded and it is still that computer; an unloaded chunk is looked at again every second. It goes through CC: Tweaked's own `turnOn`, so CC: Battery still refuses a flat battery (and brings the computer back itself once it has power). Not for pocket computers. `power/WakeTimers`, `power/WakeApi`. |
| Flat turtles on a dock | A turtle that stands on a CC: Battery Turtle Dock with a flat battery is switched on once the dock has charged it again, however it came to be off. CC: Battery (`autoReboot`) only brings back a computer it saw run flat or refused to start; a turtle that was already off when a flat battery went in, or that has never run, would sit on the dock charged and off. The dock's own tick (`mixin/TurtleDockMixin`, written against CC: Battery 1.2.0) asks `turtle/Batteries.wakeWhenCharged` about the turtle above it: flat, it gets CC: Battery's `resume_when_powered` mark; marked and with charge, it is switched on. A turtle that shut itself down with charge left (asleep on a wake timer) has no mark and stays asleep. CC: Battery's `autoReboot = false` turns this off too. The dock holds no power of its own: what it is given goes straight into the turtle's battery. |
| The salvaging table keeps its grid | Apotheosis' salvaging table kept nothing on the left: the twelve grid slots belonged to the screen of whoever had it open, and an item a pipe put in was salvaged on the spot, at the best yield, without ever showing there. Now the table keeps the grid itself (`hivecraft_grid` in the block's data, beside Apotheosis' `output`). Pipes and hoppers, on any side: slots 1 to 12 are the grid, in only, one item a slot and only an item that has a salvaging recipe; slots 13 to 18 are the output, out only. Nothing is salvaged until the button in the screen is pressed, a computer says so or redstone does: a signal arriving at the table salvages the grid once, so a pulse is one salvage, and a signal that stays on salvages again every second for as long as it is there (which also picks up an item that had to wait for room on the right); the screen shows the same grid, closing it leaves the items there, and a broken table drops them. Behind a wired modem the table has CC: Tweaked's inventory methods (`list()`, `size()`, `getItemDetail(slot)`) and, with the extra type `salvaging_table`: `listGrid()` (the left, by slot 1 to 12, name and count), `salvageGrid()` (salvages as the button does and returns `{salvaged, waiting}`; an item whose output has no room on the right is left in the grid and counted as waiting, where the button hands the rest to the player) and `listOutput()` (the right, by slot 1 to 6, until something takes it). `salvage/Salvaging`, `salvage/SalvagingPeripheral`, `mixin/SalvagingTableTileMixin`, `mixin/SalvagingMenuMixin`, `mixin/SalvagingTableBlockMixin`; written against Apotheosis 8.3.6 and Placebo 9.8.1, and without Apotheosis none of it loads. |
| The Energized Anvil and Energized Enchanting Table | A vanilla anvil or enchanting table is no peripheral: it keeps nothing, its slots belong to the screen of the player using it. These two blocks do the same work for a computer, paid in FE and liquid experience. Each faces the player who set it down and holds three slots, which a computer calls `left`, `top` and `output` and a pipe reaches by side (left and right as you look at the front): the left side puts into `left` (one item; on the anvil anything that takes damage, on the table a book or anything a table can enchant that is not enchanted yet), the top puts into `top` (on the anvil any item, on the table lapis lazuli only), the right side takes from `output`; front, back and bottom reach no slot. FE comes in on any side (a 100000 FE buffer, 1000 FE a go), and so does liquid experience: a 256000 mB tank for any fluid tagged `c:experience` (Mob Grinding Utils' fluid XP, 20 mB a point, which an absorption hopper makes from orbs). Neither comes out again except as the price of work. **The anvil** does what an anvil does with the left item, the top item and its name: repairs with material, merges two of a kind, applies a book's enchantments, renames. It asks a vanilla anvil screen for the result and its price in levels and takes the craft out of it as a player would, so the top item is used as an anvil uses it (so much repair material, all of a book or second tool, nothing when only renaming) and what the pack changes about anvils holds here too: this pack lifts vanilla's 39-level "too expensive" cap, and the game tests price and do a 46-level repair. **The table** enchants at a level the computer picks, 1 up to 8 bare or up to 30 with fifteen or more bookshelves placed as a vanilla table wants them; a level up to 10, 20 or 30 takes 1, 2 or 3 lapis, and the enchantments are drawn as a vanilla table draws them for that level (a book keeps one). **The price**: work is worth so many levels (the anvil's price, or the enchanting level), `fe_per_level` FE each (1000), and experience is paid as a player would pay it: on the anvil all the points of that many levels from 0, at the table the points of the top 1, 2 or 3 levels below the enchanting level, `xp_mb_per_point` mB a point (20); both settings are in `config/hivecraft-common.toml`. A peripheral on every side, for a computer beside it or a wired modem, of type `energized_anvil` or `energized_enchanting_table`: `getEnergy()`, `getEnergyCapacity()`, `getExperience()`, `getExperienceCapacity()` (mB), `getExperienceFluid()` (the fluid's id, nil when empty), `list()` (a table with `left`, `top`, `output`: name and count), `getItemDetail("left" \| "top" \| "output")`, `isReady()` (true, or false and what is in the way). A cost is a table: `levels`, `experience` (mB), `energy` (FE), `materials` (items the top slot gives up), `affordable`, and `problem` when it is not affordable. The anvil adds `getName()` / `setName(name)` (at most 50 characters, kept with the block; with no name the item keeps its own), `getCraftCost()` (the cost, with `result`: the item it would make; nil and why when an anvil makes nothing of the two) and `craft()`; the table adds `getMaxLevel()`, `getEnchantCost([level])` and `enchant([level])` (the highest level by default; nil, or false, and why for a level out of reach). `craft` and `enchant` return true and the cost with `result`, or false and why, and nothing is spent or moved on false; the output must be empty for either. No screen: a right-click says what the block holds, breaking it drops its items (its FE and experience are lost). Recipes (they need Advanced Peripherals): iron, anvil, iron / redstone block, peripheral casing, redstone block / iron, wired modem, iron; diamond, enchanting table, diamond / redstone block, peripheral casing, redstone block / obsidian, wired modem, obsidian. The textures are drawn by `tools/energized_textures.py`. `energized/EnergizedBlock`, `energized/EnergizedBlockEntity`, `energized/EnergizedWork`, `energized/EnergizedPeripheral`. |
| The Energized Brewing Stand | A vanilla brewing stand brews on blaze powder whenever it can; this one, the third energized block, brews when a computer says so, at once, for FE and blaze powder: no experience (it has no tank, a pipe finds none), the same 100000 FE buffer. It holds eight slots, as a vanilla stand has three bottles to an ingredient and a place for blaze powder, by the same sides as the other two and the back: the left side puts into `left1` to `left3` (one bottle each, whatever the world's brewing rules take as a bottle: a water bottle, a potion; not an empty glass bottle), the top puts into `top` (anything that is a brewing ingredient), the right side takes from `output1` to `output3`, the back puts into `fuel` (blaze powder only, in only); front and bottom reach no slot. A brew is done at once: every left bottle the top ingredient does something to, by the world's own brewing rules (vanilla's mixes and the recipes mods add), is brewed and moved to the output, for one ingredient and `fe_per_brew` FE (2000, in `config/hivecraft-common.toml`) however many bottles that is, and blaze powder as a vanilla stand burns it: a brew that finds the stand without charge burns one powder from `fuel`, which pays for twenty brews (the charge is kept with the block); a bottle the ingredient does nothing to stays on the left. What an ingredient leaves behind (the bottle of dragon's breath) is thrown out on top of the block. NeoForge's brewing events are not sent. A peripheral on every side of type `energized_brewing_stand`: `getEnergy()`, `getEnergyCapacity()`, `list()` (a table by slot name: name and count), `getItemDetail(slot name)`, `isReady()`, `getFuel()` (brews the powder now burning still pays for, 0 to 20), `getBrewCost()` (a table: `energy`, `materials` (1), `fuel` (blaze powder it burns: 1 when there is no charge left, else 0), `results` (the bottles it would make, in the order of the bottles they come from), `affordable`, and `problem` when it is not; nil and why when the ingredient does nothing to any bottle) and `brew()` (true and `energy`, `materials`, `fuel`, `results`, or false and why, with nothing spent or moved on false; the three outputs must be empty). A right-click says what it holds, breaking it drops its items. Recipe (it needs Advanced Peripherals): blaze rod, brewing stand, blaze rod / redstone block, peripheral casing, redstone block / cobblestone (any stone a brewing stand is made of), wired modem, cobblestone. The same four classes as the anvil and the table. |
| Our turtles are advanced only | CC: Tweaked lists every registered upgrade on a normal turtle and on an advanced one, in its creative tab (which is JEI's item list) and as made-up "turtle + upgrade item" recipes in JEI. The silk pickaxe and the recharger are left out of the normal turtle's list (`mixin/CreativeTurtlesMixin`) and out of the made-up recipes altogether (`mixin/UpgradeRecipeGeneratorMixin`), so JEI shows the Advanced Silk Mining Turtle and the Advanced Recharging Turtle with their real recipes and nothing else. CC: Battery gives every turtle item its Turtle Dock ponder scene; on our two turtles the "Hold [W] to Ponder" line and key are dropped (`mixin/PonderTooltipMixin`, client only, written against Ponder 1.0.82 inside Create 6.0.10), ordinary turtles keep it. `turtle/OurTurtles` tells ours from the rest. |
| A stack on a turtle's upgrade slot | CC: Tweaked 1.121.0 closes the game ("must be of size 1") when the upgrade slot of a turtle's screen is clicked with two or more of an upgrade item on the cursor. The lookup behind it now sees one item of the stack, so a click puts one in. `mixin/UpgradeManagerMixin`; drop it once CC: Tweaked fixes this itself. |
| The AR Controller | A block (`hivecraft:ar_controller`: glass pane, spyglass, glass pane / redstone, peripheral casing, redstone / iron, wired modem, iron) that is a peripheral of type `ar_controller`, for drawing on its player's glasses. **A place holder for now**, so it can stand in a base: Advanced Peripherals had this block until 0.7 and has only the worn Smart Glasses in 0.8. It remembers who placed it: `getOwner()` gives their name, `getOwnerUuid()` their uuid, `isOwnerOnline()` whether they are in the world, and `isReady()` answers `false` with the reason until it can draw. |
| The Colony Bridge | A block (`hivecraft:colony_bridge`) that is a ComputerCraft peripheral of type `colony_bridge`: the way a computer **changes** things in a MineColonies colony. See below. |
| The crates | Two wooden boxes for where a barrel would hoard too much: the small crate (`hivecraft:small_crate`, 2×2 slots; two wooden trapdoors over four planks) and the crate (`hivecraft:crate`, 3×3; three trapdoors over six planks). v1 had three: its one-slot small crate is gone, and its crate and medium crate are these two (2026-12-04). Pipes and turtles reach them from every side; a comparator reads how full they are. The screen draws the dispenser's picture with the crate's own square of slots. |

Not brought over, because v2's app does not read files from the game folder: the world's status file, the
inventories file, the list of force-loaded chunks, backpack upgrade settings and the item icon export
(v1's `link/` and `client/IconExport`). v1's mixins ran with `defaultRequire` 1, so one that no longer
matched stopped the game; v2's run with 0, as its own do, so a mod that is not installed is no error.
The patches that say in the log whether they took still do.

### The Colony Bridge

Advanced Peripherals' Colony Integrator reads a colony. The bridge is the other half: each method
does what a button in a MineColonies window does, through the calls MineColonies' own windows end in.

Recipe (in JEI): diamond, ender modem, diamond / ultimate control circuit, **colony integrator**,
ultimate control circuit / diamond, clipboard, diamond. Change it in
`data/hivecraft/recipe/colony_bridge.json`, or override it from KubeJS.

Rules:

- It works in the colony it stands in.
- It acts as the player who placed it, and that player must be the colony's owner or an officer;
  otherwise every method fails and says so. A bridge set down by a machine has no owner.
- A hut is named by the position of its hut block, `{x=, y=, z=}`: the `location` the Colony
  Integrator's `getBuildings()` gives. Citizens and work orders go by their ids from the same peripheral.

| Method | Does |
|---|---|
| `isReady()` | `true`, or `false` and the reason (not in a colony, owner has no standing) |
| `getOwner()` | the name it acts as |
| `getSettings(hut)` | the hut's settings: `{key, kind = "bool" / "int" / "choice" / "other", value, options}` |
| `setSetting(hut, key, value)` | changes one: a boolean, a number, or one of a choice's `options`. `key` is the full id or just its path |
| `hire(hut, citizenId)` / `fire(hut, citizenId)` | gives or takes the hut's job. Hiring someone who works elsewhere is refused: fire them there first |
| `setHiringMode(hut, mode)` | `"default"`, `"auto"`, `"manual"` or `"locked"` |
| `setCitizenPaused(citizenId, paused)` / `restartCitizen(citizenId)` | the pause and restart buttons of a citizen's job |
| `requestUpgrade(hut)` / `requestRepair(hut)` | a build order for the hut's next level, or a repair, for any builder |
| `setWorkOrderPriority(id, n)` / `cancelWorkOrder(id)` | the work order list |
| `setMinimumStock(hut, item, stacks)` / `removeMinimumStock(hut, item)` | the minimum stock tab of a hut that has one |
| `setHutName(hut, name)` | the hut's own name (`""` gives back the ordinary one) |

```lua
local colony = peripheral.find("colony_integrator")
local bridge = peripheral.find("colony_bridge")
for _, b in ipairs(colony.getBuildings()) do
  if b.type == "builder" then bridge.setHiringMode(b.location, "manual") end
end
```

Not in it yet: crafter recipes (add, remove, order), research, requests (cancel, fulfil), guard
patrol points, farm fields. They are further buttons of the same kind.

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

`gametest/TeamTests` has two, which passed on 2026-12-04 with the 45 others. New players: a kept place is its
player's however the name is typed, and the leader's is kept too; others go to the smallest team, the lowest
number first; a team is full at its two players counting the places it keeps, and the game at its most; with
no team to go to the next comer watches, and the one after waits once the spectators' places are taken; at
random only a team with room is drawn; under `choose` and `host` a new player waits while a team has room.
Not covered: a real player coming online, being held, a spectator's game mode. The other: a world given a setup with two
teams and a team of the defeated has those three, each with the setup's name and colour and an id made from
its number; two players put on a team are on it and a third on none is a team of their own; a chest one of
them places opens to the team mate and not to a rival; the roster the app is told has every team with its
players; it comes back from saving as it went in; and a player moved or taken off has left the team. The
host's commands are not covered: they take players by name, which a mock player has none of to look up.

`gametest/TeamChestTests` has four more, which passed on 2026-12-03 (the test server has no FTB Teams, so
two mock players are two teams): a team's two chests are one store that another team cannot open, and
breaking one spills nothing; with `chests_per_team` at 1 a second chest is refused until the first is
gone; machines find no chest with `machines_can_fill` off, and with it on can put in and not take out;
and the store, the chests' places and what a client is told come back from saving as they went in.

`gametest/HiveMindTests` has four, which passed on 2026-12-03: the HiveMind, its components, the casings
and a module of every kind are registered, and no module can be placed or stacked; a placed HiveMind is
asleep and dark, and every component can be placed; a right click wakes it, and awake it makes its power
each tick, offers power and nine slots on all six sides, takes an item but no module by pipe, and spills
its slots when broken; a module is fitted by the same player's second click and used up, once only, with
Automation waiting for RC and Crafting, and the modules are saved, told to the clients and not dropped.
The wired network is not tested there.

**The build fetches every mod it is written against** (2026-12-04): CC: Tweaked from its own Maven,
MineColonies, Structurize and BlockUI from LDTTeam's, Apotheosis and Placebo from Shadows', and
Sophisticated Backpacks and its core, CC: Battery, Advanced Peripherals, Curios, Patchouli and MFFS from
Modrinth's, Mob Grinding Utils from CurseMaven, each at the pack's version (`build.gradle`; keep them in step with the instance). No folder of
jars is needed. The same mods are in the development runs, so `runGameTestServer` runs v1's tests too
(`ArControllerTests`, `BackpackManagerTests`, `ColonyBridgeTests`, `CrateTests`, `EnergizedTests`,
`LimitTests`, `PeripheralTargetTests`, `PowerTests`, `RechargerTests`, `SalvagingTests`, `SilkTurtleTests`,
`UpgradeSlotTests`): 45 tests in all, which passed on 2026-12-04. Mob Grinding Utils, whose liquid experience the energized
blocks' tests use, is on CurseMaven only (`curse.maven:mob-grinding-utils-254241:6588170`, 1.1.9). Since every run now has
the pack's mods, no test shows the mod starting without them any more.

The lines to read in the output start with `[reach]`, `[breach]`, `[run time]` and `[team limit]`. Not
covered: a player's click, arrows, the computer methods, FTB Teams parties, and MineColonies' mobs. 2.14.0
is in the instance; nothing has been seen in a played game yet.
