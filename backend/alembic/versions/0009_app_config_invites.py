"""The app's own settings (one row of JSON); and a player is invited by a link, where they choose their
password, in place of a temporary password the host could read. A player still on a temporary password is
given an invite link in its place. A player may say they mean to watch the game as a spectator. The game
says which setup it runs with each heartbeat, and the link keeps whether that is the one submitted.

Revision ID: 0009
Revises: 0008
"""
import secrets
from datetime import datetime, timezone

from alembic import op
import sqlalchemy as sa

revision = "0009"
down_revision = "0008"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table("app_config", sa.Column("id", sa.Integer(), primary_key=True), sa.Column("settings", sa.Text(), nullable=False))
    op.add_column("player_account", sa.Column("invite_token", sa.String(64), nullable=True))
    op.add_column("player_account", sa.Column("invite_at", sa.DateTime(timezone=True), nullable=True))
    op.add_column("player_account", sa.Column("spectator", sa.Boolean(), nullable=False, server_default=sa.false()))
    op.create_unique_constraint("uq_player_account_invite_token", "player_account", ["invite_token"])
    players = sa.table("player_account", sa.column("key", sa.String), sa.column("temporary_password", sa.String),
                       sa.column("password_hash", sa.String), sa.column("invite_token", sa.String), sa.column("invite_at", sa.DateTime(timezone=True)))
    connection = op.get_bind()
    for (key,) in connection.execute(sa.select(players.c.key).where(players.c.temporary_password.isnot(None))).fetchall():
        connection.execute(players.update().where(players.c.key == key).values(
            invite_token=secrets.token_urlsafe(24), invite_at=datetime.now(timezone.utc), password_hash=""))
    op.drop_column("player_account", "temporary_password")
    op.add_column("game_link", sa.Column("setup_stamp", sa.String(64), nullable=True))
    op.add_column("game_link", sa.Column("setup_current", sa.Boolean(), nullable=True))


def downgrade() -> None:
    op.drop_column("game_link", "setup_current")
    op.drop_column("game_link", "setup_stamp")
    # an invited player is left with no password and no way in: the host resets them after going back
    op.add_column("player_account", sa.Column("temporary_password", sa.String(20), nullable=True))
    op.drop_constraint("uq_player_account_invite_token", "player_account", type_="unique")
    op.drop_column("player_account", "spectator")
    op.drop_column("player_account", "invite_at")
    op.drop_column("player_account", "invite_token")
    op.drop_table("app_config")
