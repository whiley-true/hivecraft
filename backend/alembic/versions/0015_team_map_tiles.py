"""A team's own map: a copy of each tile its players have brought it, kept when a player leaves.

Revision ID: 0015
Revises: 0014
"""
from alembic import op
import sqlalchemy as sa

revision = "0015"
down_revision = "0014"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "team_map_tile",
        sa.Column("world_id", sa.String(64), primary_key=True),
        sa.Column("team", sa.Integer(), primary_key=True),
        sa.Column("player", sa.String(16), primary_key=True),
        sa.Column("dimension", sa.String(40), primary_key=True),
        sa.Column("x", sa.Integer(), primary_key=True),
        sa.Column("z", sa.Integer(), primary_key=True),
        sa.Column("username", sa.String(16), nullable=False),
        sa.Column("png", sa.LargeBinary(), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
    )


def downgrade() -> None:
    op.drop_table("team_map_tile")
