"""Each team's hive and team chest, as the game last sent them with its heartbeat: kept with the link.

Revision ID: 0014
Revises: 0013
"""
from alembic import op
import sqlalchemy as sa

revision = "0014"
down_revision = "0013"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("game_link", sa.Column("holdings", sa.Text(), nullable=True))


def downgrade() -> None:
    op.drop_column("game_link", "holdings")
