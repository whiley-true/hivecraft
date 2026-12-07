"""Each team's claimed chunks, as the game last sent them.

Revision ID: 0027
Revises: 0026
"""
from alembic import op
import sqlalchemy as sa

revision = "0027"
down_revision = "0026"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("game_link", sa.Column("claims", sa.Text(), nullable=True))


def downgrade() -> None:
    op.drop_column("game_link", "claims")
