"""Reels: the photos each player has taken in the game.

Revision ID: 0024
Revises: 0023
"""
from alembic import op
import sqlalchemy as sa

revision = "0024"
down_revision = "0023"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "reel_photo",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
        sa.Column("world_id", sa.String(64), nullable=False),
        sa.Column("player", sa.String(16), nullable=False),
        sa.Column("username", sa.String(16), nullable=False),
        sa.Column("picture", sa.LargeBinary(), nullable=False),
        sa.Column("media_type", sa.String(20), nullable=False),
        sa.Column("caption", sa.String(100), nullable=False),
        sa.Column("filter", sa.String(20), nullable=False),
        sa.Column("selfie", sa.Boolean(), nullable=False),
        sa.Column("day", sa.Integer(), nullable=True),
        sa.Column("time", sa.Integer(), nullable=True),
        sa.Column("taken_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_reel_photo_world_id", "reel_photo", ["world_id"])
    op.create_index("ix_reel_photo_player", "reel_photo", ["player"])


def downgrade() -> None:
    op.drop_index("ix_reel_photo_player", table_name="reel_photo")
    op.drop_index("ix_reel_photo_world_id", table_name="reel_photo")
    op.drop_table("reel_photo")
