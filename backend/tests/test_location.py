from datetime import timedelta

import pytest

from app import location
from test_game import OTHER, WORLD, client, key  # noqa: F401  (client is the fixture)
from test_teams import player

HERE = {"name": "Alex", "dimension": "minecraft:overworld", "x": 10.5, "y": 64.0, "z": -3.25, "facing": "north",
        "target": {"x": 10, "y": 63, "z": -6, "block": "minecraft:stone", "name": "Stone"},
        "compass": {"biome": "minecraft:cherry_grove", "x": 120, "z": -340}}
THERE = {"name": "Blaze", "dimension": "minecraft:the_nether", "x": 1.0, "y": 30.0, "z": 2.0}


@pytest.fixture(autouse=True)
def nobody_watched():
    location.forget()
    yield
    location.forget()


def beat(client, headers):
    return client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()


def say(client, headers, *players, world=WORLD):
    return client.post("/api/game/locations", json={"world_id": world["world_id"], "players": list(players)}, headers=headers)


def test_a_player_who_asks_is_watched_and_then_shown_where_they_are(client):
    headers = key(client)
    alex = player(client, "Alex")
    assert beat(client, headers)["watching"] == []
    # asking is what has the game say it: nothing is known yet
    assert alex.get("/api/game/location").json() == {"place": None, "heard_at": None}
    assert beat(client, headers)["watching"] == ["alex"]
    assert say(client, headers, HERE).json() == {"watching": ["alex"]}
    shown = alex.get("/api/game/location").json()
    assert shown["heard_at"] and shown["place"] == {k: v for k, v in HERE.items() if k != "name"} | {"yaw": None, "biome": ""}  # an older game says neither
    # since mod 2.74.0 the game says the way they face in degrees and the biome they stand in
    assert say(client, headers, HERE | {"yaw": -62.5, "biome": "minecraft:cherry_grove"}).status_code == 200
    shown = alex.get("/api/game/location").json()["place"]
    assert (shown["yaw"], shown["biome"]) == (-62.5, "minecraft:cherry_grove")


def test_a_position_is_for_its_own_player_alone(client):
    headers = key(client)
    alex, blaze = player(client, "Alex"), player(client, "Blaze")
    beat(client, headers)
    alex.get("/api/game/location")
    # Blaze is not watched: what the game says of them is not kept
    assert say(client, headers, HERE, THERE).json() == {"watching": ["alex"]}
    assert blaze.get("/api/game/location").json()["place"] is None
    assert say(client, headers, HERE, THERE).json() == {"watching": ["alex", "blaze"]}
    assert blaze.get("/api/game/location").json()["place"]["dimension"] == "minecraft:the_nether"
    assert blaze.get("/api/game/location").json()["place"]["target"] is None
    assert blaze.get("/api/game/location").json()["place"]["compass"] is None  # no compass in hand
    assert alex.get("/api/game/location").json()["place"]["x"] == 10.5
    # the host has no place in the game, and nobody logged out is told anything
    assert client.get("/api/game/location").status_code == 403
    client.cookies.clear()
    assert client.get("/api/game/location").status_code == 401


def test_a_closed_window_stops_the_watching_and_an_old_position_is_not_shown(client, monkeypatch):
    headers = key(client)
    alex = player(client, "Alex")
    beat(client, headers)
    alex.get("/api/game/location")
    say(client, headers, HERE)
    real = location.now
    monkeypatch.setattr(location, "now", lambda: real() + timedelta(seconds=4))
    assert alex.get("/api/game/location").json()["place"] is None  # the game has gone quiet
    monkeypatch.setattr(location, "now", lambda: real() + timedelta(seconds=15))
    assert say(client, headers, HERE).json() == {"watching": []}
    assert beat(client, headers)["watching"] == []


def test_only_the_paired_world_says_where_players_are(client):
    headers = key(client)
    assert say(client, headers, HERE).status_code == 409  # no world is paired yet
    beat(client, headers)
    assert say(client, headers, HERE, world=OTHER).status_code == 409
    assert say(client, {"Authorization": "Bearer WRONG-KEY"}, HERE).status_code == 401
    assert say(client, headers).json() == {"watching": []}
