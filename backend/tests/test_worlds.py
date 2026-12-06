from fastapi.testclient import TestClient

from app import setup
from app.main import app
from test_game import OTHER, WORLD, client, key  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)
from test_maps import PNG
from test_teams import TEAMS, beat, player


def submit(client, name):
    saved = client.put("/api/game/setup", json={"world_name": name, "teams": [{"name": "Reds", "colour": "red"}, {"name": "Blues", "colour": "blue"}]})
    assert saved.status_code == 200
    client.put("/api/game/setup", json=saved.json()["choices"] | {"approved": setup.SECTION_IDS})
    assert client.post("/api/game/setup/submit").status_code == 200


def test_a_new_world_does_not_take_the_place_of_the_one_before(client):
    assert client.get("/api/game/worlds").json() == {"active": {"name": None, "paired": False, "running": False}, "aside": []}
    assert client.post("/api/game/worlds/new").json()["aside"] == []  # nothing is active: nothing to put aside

    # the first world: a setup, a key, a game, a team's waypoint
    submit(client, "Arena")
    first = key(client)
    alex = player(client, "Alex")
    beat(client, first)
    client.put("/api/game/pairing/maps/Alex/overworld/0/0", content=PNG, headers=first)
    assert alex.post("/api/game/waypoints", json={"name": "Home", "scope": "team", "colour": "red", "dimension": "overworld", "x": 1, "z": 1}).status_code == 200
    assert client.get("/api/game/worlds").json()["active"] == {"name": "First", "paired": True, "running": True}

    # a new one is started: the first is put aside whole, and nothing is active
    listed = client.post("/api/game/worlds/new").json()
    assert listed["active"] == {"name": None, "paired": False, "running": False}
    assert [(each["name"], each["paired"], each["has_key"], each["submitted"]) for each in listed["aside"]] == [("First", True, True, True)]
    assert client.get("/api/game").json() == {"has_key": False, "world": None} and client.get("/api/game/setup").json()["submitted_at"] is None
    assert client.post("/api/game/heartbeat", json=WORLD, headers=first).status_code == 401  # its game is refused, and freezes
    assert alex.get("/api/game/waypoints").json()["waypoints"] == []

    # the second world, with a key and a game of its own
    submit(client, "Second arena")
    second = key(client)
    assert client.post("/api/game/heartbeat", json=OTHER, headers=second).status_code == 200
    assert client.get("/api/game/worlds").json()["active"]["name"] == "Second"

    # the first is made active again: as it was, key and all, and the second is put aside in its place
    arena = listed["aside"][0]["id"]
    assert client.put("/api/game/worlds/active", json={"id": 999}).status_code == 404
    swapped = client.put("/api/game/worlds/active", json={"id": arena}).json()
    assert swapped["active"]["name"] == "First" and [each["name"] for each in swapped["aside"]] == ["Second"]
    assert client.post("/api/game/heartbeat", json=OTHER, headers=second).status_code == 401
    assert client.post("/api/game/heartbeat", json=WORLD | {"teams": TEAMS}, headers=first).status_code == 200
    assert client.get("/api/game").json()["world"]["id"] == WORLD["world_id"]
    assert client.get("/api/game/setup").json()["choices"]["world_name"] == "Arena" and client.get("/api/game/setup").json()["submitted_at"]
    assert [each["name"] for each in alex.get("/api/game/waypoints").json()["waypoints"]] == ["Home"]  # what is the world's stayed with it
    assert [each["name"] for each in client.get("/api/game/teams").json()["teams"]] == ["Defeated", "Reds", "Blues"]

    # a player's map is a map of one world: Alex's of the first is not theirs in the second
    assert [(tile["x"], tile["z"]) for tile in alex.get("/api/game/maps/Alex").json()["tiles"]] == [(0, 0)]
    assert alex.post("/api/game/waypoints", json={"name": "Here", "scope": "personal", "colour": "red", "dimension": "overworld", "x": 5, "z": 5}).status_code == 200
    client.put("/api/game/worlds/active", json={"id": swapped["aside"][0]["id"]})
    assert alex.get("/api/game/maps/Alex").json()["tiles"] == [] and client.get("/api/game/maps").json() == []
    assert alex.post("/api/game/waypoints", json={"name": "Here", "scope": "personal", "colour": "red", "dimension": "overworld", "x": 5, "z": 5}).status_code == 409  # not explored in this world
    client.put("/api/game/pairing/maps/Alex/overworld/7/7", content=PNG + b"second", headers=second)
    assert [(tile["x"], tile["z"]) for tile in alex.get("/api/game/maps/Alex").json()["tiles"]] == [(7, 7)]
    swapped = client.put("/api/game/worlds/active", json={"id": client.get("/api/game/worlds").json()["aside"][0]["id"]}).json()
    assert [(tile["x"], tile["z"]) for tile in alex.get("/api/game/maps/Alex").json()["tiles"]] == [(0, 0)]

    # and back; then the one put aside is deleted, and is gone for good
    back = client.put("/api/game/worlds/active", json={"id": swapped["aside"][0]["id"]}).json()
    assert back["active"]["name"] == "Second" and client.get("/api/game/setup").json()["choices"]["world_name"] == "Second arena"
    assert client.delete(f"/api/game/worlds/{back['aside'][0]['id']}").json()["aside"] == []
    assert client.delete("/api/game/worlds/1").status_code == 404
    assert client.post("/api/game/heartbeat", json=OTHER, headers=second).status_code == 200


def test_a_setup_alone_is_put_aside_too_and_only_the_host_does_any_of_it(client):
    client.put("/api/game/setup", json={"world_name": "Only a draft"})
    listed = client.post("/api/game/worlds/new").json()
    assert [(each["name"], each["paired"], each["has_key"], each["submitted"]) for each in listed["aside"]] == [("Only a draft", False, False, False)]
    alex = player(client, "Alex")
    for call in (lambda who: who.get("/api/game/worlds"), lambda who: who.post("/api/game/worlds/new"),
                 lambda who: who.put("/api/game/worlds/active", json={"id": listed["aside"][0]["id"]}), lambda who: who.delete(f"/api/game/worlds/{listed['aside'][0]['id']}")):
        assert call(alex).status_code == 403 and call(TestClient(app)).status_code == 401
    assert client.put("/api/game/worlds/active", json={"id": listed["aside"][0]["id"]}).json() == {"active": {"name": "Only a draft", "paired": False, "running": False}, "aside": []}
