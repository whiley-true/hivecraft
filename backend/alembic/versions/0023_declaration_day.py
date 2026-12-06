"""The day of the world a declaration was put up on: a team may make only so many in one.

Revision ID: 0023
Revises: 0022
"""
from alembic import op
import sqlalchemy as sa

revision = "0023"
down_revision = "0022"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("declaration", sa.Column("day", sa.Integer(), nullable=True))


def downgrade() -> None:
    op.drop_column("declaration", "day")
