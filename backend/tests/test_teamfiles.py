import struct
import zlib

from app import wool
from test_game import client, key  # noqa: F401  (client is the fixture: it is logged in as the host)

RED, WHITE, BLACK = (0xA1, 0x27, 0x22, 255), (0xE9, 0xEC, 0xEC, 255), (0x14, 0x15, 0x19, 255)  # three of the wools


def png(width: int, height: int, colour=RED) -> bytes:
    """A PNG picture of this size, all of one colour."""
    return wool.encoded(width, height, [colour] * (width * height))


PNG = png(20, 40)  # a banner's face, in a wool colour already: it is kept as it is
OGG = b"OggS" + b"0" * 20


def test_a_file_is_kept_and_given_back_to_the_host_and_the_game(client):
    flag = client.put("/api/game/setup/files", params={"kind": "flag", "name": "C:\\flags\\reds.png"}, content=PNG)
    assert flag.status_code == 200 and flag.json() == {"id": 1, "name": "reds.png", "kind": "flag", "size": len(PNG)}
    cry = client.put("/api/game/setup/files", params={"kind": "war_cry", "name": "cry.ogg"}, content=OGG).json()
    mine = client.get("/api/game/setup/files/1")
    assert mine.content == PNG and mine.headers["content-type"] == "image/png"
    headers = key(client)
    theirs = client.get(f"/api/game/pairing/files/{cry['id']}", headers=headers)
    assert theirs.content == OGG and theirs.headers["content-type"] == "audio/ogg"
    assert client.get("/api/game/pairing/files/1").status_code == 401
    assert client.get("/api/game/pairing/files/99", headers=headers).status_code == 404

    # the team names the file, and the game is told
    teams = [{"name": "Reds", "colour": "red", "flag": flag.json(), "war_cry": cry}]
    saved = client.put("/api/game/setup", json={"teams": teams}).json()["choices"]["teams"][0]
    assert saved["flag"] == {"id": 1, "name": "reds.png"} and saved["anthem"] is None
    assert client.put("/api/game/setup", json={"teams": [{"name": "Reds", "colour": "red", "flag": "reds.png"}]}).status_code == 422


def test_what_is_not_the_right_kind_of_file_is_refused(client):
    assert client.put("/api/game/setup/files", params={"kind": "flag", "name": "a.png"}, content=OGG).status_code == 422
    assert client.put("/api/game/setup/files", params={"kind": "anthem", "name": "a.ogg"}, content=PNG).status_code == 422
    assert client.put("/api/game/setup/files", params={"kind": "flag", "name": "a.png"}, content=png(64, 64)).status_code == 422  # not a banner's size
    assert client.put("/api/game/setup/files", params={"kind": "banner", "name": "a.png"}, content=PNG).status_code == 422
    assert client.put("/api/game/setup/files", params={"kind": "flag", "name": "a.png"}, content=PNG + b"0" * 600_000).status_code == 413
    assert client.put("/api/game/setup/files", params={"kind": "flag", "name": "a.png"}, content=PNG[:40] + b"not a picture").status_code == 422  # a banner's size, and nothing to read
    client.post("/api/auth/logout")
    assert client.put("/api/game/setup/files", params={"kind": "flag", "name": "a.png"}, content=PNG).status_code == 401


def test_a_flag_is_kept_in_the_colours_of_wool(client):
    # a picture in any colours: each pixel becomes the wool nearest it, and one less than half solid becomes clear
    sent = [(250, 10, 10, 255)] * 400 + [(255, 255, 255, 200)] * 200 + [(0, 0, 0, 255)] * 100 + [(90, 200, 30, 100)] * 100
    flag = client.put("/api/game/setup/files", params={"kind": "flag", "name": "any.png"}, content=wool.encoded(20, 40, sent)).json()
    kept = client.get(f"/api/game/setup/files/{flag['id']}").content
    assert flag["size"] == len(kept) and wool.is_woolen(kept)
    width, height, pixels = wool.decoded(kept)
    assert (width, height) == (20, 40) and pixels == [RED] * 400 + [WHITE] * 200 + [BLACK] * 100 + [(0, 0, 0, 0)] * 100
    # sent again as it was kept, it is kept the same: what a page shows of wool is what is saved
    again = client.put("/api/game/setup/files", params={"kind": "flag", "name": "any.png"}, content=kept).json()
    assert client.get(f"/api/game/setup/files/{again['id']}").content == kept


def test_every_wool_is_its_own_nearest():
    assert len(wool.WOOL) == 16 and [wool.nearest(red, green, blue) for _, red, green, blue in wool.WOOL] == list(range(16))


def test_a_png_of_any_kind_is_read():
    def chunk(kind: bytes, body: bytes) -> bytes:
        return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))

    def made(depth: int, colour: int, rows: list[bytes], *more: bytes) -> bytes:
        head = struct.pack(">IIBBBBB", 2, 2, depth, colour, 0, 0, 0)
        return wool.SIGNATURE + chunk(b"IHDR", head) + b"".join(more) + chunk(b"IDAT", zlib.compress(b"".join(rows))) + chunk(b"IEND", b"")

    red, blue, clear = (255, 0, 0, 255), (0, 0, 255, 255), (0, 0, 255, 0)
    # colours of three bytes, the second row told by the one above it (the "up" filter)
    assert wool.decoded(made(8, 2, [b"\x00\xff\x00\x00\x00\x00\xff", b"\x02" + bytes(6)]))[2] == [red, blue, red, blue]
    # a palette of two colours at one bit a pixel, the second of them clear
    assert wool.decoded(made(1, 3, [b"\x00\x40", b"\x00\x80"], chunk(b"PLTE", bytes([255, 0, 0, 0, 0, 255])), chunk(b"tRNS", b"\xff\x00")))[2] == [red, clear, clear, red]
    # greys of sixteen bits, and greys with alpha told by the pixel to the left (the "sub" filter)
    assert wool.decoded(made(16, 0, [b"\x00\xff\xff\x00\x00", b"\x00\x00\x00\xff\xff"]))[2] == [(255, 255, 255, 255), (0, 0, 0, 255), (0, 0, 0, 255), (255, 255, 255, 255)]
    assert wool.decoded(made(8, 4, [b"\x01\x10\xff\x10\x00", b"\x00\x00\x00\x00\x00"]))[2] == [(16, 16, 16, 255), (32, 32, 32, 255), (0, 0, 0, 0), (0, 0, 0, 0)]
    for wrong in (b"not a PNG", wool.SIGNATURE, made(8, 2, [b"\x00\xff"]), wool.SIGNATURE + chunk(b"IHDR", struct.pack(">IIBBBBB", 2, 2, 8, 2, 0, 0, 1)) + chunk(b"IEND", b"")):
        try:
            wool.decoded(wrong)
            assert False, "read what is not a picture"
        except ValueError:
            pass


def test_the_flags_kept_before_are_brought_to_wool(client):
    import importlib.util
    from pathlib import Path

    from alembic.migration import MigrationContext
    from alembic.operations import Operations

    from app import game
    from app.db import now
    from app.main import app
    from app.teamfiles import TeamFile

    # two flags as they were kept before: one in any colours, one that cannot be read; and a sound
    old, broken = wool.encoded(20, 40, [(200, 30, 30, 255)] * 800), wool.SIGNATURE + b"what an older app let through"
    db = next(app.dependency_overrides[game.session]())
    db.add_all([TeamFile(kind="flag", name="old.png", data=old, uploaded_at=now()), TeamFile(kind="flag", name="broken.png", data=broken, uploaded_at=now()),
                TeamFile(kind="anthem", name="a.ogg", data=OGG, uploaded_at=now())])
    db.commit()
    spec = importlib.util.spec_from_file_location("wool_flags", Path(__file__).parents[1] / "alembic" / "versions" / "0033_wool_flags.py")
    migration = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(migration)
    with Operations.context(MigrationContext.configure(db.connection())):
        migration.upgrade()
    db.commit()
    assert client.get("/api/game/setup/files/1").content == PNG and client.get("/api/game/setup/files/2").content == broken and client.get("/api/game/setup/files/3").content == OGG
