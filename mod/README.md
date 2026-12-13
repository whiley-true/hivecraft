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

Since 2.36.0 they are changed in the HiveCraft app and nowhere else: the host's home page there has a
Game settings box (`PUT /api/game/settings`). The game has no screen for them (HiveCraft Settings, which
was on the game menu from 2.15.0, is gone, with its packets) and no command that changes one
(`/hivecraft set` is gone).

| Who | How |
| --- | --- |
| The host, in the app | Game settings on the home page: the app writes the change into the submitted setup and hands a running world an order with the answer to its next heartbeat (`world/AppOrders`, kind `setting`), which `world/LiveSettings` applies |
| A world that was not running | takes the app's setup when it next starts (`world/SetupSync`), whether its stamp is new or not: these settings are no part of the stamp, so a change never holds the game |
| An operator of level 4, or a dedicated server's console | `/hivecraft settings` lists them, and changes nothing |

What is fixed is refused in the game too (`world/LiveSettings`), whatever the app asks. A change is
written into the world's setup. View distance and simulation distance take effect
at once: a dedicated server is told them, and at each start too; a host's own game has them put into its
setup's radius, which may be less than the random distance. Since 2.37.0 every player is told in chat when
one is changed, with what it now is ("The host changed a setting. View Distance: 12 chunks"): a change
made in the app shows nowhere else in the game.

### Frozen by the host

Since 2.38.0 the host can freeze the game from the app: **Freeze game** in the bar at the top of the host's
pages, which reads **Unfreeze game** while it is frozen (`PUT /api/game/frozen`). The app's answer to a
heartbeat carries it (`frozen`, `AppLink.frozen`), so the game follows within five seconds: it is held as
it is for anything else (`WorldStart`, `Hold.HOST`), every player stands where they are, the world's time
does not pass, and the line above the hotbar reads "The game is frozen by the host". It stays frozen
through restarts of the world until the host flips it back. A game test covers reading the app's word; a
world frozen and unfrozen from the app has not been played.

### A setup changed in the app, and restarting for it

Anything else changed in a submitted setup needs the world restarted, which is when it takes the app's
setup (`world/SetupSync`); until then the game is held. For a created world that is what the app's
Changeable column ticks and is not in the table above (difficulty, raids, the API's limits, backups, the
map, downtime): the host changes it from the world's row on the app's home page. Since 2.37.0 the world can restart by itself
(`world/SetupRestart`), where the host has **Restart on setup change** on in the app's App config (off
unless turned on; the app's answer to a heartbeat carries it as `restart`). The players are warned in
chat 30 seconds ahead, at 10, and for each of the last 5; then everyone but the host is sent off with a
line saying why, and:

| Where | How it restarts |
| --- | --- |
| A dedicated server | leaves `hivecraft-restart` in its folder and stops; `run_cli server` (`tools/server.py`), which started it, sees the file and starts it again. It sets `HIVECRAFT_RESTARTS` in the server's environment, and a server without it (started straight from `run.bat` or `run.sh`) never stops itself: it stays held, as before |
| A world hosted from a PC | the host's own game leaves the world and opens it again (`client/HiveCraftClient.reopen`), and it is opened to the other players again as it always is |

A world restarts once for a setup: one that comes back still running the setup it had (the app did not
answer as it started) stays held and waits for the host (`restartedFor`, kept in the world). Turning the
switch off, or putting the setup back, during the 30 seconds calls the restart off. On Windows
`run_cli server` now runs the server's one line itself and not `run.bat`, whose `pause` would hold a
restart until a key was pressed. Built and covered by game tests as far as the countdown and the app's
word go; a server stopping and starting again, and a PC's game reopening its world, have not been played.

## Each player's map

Since 2.33.0 (`world/MapPull`, `client/MapSender`, `net/MapRequestPayload`, `net/MapTilePayload`). The
app is given each player's own JourneyMap, the map their own game has drawn, so there is a map to a player
and none of the world. A server has no such map: when the setup's `map_pull` says it is time (`play`:
every `map_pull_hours` hours of the game running, 72,000 ticks to the hour; `real`: by the clock), or the
host runs `/hivecraft map pull` (`all` for every tile), it asks every player online. A player's game reads
the day map of the overworld from JourneyMap's folder for the world (`overworld/day/x,z.png`, a tile 512
blocks square), sends the tiles changed since it last sent any, each in pieces of 24,000 bytes, two pieces
a tick, and notes when in `hivecraft-sent` beside them. The server puts a tile together and hands it to
the app (`PUT /api/game/pairing/maps/{player}/{dimension}/{x}/{z}`). A tile of more than 2 MB, pieces out
of order, or more than eight tiles half sent at once are dropped. JourneyMap is asked for its folder by
name and is not compiled against. Not done: the other dimensions, the night and cave maps, and
a player who is offline when the maps are asked for (they are asked the next time).

Since 2.36.0 a player's map is also fetched when it is first drawn, without waiting for those hours. Each
player is asked for the whole of theirs once: as soon as they are in the running game, within ten seconds since 2.52.0 (two minutes in before that: twelve
of the looks `MapPull` takes every ten seconds, counted only while the game is not held), which is kept in
the world by the player's id. A game asked before JourneyMap has saved a tile looks again every ten
seconds, for up to half an hour, and answers once there is one. Not where the setup's `map_pull` is off.
Since 2.42.0 a team's map is also kept fresh between those fetches: once a minute of the game running, one
online player of each team is asked for their changed tiles, the team's players in turn (`MapPull.turn`,
which `MoreRulesTests` checks). A minute is how often JourneyMap 6.0.0-beta.50 writes changed tiles to
disk, so a tile reaches the app within about two minutes of its player's turn. A player on no team is a team
of one here, and is asked every minute. Not where `map_pull` is off.
Since 2.65.0 the app's Map page can have a whole team asked at once: its Refresh names every player of the
team in the app's next answer to the heartbeat (`map_pull`, read by `AppLink.mapPulls`), and each of those
who is online is asked for their changed tiles (`MapPull.askNamed`), so what a team mate has just seen need
not wait for their turn. The app lets a team do so once a minute. `MoreRulesTests` checks how the answer
is read and who is named; a real player's game answering has not been tried.
Since 2.47.0 that is all the setup says of it: `map_pull` is `on` or `off`, with no hours (the app's
setting is Yes or Never). A setup from before, with `play` or `real` and `map_pull_hours`, is read as it
was, and its world still asks every player at once on those hours as well; a mod older than 2.47.0 given
today's `on` fetches nothing, as it finds no hours.

Since 2.66.0 a team's claims are on the app's Map page (`compat/AppClaims`, only with FTB Chunks and FTB
Teams). The game tells the app which chunks each team has claimed and which it keeps loaded, with how many
of each it may have (the heartbeat's `claims`: when they change, and once a minute). What a team's leader, or
the host, asks for on the page comes back as orders (`claim`, `unclaim`, `load`, `unload`: a team, a dimension
and chunks) and is put to FTB Chunks chunk by chunk as the console. The team's numbers (`FtbClaims`) are kept
to there, and a chunk another team holds is left alone. The answer says how many were done and why the rest
were not. `FtbPartyTests.theAppClaimsForATeam` runs it against the real FTB Chunks; a claim made this way has
not been looked at in a running game with players online.

Since 2.66.1 the app's waypoints stay in JourneyMap. JourneyMap empties its waypoint store and reads its own
files again when it starts mapping a world; on a slow join that came after the server had said the waypoints,
which it says once, so none were shown. `client/WaypointShower` now keeps what the server said and looks at
the store every two seconds: if this mod's waypoints are not all there, they are put back (the log says so).

Since 2.67.0 the topography map is sent as well as the day map, and is kept on. JourneyMap draws both side
by side (`overworld/topo/x,z.png` beside `overworld/day`); `client/MapSender` sends the changed tiles of each,
a tile saying its kind (`MapTilePayload.kind`: `day` or `topo`), and the server hands it on with it
(`PUT /api/game/pairing/maps/{player}/{dimension}/{x}/{z}?kind=`). When each kind was last sent is noted
apart (`hivecraft-sent`, `hivecraft-sent-topo`), so a game that had sent its day map before sends the whole
of its topography map the first time it is asked. JourneyMap's own switch for drawing it (Map Topography, in
its Cartography settings) is looked at every two seconds and switched on again where a player turned it off
(the log says so), so every player's map, and so every team's, has its topography. Not covered: a server
admin can still forbid topography mapping in JourneyMap's server options, which players cannot reach. The
packet changed, so the game and the server need the same jar. The tile handling passes its game test; the
sending and the switch have not been seen in a running game.

Since 2.52.0 a place the host adds to the setup of a world that already exists (a name under a team's
places kept, or a team's named leader) is given when the world restarts with that setup: a player who is
on another team by then, or watching, is moved to the team that now keeps a place for them. Before, a
place was only given to a player on no team as they joined. A place that was kept already moves nobody.

Since 2.51.0 what a spawner's mobs give counts for nothing in the scores. `Earned` marks a mob that a
spawner or a trial spawner made, and the experience orbs it drops; a player's `xp_earned` is every orb they
pick up but those, and their `mob_kills` every mob they kill themself but those. Both are kept on the player
through death, only go up, and are what `stats` now says (the game's own count of every mob is no longer
sent). A machine's kill in a player's name is nobody's.

Since 2.50.0 a heartbeat also carries, for the app's scores and its Events page: `stats`, what each player
who is online has done (the experience they hold in points, and the game's own counts of their mob kills,
player kills, deaths and ticks since they last died; `PlayerStats`), and `events`, what has happened that
everyone may know (a player's death with the game's own line for it, a boss killed, the first of a team
into the Nether and the End, and a lunar event of Enhanced Celestials beginning; `GameEvents`). An event
waits until a heartbeat carrying it is answered, and none says where anything is.

Since 2.48.0 the Game Setup screen, shown before a world is created, no longer prints the setup's own text
(JSON) or the old whitelist heading, and has no Copy button: it says in words what the game is told as the
world is made (name, difficulty, seed, view and simulation distance, port) and that the rest is as set in
the app. Not seen in a game: a screen is a player's own game's.

Since 2.43.0 the waypoints players set on the app's Map page show in their own games. The app's answer to
a heartbeat lists the world's waypoints (`waypoints`); `world/AppWaypoints` tells each player online their
own personal ones and their team's, when they join and whenever the list changes (`WaypointsPayload`), and
their game puts them in JourneyMap as this mod's waypoints, in place of those told before
(`client/WaypointShower`, which asks JourneyMap 6's `api.v2` waypoint factory and client API by name). They
are not kept by JourneyMap. A waypoint has no height in the app: it gets the ground's where its chunk is
loaded as it is sent, 64 otherwise. `TeamTests` checks which waypoints a player is told; that JourneyMap
shows them has not been seen in a game.

Since 2.43.0, too, the app is told which of the HiveMind's four components each team has made (`components`
in a team's `hive`, from `HiveLands.componentsOf`): one a player of the team crafts by hand, or the team is
seen to hold (its team chest, or the pockets of a player of it who is online, looked at with each
heartbeat), is made and stays made; all four are once the team has a hive. `TeamTests` checks a component
held is told, and stays told when it is gone.

Since 2.45.0 the app is told what each team has of everything it may have only so many of (`limits` in a
team's holdings: for each `TeamLimits.Kind` its count and its limit, 0 for none), which the app's Team page
shows. `TeamTests` checks every kind is told. Since 2.46.0 the list ends with Potions of Trespass
(`TrespassLimit`), counted wherever the team's players carry them, and pocket computers (`PocketLimit`):
since 2.54.0 how many of the team's players have theirs, of how many players, left out where pocket
computers are off.

Since 2.44.0 a HiveMind component is made by a player's hand and no other way. The four recipes are of a
kind of their own, `hivecraft:hand_crafted` (`hive/HandCraftedRecipe`: a shaped recipe, written as one),
which is found only while the game works out a player's own crafting grid (`mixin/CraftingMenuMixin` tells
`hive/HandCraft` who is at it) or empties it: a crafter block, a turtle, an autocrafter or a mechanical
crafter looks recipes up with nobody crafting and finds none, and so does a machine's stand-in for a
player. Another mod's crafting grid finds none either, though a player works it: a component is made at a
crafting table. `HiveMindTests` checks the recipe is hidden from a look-up with no player and from a
stand-in, found for a player, and that the crafting table still works; a real player at a real table has
not been tried. The Peripheral Component takes a Chat Box where it took an NBT Storage, which the pack
removes.

Since 2.44.0, too, the app's waypoints are put straight into JourneyMap's own store (2.43.0 asked its API,
which takes waypoints only from a JourneyMap plugin), and four mixins (`JourneyMapShown…`) answer yes in
the four places JourneyMap asks whether waypoints are on before it draws any: JourneyMap's waypoints stay
off for the player, who can make, change and list none (`JourneyMapStateMixin`), and the app's are drawn
all the same. None of this has been seen in a game.

Since 2.63.0 JourneyMap teleports nobody. It offered Teleport, in the menu a right click on its full map
opens and in its waypoint manager, to any operator whatever its server settings said (`teleportEnabled` is
off), and the host is an operator where the setup's `host_commands` is on. Its one check of who may is
answered no in a player's game (`mixin/JourneyMapNoTeleportMixin`), so neither is offered, and the server
refuses the request itself (`mixin/JourneyMapTeleportMixin`), for a game without the first. The host's
commands are as they were, `/tp` among them. JourneyMap is not in the test server, so no test covers it.

Since 2.64.0 a held Nature's Compass writes no position either. Under "Coordinates" it wrote the x and z of
the biome it found; that line now reads "Coords in HiveCraft" (`mixin/NaturesCompassOverlayMixin`, which
passes every line the compass writes through `HiddenCoordinates.naturesCompassLine` and swaps the one that
is two numbers with a comma between), and its distance line is as it was. The app is told the position in
its place: while a player's View Location window is open, what the server says of where they are has a
`compass` in it (the biome's id, x and z) when the compass in their hand has found its biome
(`world/BiomeCompass`, which reads what the compass keeps on itself by name and asks Nature's Compass
nothing), and the window shows it in a third panel. Nature's Compass's own teleport to the biome, which it
gave an operator, is off in the pack's `config/naturescompass-common.toml`. `MoreRulesTests` checks which
lines are hidden and what is told of a compass's state; Nature's Compass is not in the test server, so a
real compass in a real hand has not been tried.

Since 2.74.0 JourneyMap's minimap names no biome. The line under it, the fourth of the lines JourneyMap can
put beside the minimap (`info4Label`, `jm.theme.labelsource.biome`, in each player's own
`journeymap/config/6.0/journeymap.minimap.config` and `minimap2`), is empty whatever that file says
(`mixin/JourneyMapLabelMixin`, where the location's line was emptied already: JourneyMap draws no slot
whose line is empty). So it is gone for a new instance and for one that has its settings already, and a
player cannot put it back from JourneyMap's options. The full map still names the biome under the mouse,
and the app's View Location window names the one the player stands in (below). JourneyMap is not in the
test server, so no test covers the line itself.

## Votes on commands

Since 2.33.0 (`world/CommandVotes`). Where the setup's `commands` is not `off`, a player calls a vote with
`/hivecraft vote call <command>` and has voted yes; the rest answer `/hivecraft vote yes` or `no`, and
`/hivecraft vote` says how it stands. Who has a vote: `online_vote` the players online who are on a team,
`player_vote` every player on a team, `starting_vote` the setup's starting players and nobody who joined
later. It passes when the yeses reach `command_vote_percent` of the voters (rounded up, one at least) and
the command is run as the console would run it; it fails when it can no longer pass, or after two
minutes. One vote at a time. Never voted on: `op`, `deop`, `stop`, `whitelist`, the bans and pardons,
`save-off`, `publish`, `debug`, `perf`, `jfr`, and `hivecraft` itself, whose commands are the host's.

## The setup's raids

Since 2.33.0 (`world/RaidRules`, only with Custom Raids). When a server has started, a world with a setup
has Custom Raids' `config/mccustomraids-raids.json` written again and Custom Raids told to read it: a raid
not in the setup's `raid_types` is switched off (every raid, with `raids` off), and `raid_rules` gives each
raid that can come its mobs (any other is taken out of its waves, a wave left with none is dropped, a raid
left with no wave is switched off), its colony raid level, its weight and whether it comes by day too. The
file as the pack shipped it is kept the first time as `mccustomraids-raids.hivecraft-base.json`, and every
writing starts from it.

Since 2.34.0 the rest of what the setup says of raids is set in the two mods' own settings at the same
moment: raids on or off (MineColonies' `enablecolonyraids`, Custom Raids' `enableCustomRaids`);
`raid_difficulty` as Custom Raids' `raidDifficultyMultiplier`, with MineColonies' `raidDifficulty` in step
(1.5x, the pack's own, is its 5 of 10; 3x its 10); the average and minimum nights between raids and the
most raiders in MineColonies (`unlimited` is its most, 400), which Custom Raids goes by too; and whether
raiders break blocks and doors. The mods and blocks the setup protects are never broken:
`mixin/RaidBlocksMixin` leaves them standing where a stuck MineColonies raider breaks its way through
(`PathingStuckHandler.setAirIfPossible`), and `mixin/RaidDoorsMixin` keeps any mob from starting on a
protected door. With doors not to be broken, that mixin also stops the game's own zombies, which Custom
Raids sends, from breaking a door inside a colony. Not done: an explosion still breaks a protected block
where explosions are allowed.

## The host's own commands

Since 2.34.0 (`world/HostCommands`). The setup's `host_commands` on: the host has every command; in a
player's own game opened to others the owner is made an operator of the highest standing as they join
(the game's own way of making one gives a lower standing there, which has not every command). Off: a player, operator or
not, runs only what anyone may (`/msg`, `/hivecraft vote`) and HiveCraft's own commands, which the host
needs to keep the game going; anything else is refused with a line pointing at the vote, and the owner of
their own game is no operator. The console, and what a vote passes, are not touched. A setup that does
not say leaves the game as it is.

## Hive land, and where a colony goes

Since 2.31.0 (`hive/HiveLands`, kept as `hivecraft_hive_lands.dat`; `colony/ColonyRules`). A HiveMind that
is placed and confirmed becomes the hive of the team of the player who confirmed it, and has land: `land_chunks`
chunks each way from its own (`hivemind` in the mod's settings file; 4, MineColonies' `initialColonySize`
in the pack, so the land is what a new colony gets). A team has one hive: while it stands, the team can
confirm no second HiveMind (since 2.84.0; before, a second one woke and had no land).

A colony can only be founded on its team's hive land. A town hall block is refused anywhere else, and for
a team with no hive; a colony made another way (a supply camp or ship) off the land is taken down the
moment MineColonies makes it. From then on the team's land is its colony's, as MineColonies draws its
borders. The Energized Enchanting Table and the Energized Brewing Stand can only be placed at home: inside
the team's colony, or on its hive land where no colony stands; and a team may have one of each
(`enchanting_tables_per_team`, `brewing_stands_per_team` under `energized` in the settings file, counted
by `TeamLimits`). A world with no teams is left alone. Not done: the land shown to the players, and how
the land grows.

## Entering another team's colony

Since 2.31.0 (`colony/ColonyRules`, only with MineColonies). A colony is its owner's team's. Once a second,
a player standing in the colony of a team that is neither theirs nor allied with theirs is dealt with as
the setup's `enemy_colony_entry` says: `on` nothing; `drain` they lose `colony_drain` (1 to 10)
quarter-hearts of health and as many points of experience a second, armour no help, and with
`colony_drain_kills` off the drain stops at half a heart (on, which it is unless the setup says otherwise,
it kills); `off` they are put back where they last stood outside. A player with the Trespass effect is
left alone under either rule: the Potion of Trespass now does what it was made for. So is a spectator, a
player in creative, a player on no team, and everyone while the game is held.

## Claims, and chunks kept loaded

Since 2.31.0 (`compat/FtbClaims`, only with FTB Chunks and FTB Teams). Only a team's leader can claim a
chunk for the team or have one kept loaded; anyone on it can give one up. A team may claim
`claimed_chunks_per_team` chunks and keep `active_chunks_per_team` of them loaded, and FTB Chunks' own
numbers for the team are set to those every few seconds so its screen says the same. A refusal is said in
FTB Chunks' own way. A claim with no player behind it (the console) is let through.

## Whose a turtle is, and chunk-loading turtles

Since 2.31.0 (`turtle/TurtleOwners`, kept as `hivecraft_turtle_owners.dat`; only with CC: Tweaked). A
turtle is known by its computer's id, which it keeps when mined. It is the team's that first placed it
and stays that team's whoever puts it down afterwards, counting against its own team's turtles. To capture
one, a team puts the mined turtle into its hive, a HiveMind with an RC Module fitted, where the setup has
`capturable_turtles` on: it is that team's from then on.

A chunk-loading turtle is one fitted with Advanced Peripherals' chunk controller. A team may have
`chunk_loading_turtles_per_team` of them, none with `chunk_loading_turtles` off. They are counted where
they stand, for the team that first placed each: a captured one goes on counting for the team it was
taken from. A team at its number can make no more: one cannot be placed, taken from a crafting grid
(`mixin/CraftedLoaderMixin`: the turtle stays in the result slot), or made by a turtle fitting the
controller to itself. Not done: a loader over the number that already stands is left to load.

## Cameras

Since 2.55.0 (`camera/Cameras`, `camera/CameraRecipe`): three items for the app's Social page, each one to a
slot and needing no power. A **digital camera** (iron ingots round a stone button, a glass pane, an amethyst
shard and redstone), a **selfie stick** (an iron nugget, a stick and leather on a diagonal), and the two
together, a **selfie camera**: a camera and a stick anywhere in a grid make one, and one alone in a grid
comes apart again, the camera taken and the stick left in the grid. A stick has a length, 1 to 3, which is
how far it reaches past the arm that holds it (4, 6 and 8 blocks since 2.73.0; 6, 10 and 16 from 2.70.0, 3, 5 and 8 before that): a stick or a selfie camera with two wooden sticks is one longer, and
a selfie camera keeps the length of the stick it was made with (the item's custom data,
`hivecraft_stick_length`). Recipe books list the first two recipes only, so each item's tooltip says the
rest. Every starting kit but the minimal one has a selfie camera (`world/FirstStart`). `CameraTests` checks
the recipes and the kits. The pictures are drawn by `tools/camera_textures.py`.

Since 2.56.0 using a camera opens its **viewfinder** (`client/Viewfinder`), on the player's own game. It is
no screen: the player still looks and walks about, with nothing of the game's own drawn over its picture.
Scroll zooms (1 to 8 times); R is the next filter (none, warm, mono, sepia, vivid, night: the viewfinder
only tints the view to say which, the photo gets the real one); F flips to the player themself (the game's own view from the front): since 2.70.0 with any camera, a
digital camera from arm's length (`Cameras.ARM`, 2 blocks, and nowhere else), a selfie camera from anywhere
between the arm and the arm and its stick's whole reach, which the up and down keys set a block at a time; a left click takes the photo; a right click or Esc closes it.
A photo is the game's picture with nothing over it, made no wider than 854 pixels, with the filter worked
in. It is shown to its player at once (`client/PhotoScreen`), who may write a caption and **Save to reel**,
**Save and post** (since 2.58.0: it is kept in the reel and put on the app's feed for every team, where the
player may post now) or Discard. The server tells the player in chat how it went, from the app's answer:
saved, saved and posted, or saved and not posted with the app's reason (their posts for today are made, or
the host has stopped them). A saved photo goes to the server as a JPEG in
pieces (`net/PhotoPayload`), is put together there (`camera/Photos`) and handed to the app
(PUT /api/game/pairing/reel/{player}), which keeps it in that player's reel (the app's Social page). The
server takes a photo only from a player who carries a camera, one at a time and a second apart, and a
world with no link to the app takes none and says so. `CameraTests` checks the pieces; the viewfinder and
the screen are a game's window's, which no test here opens. Since 2.57.0 JourneyMap's minimap is not drawn
while a viewfinder is open (`mixin/JourneyMapViewfinderMixin`): it is drawn apart from the game's own marks,
and sat over the viewfinder's top right corner.

Since 2.61.0 the viewfinder's keys are its own while it is open (`mixin/ViewfinderKeysMixin`, on the game's
first hearing of a key): R, F, V, up and down do nothing else then. In the pack R also reloaded the
shaders (Iris), V opened a backpack (which closed the viewfinder) or changed a Mekanism helmet's mode, and
F swapped hands; nearly every letter there is bound to something, so other letters would have clashed as
well. The keys that would spoil a shot do nothing while it is open: drop, and change the view. The stick
is set with up and down, where it was shift and scroll, which made the player sneak.

Since 2.74.0 a player taking a selfie is **drawn holding the camera out** where the picture is taken from
(`client/SelfieStick`): the arm with the camera is raised the way they look (`mixin/SelfieArmMixin`), and in
the place of a selfie camera's item (`mixin/SelfieStickMixin`) its stick is drawn from the hand to the
camera, as long as it is held out just now, so it grows and shrinks with up and down. In the selfie itself,
and so in the photo, the stick leaves by the foot of the picture and the camera is not drawn (before, the
item in the hand, short stick and camera and all, was in every selfie). A digital camera with no stick is
not drawn in its own selfie; other players see it in the raised hand. Every player near sees the same: a
game tells the server how far out its camera is held when that changes, and 0 when the selfie is over
(`net/SelfiePayload`); the server (`camera/Selfies`) keeps it within what the camera in the player's hand
reaches, tells each player who sees them and each who comes to later (`net/SelfieShownPayload`), and ends it
itself once they hold no camera, die or leave. For another player the camera is drawn that far out from
their eyes, and no further than the first block in the way. `CameraTests` checks what the server allows and
what it tells; the drawing is a game's window's, which no test here opens.

Since 2.59.0 a photo can be **drawn on** before it is saved, on the same screen: a brush (six colours,
three sizes, drawn with the mouse held down), text (written in a box, then put where the photo is clicked;
drawn by the computer's own letters, since the game draws letters to the screen only), stickers (a smile,
a heart, a star, a fire, a skull: small pictures of the mod's own, not the computer's emoji, which Java
cannot draw in colour) and Undo, eight steps back. What is drawn is part of the photo that is saved.

Since 2.59.0 too a camera takes **clips**: V in the viewfinder switches between photos and clips, a click
starts one and a click stops it, and it stops by itself after ten seconds. A clip is the game's picture
taken ten times a second, each frame made 427 pixels wide with the filter worked in (`camera/Clips`).
Nothing in a game writes a real video, so a clip is its frames, each a JPEG, in one file of the mod's own
laying out, which the app's Social page plays by drawing them one after another. It is shown to its player
playing over and over, with a caption and the same three buttons; it cannot be drawn on. It is sent as a
photo is, 3 MB at most, and since 2.60.0 is always made to fit: the frames are written smaller and smaller,
and if the smallest is still too much, with every second frame left out, then two of every three, and so
on. A clip too busy to send whole is sent rougher or jerkier, never thrown away; if this computer cannot
write a JPEG at all, the player is told in chat. `CameraTests`
checks the file; the recording and the drawing are a game's window's, which no test here opens.

## The game's record

Since 2.70.0 (`world/GameRecord`) the game tells the app what it keeps for the wrap-up at the end of a game
(the app's `record.py`, the routes under `/api/game/record`), none of it shown to anyone before then:

- **where each online player stands**, with every heartbeat (`"place"` in each player's `"stats"`: the
  dimension and the block), of which the app keeps one every fifteen seconds;
- **the game's own statistics** for each online player, once a minute (`"more"`): time played, damage dealt
  and taken, jumps, distance by the way it was travelled, and the 150 most of blocks mined, items crafted,
  mobs killed and mobs killed by;
- **every kill** a player makes themself, of a mob no spawner made or of another player, with where
  (`"kills"`: each waits until a heartbeat carrying it is answered, 2000 at most, 200 a heartbeat);
- **where** a death, a boss kill and a first journey happened (`"place"` in the event), and where a photo
  or a clip was taken (`dimension`, `x`, `y`, `z` beside the photo). The timeline and the reel show none of it.

Since 2.71.0 (`world/RecordTracker`) it tells more: the **moments** of a player (`"moments"` in a heartbeat):
a death in detail (the kind of damage, the killer, the items and levels carried), the return to within 8
blocks of where they died inside half an hour, a near miss (hurt down to a heart or less, and alive), and
a first (a first jetpack flight; until 2.72.0 every advancement a player earned was one too). And beside the game's own
statistics, what it counts itself, kept on the player through death: the longest spell underground, awake
and in one session, the time stood still, the furthest from home, Nether trips, jetpack distance and near
misses; with blocks placed and food eaten by kind, tools broken and potions used from the game's own counts.
A place says its biome, and a photo says which players it shows (`camera/Photos.seen`). What is still to
add, once a hive is founded, is in `docs/record-later.md`.

A world whose setup has `host_record_access` on (the app's alone: the game is never told, and it is fixed
once the world is created) lets its host open the record before the game ends, to debug. The app counts the
openings and says the count with every heartbeat's answer (`"record_views"`); each player is told in chat
when it has gone up since they were last told, those who were offline when they next join (the count a
player has heard is kept on them, through death). `MoreRulesTests` checks the count and a kill as it waits.

Since 2.74.0 the time a player is away, which the record counts, is counted by the world's Global AFK
Detection Time (next), no longer after a minute of standing still. How often the app keeps a position and
writes its snapshots down is the app's own to set (the setup's `system.record_position_seconds` and
`system.stat_snapshot_minutes`): the game is never told, and says where every player stands with every
heartbeat as before.

Since 2.74.0 a death at another player's hands says whose: `"killer"`, the killer's Minecraft name, in the
`"death"` event of a heartbeat's `"events"` (`GameEvents.death`). It is whoever the game itself gives the
kill to: the player who struck the blow, or who hurt them last before a fall, fire or a mob finished it.
A death that is no other player's doing has none. `MoreRulesTests` checks it.

## The app's map in JourneyMap

Since 2.43.0 the waypoints set on the app's Map page are shown in each player's JourneyMap
(`world/AppWaypoints`, `net/WaypointsPayload`, `client/WaypointShower`). Since 2.74.0, by what the app's
answer to a heartbeat says:

- **Global waypoints** (`scope` `global`) are every player's, beside a player's own and their team's.
- **Hidden ones**: a waypoint whose `hidden_for` names a player is left out of what that player's game is
  told, so it is on neither map nor in the world, and is back when the app lists them no longer.
- **Icons**: each waypoint has the icon the app gave it (pin, house, mine, skull, star, flag, portal, chest),
  one of eight pictures of our own under `assets/hivecraft/textures/waypoint`, 16 x 16, drawn by
  `tools/waypoint_icons.py`. JourneyMap is handed the picture by name (its API's `setIconResourceLoctaion`);
  none of JourneyMap's art is copied. An icon the game does not know is a pin.
- **Categories** are told to the player's game and not used: a JourneyMap group only shows in its waypoint
  manager, which this game has switched off, and JourneyMap writes groups to the player's files.
- **Deaths** (`deaths` in the answer): each is a waypoint with the skull for the players in its `show_to`,
  named `name`, or `name_stamped` for those in `stamped_for`, at its own height. JourneyMap makes no death
  points of its own here (`mixin/JourneyMapStateMixin` has had them off since waypoints were), so a death
  has one mark, the player's own deaths included.
- **Hidden waystones** (`waystones_hidden`): the Waystones mod puts a waypoint of its own in JourneyMap for
  each waystone a player has found (its `journeyMap` setting, on in the pack), with the waystone's id in
  the waypoint's data. Those of the waystones a player has hidden are switched off in that player's
  JourneyMap, and on again when hidden no longer; looked at every two seconds, since Waystones makes them
  when it likes.

**Other players on the map** (2.74.0): JourneyMap shows a player their own team mates and nobody else.
Every player it draws, on the minimap and the full map, as an icon, a name, a line under the mouse or an
arrow at the edge for one off the map, comes from one list (`EntityHelper.getPlayersNearby`, kept by its
`PlayersData`, the players the server's own tracking adds among them); `mixin/JourneyMapRadarMixin` hands
that list on without anyone who is not on the viewer's scoreboard team (`client/TeamRadar`,
`Teams.sameBoardTeam`: the `hivecraft_<n>` teams the server keeps, which every game is told, so nothing
more is sent). An ally is another team and is not shown; a viewer on no team (a spectator, a player not
placed yet, anyone in a world with no teams) is shown no other player. Should JourneyMap change so the
list is no longer made there, the mixin does nothing and JourneyMap shows everyone again: look for it
after updating JourneyMap. `TeamTests` checks the rule; the map itself was not looked at in a game.

**Jade** (2.74.0), which says what a player looks at, named any player looked at, team mate or not. It
goes by the same rule now (`TeamRadar.stranger`, `Teams.sameBoardTeam`): a player who is not on the
viewer's team is nothing Jade can look at (`mixin/JadeTargetMixin`, on its own check of what may be a
target, `RayTracing.canBeTarget`), so there is no tooltip for them at all, name, health and armour alike.
An ally is another team; a viewer on no team gets a tooltip for no player. A team mate is shown as ever.
The one other place Jade names a player, the owner's line of a tamed animal, is written only where the
owner is the viewer themself or on the viewer's team (`mixin/JadeOwnerMixin`, `TeamRadar.ownerShown`). What
the server hands Jade for that line is the owner's name (the last the server knew them by; "???" where it
knows none), so the name Jade is about to write is looked up on the game's own scoreboard, which has a
team's players by name whether they are online or not. Another team's owner, an ally's among them, a
viewer on no team, and a name the scoreboard has on no team are all not written.
Both are a game's window's alone and do nothing on a server; should Jade change, they do nothing
and Jade names players again. Written against Jade 15.10.0, and not looked at in a game.

And the game tells the app the world's **waystones** (`waystones` in a heartbeat, `compat/WaystoneReport`),
when they change and once a minute: every plain waystone that is global or that a player has found, 500 at
most, each with its id, name, dimension, x, y, z, `global` and `known_by`. Waystones only says what a
player has found while they are online, so who has found which is kept in the world's
`hivecraft_waystones.dat` for those who are not. Waystones is asked by name and not compiled against: a
game without it sends no `waystones`, and one whose Waystones answers otherwise says so once in the log
and sends an empty list.

`TeamTests` checks what a player is told (global, hidden, icons, deaths, hidden waystones) and how the
waystones are told and kept. Neither JourneyMap nor Waystones is in the test server, and no game's window
was opened: the icons, the switching off of a waystone's waypoint, and the asking of Waystones itself are
written against JourneyMap 6.0.0-beta.50 and Waystones 21.1.19 as their jars have them, and have not been
seen working in a game.

## Away from the keyboard

Since 2.74.0 (`world/Afk`) the server knows who is away: a player who has neither moved, turned nor used
anything for the world's **Global AFK Detection Time**, the setup's `afk_seconds` under `hivecraft` (10 to
3600 seconds, set on the Mod page of the app's Set up game page; 90 where the setup says nothing, as one
from before the setting). It is read and kept as `afk_starves` below is (`HostSettings.afkSeconds`,
`HiveWorldData.afkSeconds`), so a time changed in the app is a running world's as soon as it takes the
setup. The mod's own settings file has nothing of it. Using is what the server hears of: a click on a
block, with an item or on a mob, a hit, a container opened, a line of chat. A player carried along (a
cart, running water) counts as moving. They are back the moment they do any of them.

A world's setup says whether the away starve: `afk_starves` under `world`, beside `starving_to_death`, off
unless it says otherwise, and off for a world set up before there was the setting. It is read where
`starving_to_death` is (the Host Game screen's `AppSetup`, `ServerSetup`, and `SetupSync` each time the
world starts or the app hands it a changed setup) and kept in the world (`HiveWorldData.afkStarves`). With
it off, a player who is away gets no hungrier: through each of their ticks their food and saturation go no
lower, the exhaustion they had is let go, and hunger's damage is turned away (`WorldRules.starving`). They
come back as hungry as they went. With it on the game is as it was. `gametest/AfkTests` checks all of it
on a mock player but the damage itself and a real click, which need a real player.

## Pocket computers
## Pocket computers

Since 2.54.0 (`world/PocketLimit`, kept as `hivecraft_pocket_owners.dat`) pocket computers are in the game
or not (`hivecraft.pocket_computers` in the setup; on unless it says off; fixed once the world is created),
and where they are each player has **one**. It is theirs: the player who crafts it, or the first with none
of their own to carry one that is nobody's yet. Whose it is is written on the item (its custom data,
`hivecraft_pocket_owner`). While a player has theirs they can craft no other (`mixin/CraftedLoaderMixin`:
it stays in the result slot; fitting an upgrade to theirs, or making theirs advanced, is not another) and
carry no other: one that is nobody's or another player's is not picked up, and is dropped at their feet
within a second however else it reached them. A player may craft another once theirs is **destroyed**:
burnt or blown up where it lies (`mixin/PocketDestroyedMixin`), fallen out of the world, left on the ground
until it is gone, or used up in a recipe (the API Module, smart glasses). One in a chest is still theirs.
A pocket computer is made, and used up, **by a player's hand alone** (`mixin/PocketByHandMixin`, on the
game's own recipe lookups; `hive/HandCraft` says whether a player is crafting, as it does for the HiveMind's
components): a crafter block, a turtle, an autocrafter or a mechanical crafter finds no recipe that makes
a pocket computer or takes one, and nor does another mod's crafting grid, though a player works it. So
none is made that is nobody's, and none is used up without the game seeing whose it was.
What the game still cannot see go (a command clearing it) leaves the player with one
on the books: the host frees them with `/hivecraft pocket release <player>`. Where pocket computers are
off, none can be crafted, picked up or carried. A player in creative mode is held to nothing, and a world
with no setup has no rule. A pocket computer needs no power; the pack's recipe for one takes a diamond
battery (`pack/kubejs`, `hive:pocket_computer_normal` and `_advanced`).

Before 2.54.0 (since 2.31.0) a team could hold `pocket_computers_per_team` of them, counted wherever its
players carried them; that setting is gone, and a setup that still has it is read without it.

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

The switch does not hang on the entry rule (since 2026-12-07 the app shows it whatever "Entering a
non-allied team's colony" says): with it on, the potion is crafted where entering is allowed, when it has
nothing to do, as well as where it is drained or refused. Both settings, the drain's two and the number a
team may hold can be changed in the app once the world exists; the world takes them when it restarts.

The effect is a mark: the rule that drains or keeps out enemies (Entering another team's colony, above)
leaves alone a player who has it.

Since 2.27.0 a team may hold only so many (`potion/TrespassLimit`): `trespass_potions_per_team` in the
setup, all the team's players together; `unlimited`, or a setup with the potion off, is no limit, and a
player on none of the game's teams is held to nothing. What a team holds is what its players have on them
(inventory, armour, offhand, the stack on the cursor, and inside the Sophisticated Backpacks they wear or
carry) and what is in its team chest. A player who is offline holds what they had when they left
(`hivecraft_trespass.dat` in the world's data folder). A potion in any other chest, in a machine or on the
ground is nobody's and is not counted.

A player whose team would go over its limit cannot pick a potion up: it stays on the ground, and a line
above the hotbar says why. Crafting is not refused: the recipe cannot tell who is crafting. Instead every
team is looked at each second, however a potion reached it (crafted, taken from a chest, handed over by a
pipe), and what its players carry over the limit is dropped at their feet, the last player's first. Only
what is in a player's own inventory or on their cursor is dropped: a backpack and the team chest are left
as they are, so a team over its limit through those alone stays over it and picks up no more. A dropped
potion can be picked up by anyone whose team has room, an enemy included. The effect's picture is drawn by
`tools/trespass_icon.py`; the bottle is the game's own, tinted.

## The HiveMind

Since 2.24.0 (`hive/`): the blocks, items, pictures and recipes, waking a HiveMind, its power and its
sides, and fitting modules. Since 2.84.0: one to a team, whose it is, and not being broken or moved.
Everything a module unlocks is not built. What a HiveMind is for, and what is decided about it, is in
`docs/v2.md`.

**Confirming.** A HiveMind is placed asleep, and can be mined and put somewhere else. A right click with
an empty hand asks, since it cannot be undone, and a second click by the same player within five seconds
confirms it: it lights up, stays awake, and is the hive of that player's team, with its land (`HiveLands`).
A player on none of the game's teams, on the team of the defeated, or on a team the setup gives no hive
(`hive` off) confirms nothing, and nor does a team whose hive stands: one to a team. On an awake one the
same click says how many modules are fitted, until it has a screen of its own.

**Whose it is.** The team's whose player confirmed it (kept in `hivecraft_hive_lands.dat`, not on the
block). Only that team fits modules to it or is told how many it has: anyone else is told whose hive it
is and no more. A player in creative is let by.

**Not broken or moved.** A team's hive is not mined by anyone, its own team included: no cracks show
(`getDestroyProgress` is 0; the clients are told it is a team's hive), and a break by a player, a turtle
or a machine that breaks as a player would is refused (`HiveLands.breaking`). An explosion does not break
it (as bedrock), nor a Wither or a dragon; no piston moves it, it is on `c:relocation_not_supported`, and
the pack's Cardboard Box refuses every block of ours. A player in creative breaks it as any block (the
host, tidying up); the team then has no hive standing and may confirm another, and holds its land until
it does.

**In a deathmatch an enemy breaks it** (since 2.86.0; decided 2026-12-11). Where the setup's ways to win
have deathmatch, a player of another of the game's teams, not allied with the hive's and not defeated, mines
a hive down with a diamond pickaxe (or better) in two minutes (`HiveLands.ENEMY_BREAK_TICKS`, 2,400). The
clients are told that enemies can break it and which scoreboard team it is, so the cracks show for the two
minutes; the server decides when the block breaks. The HiveMind is destroyed, not dropped; what was in its
nine slots spills; and everyone is told whose hive fell and to whom. Since 2.87.0 its team is then
defeated (`HiveLands.fallen`, `Teams.defeat`) and has no hive or land.

**A defeat holds the game** (since 2.87.0; the host, 2026-12-13: "for now"). Whenever a team is defeated,
by a fallen hive or by the host's command, the game is frozen as it is for the host's own freeze, with a
line saying why, until the host resumes it: `/hivecraft resume`, or freezing and unfreezing the game in the
app. Restoring the team lets it go on too. Kept in the world's data, so a restart does not let it go. In a world with no teams
none of this applies: one click wakes a HiveMind and it is nobody's. Not checked in a game: what breaks a
block with no break event (a Create drill or contraption, Mekanism's Digital Miner).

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
| 21 modules (`<name>_module`, listed in `HiveModule`) | items, never placed | a hexagonal cartridge, the casing's rim, a colour and a mark each; the tooltip says what the module is for and which casing it is on |

All of them are in a creative tab of their own, HiveMind. The blocks are mined with a pickaxe, as slowly
as the team chest, drop themselves and are not moved by pistons. The HiveMind, the components and the
modules do not stack.

Recipes (all shaped, each makes one). Glass is our own reinforced glass (below). Since 2.69.0 the HiveMind
takes a soul lantern and a sculk catalyst where it took a bucket of experience and a spawner: a trip to the
Nether is the most its recipe asks for, and the catalyst wants silk touch in a deep dark (or a Warden's drop).

| Makes | Top row | Middle row | Bottom row |
| --- | --- | --- | --- |
| HiveMind | glass, ender modem, glass | Power Component, soul lantern, Computer Component | Storage Component, sculk catalyst, Peripheral Component |
| Power Component | glass, advanced control circuit, glass | lava bucket, energy detector, lava bucket | three heat generators |
| Computer Component | glass, advanced control circuit, glass | wired modem (block), advanced monitor, wired modem (block) | computer, advanced computer, computer |
| Storage Component | glass, advanced control circuit, glass | crafting grid, controller, RS bridge | 64k storage disk, disk drive (Refined Storage's), 64k storage disk |
| Peripheral Component | glass, advanced control circuit, glass | block reader, player detector, chat box | geo scanner, colony integrator, environment detector |
| Module Casing | steel, glass, steel | glass, advanced control circuit, glass | steel, wired modem, steel |
| Advanced Module Casing | gold, elite control circuit, gold | reinforced alloy, Module Casing, reinforced alloy | gold, ender pearl, gold |

A module is its signature item above its casing, with the same item on either side of the casing:

| Module | Casing | Signature | Either side |
| --- | --- | --- | --- |
| RC | basic | turtle | wireless modem |
| Chat | basic | chat box | speaker |
| Player | basic | player detector | observer |
| Inventory | basic | Backpack Manager (below) | inventory manager |
| Storage | basic | RS bridge | exporter |
| Crafting | basic | pattern grid | autocrafter |
| Energy | basic | energy detector | energy tablet |
| Colony | basic | colony integrator | clipboard (MineColonies) |
| Survey | basic | geo scanner | empty map |
| Mapping | basic | cartography table | spyglass |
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
(`neoforge:conditions`), so the mod still starts alone.

Every picture, model, block state, loot table, recipe and tag is written by `tools/hivemind_assets.py`
from the tables at its top: change a recipe or add a module there and run it again. The names and
tooltips are in `lang/en_us.json`, and a new module also needs its line in `HiveModule`.

Not built: its screen, what each module
unlocks, the team's colour on the block, the modules shown on it, any use for the nine slots, and a
peripheral for computers. Not seen in a played game: the look (no client has drawn the models), cables
and pipes of the pack's mods on its sides, and the wired network, which no test covers because the test
server has no CC: Tweaked. The recipes' items and tags, the names and the pictures the models name were
checked against the pack's game-data dump.

## Waiting for a founded hive

Since 2.85.0 (`hive/HiveGate`; decided 2026-12-10, `pack/unlock_gates.xlsx`), so that a team builds its hive
first. ComputerCraft's computers and turtles (ours among them: they are advanced turtles) and Refined
Storage's controller, in every colour, are not placed by a player whose team has not confirmed its HiveMind,
and a pocket computer does not open for one. The items are left alone: crafted, found and carried at any
time (the HiveMind's Computer Component takes two computers), so a team can stock up and place the lot once
it founds. The gate is on placing and using, never on a recipe.

Nothing that is not a player (a Create deployer, a turtle) places one anywhere but on the hive land of a
team that has a hive; there a computer or turtle is counted against that team's limit, where before a
machine could place none while its kind had a limit. A computer or turtle written down against a team with
no hive (one standing from before) does not switch on, by hand, by redstone or when its chunk loads
(`mixin/ServerComputerMixin` on CC: Tweaked's `ServerComputer.turnOn`). Only in a world with teams, and a
player in creative is let by. Not held: a computer no team is written down for (placed in creative, or
where the setup has no limit on computers), and a Refined Storage controller standing from before. Not seen
in a game: a deployer placing one.

## Waystones

Since 2.85.0 (`compat/WaystoneRules`; decided 2026-12-10). Every teleport starts at a block a player walked
to, and the wild stones are what a team's own are made of.

- **The Waystone Fragment** (`waystone_fragment`), a block of ours, in the HiveMind tab: smaller than a
  block, drawn as the chipped foot of a waystone (since 2.86.0). Three in a column
  make a waystone, by a player's hand alone (`hivecraft:waystone_from_fragments`, a `hand_crafted` recipe);
  the pack removes every recipe of Waystones' own, so nothing else makes one.
- **A wild stone** is a mossy one (the pack's config has every generated stone mossy, in the overworld only).
  It takes `wild_mining_seconds` to mine (30), whatever is in the hand. A diamond pickaxe gets 2 fragments
  and no stone; anything less gets nothing. Silk touch on a diamond pickaxe takes it whole, as a new stone:
  Waystones would keep its name and who had activated it, so it is told the stone was broken and the item
  carries nothing.
- **Village stones are thinned** as their chunks generate: each is kept with a chance of the setup's
  `world.village_waystones_kept` in a hundred (Village waystones kept, on the app's World page, since 2.86.0;
  the settings file's `village_stones_kept` for a world with no setup; 50 either way), worked out from the world's seed and where it stands. One kept is
  made mossy; one that is not leaves a single fragment where it stood. Only chunks generated with the mod.

Both numbers are under `[waystones]` in `config/hivecraft-common.toml`. What a warp costs is Waystones' own
config. The game tests run against Waystones itself; none of this has been seen in a generated world.

## Blocks out of play

`world/RemovedBlocks` stops blocks of other mods that the pack has taken out (their recipes removed and
hidden from JEI in `pack/kubejs`) from being placed or used, so one from creative mode or `/give` does
nothing either. Placing is refused for players and for machines that place as one (deployers, turtles),
with a line on the action bar for a player.

Since 2.76.0, Mekanism's QIO storage network (`hive_setup.js` header point 21): the drive array, the
dashboard, the importer, the exporter and the redstone adapter cannot be placed, and the portable QIO
dashboard does not open. The four drives need no rule: they are of use only in a drive array. Refined
Storage is the pack's storage network.

Since 2.77.0, Mekanism's creative bin, chemical tank, energy cube and fluid tank (endless items, chemicals,
power and fluid) cannot be placed. They were already hidden and without a recipe (`HIVE_CREATIVE_ITEMS`).

Since 2.78.0, Refined Storage goes through the app (`hive_setup.js` header point 22): players reach the
hive's storage and order its crafts from the HiveCraft app. The autocrafting monitor and the wireless
transmitter, in every colour, cannot be placed; the wireless grid, the wireless autocrafting monitor and
Quartz Arsenal's wireless crafting grid (and their creative versions) do not open from the hand. A player's own
craft order is refused (`mixin/RsGridAutocraftingMixin`, on Refined Storage 2.0.9's `AutocraftingRequestPacket`:
a grid's preview screen and JEI's craft button both end there). The preview still shows what a craft would
take, the order comes back failed, and the player is told to order from the app. Autocrafting itself stays:
the pattern grid and the autocrafter are the Crafting module's parts, and Advanced Peripherals' RS Bridge
(`craftItem`, `craftFluid`, `craftChemical`) calls Refined Storage's API directly, so a computer can order
crafts, the app's through one. Any computer with an RS Bridge can, so far. The network transmitter and
receiver stay. Refined Storage is a compile-only dependency for the mixin, not in the development runs.

Since 2.79.0 these are taken out entirely. Every item of a block that cannot be placed, every held item that
does not open, and the autocrafting upgrade is deleted wherever a player has it: their inventory, offhand and
armour, the stack on their cursor, the container they have open (a chest, a backpack, a machine's upgrade
slots) and their Curios slots, checked each tick, with a line on the action bar. None lands as a dropped item
(thrown, spilled from a broken chest or a death). So a wireless grid can no longer be worn in a Curios slot
and opened by key. Curios is reached through its item handler capability by name: no build dependency, and
nothing happens without it. The autocrafting upgrade also fits in no upgrade slot, by hand, shift-click or a
configuration card, and one fitted before counts as none, so its exporter, constructor or interface never
orders a craft (`mixin/RsRemovedUpgradesMixin`, on Refined Storage 2.0.9's `UpgradeContainer`). Items in a
container nobody opens stay until it is opened or broken.

Since 2.80.0 every creative item and block of Refined Storage and its add-ons (any id in a `refinedstorage*`
namespace with `creative_` in it) is taken out the same way: the controller in every colour, the storage,
fluid storage and chemical storage blocks and disks, the portable grid, the range upgrade, and the creative
wireless grids and monitor. They were already hidden and without a recipe (`HIVE_CREATIVE_ITEMS`). The blocks
cannot be placed; the creative range upgrade, like the autocrafting upgrade, fits no upgrade slot and counts
as none where it was fitted. A creative storage block placed before stays until broken (it drops nothing),
and a creative disk in a disk drive until the drive is opened.

Since 2.81.0 Create's creative motor, crate and fluid tank (endless rotation, items and fluid; already hidden
and without a recipe) cannot be placed and are taken out the same way.

Since 2.82.0 the last creative items go, none of them a block: Create's creative blaze cake (a blaze burner at
full heat for ever) and handheld worldshaper (builds and clears without cost), and Railcraft's creative
locomotive (runs without fuel). They are deleted the same way, and no removed item is used on a block either
(the locomotive set on a rail, the cake fed to a burner) in the tick before it goes. A creative locomotive never
joins a world: one set down before is gone when its chunk loads. A blaze burner already fed a creative cake
keeps its heat. Every creative item of the pack's mods (`HIVE_CREATIVE_ITEMS`) is now out of the game.

Since 2.85.0, what teleports from the hand (decided 2026-12-10; `hive_setup.js` header point 24): Waystones'
warp, return, bound and blank scrolls and its warp stone; Corail Tombstone's tablets of Recall, Home,
Assistance and Cupidity and its lost tablet (the grave key, the Tablet of Guard and the strange tablet it is
made from stay); MineColonies' two teleport scrolls; Mekanism's portable teleporter and the Meka-Tool's
teleportation unit. And of Waystones' blocks the sharestones, portstones and warp plates in every colour,
which are not placed, with the shards and warp dust they are made with. All are deleted wherever one turns
up. Waystones' other styles of stone (sandy, blackstone, deepslate, end stone) only lose their recipes.

Since 2.86.0 (decided 2026-12-11; `hive_setup.js` header point 25), Corail Tombstone's magic: the voodoo
poppet, both receptacles, every `scroll_of_` and `book_of_` with the strange scroll, and the Tablet of Guard
with the strange tablet. Graves, the grave key and the decorations stay. And Apotheosis' reforging, simple
reforging and augmenting tables and both enchantment libraries, which are not placed. All are deleted
wherever one turns up. The salvaging table (which the mod changes itself) and the gem cutting table stay.
Since 2.87.0 the rest Tombstone brings beside its graves is out as well: the dusts, smoke ball, seeker rod,
gemstones, ankh, bone scepter and needle, ritual flute, fishing rod of misadventure, bag of seeds,
impregnated diamond and its gifts; and since 2.88.0 its marbles and decorative graves, with the memorial
plaque, which are not placed. Since 2.89.0 the last of it goes (grave dust, essence of undeath, the thornveil
plant, the abandoned grave's item): of Tombstone only the graves players leave, the grave key and the flying
carpet stay. An abandoned grave is a player's own grave grown old, so the block is left to Tombstone.

Since 2.89.0 (the host, 2026-12-13: no gem functionality; `hive_setup.js` header point 26), Apotheosis' gems:
the gem, gem dust, gem fused slate and every sigil are deleted wherever one turns up, and the gem cutting
table is not placed. The pack stops gems dropping and removes the recipes. The salvaging table stays (it
turns unwanted gear into its material: a golden helmet into 1 to 3 gold ingots), made with flint where it
took gem dust. Sockets still show on gear that has them, and take nothing.

Since 2.83.0, Advanced Peripherals' ME Bridge (`advancedperipherals:me_bridge`), a bridge to Applied
Energistics, which is not in the pack: it had no recipe (that needs AE2) and its peripheral was switched off
in `peripherals.toml`; now it cannot be placed and is taken out the same way (`hive_setup.js` header point 23).

Since 2.75.0, CC: Tweaked's own lectern (`computercraft:lectern`), which it
makes when a player uses a pocket computer or a printout on a vanilla lectern, is never made: that click is
refused before CC: Tweaked sees it, with a line on the action bar, and the vanilla lectern stays and still
takes books. The command computer (`computercraft:computer_command`) cannot be placed, even in creative;
it has no recipe and the pack hides it from JEI.

## Reinforced glass

Since 2.24.0 (`hive/ReinforcedGlass`), as it was in v1: glass in a steel frame, which the HiveMind's parts
are glazed with. Steel ingots (`#c:ingots/steel`) at the four corners and five glass panes in a plus make
four. Plain glass goes with any explosion; this has bedrock's blast resistance, and the `wither_immune`
and `dragon_immune` tags keep those two off it. It joins up like glass, lets light through, is no place
for mobs to spawn and drops itself. Since 2.75.0 it breaks in twice the time glass does (hardness 0.6,
glass's 0.3 doubled) with any tool or none; before, it was hardness 3 and a pickaxe's block.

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

`gametest/TeamTests` has a third since 2.28.0, for alliances: the game begins with the setup's; an offer
allies nobody until the other team takes it up, and then the team in no alliance joins the other's; nobody
allies with the defeated; a team leaves and the rest stay allied; two teams in none start a new alliance
under the first name not in use; teams of two alliances cannot ally; a team left alone is in none; the
starting alliances are taken once; where alliances cannot change the teams change none and the host still
can; and a world with alliances off has none. `FtbPartyTests` checks that the players of an allied team
are a party's allies, and are not once the alliance is over. The commands are not covered.

`gametest/TeamTests` has a fourth since 2.29.0, for switching and defeat: with switching on a player may
move to a team with room, not to a full one, their own or the defeated's; with it off, or limited either
way, not at all; a defeated team's players go to the team of the defeated, the team leaves its alliance,
is told to the app as defeated and takes nobody, a kept place included; sent to the smallest team the
defeated are spread over the teams still playing; left to pick they are on no team, may pick, and are not
placed by the rule for new players; left to the host they wait. Not covered: the commands, and the
spectator mode of the defeated who watch.

`gametest/TeamTests` has a sixth since 2.32.0, for the app's orders: each kind is carried out against a
real roster, and refused where a command would be (a full team, a player not on the team they are to
lead, a second spectator where one is allowed, a team defeated twice, an order of no known kind). The
players are not online, and no app is asked: what is tested is `AppOrders.apply`, not the heartbeat.
Since 2.39.0 an offer of an alliance can be taken back before it is taken up: the leader's
`/hivecraft ally withdraw <team>`, and the app's order `ally_withdraw` (team, to), which the same test
covers: withdrawn once, refused the second time. The two teams are told in chat. Since 2.39.0, too, every
heartbeat tells the app the world's time and counters (`clock`, from `Countdowns.clock`): the day and the
time of it, the ticks played since the players were let go, the ticks left to found a hive and the mobs'
difficulty, each left out while it does not apply. The same test checks the day and time are sent.
A world with teams also tells the app what each team has (`holdings`, from `world/TeamReport`): whether
it has founded its hive, the modules fitted to it, and what is in its team chest, slot by slot for the
rows the chest shows. A hive's modules are read from the HiveMind while its chunk is loaded and kept with
the team's land (`HiveLands`), so they are known while it is not. The same test checks a chest's slot is
sent, and that a team with no hive has no modules.

Since 2.40.0 the app can be told where a player is (`world/Whereabouts`), for the View Location window of
the app, which shows a player their own position and nobody else's: the game itself still shows no
coordinates. A heartbeat's answer names the players whose window is open (`watching`); while it names
anyone the world says where those players are every two ticks (every five in 2.40.0) (`POST /api/game/locations`: dimension,
x, y, z, facing, and the block looked at within 20 blocks, found on the server), and each answer there
names who is still watched, so it stops by itself. Nothing is sent while nobody watches. `MoreRulesTests`
checks the names are read from an answer, and that a player's place and the block under their eyes are
told; a player looking at no block, and the sending itself, are not covered.

Since 2.74.0 a place there also has `yaw`, the way the player faces in degrees as the game counts them,
wrapped to -180..180 and to a tenth (0 south, 90 west, 180 or -180 north, -90 east), and `biome`, the id of
the biome they stand in (`"minecraft:cherry_grove"`), which the minimap no longer names. `MoreRulesTests`
checks both.

`gametest/TeamTests` has a fifth since 2.30.0, for the leader: a team with no players has none; the leader
the setup names leads, however the name is typed; when they leave another of the team's players leads and
goes on leading until the host names another; a leader drawn at random stays the leader; and who leads
comes back from saving. That only a leader's alliance command is taken is not covered: it is in the
command.

`gametest/NewRulesTests` has seven since 2.31.0: a world takes the app's setup by its stamp and reads the
heartbeat's answer; the team zones stand the setup's distance apart and the standard kit is what it should
be; a hive has land, the Energized Enchanting Table goes only on it and only once, and a team with no hive
places no town hall; the colony drain's rules are read and a drain that cannot kill stops at half a heart;
only a leader claims and loads, and only so much; a turtle keeps its team until a hive captures it and a
captured loader counts for the team it was taken from; and a player is held to their one pocket computer. Not
covered, for want of a colony and of a player who can join the test server: a colony taken down off hive
land, a player drained or put out by standing in one, FTB Chunks refusing a claim on its own screen, a
loader refused from a crafting grid or at placing, and a player put at their start.

`gametest/MoreRulesTests` has four since 2.33.0: Custom Raids' file written from the pack's as the setup
has each raid; a vote on a command called, answered, passed and failed under each rule, and the commands
never voted on; a tile put together from its pieces, when the maps are due, and who the app says will
watch; and a random start within the setup's distance, with the places the world is made round. Not
covered: Custom Raids reading its file again, a voted command run, a player's game reading JourneyMap and
the tile reaching the app, a watcher put to watch as they join, and Chunky making zone after zone.
Since 2.36.0 `SettingsTests` changes the settings as the app's orders do and checks that no command changes
one, `NewRulesTests` that a setup that differs is taken whatever its stamp, and `MoreRulesTests` when a new
player's map is first asked for. Not covered: a player's game waiting for JourneyMap's first tile.
Since 2.37.0 `SettingsTests` checks the line the players are sent when a setting changes, and
`NewRulesTests` the app's word that a world is to restart, when the players are warned, and that a world
restarts once for a setup. Not covered: the restart itself, on a server or a PC.
One more in `MoreRulesTests` since 2.35.0: a stopping server gives up on its chunks past its limit and
not before, and the game's chunk keeper carries the patch. Seven more since 2.34.0. The setup's other raid settings are read, MineColonies' difficulty goes in step,
and its protected blocks are spared; the settings are then read back out of MineColonies itself
(difficulty, nights, most raiders, blocks, doors, raids off); and, where Custom Raids is in the
development runs, out of Custom Raids: its multiplier and its switch, the pack's file kept beside the one
written, and the raids it holds after reading that file again (weight, level, by day, the waves left, a
raid switched off). MineColonies' own way of breaking a block for a stuck raider is called on a block
nobody protects, which goes, and on a protected block and a block of a protected mod, which stand. A
zombie standing in a doorway with somewhere to go begins on the door, and does not begin on a door the
setup protects. The owner of their own game is put on the server's list of operators at the highest
standing where the host has commands, and taken off it where not; and the commands the host goes without
are told from those anyone may run. Custom Raids is on no Maven: `build.gradle` takes the pack's jar from
`../server/mods` where a server was set up there, or from `-PcustomRaidsJar=`, and without it that one
test passes unrun. Not covered: a raid running from start to finish in a colony, a zombie kept from a
door because it stands inside a colony (there is no colony in the test world), and a real player's game
being told it is an operator.

`gametest/TeamLimitTests` has two, which passed on 2026-12-04 with the 48 others, against the real CC:
Tweaked. With five computers allowed a team's two players place five between them and a sixth is refused,
another team places its own, a player in creative places past the limit uncounted, and with one gone the
team places another; a turtle is counted apart, and after a real move is counted where it stands; the
count comes back from saving. Potions: a player holds what is in their inventory and on their cursor, the
team chest's and an offline player's count too; seven held with four allowed has three taken from the last
player; `unlimited` and a setup with the potion off are no limit. Not covered: the look every second, the
pick-up rule and a real player leaving, which need a player online; backpacks; scanners and detectors,
which go by the computers' code.

`gametest/FtbPartyTests` has one, which passed on 2026-12-04 against FTB Teams 2101.1.12 with the 47 others,
on four players FTB Teams was told had logged in: a team's players are in one party with its name and
colour; one who leaves, or joins another team's party, is put back; a party of a player's own making is
disbanded; an ally is taken off, and a renamed, recoloured party is the team's again; an owner moved to
another team leaves the same party behind, handed to a player who stayed; a party whose last player goes
is gone, and the team gets a new one when it has a player again.

Since 2.74.0 a player's name is over their head for their own team only: every scoreboard team this makes
has the game's own `nameTagVisibility` at `hideForOtherTeams` (`world/TeamBoard`, put back every second
like the rest, so it holds for a world that had its teams already, for a team made later and for one
changed by hand with `/team`). The server says so and the game's own client obeys it, so no mod is needed
on the player's side. Allied teams stay teams of their own on the scoreboard, so an ally reads no name
either. A spectator, who is in no scoreboard team, reads every name, as the game has it. The name is still
told elsewhere: the player list (Tab), chat and death messages, all in the team's colour. `TeamTests`
(`onlyTeamMatesReadAName`) checks the teams' setting, that it is put back, and that allies are two teams.

Since 2.74.0 the app can rename a team: the order `rename` (`team`, `name`) in a heartbeat's answer
(`AppOrders`, `Teams.rename`). The team must be one of the setup's own (1 to 5, not the team of the
defeated), the name 1 to 40 characters once trimmed, and no other team's, however it is typed; a refusal
says why in the order's result. The name is then the team's wherever the game says it, all of which read
it from the one place: the scoreboard team's display name (and so chat and the player list), its FTB
Teams party within a second, its team chests' label when one is next opened, the game's own lines about
the team, and `teams[].name` of every heartbeat from then on. It is kept in the world's
`hivecraft_teams.dat` beside the name the setup had for the team then, so a restart does not bring the
setup's name back; when the setup itself names the team anew, the setup is followed again and the kept
name is let go. `TeamTests` (`theAppRenamesATeam`) checks all of that but the party and a placed chest.

`gametest/TeamTests` has two, which passed on 2026-12-04 with the others. The scoreboard: a team is there
in its colour and under its name with its players, a player moved by hand is put back, a spectator has no
team, friendly fire is off where the setup has it off, and a world with no teams has none of ours. New players: a kept place is its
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
