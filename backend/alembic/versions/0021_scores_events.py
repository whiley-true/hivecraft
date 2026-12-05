"""Scores and events: what each player has done, each team's score over time, the timeline, and declarations.

Revision ID: 0021
Revises: 0020
"""
from alembic import op
import sqlalchemy as sa

revision = "0021"
down_revision = "0020"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "player_stat",
        sa.Column("world_id", sa.String(64), primary_key=True),
        sa.Column("player_id", sa.String(36), primary_key=True),
        sa.Column("name", sa.String(40), nullable=False),
        sa.Column("xp", sa.Integer(), nullable=False),
        sa.Column("mob_kills", sa.Integer(), nullable=False),
        sa.Column("player_kills", sa.Integer(), nullable=False),
        sa.Column("deaths", sa.Integer(), nullable=False),
        sa.Column("life_ticks", sa.Integer(), nullable=False),
        sa.Column("best_life_ticks", sa.Integer(), nullable=False),
        sa.Column("heard_at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_table(
        "score_point",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
        sa.Column("world_id", sa.String(64), nullable=False),
        sa.Column("team", sa.Integer(), nullable=False),
        sa.Column("at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("score", sa.Integer(), nullable=False),
        sa.Column("experience", sa.Integer(), nullable=False),
        sa.Column("hive", sa.Integer(), nullable=False),
        sa.Column("combat", sa.Integer(), nullable=False),
        sa.Column("xp", sa.Integer(), nullable=False),
        sa.Column("mob_kills", sa.Integer(), nullable=False),
        sa.Column("player_kills", sa.Integer(), nullable=False),
        sa.Column("deaths", sa.Integer(), nullable=False),
    )
    op.create_index("ix_score_point_world_id", "score_point", ["world_id"])
    op.create_table(
        "game_event",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
        sa.Column("world_id", sa.String(64), nullable=False),
        sa.Column("key", sa.String(100), nullable=True),
        sa.Column("kind", sa.String(20), nullable=False),
        sa.Column("text", sa.String(400), nullable=False),
        sa.Column("team", sa.Integer(), nullable=True),
        sa.Column("player", sa.String(40), nullable=True),
        sa.Column("day", sa.Integer(), nullable=True),
        sa.Column("at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_game_event_world_id", "game_event", ["world_id"])
    op.create_index("ix_game_event_key", "game_event", ["key"])
    op.create_table(
        "declaration",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
        sa.Column("world_id", sa.String(64), nullable=False),
        sa.Column("team", sa.Integer(), nullable=False),
        sa.Column("text", sa.String(200), nullable=False),
        sa.Column("proposed_by", sa.String(16), nullable=False),
        sa.Column("proposed_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("status", sa.String(10), nullable=False),
        sa.Column("settled_at", sa.DateTime(timezone=True), nullable=True),
    )
    op.create_index("ix_declaration_world_id", "declaration", ["world_id"])
    op.create_table(
        "declaration_vote",
        sa.Column("declaration_id", sa.Integer(), sa.ForeignKey("declaration.id", ondelete="CASCADE"), primary_key=True),
        sa.Column("player", sa.String(16), primary_key=True),
        sa.Column("yes", sa.Boolean(), nullable=False),
    )


def downgrade() -> None:
    op.drop_table("declaration_vote")
    op.drop_index("ix_declaration_world_id", table_name="declaration")
    op.drop_table("declaration")
    op.drop_index("ix_game_event_key", table_name="game_event")
    op.drop_index("ix_game_event_world_id", table_name="game_event")
    op.drop_table("game_event")
    op.drop_index("ix_score_point_world_id", table_name="score_point")
    op.drop_table("score_point")
    op.drop_table("player_stat")
