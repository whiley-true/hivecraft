"""The world's time and counters, as the game last sent them with its heartbeat: kept with the link.

Revision ID: 0013
Revises: 0012
"""
from alembic import op
import sqlalchemy as sa

revision = "0013"
down_revision = "0012"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("game_link", sa.Column("clock", sa.Text(), nullable=True))


def downgrade() -> None:
    op.drop_column("game_link", "clock")
