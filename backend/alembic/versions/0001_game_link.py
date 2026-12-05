"""The link between the app and the world it is paired with.

Revision ID: 0001
Revises:
"""
from alembic import op
import sqlalchemy as sa

revision = "0001"
down_revision = None
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "game_link",
        sa.Column("id", sa.Integer(), primary_key=True),
        sa.Column("pairing_key", sa.String(32), nullable=False),
        sa.Column("world_id", sa.String(64), nullable=True),
        sa.Column("world_name", sa.String(200), nullable=True),
        sa.Column("paired_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("last_heard_at", sa.DateTime(timezone=True), nullable=True),
    )


def downgrade() -> None:
    op.drop_table("game_link")
