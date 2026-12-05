"""The host can freeze the paired world's game from the app, and unfreeze it: kept with the link.

Revision ID: 0012
Revises: 0011
"""
from alembic import op
import sqlalchemy as sa

revision = "0012"
down_revision = "0011"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("game_link", sa.Column("frozen", sa.Boolean(), nullable=True))


def downgrade() -> None:
    op.drop_column("game_link", "frozen")
