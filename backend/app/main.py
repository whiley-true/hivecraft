"""The HiveCraft v2 API. In the container it also serves the built frontend, so the app is one address."""

from pathlib import Path

from fastapi import FastAPI, HTTPException
from fastapi.responses import FileResponse
from sqlalchemy import text
from sqlalchemy.exc import SQLAlchemyError

from .config import settings
from .db import engine
from .wiki import router as wiki_router

app = FastAPI(title="HiveCraft v2")
app.include_router(wiki_router)


@app.get("/api/health")
def health() -> dict[str, str]:
    """Whether the app is up and can reach its database. The game asks this every few seconds: it runs only
    while a team's API answers with both "status" and "database" as "ok", and freezes otherwise."""
    try:
        with engine.connect() as conn:
            conn.execute(text("select 1"))
        database = "ok"
    except SQLAlchemyError:
        database = "unavailable"
    return {"status": "ok", "database": database}


STATIC = Path(settings.static_dir).resolve() if settings.static_dir else None

if STATIC and (STATIC / "index.html").is_file():

    @app.get("/{path:path}", include_in_schema=False)
    def frontend(path: str) -> FileResponse:
        """A built file when the path names one, else index.html: the frontend does its own routing."""
        if path.startswith("api/"):
            raise HTTPException(status_code=404)
        target = (STATIC / path).resolve()
        if target.is_file() and STATIC in target.parents:
            return FileResponse(target)
        return FileResponse(STATIC / "index.html")
