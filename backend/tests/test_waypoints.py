from fastapi.testclient import TestClient

from app import waypoints
from app.main import app
from test_game import WORLD, client, key  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)
from test_maps import PNG, player
from test_teams import TEAMS, beat  # Reds: Alex and Blaze; Blues: Casey

HOME = {"name": "Home", "scope": "personal", "colour": "green", "dimension": "overworld", "x": 100, "z": -20}


def explored(client, headers, *tiles):
    for tile in tiles:
        assert client.put(f"/api/game/pairing/maps/{tile}", content=PNG, headers=headers).status_code == 200


def test_a_player_marks_their_map_for_themself_and_for_their_team(client):
    headers = key(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    assert alex.post("/api/game/waypoints", json=HOME).status_code == 409  # no world is paired
    beat(client, headers)
    explored(client, headers, "Alex/overworld/0/-1", "Casey/overworld/0/-1")

    home = alex.post("/api/game/waypoints", json=HOME | {"name": "  Home   base "})
    assert home.status_code == 200 and home.json()["name"] == "Home base" and home.json()["team"] is None and home.json()["made_by"] == "Alex"
    mine = alex.post("/api/game/waypoints", json=HOME | {"name": "Iron", "scope": "team", "x": 511, "z": -1}).json()
    assert (mine["scope"], mine["team"], mine["x"], mine["z"]) == ("team", 1, 511, -1)

    # the game is told them all with its heartbeat's answer, and shows each to whoever it is for
    told = client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["waypoints"]
    assert [(each["name"], each["scope"], each["owner"], each["team"], each["rgb"]) for each in told] == [("Home base", "personal", "alex", None, 0x3FB265), ("Iron", "team", "alex", 1, 0x3FB265)]
    # a personal one is its maker's alone; a team's is the team's, and no other team's
    assert [each["name"] for each in alex.get("/api/game/waypoints").json()["waypoints"]] == ["Home base", "Iron"]
    assert [each["name"] for each in blaze.get("/api/game/waypoints").json()["waypoints"]] == ["Iron"]
    assert casey.get("/api/game/waypoints").json()["waypoints"] == []
    # the host sees every team's and nobody's own, and sets none
    assert [each["name"] for each in client.get("/api/game/waypoints").json()["waypoints"]] == ["Iron"]
    assert client.post("/api/game/waypoints", json=HOME).status_code == 403
    assert TestClient(app).get("/api/game/waypoints").status_code == 401

    # deleting: a personal one by its maker, a team's by the team or the host
    assert blaze.delete(f"/api/game/waypoints/{home.json()['id']}").status_code == 404
    assert client.delete(f"/api/game/waypoints/{home.json()['id']}").status_code == 404
    assert casey.delete(f"/api/game/waypoints/{mine['id']}").status_code == 403
    assert blaze.delete(f"/api/game/waypoints/{mine['id']}").json() == {"status": "ok"}
    assert alex.delete(f"/api/game/waypoints/{home.json()['id']}").status_code == 200
    assert alex.get("/api/game/waypoints").json()["waypoints"] == [] and alex.delete("/api/game/waypoints/999").status_code == 404


def test_a_waypoint_is_set_only_on_what_has_been_explored(client, monkeypatch):
    headers = key(client)
    alex, dana = player(client, "Alex"), player(client, "Dana")  # Dana is on no team
    beat(client, headers)
    explored(client, headers, "Alex/overworld/0/0", "Dana/overworld/3/3")
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5}).status_code == 200
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 512, "z": 5}).status_code == 409  # the next tile east: not explored
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5, "dimension": "the_nether"}).status_code == 409
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5, "colour": "mauve"}).status_code == 422
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5, "name": "   "}).status_code == 422
    # a player on no team marks their own map, for themself only
    assert dana.post("/api/game/waypoints", json=HOME | {"x": 1600, "z": 1600}).status_code == 200
    assert dana.post("/api/game/waypoints", json=HOME | {"x": 1600, "z": 1600, "scope": "team"}).status_code == 409
    assert dana.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5}).status_code == 409  # Alex's team's, not Dana's
    # and there is a most
    monkeypatch.setattr(waypoints, "MOST", 2)
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 6, "z": 6}).status_code == 200
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 7, "z": 7}).status_code == 409
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 7, "z": 7, "scope": "team"}).status_code == 200  # the team's are counted apart


def test_a_teams_waypoints_follow_the_team_not_the_player(client):
    headers = key(client)
    alex, blaze = player(client, "Alex"), player(client, "Blaze")
    beat(client, headers)
    explored(client, headers, "Blaze/overworld/0/0")
    assert blaze.post("/api/game/waypoints", json=HOME | {"x": 1, "z": 1, "scope": "team", "name": "Reds' mine"}).status_code == 200
    assert blaze.post("/api/game/waypoints", json=HOME | {"x": 2, "z": 2, "name": "Mine alone"}).status_code == 200
    # Blaze joins the Blues: the Reds keep theirs, and Blaze keeps their own
    moved = [TEAMS[0], TEAMS[1] | {"players": [TEAMS[1]["players"][0]]}, TEAMS[2] | {"players": TEAMS[2]["players"] + [TEAMS[1]["players"][1]]}]
    beat(client, headers, moved)
    assert [each["name"] for each in blaze.get("/api/game/waypoints").json()["waypoints"]] == ["Mine alone"]
    assert [each["name"] for each in alex.get("/api/game/waypoints").json()["waypoints"]] == ["Reds' mine"]
