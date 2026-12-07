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
    ids += [f["id"] for f in form["size"]]
    assert len(ids) == len(set(ids)) == len(setup.FIELDS)
    assert set(form["defaults"]) == set(ids) | {"teams", "alliance_names", "defeated_team", "starting_players"}


def test_a_saved_setup_comes_back_and_reaches_the_game(client):
    headers = key(client)
    assert client.get("/api/game/pairing/setup", headers=headers).json() == {"saved": False, "setup": None, "stamp": None}
    teams = [{"name": "Reds", "colour": "red", "leader": "Alice", "reserved_for": "Bob, Carol", "alliance": 1,
              "flag": {"id": 7, "name": "reds.png", "size": 10}},
             {"name": "Blues", "colour": "blue", "hive": False}]
    saved = client.put("/api/game/setup", json={"world_name": "Arena", "seed": "", "pregeneration_radius": 0, "player_lives": 3,
                                               "alliances": True, "alliance_names": ["Alpha", ""], "max_starting_spectators": 3,
                                               "chunk_loading_turtles_per_team": 0, "conditions": ["regicide", "time_limit"], "backups": "daily",
                                               "backups_per_day": "2", "raid_difficulty": 2.5, "teams": teams})
    assert saved.status_code == 200 and saved.json()["saved"] is True
    # a draft reaches no game, and is not submitted until every page is approved
    assert client.get("/api/game/pairing/setup", headers=headers).json() == {"saved": False, "setup": None, "stamp": None}
    assert client.post("/api/game/setup/submit").status_code == 409
    approved = client.put("/api/game/setup", json=saved.json()["choices"] | {"approved": setup.SECTION_IDS}).json()
    assert approved["approved"] == setup.SECTION_IDS and approved["submitted_at"] is None
    submitted = client.post("/api/game/setup/submit").json()
    assert submitted["submitted_world_name"] == "Arena" and submitted["submitted_is_draft"] is True
    assert client.get("/api/game/setup").json()["choices"]["teams"][0]["reserved_for"] == ["Bob", "Carol"]

    game = client.get("/api/game/pairing/setup", headers=headers).json()["setup"]
    assert game["world"]["world_name"] == "Arena" and game["world"]["seed"] == "random"
    assert game["world"]["player_lives"] == 3 and game["world"]["team_lives"] == "none"
    assert game["system"]["pregeneration_radius"] == "off"
    assert game["system"]["backup_times"] == ["04:00", "16:00"] and "backup_hours" not in game["system"]
    # 0 is "not allowed": the game is told so in its own words
    assert game["system"]["team_limits"]["chunk_loading_turtles"] is False and "chunk_loading_turtles_per_team" not in game["system"]["team_limits"]
    assert game["teams"]["spectators"] is True and game["teams"]["max_starting_spectators"] == 3
    assert game["teams"]["teams"][0] == {"team": 1, "name": "Reds", "colour": "red", "leader": "Alice",
                                         "reserved_for": ["Bob", "Carol"], "hive": True, "alliance": "Alpha",
                                         "flag": {"id": 7, "name": "reds.png"}}
    assert game["teams"]["teams"][1]["leader"] == "random" and game["teams"]["teams"][1]["hive"] is False
    assert game["teams"]["starting_alliances"] == [{"name": "Alpha", "teams": [1]}, {"name": "Bravo", "teams": []}]
    assert game["teams"]["server_slots"] == 11 and "whitelist" not in game["teams"]
    assert game["teams"]["defeated_team"] == {"name": "Defeated", "players": "spectate", "hive": False, "colour": "black", "leader": "first_to_join"}
    assert game["win_conditions"]["conditions"] == ["time_limit", "regicide"] and game["win_conditions"]["after_win"] == "continue"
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
    for part in ("Max Players in the Game", "Difficulty", "bogus", "View distance", "World name", "Team 1"):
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
        if name == "chunk_loading_turtles_per_team":
            low = 0  # the app's 0 is the mod's "chunk_loading_turtles": false, which game_json writes for it
        assert (field.low, field.high, field.step, field.start) == pytest.approx((low / divisor, high / divisor, step / divisor, start / divisor)), name
        assert bool(field.off) == off, name
    # what can still be changed in a running world is the mod's numbers less the ones it locks
    constants = dict(re.findall(r'(\w+) = new Num\("(\w+)"', source.read_text(encoding="utf-8")))
    locked = re.search(r"LOCKED = Set\.of\(([^)]*)\)", source.read_text(encoding="utf-8")).group(1)
    assert setup.LIVE == set(found) - {constants[name.strip()] for name in locked.split(",")}
    # and all of it is marked changeable on the page, with what else is meant to be
    assert setup.LIVE <= setup.CHANGEABLE


def test_a_draft_changed_after_submitting_is_not_what_the_game_gets(client):
    headers = key(client)
    client.put("/api/game/setup", json={"world_name": "First", "approved": setup.SECTION_IDS})
    client.post("/api/game/setup/submit")
    changed = client.put("/api/game/setup", json={"world_name": "Second"}).json()
    assert changed["approved"] == setup.SECTION_IDS  # approvals stay when none are sent
    assert changed["submitted_world_name"] == "First" and changed["submitted_is_draft"] is False
    assert client.get("/api/game/pairing/setup", headers=headers).json()["setup"]["world"]["world_name"] == "First"
    assert client.put("/api/game/setup", json={"approved": ["nonsense"]}).status_code == 422


def test_the_pages_are_in_the_order_they_are_filled_in_and_every_setting_is_described(client):
    form = client.get("/api/game/setup/form").json()
    assert [section["id"] for section in form["sections"]] == setup.SECTION_IDS == ["performance", "teams", "world", "victory", "mod", "network"]
    assert all(len(f["help"]) > 10 for section in form["sections"] for f in section["fields"])
    assert [f["id"] for f in form["size"]] == ["max_hives", "max_players", "max_starting_spectators"]
    assert form["sections"][0]["fields"][0]["id"] == "view_distance"
    by_id = {f["id"]: f for section in form["sections"] for f in section["fields"]}
    assert by_id["view_distance"]["changeable"] and by_id["view_distance"]["live"] and not by_id["seed"]["changeable"]
    assert by_id["difficulty"]["changeable"] and not by_id["difficulty"]["live"] and set(by_id["difficulty"]["options"]) == {"normal", "hard"}
    assert by_id["starving_to_death"]["says"]["false"] and set(by_id["conditions"]["says"]) == set(by_id["conditions"]["options"])


def test_a_setup_saved_before_the_settings_changed_still_opens():
    old = setup.defaults() | {"whitelist": True, "whitelisted": ["Bob"], "after_win": "end", "difficulty": "easy", "spectators": True,
                              "defeated_players": "reassign", "defeated_players_join": "victor",
                              "teams": [{"name": "Reds", "colour": "red", "leader": "", "reserved_for": [], "hive": True, "alliance": 0}]}
    values = setup.known(old)
    assert "whitelist" not in values and "after_win" not in values and values["difficulty"] == "normal"
    assert values["teams"][0]["name"] == "Reds" and values["teams"][0]["flag"] is None
    assert values["defeated_players_join"] == "losing"  # joining the team that beat them is no longer a choice
    assert setup.checked(values)["world_name"] == "HiveCraft"


def test_alliances_are_the_ones_named_and_a_team_can_only_join_one_there_is(client):
    teams = [{"name": "Reds", "colour": "red", "alliance": 2}]
    assert client.put("/api/game/setup", json={"alliances": True, "alliance_names": ["North"], "teams": teams}).status_code == 422
    assert client.put("/api/game/setup", json={"alliance_names": ["a", "b", "c", "d", "e", "f"]}).status_code == 422
    assert client.put("/api/game/setup", json={"alliance_names": ["North", "north"]}).status_code == 422
    saved = client.put("/api/game/setup", json={"alliances": True, "alliance_names": ["North", "South"], "teams": teams})
    assert saved.status_code == 200 and saved.json()["choices"]["alliance_names"] == ["North", "South"]


def test_a_way_to_win_brings_its_own_settings_and_no_others(client):
    headers = key(client)
    sent = {"conditions": ["regicide", "capture_the_flag"], "regicide_rule": "headcount", "regent_headcount": 2,
            "flags_for_victory": 5, "players_carry_flags": False, "mob_difficulty_cap": 0, "approved": setup.SECTION_IDS}
    assert client.put("/api/game/setup", json=sent).status_code == 200
    client.post("/api/game/setup/submit")
    game = client.get("/api/game/pairing/setup", headers=headers).json()["setup"]
    win = game["win_conditions"]
    assert win["conditions"] == ["capture_the_flag", "regicide"]  # in the page's order
    assert (win["regicide_rule"], win["regent_headcount"], win["flags_for_victory"], win["players_carry_flags"]) == ("headcount", 2, 5, False)
    assert not {"score_goal", "complete_kill", "length_days", "wonder_random_build", "stalemate"} & set(win)
    assert game["hivecraft"]["mob_difficulty_cap"] == "unlimited"
    # 0 lifts a limit, and is written so: scanners, raiders, potions of trespass
    free = setup.game_json(setup.defaults() | {"geo_scanners_per_team": 0, "environment_detectors_per_team": 0, "max_raiders": 0,
                                               "enemy_colony_entry": "off", "potion_of_trespass": True, "trespass_potions_per_team": 0})
    assert free["system"]["team_limits"]["geo_scanners_per_team"] == free["system"]["team_limits"]["environment_detectors_per_team"] == "unlimited"
    assert free["hivecraft"]["raids"]["max_raiders"] == free["hivecraft"]["colony"]["trespass_potions_per_team"] == "unlimited"
    assert client.put("/api/game/setup", json={"max_raiders": 3}).status_code == 422  # MineColonies takes 6 at least
    assert client.put("/api/game/setup", json={"max_raiders": 6}).status_code == 200
    # how a limited switch of teams is limited reaches the game only while switching is limited; the host has no commands unless given them
    plain = setup.game_json(setup.defaults())
    assert "team_switching_limit" not in plain["teams"] and plain["world"]["host_commands"] is False
    limited = setup.game_json(setup.defaults() | {"team_switching": "limited", "team_switching_limit": "host", "host_commands": True})
    assert limited["teams"]["team_switching_limit"] == "host" and limited["world"]["host_commands"] is True
    assert client.put("/api/game/setup", json={"conditions": ["conquest"]}).status_code == 422
    # exodus has its own settings, which reach the game only while it is a way to win
    assert "exodus_colonists" not in plain["win_conditions"]
    leaving = setup.game_json(setup.defaults() | {"conditions": ["exodus"], "exodus_colonists": 80, "exodus_ship": "random"})["win_conditions"]
    assert leaving["exodus_after_days"] == 50 and leaving["exodus_colonists"] == 80 and leaving["exodus_ship"] == "random"
    assert client.put("/api/game/setup", json={"raid_nights_minimum": 20, "raid_nights_average": 14}).status_code == 422
    # raids off: none of their settings reach the game; alliances off: nor whether they can change
    off = setup.game_json(setup.defaults() | {"raids": False, "conditions": ["technology"]})
    assert off["hivecraft"]["raids"] == {"raids": False} and "raid_difficulty" not in off["hivecraft"] and "alliance_changing" not in off["teams"]
    assert off["win_conditions"]["complete_tech_tree"] is True and off["win_conditions"]["tradeable_technologies"] is False
    on = setup.game_json(setup.defaults() | {"alliances": True, "alliance_changing": False})
    assert on["teams"]["alliance_changing"] is False and on["hivecraft"]["raids"]["max_raiders"] == 80
    # a setup from before: ways to win that are gone are dropped, a number out of its new range starts again
    old = setup.known(setup.defaults() | {"conditions": ["conquest", "score"], "mob_difficulty_cap": 250, "stalemate": "draw"})
    assert old["conditions"] == ["score"] and old["mob_difficulty_cap"] == 0 and "stalemate" not in old


def test_a_draft_and_a_submitted_setup_can_be_deleted(client):
    headers = key(client)
    assert client.delete("/api/game/setup/draft").json()["saved"] is False  # nothing to delete is not an error
    client.put("/api/game/setup", json={"world_name": "First", "approved": setup.SECTION_IDS})
    client.post("/api/game/setup/submit")
    client.put("/api/game/setup", json={"world_name": "Second", "approved": []})
    # the draft goes back to what was submitted
    back = client.delete("/api/game/setup/draft").json()
    assert back["choices"]["world_name"] == "First" and back["submitted_is_draft"] is True and back["approved"] == setup.SECTION_IDS
    # the submitted setup goes, and a draft that differs stays
    client.put("/api/game/setup", json={"world_name": "Second"})
    left = client.delete("/api/game/setup/submitted").json()
    assert left["submitted_at"] is None and left["saved"] is True and left["choices"]["world_name"] == "Second"
    assert client.get("/api/game/pairing/setup", headers=headers).json() == {"saved": False, "setup": None, "stamp": None}
    # a draft that is the submitted setup goes with it
    client.put("/api/game/setup", json={"world_name": "Third", "approved": setup.SECTION_IDS})
    client.post("/api/game/setup/submit")
    assert client.delete("/api/game/setup/submitted").json()["saved"] is False


def test_raid_lists_and_colony_protection_reach_the_game(client):
    pack = Path(__file__).resolve().parents[2] / "pack" / "config" / "mccustomraids-raids.json"
    if pack.is_file():  # the raid types offered are the pack's
        import json
        assert {raid["id"]: raid["displayName"] for raid in json.loads(pack.read_text(encoding="utf-8"))["raidTypes"]} == setup.RAID_TYPES
        for raid in json.loads(pack.read_text(encoding="utf-8"))["raidTypes"]:  # and each starts as the pack sends it
            mobs = list(dict.fromkeys(entry["entityId"] for wave in raid["waves"] for entry in wave["spawnEntries"]))
            assert (mobs, raid["minColonyRaidLevel"], raid["weight"]) == setup.RAID_DEFAULTS[raid["id"]]
    sent = {"raid_protected_mods": "Mekanism, computercraft,mekanism", "raid_protected_blocks": ["minecraft:iron_door"], "raid_types": ["horde", "shamble"],
            "horde_mobs": ["minecraft:witch", "minecraft:zombie"], "horde_level": 30, "shamble_by_day": True, "crawl_weight": 20,
            "no_colony_explosions": False, "mob_explosions": False, "enemy_colony_entry": "off", "potion_of_trespass": True,
            "defeated_team": {"flag": {"id": 3, "name": "skull.png"}, "war_cry": None}}
    saved = client.put("/api/game/setup", json=sent)
    assert saved.status_code == 200 and saved.json()["choices"]["raid_protected_mods"] == ["mekanism", "computercraft"]
    game = setup.game_json(saved.json()["choices"])
    assert game["hivecraft"]["raids"]["raid_types"] == ["shamble", "horde"] and game["hivecraft"]["raids"]["raid_protected_blocks"] == ["minecraft:iron_door"]
    colony = game["hivecraft"]["colony"]
    assert colony == {"no_colony_explosions": False, "mob_explosions": False, "players_harm_colonists": True, "enemy_colony_entry": "off",
                      "potion_of_trespass": True, "trespass_potions_per_team": 4}
    assert game["teams"]["defeated_team"]["flag"] == {"id": 3, "name": "skull.png"} and "war_cry" not in game["teams"]["defeated_team"]
    assert "mob_explosions" not in setup.game_json(setup.defaults())["hivecraft"]["colony"]
    started = client.put("/api/game/setup", json={"starting_players": ["Alice", "bob", "ALICE"]}).json()["choices"]
    assert started["starting_players"] == ["ALICE", "bob"] and setup.game_json(started)["teams"]["starting_players"] == ["ALICE", "bob"]
    assert client.put("/api/game/setup", json={"starting_players": ["not a name"]}).status_code == 422
    for wrong in ({"raid_protected_mods": "not a mod!"}, {"raid_protected_blocks": "iron_door"}, {"raid_types": ["pirates"]}, {"defeated_team": {"flag": "x"}}):
        assert client.put("/api/game/setup", json=wrong).status_code == 422, wrong
    assert "hivecraft" in setup.defaults()["raid_protected_mods"]


def test_each_raid_has_its_own_rules_and_the_rest_of_the_new_settings_reach_the_game(client):
    sent = {"raid_types": ["horde", "shamble"], "horde_mobs": ["minecraft:witch", "minecraft:zombie"], "horde_level": 30, "shamble_by_day": True,
            "crawl_weight": 20, "commands": "starting_vote", "enemy_colony_entry": "drain", "colony_drain_kills": False,
            "hive_officers": 4, "officers_enchant_equipment": False, "pocket_computers": False, "geo_scanners_per_team": 0}
    assert client.put("/api/game/setup", json=sent).status_code == 200
    game = setup.game_json(client.get("/api/game/setup").json()["choices"])
    rules = game["hivecraft"]["raids"]["raid_rules"]
    assert list(rules) == ["shamble", "horde"]  # a raid that cannot come has no rules: crawl's weight is not sent
    assert rules["horde"] == {"mobs": ["minecraft:zombie", "minecraft:witch"], "min_colony_level": 30, "weight": 3, "by_day": False}
    assert rules["shamble"] == {"mobs": ["minecraft:zombie", "minecraft:husk"], "min_colony_level": 1, "weight": 10, "by_day": True}
    assert game["world"]["commands"] == "starting_vote" and game["world"]["command_vote_percent"] == 51
    assert game["hivecraft"]["colony"]["colony_drain_kills"] is False
    assert game["hivecraft"]["officers"] == {"hive_officers": 4, "officers_enchant_equipment": False}
    assert game["system"]["team_limits"]["geo_scanners_per_team"] == "unlimited" and "pocket_computers_per_team" not in game["system"]["team_limits"]
    assert game["hivecraft"]["pocket_computers"] is False and setup.defaults()["pocket_computers"] is True
    start = setup.defaults()
    assert start["forfeit_days"] == 21 and start["hive_officers"] == 10 and start["colony_drain_kills"] is True
    assert "colony_drain_kills" not in setup.game_json(start)["hivecraft"]["colony"]  # entry is not "drain": the drain's settings are not sent
    assert client.put("/api/game/setup", json={"horde_mobs": ["minecraft:pig"]}).status_code == 422


def test_the_game_is_told_when_its_setup_was_changed_in_the_app(client):
    headers = key(client)
    world = {"world_id": "11111111-1111-1111-1111-111111111111", "world_name": "First"}
    beat = lambda **more: client.post("/api/game/heartbeat", json=world | more, headers=headers).json()  # noqa: E731
    assert beat() == {"status": "ok", "setup_current": True, "frozen": False, "restart": False, "orders": [], "spectators": [], "watching": [], "waypoints": [], "deaths": [], "waystones_hidden": {}, "map_pull": [], "record_views": 0}  # a game that keeps no stamp is never held
    assert beat(setup_stamp="anything") == {"status": "ok", "setup_current": True, "frozen": False, "restart": False, "orders": [], "spectators": [], "watching": [], "waypoints": [], "deaths": [], "waystones_hidden": {}, "map_pull": [], "record_views": 0}  # nothing is submitted: nothing to differ from
    client.put("/api/game/setup", json={"world_name": "First", "approved": setup.SECTION_IDS})
    client.post("/api/game/setup/submit")
    stamp = client.get("/api/game/pairing/setup", headers=headers).json()["stamp"]
    assert beat(setup_stamp=stamp)["setup_current"] is True and client.get("/api/game").json()["world"]["setup_current"] is True
    # a draft is not a change: only a submitted setup is
    client.put("/api/game/setup", json={"world_name": "First", "player_lives": 3, "approved": setup.SECTION_IDS})
    assert beat(setup_stamp=stamp)["setup_current"] is True
    client.post("/api/game/setup/submit")
    assert beat(setup_stamp=stamp)["setup_current"] is False and client.get("/api/game").json()["world"]["setup_current"] is False
    # held until the host restarts it, unless App config says a world restarts by itself
    assert beat(setup_stamp=stamp)["restart"] is False
    assert client.put("/api/config", json={"restart_on_setup_change": True}).json()["restart_on_setup_change"] is True
    assert beat(setup_stamp=stamp)["restart"] is True
    # the world restarts, takes the setup, and sends its stamp
    restarted = beat(setup_stamp=client.get("/api/game/pairing/setup", headers=headers).json()["stamp"])
    assert restarted["setup_current"] is True and restarted["restart"] is False  # nothing to restart for
