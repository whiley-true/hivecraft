"""What cli.py and dev.py share: the repo's paths, .env, the version, and running a program."""

from __future__ import annotations

import os
import re
import shutil
import subprocess
from pathlib import Path

from backup import Problem, read_env_file

REPO = Path(__file__).resolve().parent.parent
ENV = REPO / ".env"
WINDOWS = os.name == "nt"


# ---------------------------------------------------------------- the version


def version() -> str:
    """HiveCraft's version is the mod's: mod_version in mod/gradle.properties."""
    try:
        text = (REPO / "mod" / "gradle.properties").read_text(encoding="utf-8")
    except OSError:
        return "unknown"
    found = re.search(r"^mod_version\s*=\s*(\S+)", text, re.M)
    return found.group(1) if found else "unknown"


def latest_version() -> str:
    """The newest version there is. A stub: nothing publishes one yet, so the one here is always the latest.
    Once releases have a home, ask it here (and answer version() when it cannot be reached)."""
    return version()


# ---------------------------------------------------------------- .env


def ensure_env() -> None:
    if not ENV.is_file():
        shutil.copyfile(REPO / ".env.example", ENV)


def env_value(key: str, default: str = "") -> str:
    return os.environ.get(key) or read_env_file(ENV).get(key) or default


def set_env_value(key: str, value: str, comment: str) -> None:
    """Set KEY=value in .env, in place when the key is there and at the end (under the comment) when not."""
    ensure_env()
    lines = ENV.read_text(encoding="utf-8").splitlines()
    for index, line in enumerate(lines):
        name, sep, _ = line.partition("=")
        if sep and not line.lstrip().startswith("#") and name.strip().upper() == key:
            lines[index] = f"{key}={value}"
            break
    else:
        if lines and lines[-1].strip():
            lines.append("")
        lines += [f"# {comment}", f"{key}={value}"]
    ENV.write_text("\n".join(lines) + "\n", encoding="utf-8")


# ---------------------------------------------------------------- docker


def run(*command: str, cwd: Path = REPO, quiet: bool = False) -> int:
    try:
        return subprocess.run(command, cwd=cwd, capture_output=quiet).returncode
    except OSError as exc:
        raise Problem(f"{command[0]} was not found. Is it installed and on the PATH?") from exc


def require_docker() -> None:
    try:
        ok = run("docker", "info", quiet=True) == 0
    except Problem:
        ok = False
    if not ok:
        raise Problem(
            "Docker is not running. Start Docker Desktop, wait until it says it is running, then try again."
            if WINDOWS
            else "Docker is not running (or this user may not use it). Start it, then try again."
        )
