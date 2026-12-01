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
macOS) open its menu; a command after either runs that one thing and exits.

| | Command |
| --- | --- |
| Start | `run_cli start` |
| Stop | `run_cli stop` |
| Work on it | `run_cli dev` |
| Take a backup | `run_cli backup` |
| Restore a backup | `run_cli restore` |
| List the backups | `run_cli backups` |
| Start over (wipe) | `run_cli wipe` |
| Choose the world in play | `run_cli set-world` |
| Configure the world | `run_cli configure-world` (not built yet) |

The rest of this page writes `run_cli`; on Linux and macOS that is `bash run_cli.sh`. Stopping keeps your
data, and starting again carries on where it left off.

`set-world` lists the saves in the instance (`GAME_DIR/saves`) and records the one you pick as the world in
play: the `WORLD` line in `.env`.

Settings are in `.env`, which the first command creates from `.env.example`. The defaults
work; set `GAME_DIR` (your instance's `minecraft` folder) before taking backups.

## Work on it

You need Docker Desktop running, Python 3.13 and Node 22.

Run `run_cli dev`. It starts the database in Docker, then the API and the frontend outside it, each reloading
when its code changes. The first run installs their packages. The app is at <http://localhost:5200>.
On Windows the two run in their own windows (close one to stop that half); elsewhere both run in the one
terminal and Ctrl+C stops them.

| | Run it (`run_cli start`) | Work on it (`run_cli dev`) |
| --- | --- | --- |
| Open | <http://localhost:8200> | <http://localhost:5200> |
| Frontend | built into the app's image, served by the API | Vite, port 5200, passes `/api` to the API |
| API | in Docker, port 8200 | `backend\.venv`, port 8200, reloads |
| Database | in Docker, port 5433 on this machine | the same one |

The two share the database, and `run_cli dev` stops the Docker copy of the app because both use port 8200.

- **Tests:** `.venv\Scripts\python -m pytest` from `backend\` (`.venv/bin/python` on Linux and macOS).
- **A database change:** edit the models, then from `backend\` run
  `.venv\Scripts\python -m alembic revision --autogenerate -m "what changed"`. The migration is applied
  the next time the app starts, in Docker or from `run_cli dev`.
- **A new Python or Node package:** add it to `backend\requirements.txt` or `frontend\package.json`;
  `run_cli start` rebuilds the image with it.

## Layout

```
cli.py                 start, stop, dev, backups, set world: a menu, or one command at a time
run_cli.cmd            opens cli.py on Windows
run_cli.sh             opens cli.py on Linux and macOS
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
backups/               where the backups go (not in git)
docs/                  v2.md (why a rebuild, the instance, the world and its seed), multiplayer.md
```

## The wiki

The wiki is the Markdown files in `wiki/`, one page each. The app shows them under **Wiki**
(<http://localhost:8200/wiki>): the API hands out the files and the frontend renders them. The folder is
copied into the app's image, so the wiki a player reads matches the version they run.

The same folder is meant to be built into the HiveCraft website, which is why pages keep to plain Markdown
with a small header and link to each other by file name. The website does not exist yet.

To add or change a page, see [wiki/writing-wiki-pages.md](wiki/writing-wiki-pages.md). With `run_cli dev` an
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

## Not there yet

- **The website.** The wiki is written to be built into it, but nothing builds it yet.
- **Logins.** The app only answers on this machine (`127.0.0.1`) until it has them.
- **A published image.** `run_cli start` builds the app on the host's machine. Once the repo has a home, the
  image is published from there and `run_cli start` only downloads it.
- **The game talking to the app.** The plan is for the mod to send its data to the API, so the app never
  reads the instance's folder; only backups do.
