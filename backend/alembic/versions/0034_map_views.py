"""A waypoint's icon and category; categories; what each player has chosen to see on the map; the world's waystones.

Revision ID: 0034
Revises: 0033
"""
from alembic import op
import sqlalchemy as sa

revision = "0034"
down_revision = "0033"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("waypoint", sa.Column("icon", sa.String(12), nullable=False, server_default="pin"))
    op.add_column("waypoint", sa.Column("category", sa.Integer(), nullable=True))
    op.create_table(
        "waypoint_category",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
        sa.Column("world_id", sa.String(64), nullable=False),
        sa.Column("scope", sa.String(10), nullable=False),
        sa.Column("owner", sa.String(16), nullable=False),
        sa.Column("team", sa.Integer(), nullable=True),
        sa.Column("name", sa.String(24), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_waypoint_category_world_id", "waypoint_category", ["world_id"])
    op.create_table(
        "map_view",
        sa.Column("world_id", sa.String(64), primary_key=True),
        sa.Column("player", sa.String(16), primary_key=True),
        sa.Column("chosen", sa.Text(), nullable=False),
    )
    op.create_table(
        "waystone_list",
        sa.Column("world_id", sa.String(64), primary_key=True),
        sa.Column("told", sa.Text(), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False),
    )


def downgrade() -> None:
    op.drop_table("waystone_list")
    op.drop_table("map_view")
    op.drop_index("ix_waypoint_category_world_id", table_name="waypoint_category")
    op.drop_table("waypoint_category")
    op.drop_column("waypoint", "category")
    op.drop_column("waypoint", "icon")
