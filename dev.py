"""Commands for working on HiveCraft itself. Running and hosting it is cli.py.

    python dev.py run        the database in Docker, the API (8200) and frontend (5200) outside it, reloading
    python dev.py test       the backend's tests; words after it go to pytest
    python dev.py openapi    rewrite openapi.json from the routes

Needs click, which is in requirements.txt (the .venv that run_cli makes has it). The backend's own packages go
into backend/.venv, which the first command here makes.
"""

from __future__ import annotations

import shutil
import subprocess
import sys
import time
import webbrowser
from pathlib import Path

REPO = Path(__file__).resolve().parent
sys.path.insert(0, str(REPO / "tools"))

try:
    import click
except ImportError:
    sys.exit("dev.py needs click:  python -m pip install -r requirements.txt")

from backup import Problem  # noqa: E402  (tools/backup.py)
from common import WINDOWS, ensure_env, require_docker, run  # noqa: E402  (tools/common.py)

API_PORT = 8200  # the Docker copy of the app serves on APP_PORT, 8200 unless changed
WEB_PORT = 5200
BACKEND, FRONTEND = REPO / "backend", REPO / "frontend"


def backend_python() -> Path:
    """backend/.venv's Python, with the backend's packages; made and filled on first use."""
    python = BACKEND / ".venv" / ("Scripts/python.exe" if WINDOWS else "bin/python")
    if not python.is_file():
        click.echo("Setting up backend/.venv ...")
        if run(sys.executable, "-m", "venv", str(BACKEND / ".venv")) != 0:
            raise Problem("Could not create backend/.venv.")
    if run(str(python), "-c", "import fastapi, alembic, pytest", quiet=True) != 0:
        if run(str(python), "-m", "pip", "install", "-q", "-r", "requirements-dev.txt", cwd=BACKEND) != 0:
            raise Problem("Installing the backend's packages failed; the lines above say why.")
    return python


@click.group(context_settings={"help_option_names": ["-h", "--help"]})
def dev() -> None:
    """Work on HiveCraft: run it reloading, test it, rewrite openapi.json."""


@dev.command("run")
def run_command() -> None:
    """The database in Docker; the API and the frontend outside it, each reloading when its code changes.

    Windows: each in its own window, close a window to stop that half. Elsewhere: both here, Ctrl+C stops both.
    """
    require_docker()
    ensure_env()
    run("docker", "compose", "stop", "api", quiet=True)  # the app's container would hold port 8200
    if run("docker", "compose", "up", "-d", "--wait", "db") != 0:
        raise Problem("The database did not start; the lines above say why.")

    python = backend_python()
    npm = shutil.which("npm")
    if not npm:
        raise Problem("npm was not found. Install Node 22.")
    if not (FRONTEND / "node_modules").is_dir():
        click.echo("Installing the frontend's packages ...")
        if run(npm, "install", cwd=FRONTEND) != 0:
            raise Problem("npm install failed; the lines above say why.")

    api = [str(python), "-m", "uvicorn", "app.main:app", "--reload", "--port", str(API_PORT)]
    url = f"http://localhost:{WEB_PORT}"
    if WINDOWS:
        migrate_then_api = f'title HiveCraft API ({API_PORT}) && "{python}" -m alembic upgrade head && {subprocess.list2cmdline(api)}'
        new_window = subprocess.CREATE_NEW_CONSOLE
        subprocess.Popen(f"cmd /k {migrate_then_api}", cwd=BACKEND, creationflags=new_window)
        subprocess.Popen(f"cmd /k title HiveCraft web ({WEB_PORT}) && npm run dev", cwd=FRONTEND, creationflags=new_window)
        time.sleep(5)
        webbrowser.open(url)
        click.echo(f"HiveCraft (dev) is at {url}. Close the API's or the frontend's window to stop that half.")
        return

    if run(str(python), "-m", "alembic", "upgrade", "head", cwd=BACKEND) != 0:
        raise Problem("The migrations failed; the lines above say why.")
    children = [subprocess.Popen(api, cwd=BACKEND), subprocess.Popen([npm, "run", "dev"], cwd=FRONTEND)]
    click.echo(f"\nHiveCraft (dev) is at {url} - Ctrl+C stops it")
    try:
        while all(child.poll() is None for child in children):
            time.sleep(0.5)
    except KeyboardInterrupt:
        click.echo()
    finally:
        for child in children:
            if child.poll() is None:
                child.terminate()
        for child in children:
            child.wait()


@dev.command("test", context_settings={"ignore_unknown_options": True})
@click.argument("pytest_args", nargs=-1, type=click.UNPROCESSED)
def test_command(pytest_args: tuple[str, ...]) -> None:
    """Run the backend's tests. Words after it go to pytest."""
    if run(str(backend_python()), "-m", "pytest", *pytest_args, cwd=BACKEND) != 0:
        raise Problem("The tests failed.")


@dev.command("openapi")
def openapi_command() -> None:
    """Rewrite openapi.json at the top of the repo from the routes."""
    if run(str(backend_python()), "-m", "app.openapi", cwd=BACKEND) != 0:
        raise Problem("openapi.json was not written; the lines above say why.")


if __name__ == "__main__":
    from cli import main  # the same ending for every command: a Problem is one red line

    sys.exit(main(dev))
