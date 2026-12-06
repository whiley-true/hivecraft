"""Text posts: a post of words alone, a title and a body.

Revision ID: 0026
Revises: 0025
"""
from alembic import op
import sqlalchemy as sa

revision = "0026"
down_revision = "0025"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("social_post", sa.Column("title", sa.String(80), nullable=True))
    op.add_column("social_post", sa.Column("body", sa.String(1000), nullable=True))


def downgrade() -> None:
    op.drop_column("social_post", "body")
    op.drop_column("social_post", "title")
