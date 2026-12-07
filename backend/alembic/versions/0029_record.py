"""The game's record: positions, stat snapshots, kills, the teams' maps by day, and where events and photos were.

The teams' day maps as they stand now are copied in as what was there before the record began (day null).

Revision ID: 0029
Revises: 0028
"""
from alembic import op
import sqlalchemy as sa

revision = "0029"
down_revision = "0028"
branch_labels = None
depends_on = None


def place() -> list[sa.Column]:
    return [sa.Column("dimension", sa.String(80), nullable=False), sa.Column("x", sa.Integer(), nullable=False),
            sa.Column("y", sa.Integer(), nullable=False), sa.Column("z", sa.Integer(), nullable=False)]


def moment() -> list[sa.Column]:
    return [sa.Column("day", sa.Integer(), nullable=True), sa.Column("time", sa.Integer(), nullable=True),
            sa.Column("at", sa.DateTime(timezone=True), nullable=False)]


def upgrade() -> None:
    op.create_table("record_state",
                    sa.Column("world_id", sa.String(64), primary_key=True),
                    sa.Column("views", sa.Integer(), nullable=False, server_default="0"),
                    sa.Column("opened_at", sa.DateTime(timezone=True), nullable=True),
                    sa.Column("ended_at", sa.DateTime(timezone=True), nullable=True))
    op.create_table("position_sample",
                    sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
                    sa.Column("world_id", sa.String(64), nullable=False),
                    sa.Column("player", sa.String(40), nullable=False),
                    sa.Column("team", sa.Integer(), nullable=True),
                    *place(), *moment())
    op.create_index("ix_position_sample_world_id", "position_sample", ["world_id"])
    op.create_index("ix_position_sample_at", "position_sample", ["at"])
    op.create_table("stat_snapshot",
                    sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
                    sa.Column("world_id", sa.String(64), nullable=False),
                    sa.Column("player_id", sa.String(36), nullable=False),
                    sa.Column("player", sa.String(40), nullable=False),
                    sa.Column("team", sa.Integer(), nullable=True),
                    *moment(),
                    *(sa.Column(name, sa.Integer(), nullable=False) for name in ("xp", "xp_earned", "mob_kills", "player_kills", "deaths", "life_ticks")),
                    sa.Column("more", sa.Text(), nullable=True))
    op.create_index("ix_stat_snapshot_world_id", "stat_snapshot", ["world_id"])
    op.create_index("ix_stat_snapshot_at", "stat_snapshot", ["at"])
    op.create_table("kill_record",
                    sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
                    sa.Column("world_id", sa.String(64), nullable=False),
                    sa.Column("key", sa.String(40), nullable=False),
                    sa.Column("player", sa.String(40), nullable=False),
                    sa.Column("team", sa.Integer(), nullable=True),
                    sa.Column("victim", sa.String(100), nullable=False),
                    sa.Column("victim_player", sa.String(40), nullable=True),
                    *place(), *moment())
    op.create_index("ix_kill_record_world_id", "kill_record", ["world_id"])
    op.create_index("ix_kill_record_key", "kill_record", ["key"])
    op.create_table("map_history",
                    sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
                    sa.Column("world_id", sa.String(64), nullable=False),
                    sa.Column("team", sa.Integer(), nullable=False),
                    sa.Column("player", sa.String(16), nullable=False),
                    sa.Column("username", sa.String(16), nullable=False),
                    sa.Column("dimension", sa.String(40), nullable=False),
                    sa.Column("x", sa.Integer(), nullable=False),
                    sa.Column("z", sa.Integer(), nullable=False),
                    sa.Column("day", sa.Integer(), nullable=True),
                    sa.Column("png", sa.LargeBinary(), nullable=False),
                    sa.Column("at", sa.DateTime(timezone=True), nullable=False))
    op.create_index("ix_map_history_world_id", "map_history", ["world_id"])
    op.execute("INSERT INTO map_history (world_id, team, player, username, dimension, x, z, day, png, at) "
               "SELECT world_id, team, player, username, dimension, x, z, NULL, png, updated_at FROM team_map_tile WHERE kind = 'day'")
    for table in ("game_event", "reel_photo"):
        op.add_column(table, sa.Column("dimension", sa.String(80), nullable=True))
        for axis in ("x", "y", "z"):
            op.add_column(table, sa.Column(axis, sa.Integer(), nullable=True))
    op.add_column("player_stat", sa.Column("more", sa.Text(), nullable=True))


def downgrade() -> None:
    op.drop_column("player_stat", "more")
    for table in ("game_event", "reel_photo"):
        for column in ("dimension", "x", "y", "z"):
            op.drop_column(table, column)
    for table in ("map_history", "kill_record", "stat_snapshot", "position_sample", "record_state"):
        op.drop_table(table)
