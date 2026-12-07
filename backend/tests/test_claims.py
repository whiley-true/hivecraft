from fastapi.testclient import TestClient

from app.main import app
from test_game import WORLD, client, key  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)
from test_maps import PNG, player
from test_teams import TEAMS, beat  # Reds: Alex (leader) and Blaze; Blues: Casey

CLAIMS = [{"team": 1, "claim_limit": 4, "load_limit": 1, "dimensions": {"overworld": [[1, 0, 0], [0, 0, 1]]}},
          {"team": 2, "claim_limit": 4, "load_limit": 1, "dimensions": {}}]


def test_a_team_sees_its_own_claims_as_the_game_last_sent_them(client):
    headers = key(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    beat(client, headers)
    none = alex.get("/api/game/teams/1/claims").json()
    assert none["known"] is False and none["chunks"] == [] and none["may_manage"] is True and none["chunk_blocks"] == 16
    beat(client, headers, claims=CLAIMS)
    beat(client, headers)  # a heartbeat without them keeps what the app has
    reds = blaze.get("/api/game/teams/1/claims").json()
    assert reds | {"chunks": None} == {"team": 1, "name": "Reds", "colour": "red", "known": True, "chunk_blocks": 16, "claimed": 2, "claim_limit": 4,
                                       "loaded": 1, "load_limit": 1, "may_manage": False, "chunks": None}
    assert reds["chunks"] == [{"x": 0, "z": 0, "dimension": "overworld", "loaded": True}, {"x": 1, "z": 0, "dimension": "overworld", "loaded": False}]
    assert client.get("/api/game/teams/1/claims").json()["may_manage"] is True  # the host
    assert casey.get("/api/game/teams/2/claims").json()["claimed"] == 0
    # no team is shown another's
    assert casey.get("/api/game/teams/1/claims").status_code == 403 and TestClient(app).get("/api/game/teams/1/claims").status_code == 401
    assert client.get("/api/game/teams/9/claims").status_code == 404


def test_a_leader_changes_the_teams_claims_with_orders(client):
    headers = key(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    beat(client, headers)
    ask = lambda who, action, *chunks: who.post("/api/game/teams/1/claims", json={"action": action, "chunks": [{"x": x, "z": z} for x, z in chunks]})  # noqa: E731
    assert ask(alex, "claim", (2, 0)).status_code == 409  # the game has said nothing of the team's claims
    beat(client, headers, claims=CLAIMS)
    assert ask(blaze, "claim", (2, 0)).status_code == 403 and ask(casey, "claim", (2, 0)).status_code == 403
    assert ask(alex, "seize", (2, 0)).status_code == 422 and ask(alex, "claim").status_code == 422
    assert ask(alex, "claim", (2, 0)).status_code == 409  # not on the team's map
    client.put("/api/game/pairing/maps/Alex/overworld/0/0", content=PNG, headers=headers)  # chunks 0 to 31 each way
    assert ask(alex, "claim", (32, 0)).status_code == 409  # the next tile along
    assert ask(alex, "claim", (0, 0), (1, 0)).status_code == 409  # it has them
    assert ask(alex, "claim", (2, 0), (3, 0), (4, 0)).status_code == 409  # two more at most
    asked = ask(alex, "claim", (3, 0), (2, 0), (1, 0), (2, 0)).json()
    assert asked["kind"] == "claim" and asked["status"] == "waiting"
    # only a claimed chunk is kept loaded, and one more than the team may is none
    assert ask(alex, "load", (5, 5)).status_code == 409 and ask(alex, "load", (0, 0)).status_code == 409 and ask(alex, "load", (1, 0)).status_code == 409
    assert ask(alex, "unload", (1, 0)).status_code == 409 and ask(alex, "unclaim", (5, 5)).status_code == 409
    assert ask(alex, "unload", (0, 0)).status_code == 200 and ask(client, "unclaim", (1, 0), (0, 0)).status_code == 200
    orders = beat(client, headers)
    assert [{key: value for key, value in one.items() if key != "id"} for one in orders] == [
        {"kind": "claim", "team": 1, "dimension": "overworld", "chunks": [[2, 0], [3, 0]]},
        {"kind": "unload", "team": 1, "dimension": "overworld", "chunks": [[0, 0]]},
        {"kind": "unclaim", "team": 1, "dimension": "overworld", "chunks": [[0, 0], [1, 0]]}]
    # the game says how it went, and what the team has now
    after = [CLAIMS[0] | {"dimensions": {"overworld": [[2, 0, 0], [3, 0, 0]]}}, CLAIMS[1]]
    beat(client, headers, claims=after, results=[{"id": orders[0]["id"], "ok": True, "message": "Claimed 2 chunks."}])
    assert alex.get(f"/api/game/teams/orders/{asked['id']}").json()["message"] == "Claimed 2 chunks."
    assert [(chunk["x"], chunk["loaded"]) for chunk in alex.get("/api/game/teams/1/claims").json()["chunks"]] == [(2, False), (3, False)]
    assert ask(alex, "load", (2, 0)).status_code == 200
