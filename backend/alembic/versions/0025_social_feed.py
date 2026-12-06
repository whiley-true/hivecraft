"""The feed: posts, reactions, comments, and the players the host has stopped from posting.

Revision ID: 0025
Revises: 0024
"""
from alembic import op
import sqlalchemy as sa

revision = "0025"
down_revision = "0024"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "social_post",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
        sa.Column("world_id", sa.String(64), nullable=False),
        sa.Column("photo_id", sa.Integer(), nullable=True),
        sa.Column("player", sa.String(16), nullable=False),
        sa.Column("username", sa.String(16), nullable=False),
        sa.Column("team", sa.Integer(), nullable=True),
        sa.Column("day", sa.Integer(), nullable=True),
        sa.Column("time", sa.Integer(), nullable=True),
        sa.Column("posted_at", sa.DateTime(timezone=True), nullable=False),
        sa.Column("deleted_at", sa.DateTime(timezone=True), nullable=True),
    )
    op.create_index("ix_social_post_world_id", "social_post", ["world_id"])
    op.create_index("ix_social_post_photo_id", "social_post", ["photo_id"])
    op.create_index("ix_social_post_player", "social_post", ["player"])
    op.create_table(
        "social_reaction",
        sa.Column("post_id", sa.Integer(), primary_key=True),
        sa.Column("player", sa.String(16), primary_key=True),
        sa.Column("kind", sa.String(10), nullable=False),
    )
    op.create_table(
        "social_comment",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
        sa.Column("post_id", sa.Integer(), nullable=False),
        sa.Column("player", sa.String(16), nullable=False),
        sa.Column("username", sa.String(16), nullable=False),
        sa.Column("text", sa.String(200), nullable=False),
        sa.Column("day", sa.Integer(), nullable=True),
        sa.Column("time", sa.Integer(), nullable=True),
        sa.Column("at", sa.DateTime(timezone=True), nullable=False),
    )
    op.create_index("ix_social_comment_post_id", "social_comment", ["post_id"])
    op.create_table(
        "social_freeze",
        sa.Column("world_id", sa.String(64), primary_key=True),
        sa.Column("player", sa.String(16), primary_key=True),
        sa.Column("username", sa.String(16), nullable=False),
        sa.Column("until_day", sa.Integer(), nullable=False),
        sa.Column("set_at", sa.DateTime(timezone=True), nullable=False),
    )


def downgrade() -> None:
    op.drop_table("social_freeze")
    op.drop_index("ix_social_comment_post_id", table_name="social_comment")
    op.drop_table("social_comment")
    op.drop_table("social_reaction")
    op.drop_index("ix_social_post_player", table_name="social_post")
    op.drop_index("ix_social_post_photo_id", table_name="social_post")
    op.drop_index("ix_social_post_world_id", table_name="social_post")
    op.drop_table("social_post")
