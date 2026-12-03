# Benchmarking: what the performance settings really cost

The first page of the app's Set up game page predicts what a game's settings cost the host's machine and
recommends settings for it (`backend/app/performance.py`). Those sums were carried over from the game's old
setup pages and were never measured: two constants for chunks, and first guesses for everything else.
`tools/bench.py` measures them on a real dedicated server. This page is the runbook: how to run it, what
each number is for, and what is still missing.

Status on 2026-12-03: the harness is built and every scenario has been run end to end once, quickly (15 s
to settle, 3 samples), to prove it works. Those quick numbers are in [What has been run](#what-has-been-run).
The full run, and putting its numbers into the app, are still to do.

## What it measures, and why not the settings themselves

The mod records most Config settings and does not enforce them yet (`LiveSettings.java`: only view distance
and simulation distance take effect). So the bench measures the cost of **a thing a setting allows**, level
by level, and fits a line: the cost of one chunk kept running, one busy computer, one walking turtle, one
scanner scanning as often as it may. A setting's worst case is then its number times that unit cost, which
is exactly the shape of the sums in `performance.py`.

Two numbers at every level:

- **ms a tick**: the server's mean tick time (`/neoforge tps`, the mean of its last 100 ticks), sampled
  every 6 s. A tick has 50 ms.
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

1. `TICK_MS_PER_CHUNK` (now 0.004) becomes the `chunks` slope in ms a tick.
2. `GB_PER_CHUNK` (now 0.00015) becomes the `chunks` heap slope.
3. `PACK_GB` (now 5.0) becomes the idle heap from `bench/state.json`, rounded up.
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

## How a scenario proves it ran

Every program the bench places counts the work it does (a sum finished, a step taken, a scan answered) and
writes the count to its own disk (`bench/server/world/computercraft/computer/<id>/bench`). After each level
the harness reads the counts: the result says how many were working and how much work a second they did,
and a level where nothing worked is refused, not recorded as "costs nothing". (The first run of this harness
read flat for exactly that reason: the computers had no energy and were off.)

## What has been run

All on the host's machine (16 threads, 48 GB, 16 GB for the server), 2026-12-03, in the quick proving run.
They show the harness works and roughly where the numbers lie; they are too short a run to put into the app.

| What | Quick result | Seen working |
| --- | --- | --- |
| `prepare` | 5,041 chunks pregenerated in 114 s: 44 chunks a second. Idle: 0.23 ms a tick, 0.8 GB heap | yes |
| `baseline` | 0.23 to 0.30 ms a tick: a spread of 0.07 ms | yes |
| `chunks` | 0.0044 ms a tick and 0.00019 GB a chunk, R2 1.00 (the app's constants: 0.004 and 0.00015) | yes |
| `computers` | flat: about 1.1 to 1.6 ms a tick from 0 to 100. All working, but about 175 sums a second in total however many there are | yes, see below |
| `turtles` | 0.006 ms a tick a turtle, R2 0.98; 2.5 steps a second each | yes |
| `geo_scans` (radius 8) | 0.099 ms a tick and 0.029 GB a scanner, R2 1.00; one scan a second each | yes |
| `environment_scans` (radius 8) | 0.017 ms a tick a detector, R2 0.99; one scan a second each | yes |

Things the quick run showed that the full run should look at:

- **Computers cost the tick almost nothing.** ComputerCraft runs programs on threads of its own, a few at a
  time, so busy computers share a fixed amount of work (the total stayed near 175 sums a second from 10
  computers to 100) and the tick does not feel them. At 200 only 100 had had a first turn within the short
  wait. What computers cost is processor time off the tick, which this harness does not measure yet: worth
  adding the process's CPU share (`spark tps`, or `jcmd`) before deciding what "computers per team" costs.
- **A geo scanner is the dearest thing measured**: 32 of them scanning at radius 8 cost about 3.2 ms a tick
  and nearly a gigabyte of heap. Run it at `--radius 16` and `--radius 24` too.
- **The heap readings wander** between levels in some scenarios (computers: 0.59, 1.39, 1.24, 0.80 GB). Trust
  a heap slope only when its levels rise steadily.

