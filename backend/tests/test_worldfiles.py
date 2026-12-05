import gzip
from datetime import timedelta

import pytest

from app import game, worldfiles
from app.config import settings
from test_game import OTHER, WORLD, client, key  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)


def world(folder, world_id, zipped=True):
    """A folder as the game leaves a world: level.dat, and the mod's data with the world's id in it."""
    (folder / "data").mkdir(parents=True)
    (folder / "level.dat").write_bytes(b"a level")
    said = b"\x0a\x00\x00\x08\x00\x07worldId\x00\x24" + world_id.encode() + b"\x00"
    (folder / "data" / "hivecraft.dat").write_bytes(gzip.compress(said) if zipped else said)
    (folder / "region").mkdir()
    (folder / "region" / "r.0.0.mca").write_bytes(b"chunks")
    return folder


@pytest.fixture
def machine(tmp_path, monkeypatch):
    """A machine with the game's saves and a server's folder, which the app has been handed."""
    saves, server = tmp_path / "saves", tmp_path / "server"
    saves.mkdir()
    server.mkdir()
    monkeypatch.setattr(settings, "saves_dir", str(saves))
    monkeypatch.setattr(settings, "server_root", str(server))
    return saves, server


def stopped(monkeypatch):
    real = game.now
    monkeypatch.setattr(game, "now", lambda: real() + timedelta(minutes=5))


def test_a_worlds_folder_is_found_by_the_id_in_it_and_not_by_its_name(machine):
    saves, server = machine
    world(saves / "First", OTHER["world_id"])
    mine = world(saves / "Some other name", WORLD["world_id"])
    (saves / "Empty").mkdir()
    assert worldfiles.find(WORLD["world_id"]) == ("saves", mine)
    assert worldfiles.find("33333333-3333-3333-3333-333333333333") is None and worldfiles.find(None) is None
    # the server's world is the folder its properties name
    (server / "server.properties").write_text("motd=hi\nlevel-name=arena\n", encoding="utf-8")
    world(server / "world", "44444444-4444-4444-4444-444444444444")
    theirs = world(server / "arena", "55555555-5555-5555-5555-555555555555", zipped=False)
    assert worldfiles.find("55555555-5555-5555-5555-555555555555") == ("server", theirs)
    assert worldfiles.find("44444444-4444-4444-4444-444444444444") is None  # not the world the server runs


def test_the_host_deletes_a_stopped_worlds_files_with_the_world(client, machine, monkeypatch):
    saves, _ = machine
    headers = key(client)
    assert client.get("/api/game/world/files").json() == {"found": False, "where": None, "folder": None, "running": False}
    assert client.delete("/api/game/world?files=true").status_code == 409  # no world is paired
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).status_code == 200
    assert client.delete("/api/game/world?files=true").status_code == 409  # running, and not in reach either
    mine, other = world(saves / "Arena", WORLD["world_id"]), world(saves / "Keep me", OTHER["world_id"])
    assert client.get("/api/game/world/files").json() == {"found": True, "where": "saves", "folder": "Arena", "running": True}
    assert client.delete("/api/game/world?files=true").status_code == 409 and mine.is_dir()  # still running
    assert client.get("/api/game").json()["world"] is not None  # and nothing was forgotten

    stopped(monkeypatch)
    assert client.get("/api/game/world/files").json()["running"] is False
    assert client.delete("/api/game/world?files=true").json() == {"has_key": False, "world": None}
    assert not mine.exists() and other.is_dir() and sorted(p.name for p in saves.iterdir()) == ["Keep me"]


def test_deleting_a_world_leaves_its_files_alone_unless_asked(client, machine, monkeypatch):
    saves, _ = machine
    headers = key(client)
    client.post("/api/game/heartbeat", json=WORLD, headers=headers)
    mine = world(saves / "Arena", WORLD["world_id"])
    stopped(monkeypatch)
    assert client.delete("/api/game/world").json()["world"] is None and (mine / "level.dat").is_file()


def test_a_folder_that_is_in_use_is_not_deleted_and_the_world_is_kept(client, machine, monkeypatch):
    saves, _ = machine
    headers = key(client)
    client.post("/api/game/heartbeat", json=WORLD, headers=headers)
    mine = world(saves / "Arena", WORLD["world_id"])
    stopped(monkeypatch)

    def refuse(self, target):
        raise PermissionError("the game has it open")

    monkeypatch.setattr(type(mine), "rename", refuse)
    assert client.delete("/api/game/world?files=true").status_code == 409
    assert (mine / "region" / "r.0.0.mca").is_file() and client.get("/api/game").json()["world"]["id"] == WORLD["world_id"]


def test_only_the_host_asks_about_or_deletes_a_worlds_files(client):
    client.cookies.clear()
    assert client.get("/api/game/world/files").status_code == 401 and client.delete("/api/game/world?files=true").status_code == 401


def test_what_the_game_kept_under_a_saves_name_goes_with_it(client, machine, monkeypatch):
    saves, server = machine
    game_folder = saves.parent
    maps, bookmarks = game_folder / "journeymap" / "data" / "sp", game_folder / "config" / "jei" / "world" / "local"
    for kept in (maps / "Hive Sweet Hive" / "waypoints", maps / "Keep me" / "overworld", maps / "Hive_Sweet_Hive",
                 bookmarks / "Hive_Sweet_Hive", bookmarks / "Keep_me", game_folder / "journeymap" / "data" / "mp" / "Hive Sweet Hive"):
        kept.mkdir(parents=True)
        (kept / "a file").write_bytes(b"kept")
    headers = key(client)
    client.post("/api/game/heartbeat", json=WORLD, headers=headers)
    mine = world(saves / "Hive Sweet Hive", WORLD["world_id"])
    world(saves / "Keep me", OTHER["world_id"])
    assert sorted(worldfiles.leftovers("saves", mine)) == sorted([maps / "Hive Sweet Hive", bookmarks / "Hive_Sweet_Hive"])
    assert worldfiles.leftovers("server", mine) == []  # a server's world keeps nothing in the game's folder
    stopped(monkeypatch)
    assert client.delete("/api/game/world?files=true").status_code == 200
    assert not mine.exists() and not (maps / "Hive Sweet Hive").exists() and not (bookmarks / "Hive_Sweet_Hive").exists()
    # another world's, a map of another name, and a server's map of the same name all stay
    assert sorted(p.name for p in maps.iterdir()) == ["Hive_Sweet_Hive", "Keep me"] and [p.name for p in bookmarks.iterdir()] == ["Keep_me"]
    assert (game_folder / "journeymap" / "data" / "mp" / "Hive Sweet Hive" / "a file").is_file()
