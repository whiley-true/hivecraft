"""The HiveCraft v2 API. In the container it also serves the built frontend, so the app is one address."""

from pathlib import Path

from fastapi import FastAPI, HTTPException
from fastapi.responses import FileResponse
from sqlalchemy import text
from sqlalchemy.exc import SQLAlchemyError

from .auth import router as auth_router
from .claims import router as claims_router
from .config import settings
from .db import engine
from .events import router as events_router
from .game import router as game_router
from .hostconfig import router as config_router
from .livesettings import router as livesettings_router
from .location import router as location_router
from .maps import router as maps_router
from .performance import router as performance_router
from .players import router as players_router
from .presets import router as presets_router
from .record import router as record_router
from .scores import router as scores_router
from .setup import router as setup_router
from .social import router as social_router
from .teamfiles import router as teamfiles_router
from .teamlook import router as teamlook_router
from .teams import router as teams_router
from .waypoints import router as waypoints_router
from .wiki import router as wiki_router
from .worlds import router as worlds_router

app = FastAPI(title="HiveCraft v2")
app.include_router(auth_router)
app.include_router(config_router)
app.include_router(players_router)
app.include_router(game_router)
app.include_router(setup_router)
app.include_router(teamfiles_router)
app.include_router(teamlook_router)
app.include_router(teams_router)
app.include_router(livesettings_router)
app.include_router(location_router)
app.include_router(maps_router)
app.include_router(claims_router)
app.include_router(waypoints_router)
app.include_router(scores_router)
app.include_router(events_router)
app.include_router(social_router)
app.include_router(record_router)
app.include_router(performance_router)
app.include_router(presets_router)
app.include_router(wiki_router)
app.include_router(worlds_router)


@app.get("/api/health", summary="Whether the app and its database are up")
def health() -> dict[str, str]:
    """Whether the app is up and can reach its database: "status" is always "ok", "database" is "ok" or
    "unavailable". Anyone may ask. It no longer decides whether the game runs: that is the heartbeat's
    (POST /api/game/heartbeat)."""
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
        """A built file when the path names one, else index.html: the frontend does its own routing.

        index.html is asked for afresh every time (no-cache): it names the built files, whose names change
        with every build, so a browser that kept an old copy would go on showing the old pages after an
        update. The built files themselves never change under one name, so they may be kept."""
        if path.startswith("api/"):
            raise HTTPException(status_code=404)
        target = (STATIC / path).resolve()
        if target.is_file() and STATIC in target.parents and target.name != "index.html":
            kept = "public, max-age=31536000, immutable" if "assets" in target.relative_to(STATIC).parts else "no-cache"
            return FileResponse(target, headers={"Cache-Control": kept})
        return FileResponse(STATIC / "index.html", headers={"Cache-Control": "no-cache"})
