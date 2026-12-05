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
    # the host's machine, as cli.py start read it for the container (performance.py): the processor's threads,
    # the machine's memory, and the memory the game is given. 0 = not read
    machine_threads: int = 0
    machine_memory_gb: int = 0
    game_memory_gb: int = 0
    # where the paired world's own files may be found, to delete them with the world (worldfiles.py). In
    # the container cli.py start mounts the two and docker-compose.yml names them here; outside it (dev.py
    # run) the .env's own GAME_DIR and SERVER_DIR are read. Empty = not in reach
    saves_dir: str = ""  # a folder of the game's saves
    server_root: str = ""  # the dedicated server's folder
    game_dir: str = ""  # the instance's minecraft folder: its saves/ is used where saves_dir is empty; what JourneyMap and JEI keep for a world is beside saves/
    server_dir: str = ""  # the server's folder, where server_root is empty; empty too = server/ at the top of the repo

    @property
    def wiki_path(self) -> Path:
        return Path(self.wiki_dir) if self.wiki_dir else REPO / "wiki"

    @property
    def db_url(self) -> str:
        if self.database_url:
            return self.database_url
        return f"postgresql+psycopg://{DB_USER}:{self.postgres_password}@127.0.0.1:{self.db_port}/{DB_NAME}"


settings = Settings()
