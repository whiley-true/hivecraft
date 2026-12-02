"""Writes the API's description to openapi.json at the top of the repo: python -m app.openapi (from
backend/). tests/test_openapi.py fails while the file is behind the routes, or a route has no description."""

import json

from .config import REPO
from .main import app

PATH = REPO / "openapi.json"


def text() -> str:
    return json.dumps(app.openapi(), indent=2) + "\n"


if __name__ == "__main__":
    PATH.write_text(text(), encoding="utf-8", newline="\n")
    print(f"Wrote {PATH}")
