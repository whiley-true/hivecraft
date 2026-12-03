"""A setup is a draft until it is submitted, and setups can be kept as presets.

Revision ID: 0006
Revises: 0005
"""
from alembic import op
import sqlalchemy as sa

revision = "0006"
down_revision = "0005"
branch_labels = None
depends_on = None

PAGES = '["performance", "teams", "world", "rules", "network"]'


def upgrade() -> None:
    op.add_column("game_setup", sa.Column("approved", sa.Text(), nullable=True))
    op.add_column("game_setup", sa.Column("submitted", sa.Text(), nullable=True))
    op.add_column("game_setup", sa.Column("submitted_at", sa.DateTime(timezone=True), nullable=True))
    # a setup saved before there were drafts was what a game was given: it stays so
    op.execute(sa.text("update game_setup set submitted = choices, submitted_at = saved_at, approved = :pages").bindparams(pages=PAGES))
    op.create_table(
        "setup_preset",
        sa.Column("id", sa.Integer(), primary_key=True, autoincrement=True),
        sa.Column("name", sa.String(60), nullable=False, unique=True),
        sa.Column("choices", sa.Text(), nullable=False),
        sa.Column("saved_at", sa.DateTime(timezone=True), nullable=False),
    )


def downgrade() -> None:
    op.drop_table("setup_preset")
    op.drop_column("game_setup", "submitted_at")
    op.drop_column("game_setup", "submitted")
    op.drop_column("game_setup", "approved")
