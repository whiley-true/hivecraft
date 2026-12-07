"""A tile is of a kind: the day map, or the topography map of the same place.

The tiles held before this are all of the day map.

Revision ID: 0028
Revises: 0027
"""
from alembic import op
import sqlalchemy as sa

revision = "0028"
down_revision = "0027"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("map_tile", sa.Column("kind", sa.String(8), nullable=False, server_default="day"))
    op.alter_column("map_tile", "kind", server_default=None)
    op.drop_constraint("map_tile_pkey", "map_tile", type_="primary")
    op.create_primary_key("map_tile_pkey", "map_tile", ["world_id", "player", "dimension", "kind", "x", "z"])
    op.add_column("team_map_tile", sa.Column("kind", sa.String(8), nullable=False, server_default="day"))
    op.alter_column("team_map_tile", "kind", server_default=None)
    op.drop_constraint("team_map_tile_pkey", "team_map_tile", type_="primary")
    op.create_primary_key("team_map_tile_pkey", "team_map_tile", ["world_id", "team", "player", "dimension", "kind", "x", "z"])


def downgrade() -> None:
    # only the day map fits the old key
    op.execute("DELETE FROM team_map_tile WHERE kind <> 'day'")
    op.drop_constraint("team_map_tile_pkey", "team_map_tile", type_="primary")
    op.create_primary_key("team_map_tile_pkey", "team_map_tile", ["world_id", "team", "player", "dimension", "x", "z"])
    op.drop_column("team_map_tile", "kind")
    op.execute("DELETE FROM map_tile WHERE kind <> 'day'")
    op.drop_constraint("map_tile_pkey", "map_tile", type_="primary")
    op.create_primary_key("map_tile_pkey", "map_tile", ["world_id", "player", "dimension", "x", "z"])
    op.drop_column("map_tile", "kind")
