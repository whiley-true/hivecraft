# HiveCraft v2

The app beside the HiveCraft modpack: a Python API, a Vue frontend and a PostgreSQL database. It is a
rebuild, with features added one at a time; why, and the world it is built for, are in
[docs/v2.md](docs/v2.md), and the multiplayer design in [docs/multiplayer.md](docs/multiplayer.md).

Right now it is a skeleton: the app starts, its home page says whether the API and the database answer,
and it shows the wiki.

## Run it

You need Docker, running, and nothing else: [Docker Desktop](https://www.docker.com/products/docker-desktop/)
on Windows and macOS, Docker Desktop or Docker Engine with the Compose plugin on Linux.

1. Start it. The first run builds the app, which takes a few minutes.
2. The browser opens at <http://localhost:8200>.

| | Windows | Linux, macOS |
| --- | --- | --- |
| Start | `start.cmd` | `bash start.sh` |
| Stop | `stop.cmd` | `bash stop.sh` |
| Work on it | `dev.cmd` | `bash dev.sh` |
| Take a backup | `create_backup.cmd` | `bash create_backup.sh` |
| Restore a backup | `restore_backup.cmd` | `bash restore_backup.sh` |

The rest of this page names the Windows command; the other one does the same. Stopping keeps your data,
and starting again carries on where it left off.

Settings are in `.env`, which the start command creates from `.env.example` on the first run. The defaults
work; set `GAME_DIR` (your instance's `minecraft` folder) before taking backups.

## Work on it

You need Docker Desktop running, Python 3.13 and Node 22.

Run `dev.cmd`. It starts the database in Docker, then the API and the frontend outside it, each reloading
when its code changes. The first run installs their packages. The app is at <http://localhost:5200>.
On Windows the two run in their own windows (close one to stop that half); `dev.sh` runs both in its
terminal and Ctrl+C stops them.

| | Run it (`start.cmd`) | Work on it (`dev.cmd`) |
| --- | --- | --- |
| Open | <http://localhost:8200> | <http://localhost:5200> |
| Frontend | built into the app's image, served by the API | Vite, port 5200, passes `/api` to the API |
| API | in Docker, port 8200 | `backend\.venv`, port 8200, reloads |
| Database | in Docker, port 5433 on this machine | the same one |

The two share the database, and `dev.cmd` stops the Docker copy of the app because both use port 8200.

- **Tests:** `.venv\Scripts\python -m pytest` from `backend\` (`.venv/bin/python` on Linux and macOS).
- **A database change:** edit the models, then from `backend\` run
  `.venv\Scripts\python -m alembic revision --autogenerate -m "what changed"`. The migration is applied
  the next time the app starts, in Docker or from `dev.cmd`.
- **A new Python or Node package:** add it to `backend\requirements.txt` or `frontend\package.json`;
  `start.cmd` rebuilds the image with it.

## Layout

```
start.cmd  stop.cmd    run the app in Docker, and stop it
dev.cmd                run it for development
*.sh                   the same five commands for Linux and macOS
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

wiki/                  the wiki's pages, in Markdown: shown in the app, and to be built into the website
  images/              the pictures the pages show

pack/                  the modpack setup, copied from v1: KubeJS scripts, mod configs, config_list.xlsx
                       and tools/depcheck.py. pack/README.md says what each file is (it still describes v1)
tools/backup.py        backs up, restores and wipes the world and the database
create_backup.cmd  restore_backup.cmd
backups/               where the backups go (not in git)
docs/                  v2.md (why a rebuild, the instance, the world and its seed), multiplayer.md
```

## The wiki

The wiki is the Markdown files in `wiki/`, one page each. The app shows them under **Wiki**
(<http://localhost:8200/wiki>): the API hands out the files and the frontend renders them. The folder is
copied into the app's image, so the wiki a player reads matches the version they run.

The same folder is meant to be built into the HiveCraft website, which is why pages keep to plain Markdown
with a small header and link to each other by file name. The website does not exist yet.

To add or change a page, see [wiki/writing-wiki-pages.md](wiki/writing-wiki-pages.md). With `dev.cmd` an
edit shows on the next page load; with `start.cmd` it shows after the next start, which rebuilds the image.

## Backups

A backup is the world's files from the instance (the save, the JourneyMap map, the FTB Chunks map, the JEI
bookmarks) and the database, taken at the same moment. They need Python and Docker running; the
database is reached inside its container, so no PostgreSQL install is needed.

- **Take one:** quit the world to the title screen, then run `create_backup.cmd`. Words after it name the
  backup: `create_backup before the nether trip`.
- **Restore one:** quit the world, stop the app (`docker compose stop api`, or close `dev.cmd`'s API
  window), run `restore_backup.cmd`, pick the number, type `RESTORE`. What is there now is backed up first.
- **Start over:** `python tools\backup.py wipe`.
- **List them:** `python tools\backup.py list`.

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
- **A published image.** `start.cmd` builds the app on the host's machine. Once the repo has a home, the
  image is published from there and `start.cmd` only downloads it.
- **The game talking to the app.** The plan is for the mod to send its data to the API, so the app never
  reads the instance's folder; only backups do.
