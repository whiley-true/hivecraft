# HiveCraft v2

The app beside the HiveCraft modpack: a Python API, a Vue frontend and a PostgreSQL database. It is a
rebuild, with features added one at a time; why, and the world it is built for, are in
[docs/v2.md](docs/v2.md), and the multiplayer design in [docs/multiplayer.md](docs/multiplayer.md).

Right now it is a skeleton: the app starts, its home page says whether the API and the database answer,
and it shows the wiki.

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
| Start HiveCraft | On this PC: starts the app and opens it. On a dedicated server: starts the app, sets the server up the first time (step by step), then runs it, the window becoming its console |
| Stop HiveCraft | Stops the app; nothing is deleted. A server stops when `stop` is typed in its console |
| Open the app | Opens it in the browser |
| Update the server | Dedicated server only: copies the instance's mods and settings in again, or takes a new pairing key |
| Backups | Take, Restore, List, Start over (wipe) |
| World | Set world, Configure world (not built yet) |
| Settings | How you host, the game folder, the ports, the backup folder, and a server's folder and memory: the lines of `.env` |

The same things as commands, which do one thing each (`start` is the app alone, whatever the hosting mode):

| | Command |
| --- | --- |
| Start | `run_cli start` |
| Stop | `run_cli stop` |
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

To add or change a page, see [wiki/temp/writing-wiki-pages.md](wiki/temp/writing-wiki-pages.md). The wiki is being begun again: its front page is blank, and the pages written so far are in `wiki/temp/`, listed under Wiki pages (temp), each to be deleted once it is rewritten. With `python dev.py run` an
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

## The game and the app

A game runs only while the app is running and paired with its world; otherwise it is frozen and nobody can
move or mine. **Make a pairing key** on the home page shows a key once (the app keeps only its hash). Type
it on the Network page when hosting a game, or run `/hivecraft pair <key>` in a world that exists (on a
dedicated server, in its console). The first world to present the key is the app's world; **Make a new
key** replaces the key and lets go of that world, which freezes it until it is given the new one. A server that cannot reach `127.0.0.1:8200` (one in a
container, say) is told where the app is with `/hivecraft app <address>`. The mod's side is in
`mod/README.md`, and the steps for a host in the wiki (`temp/setting-up-as-a-host-pc.md`,
`temp/setting-up-as-a-host-server.md`).

A dedicated server is set up by `run_cli server-setup` and run by `run_cli server` (`tools/server.py`). The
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
