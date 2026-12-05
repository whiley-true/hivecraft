"""Each player's own map: the tiles of their JourneyMap, as the game hands them over.

Revision ID: 0011
Revises: 0010
"""
from alembic import op
import sqlalchemy as sa

revision = "0011"
down_revision = "0010"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "map_tile",
        sa.Column("player", sa.String(16), primary_key=True),
        sa.Column("dimension", sa.String(40), primary_key=True),
        sa.Column("x", sa.Integer(), primary_key=True),
        sa.Column("z", sa.Integer(), primary_key=True),
        sa.Column("username", sa.String(16), nullable=False),
        sa.Column("png", sa.LargeBinary(), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
    )


def downgrade() -> None:
    op.drop_table("map_tile")
