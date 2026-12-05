"""A name of the host's own choosing to log in with, beside their Minecraft name.

Revision ID: 0018
Revises: 0017
"""
from alembic import op
import sqlalchemy as sa

revision = "0018"
down_revision = "0017"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("host_account", sa.Column("login_name", sa.String(16), nullable=True))


def downgrade() -> None:
    op.drop_column("host_account", "login_name")
