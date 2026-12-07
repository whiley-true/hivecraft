"""No advancements: the firsts that were advancements are taken out of the record. A first jetpack flight stays.

The game has had no advancements since mod 2.73.0, and the app keeps none an older mod tells. This cannot
be undone: what the rows said is gone.

Revision ID: 0031
Revises: 0030
"""
from alembic import op
import sqlalchemy as sa

revision = "0031"
down_revision = "0030"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.execute(sa.text("DELETE FROM record_moment WHERE kind = 'first' AND key NOT LIKE :kept").bindparams(kept="first:%:jetpack"))


def downgrade() -> None:
    pass
