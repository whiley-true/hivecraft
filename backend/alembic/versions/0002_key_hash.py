"""The pairing key is kept as a hash, and an app may have none yet.

A key made before this still pairs: its hash is what is kept. It can no longer be shown, only replaced.

Revision ID: 0002
Revises: 0001
"""
import hashlib

from alembic import op
import sqlalchemy as sa

revision = "0002"
down_revision = "0001"
branch_labels = None
depends_on = None


def hashed(key: str) -> str:
    """As app.game.hashed: the key in capitals without its dashes, through SHA-256."""
    plain = "".join(letter for letter in key.upper() if letter.isalnum())
    return hashlib.sha256(plain.encode()).hexdigest()


def upgrade() -> None:
    op.add_column("game_link", sa.Column("key_hash", sa.String(64), nullable=True))
    db = op.get_bind()
    for row in db.execute(sa.text("SELECT id, pairing_key FROM game_link")):
        db.execute(sa.text("UPDATE game_link SET key_hash = :hash WHERE id = :id"), {"hash": hashed(row.pairing_key), "id": row.id})
    op.drop_column("game_link", "pairing_key")


def downgrade() -> None:
    """The keys cannot be had back from their hashes: the link is emptied, and the app makes a new key."""
    op.execute("DELETE FROM game_link")
    op.add_column("game_link", sa.Column("pairing_key", sa.String(32), nullable=False))
    op.drop_column("game_link", "key_hash")
