"""A player's map is kept by world: the host may keep several worlds.

The tiles held before this are given to the world the app is paired with now (none, where it is paired
with no world: they are then in no world, and are sent again as the players' maps change).

Revision ID: 0020
Revises: 0019
"""
from alembic import op
import sqlalchemy as sa

revision = "0020"
down_revision = "0019"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("map_tile", sa.Column("world_id", sa.String(64), nullable=False, server_default=""))
    op.execute("UPDATE map_tile SET world_id = COALESCE((SELECT world_id FROM game_link WHERE id = 1), '')")
    op.alter_column("map_tile", "world_id", server_default=None)
    op.drop_constraint("map_tile_pkey", "map_tile", type_="primary")
    op.create_primary_key("map_tile_pkey", "map_tile", ["world_id", "player", "dimension", "x", "z"])


def downgrade() -> None:
    # tiles of more than one world cannot share the old key: only one world's are kept
    op.execute("DELETE FROM map_tile WHERE world_id <> COALESCE((SELECT world_id FROM game_link WHERE id = 1), '')")
    op.drop_constraint("map_tile_pkey", "map_tile", type_="primary")
    op.create_primary_key("map_tile_pkey", "map_tile", ["player", "dimension", "x", "z"])
    op.drop_column("map_tile", "world_id")
