"""The game tells the app its teams and who is on which, with each heartbeat: the roster is kept with the link.

Revision ID: 0008
Revises: 0007
"""
from alembic import op
import sqlalchemy as sa

revision = "0008"
down_revision = "0007"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("game_link", sa.Column("roster", sa.Text(), nullable=True))


def downgrade() -> None:
    op.drop_column("game_link", "roster")
