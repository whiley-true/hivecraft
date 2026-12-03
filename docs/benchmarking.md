# Benchmarking: what the performance settings really cost

The first page of the app's Set up game page predicts what a game's settings cost the host's machine and
recommends settings for it (`backend/app/performance.py`). Those sums were carried over from the game's old
setup pages and were never measured: two constants for chunks, and first guesses for everything else.
`tools/bench.py` measures them on a real dedicated server. This page is the runbook: how to run it, what
each number is for, and what is still missing.

Status on 2026-12-03: the harness is built, the full run has been done once, on one machine, and its numbers
are in the app: see [What has been run](#what-has-been-run) and [What the app uses](#what-the-app-uses-2026-12-03).
Computers were measured again on the same day with the process's processor time (see [Computers, by processor
time](#computers-by-processor-time-2026-12-03)). Citizens, real players and a second machine are still to measure.

## What it measures, and why not the settings themselves

The mod records most Config settings and does not enforce them yet (`LiveSettings.java`: only view distance
and simulation distance take effect). So the bench measures the cost of **a thing a setting allows**, level
by level, and fits a line: the cost of one chunk kept running, one busy computer, one walking turtle, one
scanner scanning as often as it may. A setting's worst case is then its number times that unit cost, which
is exactly the shape of the sums in `performance.py`.

Three numbers at every level:

- **ms a tick**: the server's mean tick time (`/neoforge tps`, the mean of its last 100 ticks), sampled
  every 6 s. A tick has 50 ms.
- **cores busy**: the processor time the server's process used while the tick was sampled, over the time it
  took (user and kernel, every thread: `GetProcessTimes` on Windows, `/proc/<pid>/stat` elsewhere). Work off
  the tick shows here and not in the tick: ComputerCraft's own threads, chunk saving, the collector. The
  report lists it level by level and fits no line, since such work stops growing when its threads are full.
- **heap in GB**: the Java heap in use after a forced collection (`jcmd GC.run`, then `GC.heap_info`).

## Nothing of the host's is touched

- The server is a copy of `server/` in `bench/server` (not in git), with its own world, on port 25599.
- A world is frozen unless the app runs and is paired with it. The bench runs an app of its own, from
  `backend/.venv` on port 8299, on its own database `hivecraft_v2_bench` in the compose Postgres. The host's
  app (port 8200), database (`hivecraft_v2`), pairing key and `server/` are never used.
- `prepare` starts the compose database if it is not running, and leaves it running.

## Running it

Needs: Docker running, `server/` set up once (`run_cli server-setup`, which asks the host to agree to
Minecraft's licence), and `backend/.venv` (made by `python dev.py run`). Use the repo's `.venv` Python, from
the top of the repo. Nobody should be playing on the machine while it runs: the numbers are of the whole
machine.

```
.venv\Scripts\python tools\bench.py prepare         once: about 10 minutes
.venv\Scripts\python tools\bench.py list            the scenarios and their levels
.venv\Scripts\python tools\bench.py run all         every scenario: about 45 minutes
.venv\Scripts\python tools\bench.py run chunks      or one, or several by name
.venv\Scripts\python tools\bench.py report          bench/report.md: a cost per unit for everything measured
.venv\Scripts\python tools\bench.py console         the bench server with its console, to look around by hand
```

- `prepare` wipes and remakes `bench/server` and the bench database every time. Run it again after the
  pack's mods change, or to start clean. It also measures pregeneration speed (chunks a second) and the idle
  server, kept in `bench/state.json`.
- `run` starts the bench app and server, measures each scenario at each of its levels (waiting `--settle`
  seconds, default 45, then taking `--samples` samples, default 10), and writes one file a scenario to
  `bench/results/`. A scenario that fails is skipped and says why; the rest still run.
- `--radius N` sets the radius the scanner scenarios scan at (default 8, the free radius). Run them again
  at 16 and 24 for the cost of a wide scan: `report` keeps each radius apart.
- The server's whole console is in `bench/logs/server-<time>.log`, the bench app's in `bench/logs/app.log`.
  Read the server log first when something goes wrong.
- Long runs: start them in the background and wait to be told they are done; do not poll.

## The scenarios, and the setting each one prices

| Scenario | One unit | Settings it prices |
| --- | --- | --- |
| `baseline` | nothing, three times | How much two measurements of the same thing differ: the noise every slope must clear |
| `chunks` | a chunk kept running (`/forceload`) | Simulation distance (per player: (2d+1)² chunks), active chunks per team, hives, chunk-loading turtles. Its heap slope prices view distance too, as an upper bound |
| `computers` | a computer running a program that never rests | Computers per team, computer time per tick |
| `turtles` | a turtle stepping forward and back | Turtles per team |
| `geo_scans` | a geo scanner scanning as often as allowed | Geo scanners per team, geo scans a minute, block scanner cooldown, scanner radii (`--radius`) |
| `environment_scans` | an environment detector scanning as often as allowed | Environment detectors per team, environment scans a minute, entity scanner cooldown, scanner radii |
| (`prepare`) | chunks made a second | Pregeneration: how long a radius takes on this machine |

## Turning the report into the app's numbers

`report` prints, for each scenario, the slope (ms a tick per unit), how well a line fits (R2), and the heap
per unit. Only use a number when R2 is about 0.9 or better **and** the whole rise is clearly more than the
baseline's spread; otherwise run that scenario again with more `--samples`, a longer `--settle`, or higher
levels (edit `SCENARIOS` in `tools/bench.py`).

Then, in `backend/app/performance.py`:

1. `TICK_MS_PER_CHUNK` (0.004 before the first run) becomes the `chunks` slope in ms a tick.
2. `GB_PER_CHUNK` (0.00015 before) becomes the `chunks` heap slope.
3. `PACK_GB` (5.0 before) becomes the idle heap from `bench/state.json`, rounded up.
4. The settings in `GUESSES` have no sum at all yet. For each one measured, add a term to `impact_of` (its
   number times its slope, times the teams where it is per team), give it a level in `Impact.settings`, and
   take it out of `GUESSES`, so the page stops saying "Not measured yet" for it (`impactNote` in
   `frontend/src/pages/Setup.vue`) and the recommendation weighs it instead of guessing.
5. Update `backend/tests/test_performance.py` (it asserts the old constants' sums), regenerate
   `openapi.json`, and note the date and machine beside the constants.

These are one machine's numbers. Say so in the code comment, and keep the page's wording ("rough sums") until
a second machine has been measured.

## What it cannot measure yet

- **Real players.** There are no fake players, so a player's cost is modelled as the chunks around them.
  Chunks kept running by `/forceload` tick blocks, block entities and the mobs already there, but nothing
  spawns in them without a player, and no chunk is sent to anyone: the true cost of a player is higher. A
  fake-player command in our own mod would close this; it is not built.
- **Citizens.** A colony cannot be conjured by commands. To price max active citizens, build a colony by
  hand in a copy of the bench world, then use `console` and `neoforge tps` with 25, 50, 100 citizens, or add
  a scenario that loads such a world.
- **View distance alone.** A chunk that is loaded but not running needs a player to hold it. The heap slope
  of `chunks` is used for it, which is an upper bound.
- **Settings in combination.** Each scenario raises one thing. Whether computers and scanners cost more
  together than apart is not measured.
- **Other machines.** Everything is of the machine it ran on.
- **Energy.** The pack's computers need energy to run (`cc_battery`), and one placed by a command has none,
  so `prepare` sets `requireEnergy = false` in the bench server's own config. What the energy bookkeeping
  costs is not measured.
  A scan wider than the free radius (8) is paid for in energy too, and a scanner placed by a command has
  none and refuses, so `run` makes scans free out to `--radius` in the bench server's
  `Advancedperipherals/peripherals.toml`.

## How a scenario proves it ran

Every program the bench places counts the work it does (a sum finished, a step taken, a scan answered) and
writes the count to its own disk (`bench/server/world/computercraft/computer/<id>/bench`). After each level
the harness reads the counts: the result says how many were working and how much work a second they did,
and a level where nothing worked is refused, not recorded as "costs nothing". (The first run of this harness
read flat for exactly that reason: the computers had no energy and were off.)

## What has been run

All on the host's machine (16 threads, 48 GB, 16 GB for the server), 2026-12-03: the full run (45 s to
settle, 10 samples a level). Every level was seen working. The table is `bench/report.md`.

| What | ms a tick per unit | R2 | Heap per unit | Levels (unit: ms a tick) |
| --- | --- | --- | --- | --- |
| `prepare` | | | | 5,041 chunks pregenerated in 114 s: 44 chunks a second. Idle: 0.23 ms a tick, 0.8 GB heap |
| `baseline` | spread 0.06 ms | | | 0.25, 0.19, 0.19 |
| `chunks` | 0.00285 | 0.99 | 0.00015 GB | 0: 0.18, 256: 0.82, 1024: 2.7, 2304: 5.8, 4096: 12.0 |
| `computers` | 0.0018 | 0.85 | not steady | 0: 0.87, 10: 1.02, 50: 1.08, 100: 1.18, 200: 1.28 |
| `turtles` | 0.0068 | 1.00 | 0.0009 GB | 0: 0.86, 10: 0.98, 50: 1.24, 100: 1.55, 200: 2.25 |
| `geo_scans` radius 8 | 0.099 | 1.00 | 0.028 GB | 0: 0.82, 4: 1.25, 8: 1.58, 16: 2.36, 32: 4.02 |
| `geo_scans` radius 16 | 0.53 up to 16, then capped | | not steady | 0: 0.89, 4: 2.97, 8: 5.3, 16: 9.4, 32: 11.1 |
| `geo_scans` radius 24 | 1.5 up to 4, then capped | | not steady | 0: 0.88, 4: 7.0, 8: 10.9, 16: 10.9, 32: 11.0 |
| `environment_scans` radius 8 | 0.018 | 0.98 | 0.0013 GB | 0: 0.83, 4: 0.94, 8: 0.98, 16: 1.19, 32: 1.42 |
| `environment_scans` radius 16 | 0.016 | 1.00 | 0.0012 GB | 0: 0.76, 4: 0.83, 8: 0.88, 16: 1.04, 32: 1.28 |
| `environment_scans` radius 24 | 0.016 | 0.99 | 0.0011 GB | 0: 0.71, 4: 0.79, 8: 0.85, 16: 0.99, 32: 1.21 |

What the numbers say, for whoever puts them into the app:

- **Chunks cost less a tick than the app assumes** (0.00285 against 0.004) and the same heap (0.00015 GB).
  The line bends upward: the last step, 2,304 to 4,096 chunks, costs 0.0035 a chunk. A straight line
  understates a very large world a little; 0.0035 is the careful number.
- **Geo scans are capped at about 10 ms a tick in total, however many scanners there are.** ComputerCraft
  gives all computers' main-thread work 10 ms a tick (`max_main_global_time = 10` in
  `computercraft-server.toml`) and a scan is such work: past the cap, scans wait instead of the tick growing
  (32 scanners at radius 16 managed 16.7 scans a second, at radius 24 only 4 to 5). So the cost to model is
  per scan a second, up to that cap: about 0.10 ms a tick at radius 8, 0.58 at radius 16, 1.65 at radius 24
  (roughly the volume scanned). The report's straight-line slope and R2 for radius 16 and 24 are spoiled by
  the cap; use the figures here. Four scanners at radius 24 cost a seventh of a tick by themselves.
- **An environment detector's cost does not depend on its radius** (0.016 to 0.018 ms a tick each): the bench
  world has few entities to find. In a world full of mobs and citizens it will cost more; not measured.
- **Computers did not fit a line by the tick.** The fit is under 0.9 and the whole rise from 0 to 200 is
  0.4 ms. ComputerCraft runs programs on threads of its own, so the tick does not feel them; what they cost
  is processor time off the tick. The harness now reads that too: see the section after next.
- **Heap readings wander** between levels in the computers and wide geo scan runs. Trust a heap slope only
  where its levels rise steadily (chunks, turtles, geo scans at radius 8, environment scans).

## What the app uses (2026-12-03)

From the full run above (bench/report.md, written 2026-12-03 06:19, after the wide scanner runs were done
again with wide scans made free), into `backend/app/performance.py`:

| Report | ms a tick per unit | R2 | Heap per unit | Levels (unit: ms a tick) |
| --- | --- | --- | --- | --- |
| idle server | 0.227 ms | | 0.811 GB | |
| baseline | spread 0.059 ms | | | 0: 0.249, 0: 0.192, 0: 0.19 |
| chunks | 0.00285 | 0.99 | 0.000149 GB | 0: 0.175, 256: 0.824, 1024: 2.716, 2304: 5.807, 4096: 12.029 |
| turtles | 0.00681 | 1.00 | 0.000866 GB | 0: 0.861, 10: 0.976, 50: 1.243, 100: 1.552, 200: 2.251 |
| geo_scans radius 8 | 0.09947 | 1.00 | 0.028250 GB | 0: 0.816, 4: 1.248, 8: 1.578, 16: 2.357, 32: 4.016 |
| geo_scans radius 16 | 0.31984 | 0.89 | 0.022094 GB | 0: 0.89, 4: 2.97, 8: 5.315, 16: 9.359, 32: 11.148 |
| geo_scans radius 24 | 0.23912 | 0.47 | 0.014206 GB | 0: 0.875, 4: 6.996, 8: 10.92, 16: 10.922, 32: 10.975 |
| environment_scans radius 8 | 0.01831 | 0.98 | 0.001250 GB | 0: 0.834, 4: 0.936, 8: 0.979, 16: 1.192, 32: 1.418 |
| environment_scans radius 16 | 0.01622 | 1.00 | 0.001181 GB | 0: 0.764, 4: 0.825, 8: 0.879, 16: 1.041, 32: 1.275 |
| environment_scans radius 24 | 0.01555 | 0.99 | 0.001138 GB | 0: 0.708, 4: 0.789, 8: 0.852, 16: 0.992, 32: 1.21 |
| computers | 0.00177 | 0.85 | 0.002071 GB | 0: 0.867, 10: 1.021, 50: 1.083, 100: 1.179, 200: 1.28 |

Applied:

- `TICK_MS_PER_CHUNK` 0.004 becomes **0.003**: the fit is 0.00285, rounded up a little because the line bends
  upward (0.0035 a chunk over the last step).
- `GB_PER_CHUNK` stays **0.00015**: measured 0.000149. Still used for view distance too, as an upper bound.
- `PACK_GB` 5.0 becomes **1.0**: the idle server's heap, 0.81 GB, rounded up. It is the heap in use after a
  collection; the levels (40%, 70%, 100% of the game's memory) leave the room the collector needs.
- **Turtles**: 0.0068 ms a tick and 0.0009 GB each, times turtles per team, times the teams.
- **Geo scans**: priced per scan a second, at the scanners' max radius: 0.105 ms a tick at radius 8 (the slope
  over 0.94 scans a second each), 0.58 at radius 16 (up to 16 scanners, before the cap), 1.65 at radius 24
  (at 4 scanners). Between them the cost is drawn straight across the volume scanned, and past 24 it grows
  with the volume. A team's scans a second are its scanners over the block scanner cooldown, no more than
  its geo scans a minute over 60. Heap: 0.028 GB a scanner, from radius 8.
- **Environment scans**: 0.019 ms a tick per scan a second at any radius (the largest of the three runs),
  and 0.0013 GB a detector; the rate as for geo scans, with the entity scanner cooldown.
- **Chunk-loading turtles** are priced as chunks kept running, on top of the active chunks, when they are on.
- **The computer time per tick is now a ceiling, not a cost.** Turtle moves and scans are work computers ask
  of the tick, and the geo scans showed it stop at 10 ms however many scanners there were (ComputerCraft's
  `max_main_global_time = 10`, which is what the setting's default stands for). So the tick is charged
  what the turtles and scanners ask for, up to the computer time, and the answer says how much of the
  computer time they ask for (`computer_percent`): over 100, their work waits its turn. Before, the whole
  computer time was always charged.
- The impact request now takes the teams and these settings; the page sends them, and shows a level for
  each. A recommendation first raises the world's settings counting the computer time as all used, then
  raises the turtles and scanners (with their scans a minute, cooldowns and max radius) as far as their
  work fits in that computer time.

The default game (8 players, 1 team, 16 GB, every setting at its start) was predicted to use 39% of each tick
and 5.9 GB; it is now 19% and 1.8 GB. Its chunks cost less, and the computer time is no longer charged whole.

Measured but not used:

- **Computers by the tick**: R2 0.85, and the whole rise from 0 to 200 is 0.4 ms. Their programs run on
  ComputerCraft's own threads, so their cost is processor time off the tick, measured in the next section.
- **The reports' straight lines for geo scans at radius 16 and 24** (R2 0.89 and 0.47): spoiled by the 10 ms
  cap. The figures above are taken from the levels before the cap instead.
- **Heap per geo scanner at radius 16 and 24**: it wandered between levels.

Still not measured: citizens (max active citizens stays a first guess), the scanners' free radius (it decides
what a scan costs in fuel, not on the tick; still a first guess), real players, environment scans in a world full of entities, settings in combination, energy bookkeeping,
and any machine but this one.

## Computers, by processor time (2026-12-03)

`Game.measure` now reads the processor time the server's process uses while it samples the tick. Run on the
same machine the same day (`run baseline computers`, 45 s to settle, 10 samples a level), with low levels
added to find where the computers' thread fills (`bench/cpu-run.out`):

| What | Levels: ms a tick | Levels: cores busy |
| --- | --- | --- |
| `baseline` | 0: 0.252, 0: 0.176, 0: 0.202 (spread 0.076) | 0: 0.061, 0: 0.048, 0: 0.051 |
| `computers` | 0: 0.75, 1: 1.088, 2: 1.21, 5: 1.034, 10: 1.018, 50: 1.122, 100: 1.164, 200: 1.375 | 0: 0.068, 1: 1.109, 2: 1.091, 5: 1.081, 10: 1.069, 50: 1.08, 100: 1.067, 200: 1.125 |

One busy computer keeps one more core busy; 200 keep the same one busy. ComputerCraft runs every computer's
program on `computer_threads` threads, 1 in the pack, so more computers share that thread and each runs
slower (the work done a second, all of them together, stayed at 134 to 198 units). The tick still does not
fit a line by the number of computers (R2 0.50; 0.3 ms from 1 to 200).

Applied: `COMPUTER_CORES = 1.1` in `performance.py`. Computers per team costs the machine that one core
whatever its number, weighed against the processor's threads as a level, and the answer gives it as
`computer_cores` with the `threads` it was weighed against. Computers per team is no longer a first guess:
a recommendation raises it beside the turtles. What computers add to the tick is still left out; raising
`computer_threads` in the pack would raise their cost to that many cores, and is not measured.

