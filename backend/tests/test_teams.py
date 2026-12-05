from datetime import timedelta

from fastapi.testclient import TestClient

from app import setup, teams
from app.main import app
from test_game import WORLD, client, key  # noqa: F401  (client is the fixture)

ALEX = {"id": "11111111-2222-4333-8444-555555555555", "name": "Alex"}
BLAZE = {"id": "22222222-2222-4333-8444-555555555555", "name": "Blaze"}
CASEY = {"id": "33333333-2222-4333-8444-555555555555", "name": "Casey"}
TEAMS = [
    {"team": 0, "id": "00000000-0000-3000-8000-000000000000", "name": "Defeated", "colour": "black", "hive": False, "players": []},
    {"team": 1, "id": "00000000-0000-3000-8000-000000000001", "name": "Reds", "colour": "red", "hive": True,
     "players": [ALEX, BLAZE], "leader": ALEX["id"]},
    {"team": 2, "id": "00000000-0000-3000-8000-000000000002", "name": "Blues", "colour": "blue", "hive": True,
     "players": [CASEY], "leader": CASEY["id"]},
]


def beat(client, headers, teams_=TEAMS, **more):
    answer = client.post("/api/game/heartbeat", json=WORLD | {"teams": teams_} | more, headers=headers)
    assert answer.status_code == 200
    return answer.json()["orders"]


def submit(client, **choices):
    """Submits a setup of two teams with these choices."""
    two = [{"name": "Reds", "colour": "red"}, {"name": "Blues", "colour": "blue"}]
    saved = client.put("/api/game/setup", json={"world_name": "Arena", "teams": two} | choices)
    assert saved.status_code == 200
    client.put("/api/game/setup", json=saved.json()["choices"] | {"approved": setup.SECTION_IDS})
    assert client.post("/api/game/setup/submit").status_code == 200


def player(client, name) -> TestClient:
    """A browser logged in as a player of this name, whom the host invites."""
    token = client.post("/api/players", json={"username": name}).json()["invite_link"].removeprefix("/invite/")
    browser = TestClient(app)
    assert browser.post(f"/api/auth/invite/{token}", json={"password": "a good password"}).status_code == 200
    return browser


def test_an_order_waits_for_the_game_and_takes_its_answer(client):
    headers = key(client)
    # with no game running there is nothing to ask
    assert client.post("/api/game/teams/1/players", json={"player": "Casey"}).status_code == 409
    assert beat(client, headers) == []
    asked = client.post("/api/game/teams/1/players", json={"player": "Casey"})
    assert asked.status_code == 200 and asked.json()["status"] == "waiting" and asked.json()["asked_by"] == "Hosty"
    number = asked.json()["id"]
    order = {"id": number, "kind": "move", "player": "Casey", "team": 1, "by": "host"}
    # the game is handed it until it has said how it went
    assert beat(client, headers) == [order]
    assert beat(client, headers) == [order]
    assert beat(client, headers, results=[{"id": number, "ok": True, "message": "Casey joined Reds."}]) == []
    done = client.get(f"/api/game/teams/orders/{number}").json()
    assert done["status"] == "done" and done["message"] == "Casey joined Reds." and done["settled_at"]
    # said again, or of an order there never was, it changes nothing
    assert beat(client, headers, results=[{"id": number, "ok": False, "message": "No."}, {"id": 999, "ok": True}]) == []
    assert client.get("/api/game/teams/orders").json()["orders"][0]["status"] == "done"
    assert client.get("/api/game/teams/orders/999").status_code == 404


def test_an_order_the_game_never_answers_is_refused(client, monkeypatch):
    headers = key(client)
    beat(client, headers)
    number = client.post("/api/game/teams/2/defeat").json()["id"]
    monkeypatch.setattr(teams, "ORDER_LASTS", timedelta(seconds=-1))
    assert beat(client, headers) == []
    lapsed = client.get(f"/api/game/teams/orders/{number}").json()
    assert lapsed["status"] == "refused" and lapsed["message"] == "The game did not answer."


def test_another_world_is_not_handed_the_orders(client):
    beat(client, key(client))
    client.post("/api/game/teams/2/defeat")
    other = key(client)  # a new key lets go of the world
    answer = client.post("/api/game/heartbeat", json={"world_id": "22222222-2222-2222-2222-222222222222", "teams": TEAMS}, headers=other)
    assert answer.json()["orders"] == []


def test_the_host_manages_everything(client):
    headers = key(client)
    submit(client, alliances=True)
    beat(client, headers, [TEAMS[0], TEAMS[1] | {"alliance": "Alpha"}, TEAMS[2] | {"defeated": True}])
    assert client.get("/api/game/teams/mine").json() == {"role": "host", "team": None, "leader": False, "may_join": False, "may_switch": False,
                                                         "may_ally": False, "may_hand_over": False, "manages": True}
    assert client.post("/api/game/teams/9/players", json={"player": "Casey"}).status_code == 404
    assert client.post("/api/game/teams/0/players", json={"player": "Casey"}).status_code == 200
    assert client.post("/api/game/teams/2/players", json={"player": "Alex"}).status_code == 409  # it is out of the game
    assert client.post("/api/game/teams/spectators", json={"player": "Casey"}).status_code == 200
    assert client.post("/api/game/teams/spectators", json={"player": "not a name"}).status_code == 422
    assert client.put("/api/game/teams/1/leader", json={"player": "blaze"}).status_code == 200
    assert client.put("/api/game/teams/1/leader", json={"player": "Casey"}).status_code == 409  # not on the team
    assert client.put("/api/game/teams/1/alliance", json={"alliance": "Bravo"}).status_code == 200
    assert client.put("/api/game/teams/0/alliance", json={"alliance": "Bravo"}).status_code == 409
    assert client.delete("/api/game/teams/1/alliance").status_code == 200
    assert client.delete("/api/game/teams/2/alliance").status_code == 409  # it is in none
    assert client.post("/api/game/teams/1/alliance/offers", json={"team": 2}).status_code == 403  # a leader's, not the host's
    assert client.post("/api/game/teams/1/defeat").status_code == 200
    assert client.post("/api/game/teams/2/defeat").status_code == 409
    assert client.post("/api/game/teams/2/restore").status_code == 200
    assert client.post("/api/game/teams/1/restore").status_code == 409
    kinds = [order["kind"] for order in beat(client, headers)]
    assert kinds == ["move", "spectate", "leader", "ally_set", "ally_set", "defeat", "restore"]
    assert beat(client, headers)[4] == {"id": 5, "kind": "ally_set", "team": 1, "alliance": None}


def test_a_player_moves_only_themself_and_only_where_the_setup_lets_them(client):
    headers = key(client)
    alex, dana = player(client, "Alex"), player(client, "Dana")
    submit(client)  # switching off, new players go to the smallest team
    beat(client, headers)
    assert alex.post("/api/game/teams/2/players", json={"player": "Casey"}).status_code == 403
    assert alex.post("/api/game/teams/2/players", json={"player": "Alex"}).json()["detail"] == "This game has team switching off."
    assert dana.post("/api/game/teams/2/players", json={"player": "Dana"}).status_code == 403
    for route in ("/api/game/teams/spectators", "/api/game/teams/2/defeat", "/api/game/teams/2/restore"):
        assert alex.post(route, json={"player": "Alex"}).status_code == 403
    assert alex.put("/api/game/teams/1/alliance", json={"alliance": "Alpha"}).status_code == 403
    assert TestClient(app).post("/api/game/teams/2/players", json={"player": "Alex"}).status_code == 401

    submit(client, team_switching="limited", team_switching_limit="host", new_players="choose")
    assert alex.post("/api/game/teams/2/players", json={"player": "Alex"}).status_code == 403
    assert dana.get("/api/game/teams/mine").json()["may_join"] is True
    assert dana.post("/api/game/teams/0/players", json={"player": "Dana"}).status_code == 403
    joined = dana.post("/api/game/teams/2/players", json={"player": "dana"})
    assert joined.status_code == 200
    assert beat(client, headers)[-1] == {"id": joined.json()["id"], "kind": "move", "player": "dana", "team": 2, "by": "player"}

    submit(client, team_switching="on")
    assert alex.get("/api/game/teams/mine").json() | {"may_ally": 0} == {"role": "player", "team": 1, "leader": True, "may_join": False, "may_switch": True,
                                                                         "may_ally": 0, "may_hand_over": True, "manages": False}
    assert alex.post("/api/game/teams/2/players", json={"player": "Alex"}).status_code == 200
    # a player sees their own orders, and not another's
    assert [order["asked_by"] for order in alex.get("/api/game/teams/orders").json()["orders"]] == ["Alex"]
    assert alex.get(f"/api/game/teams/orders/{joined.json()['id']}").status_code == 404
    assert len(client.get("/api/game/teams/orders").json()["orders"]) == 2


def test_a_leader_speaks_for_their_team(client):
    headers = key(client)
    alex, blaze = player(client, "Alex"), player(client, "Blaze")
    submit(client, alliances=True)
    allied = [TEAMS[0], TEAMS[1] | {"alliance": "Alpha"}, TEAMS[2]]
    beat(client, headers, allied)
    assert blaze.post("/api/game/teams/1/alliance/offers", json={"team": 2}).status_code == 403
    assert alex.post("/api/game/teams/2/alliance/offers", json={"team": 1}).status_code == 403  # not their team
    assert alex.post("/api/game/teams/1/alliance/offers", json={"team": 1}).status_code == 409
    assert alex.post("/api/game/teams/1/alliance/offers", json={"team": 2}).status_code == 200
    assert alex.delete("/api/game/teams/1/alliance").status_code == 200
    assert blaze.delete("/api/game/teams/1/alliance").status_code == 403
    assert blaze.put("/api/game/teams/1/leader", json={"player": "Blaze"}).status_code == 403
    assert alex.put("/api/game/teams/1/leader", json={"player": "Blaze"}).status_code == 200
    assert [order["kind"] for order in beat(client, headers, allied)] == ["ally_offer", "ally_leave", "leader"]

    submit(client, alliances=True, alliance_changing=False)
    assert alex.get("/api/game/teams/mine").json()["may_ally"] is False
    assert alex.post("/api/game/teams/1/alliance/offers", json={"team": 2}).json()["detail"] == "In this game alliances cannot change."
    assert client.delete("/api/game/teams/1/alliance").status_code == 200  # the host, whatever the setup says
    submit(client)
    assert alex.delete("/api/game/teams/1/alliance").json()["detail"] == "This game has no alliances."
