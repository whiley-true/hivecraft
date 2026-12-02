import re
from pathlib import Path

import pytest

from app import setup
from test_game import WORLD, client, key  # noqa: F401  (client is the fixture)

MOD = Path(__file__).resolve().parents[2] / "mod" / "src" / "main" / "java" / "com" / "whileytrue" / "hivecraft"
NUM = re.compile(r'new Num\("(\w+)", (\w+), (\w+), (\w+), (\w+)(?:, (\w+), (true|false))?\)')
CONSTANTS = {"MAX_TEAMS": 5, "MAX_HIVES": 5}


def test_nothing_saved_gives_the_defaults(client):
    answer = client.get("/api/game/setup").json()
    assert answer["saved"] is False
    assert answer["choices"]["max_players"] == 8
    assert len(answer["choices"]["teams"]) == 1


def test_the_form_names_every_setting_once(client):
    form = client.get("/api/game/setup/form").json()
    ids = [f["id"] for section in form["sections"] for f in section["fields"]]
    assert len(ids) == len(set(ids)) == len(setup.FIELDS)
    assert set(form["defaults"]) == set(ids) | {"teams", "alliance_names"}


def test_a_saved_setup_comes_back_and_reaches_the_game(client):
    headers = key(client)
    assert client.get("/api/game/pairing/setup", headers=headers).json() == {"saved": False, "setup": None}
    teams = [{"name": "Reds", "colour": "red", "leader": "Alice", "reserved_for": "Bob, Carol", "alliance": 1},
             {"name": "Blues", "colour": "blue", "hive": False}]
    saved = client.put("/api/game/setup", json={"world_name": "Arena", "seed": "", "pregeneration_radius": 0, "player_lives": 3,
                                               "alliances": True, "conditions": ["regicide", "time_limit"], "backups": "daily",
                                               "backups_per_day": "2", "raid_difficulty": 2.5, "teams": teams})
    assert saved.status_code == 200 and saved.json()["saved"] is True
    assert client.get("/api/game/setup").json()["choices"]["teams"][0]["reserved_for"] == ["Bob", "Carol"]

    game = client.get("/api/game/pairing/setup", headers=headers).json()["setup"]
    assert game["world"]["world_name"] == "Arena" and game["world"]["seed"] == "random"
    assert game["world"]["player_lives"] == 3 and game["world"]["team_lives"] == "none"
    assert game["system"]["pregeneration_radius"] == "off"
    assert game["system"]["backup_times"] == ["04:00", "16:00"] and "backup_hours" not in game["system"]
    assert game["system"]["team_limits"]["chunk_loading_turtles_per_team"] == 4
    assert game["teams"]["teams"][0] == {"team": 1, "name": "Reds", "colour": "red", "leader": "Alice",
                                         "reserved_for": ["Bob", "Carol"], "hive": True, "alliance": "Alpha"}
    assert game["teams"]["teams"][1]["leader"] == "random" and game["teams"]["teams"][1]["hive"] is False
    assert game["teams"]["starting_alliances"] == [{"name": "Alpha", "teams": [1]}]
    assert game["teams"]["server_slots"] == 8 and "whitelisted" not in game["teams"]
    assert game["teams"]["defeated_team"] == {"name": "Defeated", "players": "spectate", "hive": False}
    assert game["win_conditions"]["conditions"] == ["time_limit", "regicide"]
    assert game["win_conditions"]["tiebreakers"] == ["score", "population"] and "joint_winners" not in game["win_conditions"]
    assert game["hivecraft"]["raid_difficulty"] == 2.5 and game["hivecraft"]["rare_drop_percent"] == 5
    assert game["network"]["port"] == 25565 and game["network"]["api"]["api_storage_mb_per_team"] == 1000


def test_the_setup_is_only_for_the_key(client):
    client.put("/api/game/setup", json={})
    assert client.get("/api/game/pairing/setup").status_code == 401
    assert client.get("/api/game/pairing/setup", headers={"Authorization": "Bearer nope"}).status_code == 401


def test_what_is_wrong_is_named(client):
    answer = client.put("/api/game/setup", json={"max_players": 500, "difficulty": "peaceful", "bogus": 1, "view_distance": 10.5,
                                                "world_name": " ", "teams": [{"name": "", "leader": "not a name"}]})
    assert answer.status_code == 422
    said = " ".join(answer.json()["detail"])
    for part in ("Players in the game", "Difficulty", "bogus", "View distance", "World name", "Team 1"):
        assert part in said
    assert client.get("/api/game/setup").json()["saved"] is False


def test_hives_are_never_fewer_than_the_teams_that_may_have_one(client):
    teams = [{"name": f"T{n}", "colour": colour} for n, colour in enumerate(setup.COLOURS[:3])]
    assert client.put("/api/game/setup", json={"teams": teams}).json()["choices"]["max_hives"] == 3


def test_the_sliders_are_the_mods():
    """Every Num in the mod's Java (the settings a host may change while the world runs) has a field here
    with the same range, step and start. The rest of a setup is defined here alone."""
    if not MOD.is_dir():
        pytest.skip("the mod's sources are not here")
    found = {}
    for source in (MOD / "world" / "SystemSettings.java",):
        for name, low, high, step, start, divisor, off in NUM.findall(source.read_text(encoding="utf-8")):
            number = lambda text: CONSTANTS[text] if text in CONSTANTS else int(text)
            found[name] = (number(low), number(high), number(step), number(start), int(divisor or 1), off == "true")
    assert len(found) > 15
    for name, (low, high, step, start, divisor, off) in found.items():
        field = setup.FIELDS.get(name)
        assert field is not None, f"{name} is a setting in the mod and not in the app"
        assert (field.low, field.high, field.step, field.start) == pytest.approx((low / divisor, high / divisor, step / divisor, start / divisor)), name
        assert bool(field.off) == off, name
