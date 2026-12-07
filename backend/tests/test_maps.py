from fastapi.testclient import TestClient

from app.main import app
from test_game import WORLD, client, key  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)

PNG = b"\x89PNG\r\n\x1a\n" + b"a picture"


def player(client, name: str) -> TestClient:
    token = client.post("/api/players", json={"username": name}).json()["invite_link"].removeprefix("/invite/")
    browser = TestClient(app)
    assert browser.post(f"/api/auth/invite/{token}", json={"password": "a good password"}).status_code == 200
    return browser


def paired(client):
    """A key, and the world paired with it: a player's map is a map of that world."""
    headers = key(client)
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).status_code == 200
    return headers


def test_the_game_hands_over_tiles_and_each_player_has_a_map_of_their_own(client):
    headers = key(client)
    assert client.put("/api/game/pairing/maps/Steve/overworld/0/-1", content=PNG, headers=headers).status_code == 409  # no world is paired yet
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).status_code == 200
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
    headers = paired(client)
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


def test_a_team_keeps_a_map_of_its_own_from_what_its_players_bring(client):
    from test_teams import TEAMS, beat  # Reds: Alex and Blaze; Blues: Casey

    headers = paired(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    # tiles the app held before the game said who is on which team
    for tile in ("Alex/overworld/0/0", "Blaze/overworld/0/0", "Casey/overworld/0/0"):
        assert client.put(f"/api/game/pairing/maps/{tile}", content=PNG, headers=headers).status_code == 200
    assert alex.get("/api/game/teams/1/map").status_code == 404
    beat(client, headers)
    # and one that comes in after: each is in the team's map
    assert client.put("/api/game/pairing/maps/Blaze/overworld/1/0", content=PNG, headers=headers).status_code == 200
    shared = alex.get("/api/game/teams/1/map").json()
    assert shared["name"] == "Reds" and shared["tile_blocks"] == 512
    assert shared["players"] == [{"player": "Alex", "tiles": 1, "left": False}, {"player": "Blaze", "tiles": 2, "left": False}]
    assert [(tile["x"], tile["z"], [layer["player"] for layer in tile["layers"]]) for tile in shared["tiles"]] == [(0, 0, ["Alex", "Blaze"]), (1, 0, ["Blaze"])]
    # a tile that comes in again is the newest, and drawn on top
    client.put("/api/game/pairing/maps/Alex/overworld/0/0", content=PNG + b"newer", headers=headers)
    assert [layer["player"] for layer in blaze.get("/api/game/teams/1/map").json()["tiles"][0]["layers"]] == ["Blaze", "Alex"]
    # team mates see the team's pictures, not each other's own maps; another team sees neither
    assert alex.get("/api/game/teams/1/map/Blaze/overworld/1/0").content == PNG and alex.get("/api/game/maps/Blaze").status_code == 403
    assert blaze.get("/api/game/teams/1/map/Alex/overworld/0/0").content == PNG + b"newer"
    assert casey.get("/api/game/teams/1/map").status_code == 403 and casey.get("/api/game/teams/1/map/Alex/overworld/0/0").status_code == 403
    assert casey.get("/api/game/teams/2/map").json()["players"] == [{"player": "Casey", "tiles": 1, "left": False}]
    # the host sees every team's; nobody one the game has not, or the team of the defeated's
    assert len(client.get("/api/game/teams/1/map").json()["tiles"]) == 2 and client.get("/api/game/teams/1/map/Alex/overworld/9/9").status_code == 404
    assert client.get("/api/game/teams/9/map").status_code == 404 and client.get("/api/game/teams/0/map").status_code == 404
    assert TestClient(app).get("/api/game/teams/1/map").status_code == 401

    # Blaze changes team: the Blues are brought Blaze's own map and nothing of the Reds'
    moved = [TEAMS[0], TEAMS[1] | {"players": [TEAMS[1]["players"][0]]}, TEAMS[2] | {"players": TEAMS[2]["players"] + [TEAMS[1]["players"][1]]}]
    beat(client, headers, moved)
    blues = casey.get("/api/game/teams/2/map").json()
    assert blues["players"] == [{"player": "Casey", "tiles": 1, "left": False}, {"player": "Blaze", "tiles": 2, "left": False}]
    assert all("Alex" not in [layer["player"] for layer in tile["layers"]] for tile in blues["tiles"])
    assert blaze.get("/api/game/teams/2/map/Blaze/overworld/1/0").status_code == 200 and blaze.get("/api/game/teams/1/map").status_code == 403
    # the Reds keep what Blaze had brought them, as it was: what Blaze sees from now on is the Blues'
    client.put("/api/game/pairing/maps/Blaze/overworld/1/0", content=PNG + b"later", headers=headers)
    client.put("/api/game/pairing/maps/Blaze/overworld/7/7", content=PNG, headers=headers)
    reds = alex.get("/api/game/teams/1/map").json()
    assert reds["players"] == [{"player": "Alex", "tiles": 1, "left": False}, {"player": "Blaze", "tiles": 2, "left": True}]
    assert alex.get("/api/game/teams/1/map/Blaze/overworld/1/0").content == PNG
    assert casey.get("/api/game/teams/2/map/Blaze/overworld/1/0").content == PNG + b"later"
    assert next(mapper for mapper in casey.get("/api/game/teams/2/map").json()["players"] if mapper["player"] == "Blaze")["tiles"] == 3
    # the host deletes a player's map: their own, and what they brought to any team
    assert client.delete("/api/game/maps/Blaze").status_code == 200
    assert alex.get("/api/game/teams/1/map").json()["players"] == [{"player": "Alex", "tiles": 1, "left": False}]


def test_a_refresh_has_the_game_ask_every_player_of_the_team_at_once(client, monkeypatch):
    from datetime import timedelta

    from app import maps
    from test_teams import TEAMS, beat  # Reds: Alex and Blaze; Blues: Casey

    maps.forget_pulls()
    headers = paired(client)
    alex, casey = player(client, "Alex"), player(client, "Casey")
    beat(client, headers)
    said = lambda: client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["map_pull"]  # noqa: E731
    assert said() == []
    # a player of the team asks: the game is told every player of it, once
    asked = alex.post("/api/game/teams/1/map/pull").json()
    assert asked == {"players": ["Alex", "Blaze"], "again_in": 60}
    assert said() == ["alex", "blaze"] and said() == []
    # asked again within the minute, nothing is done, by whoever asks
    again = client.post("/api/game/teams/1/map/pull")
    assert again.status_code == 429 and 0 < int(again.headers["Retry-After"]) <= 60 and "again in" in again.json()["detail"]
    assert said() == []
    # another team is its own to ask; nobody asks for a team that is not theirs, or that the game has not
    assert casey.post("/api/game/teams/1/map/pull").status_code == 403 and TestClient(app).post("/api/game/teams/1/map/pull").status_code == 401
    assert client.post("/api/game/teams/9/map/pull").status_code == 404
    assert casey.post("/api/game/teams/2/map/pull").json()["players"] == ["Casey"] and said() == ["casey"]
    # a minute on the team is asked again; with the game gone quiet there is nobody to ask
    real = maps.now
    monkeypatch.setattr(maps, "now", lambda: real() + timedelta(seconds=61))
    assert alex.post("/api/game/teams/1/map/pull").status_code == 409
    client.post("/api/game/heartbeat", json=WORLD, headers=headers)  # heard now by the real clock: 61 seconds "ago"
    monkeypatch.setattr(maps, "now", real)
    maps._pulled[(WORLD["world_id"], 1)] = real() - timedelta(seconds=61)
    assert alex.post("/api/game/teams/1/map/pull").json()["players"] == ["Alex", "Blaze"]
    maps.forget_pulls()


def test_a_map_is_of_two_kinds_the_day_map_and_the_topography_map(client):
    from test_teams import beat  # Reds: Alex and Blaze; Blues: Casey

    headers = paired(client)
    alex = player(client, "Alex")
    day, topo = PNG + b"day", PNG + b"topo"
    # the same place, once for each kind: a tile with no kind named is of the day map
    assert client.put("/api/game/pairing/maps/Alex/overworld/0/0", content=day, headers=headers).status_code == 200
    assert client.put("/api/game/pairing/maps/Alex/overworld/0/0?kind=topo", content=topo, headers=headers).status_code == 200
    assert client.put("/api/game/pairing/maps/Alex/overworld/0/0?kind=night", content=topo, headers=headers).status_code == 422
    assert [(tile["kind"], tile["x"], tile["z"]) for tile in alex.get("/api/game/maps/Alex").json()["tiles"]] == [("day", 0, 0), ("topo", 0, 0)]
    assert alex.get("/api/game/maps/Alex/overworld/0/0").content == day and alex.get("/api/game/maps/Alex/overworld/0/0?kind=day").content == day
    assert alex.get("/api/game/maps/Alex/overworld/0/0?kind=topo").content == topo
    assert alex.get("/api/game/maps/Alex/overworld/0/0?kind=night").status_code == 422
    # a player brings a team both kinds: what the app held before they were on it, and what comes in after
    beat(client, headers)
    assert client.put("/api/game/pairing/maps/Alex/overworld/1/0?kind=topo", content=topo, headers=headers).status_code == 200
    shared = alex.get("/api/game/teams/1/map").json()
    assert [(tile["kind"], tile["x"], tile["z"]) for tile in shared["tiles"]] == [("day", 0, 0), ("topo", 0, 0), ("topo", 1, 0)]
    assert alex.get("/api/game/teams/1/map/Alex/overworld/0/0").content == day
    assert alex.get("/api/game/teams/1/map/Alex/overworld/0/0?kind=topo").content == topo
    assert alex.get("/api/game/teams/1/map/Alex/overworld/1/0").status_code == 404  # only its topography is held
    # deleting a player's map takes both kinds
    assert client.delete("/api/game/maps/Alex").status_code == 200 and client.get("/api/game/teams/1/map").json()["tiles"] == []
