# HiveCraft v2

The app beside the HiveCraft modpack: a Python API, a Vue frontend and a PostgreSQL database. It is a
rebuild, with features added one at a time; why, and the world it is built for, are in
[docs/v2.md](docs/v2.md), and the multiplayer design in [docs/multiplayer.md](docs/multiplayer.md).

Right now it is a skeleton: the app starts, the host's home page says whether the API and the database answer
and lists the world it is paired with, a game is set up in it, and it shows the wiki. It looks as v1 did:
a sidebar on the left (`frontend/src/App.vue`, the colours in `frontend/src/styles.css`) with the
HiveCraft name, which is the way home, and the wiki's pages.

## Run it

You need Docker, running, and Python 3: [Docker Desktop](https://www.docker.com/products/docker-desktop/)
on Windows and macOS, Docker Desktop or Docker Engine with the Compose plugin on Linux.

1. Start it. The first run builds the app, which takes a few minutes.
2. The browser opens at <http://localhost:8200>.

Everything is run through one program, `cli.py`. `run_cli.cmd` (Windows) and `bash run_cli.sh` (Linux,
macOS) open its menu; a command after either runs that one thing and exits. The first run makes `.venv`
beside them and installs the menu's two packages (`requirements.txt`: click and questionary) into it. To do
that yourself instead: `python -m venv .venv`, activate it, `pip install -r requirements.txt`, then
`python cli.py`.

The menu shows the version (the mod's, with `(latest)` beside it: a stub in `tools/common.py` until a
version is published somewhere). Its first run asks two things, once: how you host (on this PC, or on a
dedicated server; the `HOST_MODE` line in `.env`) and where the game is (`GAME_DIR`). After that it is one
list, moved through with the arrow keys, that says how things stand (app running or stopped, server set up
or not) above it:

| Item | What it does |
| --- | --- |
| Start HiveCraft | Starts the app and opens it, however you host |
| Start the server | Dedicated server only, once the app is running: sets the server up the first time (asking for the pairing key made on the app's Set up game page), then runs it, the window becoming its console |
| Stop HiveCraft | Stops the app; nothing is deleted. A server stops when `stop` is typed in its console |
| Restart HiveCraft | Builds the app again and starts it afresh, to take an update (`python cli.py restart`); nothing is deleted. A running game is held while the app is away and carries on when it is back |
| Open the app | Opens it in the browser |
| Update the server | Dedicated server only: copies the instance's mods and settings in again, or takes a new pairing key |
| Check requirements | Says, line by line, whether what HiveCraft needs is on this machine: Docker, a free app port, the game folder, and the HiveCraft mod in it at this copy's version; for a dedicated server also Java 21, enough memory, the server's port and whether it is set up. When something is missing it offers Retry (check again once it is put right) or Continue. The welcome runs it once too |
| Backups | Take, Restore, List, Start over (wipe) |
| World | Set world, Configure world (not built yet) |
| Settings | How you host, the game folder, the ports, the backup folder, and a server's folder and memory: the lines of `.env` |

The same things as commands, which do one thing each (`start` is the app alone, whatever the hosting mode):

| | Command |
| --- | --- |
| Start | `run_cli start` |
| Stop | `run_cli stop` |
| Check requirements | `run_cli check` (exits 1 when something is missing) |
| Take a backup | `run_cli backup` |
| Restore a backup | `run_cli restore` |
| List the backups | `run_cli backups` |
| Start over (wipe) | `run_cli wipe` |
| Choose the world in play | `run_cli set-world` |
| Configure the world | `run_cli configure-world` (not built yet) |
| Set up or update a dedicated server | `run_cli server-setup` |
| Run the dedicated server | `run_cli server` |

The rest of this page writes `run_cli`; on Linux and macOS that is `bash run_cli.sh`. Stopping keeps your
data, and starting again carries on where it left off.

`set-world` lists the saves in the instance (`GAME_DIR/saves`) and records the one you pick as the world in
play: the `WORLD` line in `.env`.

Settings are in `.env`, which the first command creates from `.env.example`. The defaults
work; set `GAME_DIR` (your instance's `minecraft` folder) before taking backups.

## Work on it

You need Docker Desktop running, Python 3.13 and Node 22.

Run `python dev.py run` (with the `.venv` above active, or as `.venv\Scripts\python dev.py run`). It starts the database in Docker, then the API and the frontend outside it, each reloading
when its code changes. The first run installs their packages. The app is at <http://localhost:5200>.
On Windows the two run in their own windows (close one to stop that half); elsewhere both run in the one
terminal and Ctrl+C stops them.

| | Run it (`run_cli start`) | Work on it (`python dev.py run`) |
| --- | --- | --- |
| Open | <http://localhost:8200> | <http://localhost:5200> |
| Frontend | built into the app's image, served by the API | Vite, port 5200, passes `/api` to the API |
| API | in Docker, port 8200 | `backend\.venv`, port 8200, reloads |
| Database | in Docker, port 5433 on this machine | the same one |

The two share the database, and `python dev.py run` stops the Docker copy of the app because both use port 8200.

- **Tests:** `python dev.py test`, or `.venv\Scripts\python -m pytest` from `backend\` (`.venv/bin/python` on Linux and macOS).
- **A database change:** edit the models, then from `backend\` run
  `.venv\Scripts\python -m alembic revision --autogenerate -m "what changed"`. The migration is applied
  the next time the app starts, in Docker or from `python dev.py run`.
- **A new Python or Node package:** add it to `backend\requirements.txt` or `frontend\package.json`;
  `run_cli start` rebuilds the image with it.

## Layout

```
cli.py                 the app, the dedicated server, the world, backups: a menu, or one command at a time
run_cli.cmd            opens cli.py on Windows, making .venv for it the first time
run_cli.sh             opens cli.py on Linux and macOS, the same way
requirements.txt       what cli.py and dev.py need: click and questionary
dev.py                 for working on HiveCraft: run (reloading), test, openapi
.gitattributes         keeps the line endings of .sh and .cmd files right on every machine
docker-compose.yml     the two containers: db (PostgreSQL 17) and api (the app)
Dockerfile             builds the app's image: the frontend is built, then put inside the API's image
.env.example           the settings, with their defaults; .env is your copy (not in git)

backend/               the API (FastAPI, SQLAlchemy)
  app/                 main.py (the routes, and serving the built frontend), wiki.py, config.py, db.py
  alembic/             the database migrations (none yet)
  tests/
frontend/              the web app (Vue 3, TypeScript, Vite)
  src/                 main.ts, router.ts, App.vue, pages/ (Home.vue, Wiki.vue)

mod/                   HiveCraft's own mod (NeoForge 21.1.265, Java 21). So far: the title screen, the Host Game
                       screen and a changed Options screen.
                       mod/README.md says how to build it and put it in the instance

wiki/                  the wiki's pages, in Markdown: shown in the app, and to be built into the website
  images/              the pictures the pages show

pack/                  the modpack setup, copied from v1: KubeJS scripts, mod configs, config_list.xlsx
                       and tools/depcheck.py. pack/README.md says what each file is (it still describes v1)
tools/backup.py        backs up, restores and wipes the world and the database (cli.py calls it)
tools/server.py        sets up and runs a dedicated server from the instance (cli.py calls it)
tools/common.py        what cli.py and dev.py share: .env, the version, running Docker
backups/               where the backups go (not in git)
docs/                  v2.md (why a rebuild, the instance, the world and its seed), multiplayer.md
```

## The wiki

The wiki is the Markdown files in `wiki/`, one page each. The app shows them under **Wiki**
(<http://localhost:8200/wiki>): the API hands out the files and the frontend renders them. The folder is
copied into the app's image, so the wiki a player reads matches the version they run.

The same folder is meant to be built into the HiveCraft website, which is why pages keep to plain Markdown
with a small header and link to each other by file name. The website does not exist yet.

The wiki is being begun again: its front page (`wiki/index.md`) is blank and it has no other pages yet. A page is
`wiki/<name>.md` (lower case, words joined by `-`), and may start with a header between two `---` lines holding
`title:`, `order:` and `category:`; its pictures go in `wiki/images/`. With `python dev.py run` an
edit shows on the next page load; with `run_cli start` it shows after the next start, which rebuilds the image.

## Backups

A backup is the world's files from the instance (the save, the JourneyMap map, the FTB Chunks map, the JEI
bookmarks) and the database, taken at the same moment. They need Python and Docker running; the
database is reached inside its container, so no PostgreSQL install is needed.

- **Take one:** quit the world to the title screen, then run `run_cli backup`. Words after it name the
  backup: `run_cli backup before the nether trip`.
- **Restore one:** quit the world, stop the app (`docker compose stop api`, or close the dev API
  window), run `run_cli restore`, pick the number, type `RESTORE`. What is there now is backed up first.
- **Start over:** `run_cli wipe`.
- **List them:** `run_cli backups`.

Backups go to `backups\`, one folder each, named by date and time. Nothing is deleted for you, and there is
no automatic backup yet.

## Other systems

The app and its database run in Linux containers, so they behave the same on Windows, Linux and macOS.
What differs is outside the containers:

- The commands: `.cmd` on Windows, `.sh` elsewhere.
- Backups read the game's folder directly, so `GAME_DIR` is that machine's path to the instance.
- Everything here was run on Windows. The `.sh` commands were run there too, through Git Bash, and the
  check for a world left open in the game was run in a Linux container; none of it has been run on a
  Linux or macOS machine yet.

## Logging in

The app opens on a login page with two tabs. A **player** gives their Minecraft name and a password. The
host adds players by name under **Players** on the host's home page, which makes each an invite link to
send them: a page of the app where they choose their password. The host never sees a password. Until a link
is used the host can copy it again (a button: the link itself is not put on the page) or make a new one, which ends the old; after that the host can only
invite the player again, which ends the password they chose. A link runs out after the days set under
**App config** on the same page, where the host also says at what address people outside reach the app
(domain, https, path prefix), so the links are written for it (`backend/app/appconfig.py`), and whether a
world restarts by itself to take a setup changed in the app (Restart on setup change, off unless turned
on: `mod/README.md`). A player
logging in can tick that they will join the game as a spectator, which the host sees in the list. The host
has an entry there too, for playing: its password is not the host login's. Only players in that list can log in (`backend/app/players.py`). The
**host** has a name and a password, chosen once: `run_cli` asks for them the first time it starts the app,
offering the names found in Prism Launcher on the host's machine, and if that is skipped the Host tab asks
instead (`run_cli start` passes the names to the app as `HOST_NAMES`). From then on only that name and
password are the host. Only a hash of the password is
kept, in the app's database. The host's pages have colours of their own and a bar across the top, which
says on every page whether the world's game is running and has the switch that freezes and unfreezes it; a player
has the sidebar, and chooses light (the default) or dark on the Settings page. A player who has logged in
first chooses their world in a small box (`frontend/src/pages/Worlds.vue`: the world the app is paired
with, until it knows more than one), and then has the wiki and Settings; their own pages are still to be
built. The game's setup and the pairing key are the host's alone (`backend/app/auth.py`), and so are the
settings of a world that is already created, which are changed in the app alone
(`backend/app/livesettings.py`), the game having no screen for it. Game settings on the host's home page
has the few a running game takes at once; **Change settings** on the world's row there opens its whole
setup (the Set up game page, as `/setup?world=1`) with everything that is fixed greyed out, to change
what has a tick under Changeable: the API's limits, difficulty, raids, backups and the rest. Those the
world takes when it restarts, and its game is held until then.

## Setting up a game

The Set up game page starts with the size of the game, above everything and always in view: the most hives,
teams, players and spectators (0 spectators means none may join). Under it are six pages filled in order,
each opening once **Continue** has approved the one before it, then a review: performance, teams, world,
victory, mod, network and upkeep. Every setting is a row: config, value, description, and a tick under
**Changeable** where it can still be changed once the world is created (`backend/app/setup.py`). A
description says what the setting's present value means, and changes as the value does.

- **Changeable is the design, not yet all the game does.** What teams and players build, plan or program
  against is fixed; what only tunes how the game runs or how hard it is can be changed. Today the mod applies
  eleven of those to a running world (`LIVE` in `setup.py`); the rest reach no running world yet.
- **Teams** lists the players added to the app, offers their names as you type a leader or a kept place, and
  takes each team's flag (PNG), anthem and war cry (OGG), which the app keeps (`backend/app/teamfiles.py`).
  **Alliances Enabled** turns alliances on; the starting alliances are added and removed there.
- **Set up new** on the home page starts from the starting values with nothing approved. A draft or a
  submitted setup that has no world yet is opened from its row under Worlds.
- **Delete** on a row under Worlds throws away a draft, takes back a submitted setup, or has the app forget
  a paired world and its key. For a paired world that is not running and whose
  folder is on this machine, the window offers to delete the Minecraft world too; with a world among the
  game's saves go its JourneyMap map and waypoints and its JEI bookmarks, so a new world of the same name
  starts clean.
- **Victory** has each way to win in a row with its own settings beside it. Every page's settings are in
  named boxes. **Mod** holds colony protection (explosions, harming colonists, entering an enemy colony) and
  raids (which types come, and the mods and blocks raiders never break). Where defeated players go to a team
  of their own, **Teams** shows that team: always black, with a flag and a war cry and nothing else to set. A greyed cross under Changeable marks a setting that is fixed.
- **Performance comes first.** `run_cli start` reads this machine (processor threads, memory, and the memory
  the game is given: `SERVER_MEMORY`, or the Prism instance's) and hands it to the app. The page shows the
  predicted load of the settings, and **Determine recommended settings** proposes values for a server load
  you aim for. These are the rough sums the game's own setup pages used, not measurements; settings with no
  sum yet are marked first guess (`backend/app/performance.py`).
- **Save** keeps a draft. **Submit** makes the draft the setup a game is given: a game never sees a draft.
- **Save As Preset** keeps the setup under a name. Presets are listed at the top of the page, to load,
  update, rename or delete; a preset holds everything but the seed (`backend/app/presets.py`).

## The game and the app

A game runs only while the app is running and paired with its world; otherwise it is frozen and nobody can
move or mine. The Set up game page (**Set up new** on the home page) makes a pairing key the first time a setup is submitted, and shows it once (the app keeps only its hash). Type
it on the Host Game screen when hosting from your game, or when Start the server asks for it, or run `/hivecraft pair <key>` in a world that exists (on a
dedicated server, in its console). The first world to present the key is the app's world; **Make a new
key** replaces the key and lets go of that world, which freezes it until it is given the new one. A server that cannot reach `127.0.0.1:8200` (one in a
container, say) is told where the app is with `/hivecraft app <address>`. The mod's side is in
`mod/README.md`.

A dedicated server is set up by `run_cli server-setup` and run by `run_cli server` (`tools/server.py`), which
also starts it again when it stops itself to take a setup changed in the app. The
setup installs NeoForge's server into `SERVER_DIR` (`server/`, not in git, when that is empty), copies the
`mods`, `config`, `kubejs` and `defaultconfigs` of the instance in `GAME_DIR` less the four jars that crash a
server (Sodium, Iris, More Overlays, Freecam), asks the host to agree to Minecraft's licence, and writes
the memory line and a first `server.properties` (`SERVER_PORT`; `SERVER_MEMORY`, 16G unless set). Run again, it updates the
mods and settings and leaves the world and `server.properties` alone. `--world <save>` copies a save from
the instance in as the server's world, which is how a server gets a world made on a PC.
The backups do not cover a server's world yet: they follow `GAME_DIR/saves`.

A game is set up in the app and nowhere else (the game has no setup screens since mod 2.20.0): the
**Set up game** page (`frontend/src/pages/Setup.vue`) is a form built from `GET /api/game/setup/form`,
whose fields are listed once, in `backend/app/setup.py`; the few the host may also change while a world
runs are checked against the mod's own numbers by `backend/tests/test_setup.py`. What the host saves is handed out, to
whoever holds the pairing key, as the setup JSON the game keeps in a world (`GET /api/game/pairing/setup`).
`run_cli server-setup --key <key>` fetches it, writes the seed, port, difficulty, players and distances
into `server.properties`, and leaves the setup and the key in the server's folder as
`hivecraft-server.json`, which the mod takes at the next start if the world has none (`ServerSetup.java`).
On a PC, **New Game from App** on the game's Host Game screen fetches it with the key, shows it, and
creates the world from it. A world that already has a setup keeps its own.

The API is described in `openapi.json` at the top of the repo, written from the routes by
`python dev.py openapi` (`python -m app.openapi` in `backend/`); a test fails while it is behind or a route has no description.

## Not there yet

- **The website.** The wiki is written to be built into it, but nothing builds it yet.
- **Logins.** The app only answers on this machine (`127.0.0.1`) until it has them.
- **A published image.** `run_cli start` builds the app on the host's machine. Once the repo has a home, the
  image is published from there and `run_cli start` only downloads it.
- **The game's data.** The game and the app are paired (below) and the game sends a heartbeat; the plan is
  for the mod to send its data the same way, so the app never reads the instance's folder. Only backups do.
- **Team keys.** Players and their tools are to use this app's API with a key of their team.
