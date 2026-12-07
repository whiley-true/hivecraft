"""A death on the timeline says who killed, where a player did: game_event.killer and killer_team.

The timeline tells a death to each team as that team may know it (events.seen): who died to their own
team, who killed to the killer's. A death kept before this has no killer, and is told as any other death.

Revision ID: 0032
Revises: 0031
"""
from alembic import op
import sqlalchemy as sa

revision = "0032"
down_revision = "0031"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("game_event", sa.Column("killer", sa.String(40), nullable=True))
    op.add_column("game_event", sa.Column("killer_team", sa.Integer(), nullable=True))


def downgrade() -> None:
    op.drop_column("game_event", "killer_team")
    op.drop_column("game_event", "killer")
