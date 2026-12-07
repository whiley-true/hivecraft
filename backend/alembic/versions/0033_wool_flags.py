"""Flags in wool colours: every flag kept is brought to the sixteen colours of Minecraft's wool.

A flag sent since is kept that way (teamfiles.py, wool.py); the ones kept before are done here, each pixel
to the wool nearest it, under the id they had. One that cannot be read is left as it is. This cannot be
undone: the colours they had are gone.

Revision ID: 0033
Revises: 0032
"""
from alembic import op
import sqlalchemy as sa

from app.wool import is_woolen, woolen

revision = "0033"
down_revision = "0032"
branch_labels = None
depends_on = None


def upgrade() -> None:
    db = op.get_bind()
    for id_, data in db.execute(sa.text("SELECT id, data FROM team_file WHERE kind = 'flag'")).fetchall():
        try:
            if is_woolen(bytes(data)):
                continue
            made = woolen(bytes(data))
        except ValueError:
            continue
        db.execute(sa.text("UPDATE team_file SET data = :data WHERE id = :id").bindparams(sa.bindparam("data", type_=sa.LargeBinary), sa.bindparam("id")), {"data": made, "id": id_})


def downgrade() -> None:
    pass
