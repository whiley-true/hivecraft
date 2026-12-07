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
                                                         "may_ally": False, "may_hand_over": False, "manages": True, "alliances": True}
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
    assert alex.get("/api/game/teams/mine").json() | {"may_ally": 0, "alliances": 0} == {"role": "player", "team": 1, "leader": True, "may_join": False, "may_switch": True,
                                                                                         "may_ally": 0, "may_hand_over": True, "manages": False, "alliances": 0}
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
    # an offer the game says was made can be withdrawn by the leader who made it, and no other
    assert alex.delete("/api/game/teams/1/alliance/offers/2").status_code == 409  # the game has sent none
    offered = [TEAMS[0], TEAMS[1] | {"alliance": "Alpha"}, TEAMS[2] | {"offers": [1]}]
    beat(client, headers, offered)
    assert blaze.delete("/api/game/teams/1/alliance/offers/2").status_code == 403
    assert alex.delete("/api/game/teams/2/alliance/offers/1").status_code == 403  # not their team
    assert alex.delete("/api/game/teams/1/alliance/offers/9").status_code == 404
    assert alex.delete("/api/game/teams/1/alliance/offers/2").status_code == 200
    assert beat(client, headers, offered)[-1] | {"id": 0} == {"id": 0, "kind": "ally_withdraw", "team": 1, "to": 2}

    submit(client, alliances=True, alliance_changing=False)
    assert alex.get("/api/game/teams/mine").json()["may_ally"] is False
    assert alex.post("/api/game/teams/1/alliance/offers", json={"team": 2}).json()["detail"] == "In this game alliances cannot change."
    assert client.delete("/api/game/teams/1/alliance").status_code == 200  # the host, whatever the setup says
    submit(client)
    assert alex.delete("/api/game/teams/1/alliance").json()["detail"] == "This game has no alliances."


def test_the_game_tells_the_app_its_clock(client):
    headers = key(client)
    assert client.get("/api/game/clock").json() == {"clock": None}
    beat(client, headers, clock={"day": 3, "time": 6000, "played_ticks": 48000, "forfeit_ticks": 1200, "difficulty": 2.5})
    told = client.get("/api/game/clock").json()["clock"]
    assert told | {"heard_at": 0} == {"day": 3, "time": 6000, "played_ticks": 48000, "forfeit_ticks": 1200, "difficulty": 2.5,
                                      "game_ticks_left": None, "heard_at": 0}
    # a heartbeat without one keeps what the app has; a game not yet begun sends only the day and the time
    beat(client, headers)
    assert client.get("/api/game/clock").json()["clock"]["day"] == 3
    beat(client, headers, clock={"day": 1, "time": 0})
    assert client.get("/api/game/clock").json()["clock"] | {"heard_at": 0} == {
        "day": 1, "time": 0, "played_ticks": None, "forfeit_ticks": None, "difficulty": None, "game_ticks_left": None, "heard_at": 0}
    # with a time limit among the ways to win, the time left of the game's length is counted from the time played
    submit(client, conditions=["time_limit"], length_days=10)
    beat(client, headers, clock={"day": 3, "time": 6000, "played_ticks": 48000})
    assert client.get("/api/game/clock").json()["clock"]["game_ticks_left"] == 10 * 24000 - 48000
    assert client.post("/api/game/heartbeat", json=WORLD | {"clock": {"day": 0, "time": 24000}}, headers=headers).status_code == 422
    assert TestClient(app).get("/api/game/clock").status_code == 401
    key(client)  # a new key lets go of the world, and of its clock
    assert client.get("/api/game/clock").json() == {"clock": None}


def test_a_team_sees_its_own_chest_and_hive_and_no_other(client):
    headers = key(client)
    alex, casey = player(client, "Alex"), player(client, "Casey")
    beat(client, headers)
    # until the game says what the teams have, nothing is known
    assert alex.get("/api/game/teams/1/chest").json() == {"team": 1, "name": "Reds", "chest": None}
    assert alex.get("/api/game/teams/1/hive").json()["known"] is False
    reds = {"team": 1, "hive": {"founded": True, "modules": ["rc", "gps"]},
            "chest": {"rows": 3, "slots": [{"slot": 2, "item": "minecraft:iron_ingot", "name": "Iron Ingot", "count": 7}]}}
    blues = {"team": 2, "hive": {"founded": False, "modules": [], "components": ["power", "storage"]}, "chest": {"rows": 3, "slots": []}}
    beat(client, headers, holdings=[reds, blues])
    # the HiveMind's four components: which a team has made, where the game says (an older game does not)
    assert [(part["id"], part["made"]) for part in casey.get("/api/game/teams/2/hive").json()["parts"]] == [("power", True), ("computer", False), ("storage", True), ("peripheral", False)]
    assert [part["made"] for part in alex.get("/api/game/teams/1/hive").json()["parts"]] == [None] * 4
    assert len(alex.get("/api/game/teams/1/hive").json()["hivemind"]) == 8
    assert alex.get("/api/game/teams/1/chest").json() == {"team": 1, "name": "Reds", "chest": reds["chest"]}
    card = alex.get("/api/game/teams/1/hive").json()
    assert card["known"] and card["founded"] and len(card["modules"]) == 21
    assert [module["id"] for module in card["modules"] if module["fitted"]] == ["rc", "gps"]
    automation = next(module for module in card["modules"] if module["id"] == "automation")
    assert automation["advanced"] and automation["requires"] == ["rc", "crafting"] and not automation["fitted"]
    # another team's is not theirs to see; the host sees every team's; nobody sees one the game has not
    assert alex.get("/api/game/teams/2/chest").status_code == 403 and alex.get("/api/game/teams/2/hive").status_code == 403
    assert casey.get("/api/game/teams/2/hive").json()["founded"] is False and casey.get("/api/game/teams/1/chest").status_code == 403
    assert client.get("/api/game/teams/1/chest").json()["chest"]["slots"][0]["count"] == 7
    assert client.get("/api/game/teams/9/chest").status_code == 404 and client.get("/api/game/teams/0/hive").status_code == 404
    assert TestClient(app).get("/api/game/teams/1/chest").status_code == 401
    # a heartbeat without them keeps what the app has; a new key lets go of them with the world
    beat(client, headers)
    assert alex.get("/api/game/teams/1/chest").json()["chest"] == reds["chest"]
    key(client)
    assert client.get("/api/game/teams/1/chest").status_code == 404


def test_the_modules_components_are_the_mods_recipes():
    """What the app says a module takes is what the mod's recipe for it takes."""
    import json
    from collections import Counter
    from pathlib import Path

    recipes = Path(__file__).resolve().parents[2] / "mod/src/main/resources/data/hivecraft/recipe"

    def takes(name: str) -> Counter:
        recipe = json.loads((recipes / f"{name}.json").read_text(encoding="utf-8"))
        return Counter(recipe["key"][letter].get("item") or "#" + recipe["key"][letter]["tag"] for row in recipe["pattern"] for letter in row if letter != " ")

    for id_, _name, advanced, _requires, _what in teams.MODULES:
        said = [teams.ADVANCED_CASING if advanced else teams.CASING] + teams.PARTS[id_]
        assert Counter({item: count for count, item, _ in said}) == takes(f"{id_}_module"), id_
    for casing, said in teams.CASINGS.items():
        assert Counter({item: count for count, item, _ in said}) == takes(casing), casing
    for id_, _name, _what, said in teams.HIVE_PARTS:
        assert Counter({item: count for count, item, _ in said}) == takes(f"hivemind_{id_}_component"), id_
    assert Counter({item: count for count, item, _ in teams.HIVEMIND}) == takes("hivemind")


def test_a_leader_renames_their_team(client):
    submit(client)
    headers = key(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    assert alex.put("/api/game/teams/1/name", json={"name": "Crimson"}).status_code == 409  # no game is running
    beat(client, headers)
    assert blaze.put("/api/game/teams/1/name", json={"name": "Crimson"}).status_code == 403  # on the team, and not its leader
    assert casey.put("/api/game/teams/1/name", json={"name": "Crimson"}).status_code == 403  # another team's leader
    assert alex.put("/api/game/teams/9/name", json={"name": "Crimson"}).status_code == 404
    assert client.put("/api/game/teams/0/name", json={"name": "Fallen"}).status_code == 409  # the team of the defeated is nobody's
    # a name by the setup's rule, and no other team's
    for wrong in ("", "   ", "x" * 41, "two\nlines"):
        assert alex.put("/api/game/teams/1/name", json={"name": wrong}).status_code == 422
    assert alex.put("/api/game/teams/1/name", json={"name": "blues "}).json()["detail"] == "Another team is called blues."
    assert alex.put("/api/game/teams/1/name", json={"name": "Reds"}).status_code == 409  # its name already
    asked = alex.put("/api/game/teams/1/name", json={"name": "  Crimson "})
    assert asked.status_code == 200 and asked.json()["kind"] == "rename" and asked.json()["status"] == "waiting"
    assert client.put("/api/game/teams/2/name", json={"name": "Navy"}).status_code == 200  # the host renames any
    assert [order | {"id": 0} for order in beat(client, headers)] == [{"id": 0, "kind": "rename", "team": 1, "name": "Crimson"}, {"id": 0, "kind": "rename", "team": 2, "name": "Navy"}]
    # the game says it is done, and sends the team under its new name: the setup keeps the one it was given
    renamed = [TEAMS[0], TEAMS[1] | {"name": "Crimson"}, TEAMS[2]]
    beat(client, headers, renamed, results=[{"id": asked.json()["id"], "ok": True, "message": "Reds are now called Crimson."}])
    assert alex.get(f'/api/game/teams/orders/{asked.json()["id"]}').json()["status"] == "done"
    assert [team["name"] for team in alex.get("/api/game/teams").json()["teams"]] == ["Defeated", "Crimson", "Blues"]
    # Game Config gives the team by its name now, and the setup's beside it
    assert [(team["name"], team["was"]) for team in alex.get("/api/game/setup/summary").json()["teams"]] == [("Crimson", "Reds"), ("Blues", None)]
