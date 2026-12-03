"""Settings, from the environment and then from .env at the top of the repo (dev only: the container has
no .env and is given DATABASE_URL and STATIC_DIR by docker-compose.yml and the Dockerfile)."""

from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

REPO = Path(__file__).resolve().parent.parent.parent

DB_USER = "hive"
DB_NAME = "hivecraft_v2"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=REPO / ".env", extra="ignore")

    database_url: str = ""  # set in the container; empty = the compose database on this machine
    postgres_password: str = "hivecraft"
    db_port: int = 5433
    static_dir: str = ""  # the built frontend; empty = the API alone (dev: Vite serves the frontend)
    wiki_dir: str = ""  # the wiki's Markdown files; empty = wiki/ at the top of the repo
    # the Minecraft names found on the host's machine, separated by commas, offered when the host's login is
    # first made. cli.py start fills it in for the container; empty = the app looks in Prism Launcher itself
    host_names: str = ""

    @property
    def wiki_path(self) -> Path:
        return Path(self.wiki_dir) if self.wiki_dir else REPO / "wiki"

    @property
    def db_url(self) -> str:
        if self.database_url:
            return self.database_url
        return f"postgresql+psycopg://{DB_USER}:{self.postgres_password}@127.0.0.1:{self.db_port}/{DB_NAME}"


settings = Settings()
