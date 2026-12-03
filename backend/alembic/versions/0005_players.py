"""The players the host has added, who may log in.

Revision ID: 0005
Revises: 0004
"""
from alembic import op
import sqlalchemy as sa

revision = "0005"
down_revision = "0004"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "player_account",
        sa.Column("key", sa.String(16), primary_key=True),
        sa.Column("username", sa.String(16), nullable=False),
        sa.Column("password_hash", sa.String(200), nullable=False),
        sa.Column("temporary_password", sa.String(20), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.execute("delete from login where role = 'player'")  # logins made by name alone, before players had passwords


def downgrade() -> None:
    op.drop_table("player_account")
