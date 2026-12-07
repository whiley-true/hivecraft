"""The record's moments (deaths in detail, returns, near misses, firsts), the biome of a position, and who a photo shows.

Revision ID: 0030
Revises: 0029
"""
from alembic import op
import sqlalchemy as sa

revision = "0030"
down_revision = "0029"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table("record_moment",
                    sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
                    sa.Column("world_id", sa.String(64), nullable=False),
                    sa.Column("key", sa.String(120), nullable=False),
                    sa.Column("kind", sa.String(20), nullable=False),
                    sa.Column("player", sa.String(40), nullable=False),
                    sa.Column("team", sa.Integer(), nullable=True),
                    sa.Column("text", sa.String(300), nullable=False),
                    sa.Column("data", sa.Text(), nullable=True),
                    sa.Column("dimension", sa.String(80), nullable=True),
                    sa.Column("x", sa.Integer(), nullable=True),
                    sa.Column("y", sa.Integer(), nullable=True),
                    sa.Column("z", sa.Integer(), nullable=True),
                    sa.Column("day", sa.Integer(), nullable=True),
                    sa.Column("time", sa.Integer(), nullable=True),
                    sa.Column("at", sa.DateTime(timezone=True), nullable=False))
    op.create_index("ix_record_moment_world_id", "record_moment", ["world_id"])
    op.create_index("ix_record_moment_key", "record_moment", ["key"])
    op.add_column("position_sample", sa.Column("biome", sa.String(100), nullable=True))
    op.add_column("reel_photo", sa.Column("in_frame", sa.String(400), nullable=True))


def downgrade() -> None:
    op.drop_column("reel_photo", "in_frame")
    op.drop_column("position_sample", "biome")
    op.drop_table("record_moment")
