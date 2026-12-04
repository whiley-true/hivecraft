from fastapi.testclient import TestClient

from app.main import app
from test_game import WORLD, client, key  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)

PNG = b"\x89PNG\r\n\x1a\n" + b"a picture"


def player(client, name: str) -> TestClient:
    token = client.post("/api/players", json={"username": name}).json()["invite_link"].removeprefix("/invite/")
    browser = TestClient(app)
    assert browser.post(f"/api/auth/invite/{token}", json={"password": "a good password"}).status_code == 200
    return browser


def test_the_game_hands_over_tiles_and_each_player_has_a_map_of_their_own(client):
    headers = key(client)
    assert client.put("/api/game/pairing/maps/Steve/overworld/0/-1", content=PNG).status_code == 401  # no key
    assert client.put("/api/game/pairing/maps/Steve/overworld/0/-1", content=PNG, headers=headers).json() == {"status": "ok"}
    assert client.put("/api/game/pairing/maps/Steve/overworld/1/-1", content=PNG, headers=headers).status_code == 200
    assert client.put("/api/game/pairing/maps/Alex/overworld/5/5", content=PNG + b"!", headers=headers).status_code == 200
    for wrong in ("not a name/overworld/0/0", "Steve/Over World/0/0", "Steve/overworld/1000000/0"):
        assert client.put(f"/api/game/pairing/maps/{wrong}", content=PNG, headers=headers).status_code == 422, wrong
    assert client.put("/api/game/pairing/maps/Steve/overworld/0/0", content=b"not a picture", headers=headers).status_code == 422
    assert client.put("/api/game/pairing/maps/Steve/overworld/0/0", content=PNG + b"x" * (2 * 1024 * 1024), headers=headers).status_code == 413

    listed = client.get("/api/game/maps").json()
    assert [(each["player"], each["tiles"]) for each in listed] == [("Alex", 1), ("Steve", 2)]
    steves = client.get("/api/game/maps/steve").json()
    assert steves["player"] == "Steve" and steves["tile_blocks"] == 512 and [(t["x"], t["z"]) for t in steves["tiles"]] == [(0, -1), (1, -1)]
    picture = client.get("/api/game/maps/Steve/overworld/0/-1")
    assert picture.content == PNG and picture.headers["content-type"] == "image/png"
    assert client.get("/api/game/maps/Steve/overworld/9/9").status_code == 404
    # a tile sent again replaces the one before
    client.put("/api/game/pairing/maps/Steve/overworld/0/-1", content=PNG + b"newer", headers=headers)
    assert client.get("/api/game/maps/Steve/overworld/0/-1").content == PNG + b"newer" and client.get("/api/game/maps").json()[1]["tiles"] == 2


def test_a_player_sees_their_own_map_and_the_host_everyones(client):
    headers = key(client)
    client.put("/api/game/pairing/maps/Steve/overworld/0/0", content=PNG, headers=headers)
    client.put("/api/game/pairing/maps/Alex/overworld/0/0", content=PNG, headers=headers)
    steve = player(client, "Steve")
    assert [each["player"] for each in steve.get("/api/game/maps").json()] == ["Steve"]
    assert steve.get("/api/game/maps/Steve").status_code == 200 and steve.get("/api/game/maps/Steve/overworld/0/0").status_code == 200
    assert steve.get("/api/game/maps/Alex").status_code == 403 and steve.get("/api/game/maps/Alex/overworld/0/0").status_code == 403
    assert steve.delete("/api/game/maps/Steve").status_code == 403
    assert TestClient(app).get("/api/game/maps").status_code == 401
    assert client.delete("/api/game/maps/Steve").json() == {"status": "ok"}
    assert [each["player"] for each in client.get("/api/game/maps").json()] == ["Alex"] and steve.get("/api/game/maps").json() == []


def test_the_game_is_told_who_will_watch(client):
    headers = key(client)
    token = client.post("/api/players", json={"username": "Steve"}).json()["invite_link"].removeprefix("/invite/")
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["spectators"] == []
    TestClient(app).post(f"/api/auth/invite/{token}", json={"password": "a good password", "spectator": True})
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["spectators"] == ["steve"]
    TestClient(app).post("/api/auth/player", json={"username": "Steve", "password": "a good password"})
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["spectators"] == []
