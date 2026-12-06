"""Experience earned (without a spawner's mobs), and the game's own time on events and score points.

Revision ID: 0022
Revises: 0021
"""
from alembic import op
import sqlalchemy as sa

revision = "0022"
down_revision = "0021"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("player_stat", sa.Column("xp_earned", sa.Integer(), nullable=False, server_default="0"))
    op.add_column("score_point", sa.Column("day", sa.Integer(), nullable=True))
    op.add_column("score_point", sa.Column("time", sa.Integer(), nullable=True))
    op.add_column("game_event", sa.Column("time", sa.Integer(), nullable=True))


def downgrade() -> None:
    op.drop_column("game_event", "time")
    op.drop_column("score_point", "time")
    op.drop_column("score_point", "day")
    op.drop_column("player_stat", "xp_earned")
