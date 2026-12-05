"""The app's own settings: where it is reached from outside, and how long its links and logins last. The
host fills them in on the home page, under App config (the routes are in hostconfig.py). They are about the
app and not about a game: a game's settings are its setup (setup.py). One is about how a setup reaches a
game: whether a world restarts by itself when its setup is changed here (game.py tells the game with each
heartbeat). It is kept here and not in the setup, so that switching it never changes a setup.

Kept as one row of JSON, so a setting added later needs no migration: one that is not in the row has its
starting value.

The address is only used to write links the host sends to other people (a player's invite link). The app
does not serve itself under the prefix: that is for a proxy in front of it which takes the prefix off.
"""

import json
import re
from datetime import timedelta

from pydantic import BaseModel, Field, field_validator
from sqlalchemy import Text
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .db import Base

HOST_NAME = r"^[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?(:[0-9]{1,5})?$"


class AppConfigRow(Base):
    """The one row: the settings as JSON text."""

    __tablename__ = "app_config"

    id: Mapped[int] = mapped_column(primary_key=True)
    settings: Mapped[str] = mapped_column(Text)


class AppConfig(BaseModel):
    domain: str = Field(default="", max_length=260, description='The address people outside reach this app at, as in hive.example.com or 203.0.113.7:8200: a name or number, with a port if it is not the usual one. No http:// and no path. Empty = not set: links are written for the address the host\'s own browser is on.')
    https: bool = Field(default=True, description="Whether that address is reached over https. Off = http, for an address with no certificate.")
    url_prefix: str = Field(default="", max_length=100, description='The path this app sits under at that address, as in /hivecraft, where a proxy in front of it serves it from there. Empty = it is at the top.')
    game_address: str = Field(default="", max_length=260, description="The address players type into Minecraft to join the game, where it is not the app's own: a name or number, with no port (the port is the setup's). Empty = the same as the app's.")
    invite_days: int = Field(default=7, ge=0, le=90, description="How many days a player's invite link works for. 0 = it never runs out.")
    login_days: int = Field(default=30, ge=1, le=365, description="How many days a browser stays logged in.")
    restart_on_setup_change: bool = Field(default=False, description="Whether a world restarts by itself when the setup submitted here is no longer the one it runs. On: the game warns its players in chat, and half a minute later stops, takes the new setup and starts again (a dedicated server started from the HiveCraft menu; a world hosted from a PC leaves and reopens it), and its players join again. Off: the game is held until the host restarts the world by hand. Settings a running world is handed as they change (GET /api/game/settings) never need a restart.")
    support_link: str = Field(default="", max_length=300, description="Where players ask the host for help, as in a Discord invite: shown on the login and invite pages. An https:// or http:// address, or empty for none.")

    @field_validator("domain", "game_address")
    @classmethod
    def a_host(cls, value: str) -> str:
        value = value.strip().lower()
        if value and not re.match(HOST_NAME, value):
            raise ValueError("a name or number is needed, as in hive.example.com or 203.0.113.7:8200, with no http:// and no path")
        return value

    @field_validator("url_prefix")
    @classmethod
    def a_prefix(cls, value: str) -> str:
        value = value.strip().strip("/")
        if value and not re.match(r"^[A-Za-z0-9._~-]+(/[A-Za-z0-9._~-]+)*$", value):
            raise ValueError("a path is needed, as in /hivecraft")
        return f"/{value}" if value else ""

    @field_validator("support_link")
    @classmethod
    def a_link(cls, value: str) -> str:
        value = value.strip()
        if value and not re.match(r"^https?://[^\s<>\"']+$", value):
            raise ValueError("an address starting https:// or http:// is needed")
        return value

    @property
    def link_base(self) -> str:
        """Where the app is, for a link sent to someone else; empty while no address is set."""
        return f"{'https' if self.https else 'http'}://{self.domain}{self.url_prefix}" if self.domain else ""

    @property
    def invite_lasts(self) -> timedelta | None:
        return timedelta(days=self.invite_days) if self.invite_days else None

    @property
    def login_lasts(self) -> timedelta:
        return timedelta(days=self.login_days)


def config_of(db: Session) -> AppConfig:
    """The settings as they stand: the starting values where none were saved, or the row cannot be read."""
    try:
        row = db.get(AppConfigRow, 1)
        return AppConfig(**json.loads(row.settings)) if row else AppConfig()
    except (SQLAlchemyError, ValueError, TypeError):
        return AppConfig()


def save(db: Session, config: AppConfig) -> None:
    """Keeps the settings (not committed)."""
    row = db.get(AppConfigRow, 1)
    if row is None:
        row = AppConfigRow(id=1, settings="")
        db.add(row)
    row.settings = json.dumps(config.model_dump())
