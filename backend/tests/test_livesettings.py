from app import livesettings, setup
from test_game import WORLD, client, key  # noqa: F401  (client is the fixture)
from test_teams import player, submit


def test_the_host_changes_a_running_worlds_settings_in_the_app(client):
    headers = key(client)
    assert client.get("/api/game/settings").json() == {"submitted": False, "running": False, "settings": [], "changeable": [], "choices": {}, "sent": 0, "restart": False}
    assert client.put("/api/game/settings", json={"values": {"view_distance": 12}}).status_code == 409  # nothing is submitted yet
    submit(client)
    shown = client.get("/api/game/settings").json()
    assert shown["submitted"] and not shown["running"]
    assert [each["id"] for each in shown["settings"]] == livesettings.ORDER and set(livesettings.ORDER) == setup.LIVE
    assert all(len(each["help"]) > 10 and each["low"] <= each["value"] <= each["high"] for each in shown["settings"])

    stamp = client.get("/api/game/pairing/setup", headers=headers).json()["stamp"]
    beat = lambda: client.post("/api/game/heartbeat", json=WORLD | {"setup_stamp": stamp}, headers=headers).json()  # noqa: E731
    assert beat()["setup_current"] is True

    # the game runs: each change is an order, the setup the world would take holds it, and the game is not held
    changed = client.put("/api/game/settings", json={"values": {"view_distance": 12, "pocket_computers_per_team": 0}}).json()
    assert changed["sent"] == 2 and changed["running"] and changed["restart"] is False
    assert {each["id"]: each["value"] for each in changed["settings"]}["view_distance"] == 12
    answer = beat()
    assert answer["setup_current"] is True
    assert [(order["kind"], order["setting"], order["value"]) for order in answer["orders"]] == [("setting", "view_distance", 12), ("setting", "pocket_computers_per_team", 0)]
    game = client.get("/api/game/pairing/setup", headers=headers).json()
    assert game["stamp"] == stamp and game["setup"]["system"]["view_distance"] == 12
    assert game["setup"]["system"]["team_limits"]["pocket_computers_per_team"] == "unlimited"
    saved = client.get("/api/game/setup").json()
    assert saved["choices"]["view_distance"] == 12 and saved["submitted_is_draft"] is True

    # a setting sent as it stands is no order
    assert client.put("/api/game/settings", json={"values": {"view_distance": 12}}).json()["sent"] == 0

    # what is fixed once the world is created, what is no setting, and what is out of range are refused
    for values in ({"max_hives": 3}, {"seed": 1}, {"nonsense": 1}, {"view_distance": 999}, {"view_distance": 12.5}):
        assert client.put("/api/game/settings", json={"values": values}).status_code == 422, values


def test_a_draft_changed_since_keeps_its_changes_and_takes_the_setting(client):
    key(client)
    submit(client)
    client.put("/api/game/setup", json=client.get("/api/game/setup").json()["choices"] | {"world_name": "Later"})
    assert client.put("/api/game/settings", json={"values": {"simulation_distance": 6}}).json()["sent"] == 0  # no game is running
    saved = client.get("/api/game/setup").json()
    assert saved["choices"]["world_name"] == "Later" and saved["choices"]["simulation_distance"] == 6
    assert saved["submitted_world_name"] == "Arena" and saved["submitted_is_draft"] is False


def test_submitting_a_draft_that_differs_only_in_these_hands_them_to_the_game(client):
    headers = key(client)
    submit(client)
    stamp = client.get("/api/game/pairing/setup", headers=headers).json()["stamp"]
    beat = lambda: client.post("/api/game/heartbeat", json=WORLD | {"setup_stamp": stamp}, headers=headers).json()  # noqa: E731
    beat()
    submit(client, turtles_per_team=45)
    answer = beat()
    assert answer["setup_current"] is True
    assert [(order["kind"], order["setting"], order["value"]) for order in answer["orders"]] == [("setting", "turtles_per_team", 45)]


def test_only_the_host_changes_them(client):
    key(client)
    submit(client)
    alex = player(client, "Alex")
    assert alex.get("/api/game/settings").status_code == 403
    assert alex.put("/api/game/settings", json={"values": {"view_distance": 12}}).status_code == 403


def test_what_else_is_changeable_is_taken_and_needs_the_world_restarted(client):
    headers = key(client)
    submit(client)
    shown = client.get("/api/game/settings").json()
    assert set(shown["changeable"]) == setup.CHANGEABLE and shown["choices"]["world_name"] == "Arena"
    stamp = client.get("/api/game/pairing/setup", headers=headers).json()["stamp"]
    beat = lambda: client.post("/api/game/heartbeat", json=WORLD | {"setup_stamp": stamp}, headers=headers).json()  # noqa: E731
    assert beat()["setup_current"] is True

    changed = client.put("/api/game/settings", json={"values": {"api_requests_per_minute_per_team": shown["choices"]["api_requests_per_minute_per_team"] + setup.FIELDS["api_requests_per_minute_per_team"].step,
                                                               "difficulty": "hard", "view_distance": 14}}).json()
    assert changed["restart"] is True and changed["sent"] == 1  # the view distance goes to the game now; the rest wait for its restart
    assert changed["choices"]["difficulty"] == "hard"
    answer = beat()
    assert answer["setup_current"] is False and [order["setting"] for order in answer["orders"]] == ["view_distance"]
    game = client.get("/api/game/pairing/setup", headers=headers).json()
    assert game["stamp"] != stamp and game["setup"]["world"]["difficulty"] == "hard"
    assert client.get("/api/game/setup").json()["submitted_is_draft"] is True

    # a value a setting cannot have is refused as the Set up game page refuses it, and nothing is changed
    assert client.put("/api/game/settings", json={"values": {"difficulty": "peaceful"}}).status_code == 422
    assert client.put("/api/game/settings", json={"values": {"world_name": "Other"}}).status_code == 422
    assert client.get("/api/game/settings").json()["choices"]["difficulty"] == "hard"
