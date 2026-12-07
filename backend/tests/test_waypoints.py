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


def test_a_waypoint_is_renamed_recoloured_and_made_the_teams_or_everyones(client):
    headers = key(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    beat(client, headers)
    explored(client, headers, "Alex/overworld/0/0", "Casey/overworld/0/0")
    home = alex.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5, "icon": "house"}).json()
    assert (home["icon"], home["category"], home["may_edit"], home["may_move"], home["may_delete"]) == ("house", None, True, True, True)
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5, "icon": "castle"}).status_code == 422
    at = f"/api/game/waypoints/{home['id']}"
    changed = alex.patch(at, json={"name": " Base ", "colour": "blue", "icon": "star"}).json()
    assert (changed["name"], changed["colour"], changed["icon"], changed["scope"]) == ("Base", "blue", "star", "personal")
    assert alex.patch(at, json={"colour": "mauve"}).status_code == 422 and alex.patch(at, json={"icon": "castle"}).status_code == 422
    assert blaze.patch(at, json={"name": "Mine"}).status_code == 404 and client.patch(at, json={"name": "Mine"}).status_code == 404  # a personal one is its maker's alone

    # made the team's: anyone on the team changes it, only its maker says whom it is for
    assert alex.patch(at, json={"scope": "team"}).json()["team"] == 1
    seen = blaze.get("/api/game/waypoints").json()["waypoints"][0]
    assert (seen["name"], seen["may_edit"], seen["may_move"], seen["may_delete"]) == ("Base", True, False, True)
    assert blaze.patch(at, json={"name": "Reds' base"}).json()["name"] == "Reds' base"
    assert blaze.patch(at, json={"scope": "personal"}).status_code == 403 and casey.patch(at, json={"name": "Ours"}).status_code == 403
    assert client.patch(at, json={"name": "Host's"}).status_code == 403  # the host deletes, and changes nothing

    # made global: every player sees it, its maker changes it, the game is told so
    assert alex.patch(at, json={"scope": "global"}).json()["team"] is None
    theirs = casey.get("/api/game/waypoints").json()["waypoints"]
    assert [(each["name"], each["scope"], each["may_edit"], each["may_delete"]) for each in theirs] == [("Reds' base", "global", False, False)]
    assert blaze.patch(at, json={"name": "Mine"}).status_code == 403 and casey.delete(at).status_code == 403
    told = client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["waypoints"]
    assert [(each["scope"], each["owner"], each["team"], each["icon"], each["category"], each["hidden_for"]) for each in told] == [("global", "alex", None, "star", None, [])]
    assert [each["scope"] for each in client.get("/api/game/waypoints").json()["waypoints"]] == ["global"]
    assert client.delete(at).status_code == 200  # the host deletes a global one
    assert casey.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5, "scope": "global"}).status_code == 200


def test_there_is_a_most_of_each_sort_when_a_waypoint_is_moved(client, monkeypatch):
    headers = key(client)
    alex = player(client, "Alex")
    beat(client, headers)
    explored(client, headers, "Alex/overworld/0/0")
    monkeypatch.setattr(waypoints, "MOST_GLOBAL", 1)
    first = alex.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5, "scope": "global"}).json()
    second = alex.post("/api/game/waypoints", json=HOME | {"x": 6, "z": 6}).json()
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 7, "z": 7, "scope": "global"}).status_code == 409
    assert alex.patch(f"/api/game/waypoints/{second['id']}", json={"scope": "global"}).status_code == 409
    assert alex.patch(f"/api/game/waypoints/{first['id']}", json={"scope": "personal"}).status_code == 200
    assert alex.patch(f"/api/game/waypoints/{second['id']}", json={"scope": "global"}).status_code == 200


def test_a_player_keeps_eight_categories_and_a_teams_leader_sets_its_four(client):
    headers = key(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")  # Alex leads the Reds
    assert alex.post("/api/game/waypoints/categories", json={"name": "Mines"}).status_code == 409  # no world is paired
    beat(client, headers)
    explored(client, headers, "Alex/overworld/0/0")
    assert client.post("/api/game/waypoints/categories", json={"name": "Mines"}).status_code == 403

    # a team has its two built in, which nobody renames or deletes
    had = blaze.get("/api/game/waypoints").json()
    assert [(each["key"], each["name"], each["built_in"], each["may_edit"]) for each in had["categories"]] == [("waystones", "Waystones", True, False), ("deaths", "Deaths", True, False)]
    assert had["may_set_team_categories"] is False and alex.get("/api/game/waypoints").json()["may_set_team_categories"] is True
    assert "pin" in had["icons"] and len(had["icons"]) == 8

    # a player's own: eight, each name once
    mines = blaze.post("/api/game/waypoints/categories", json={"name": "  Mines "}).json()
    assert (mines["name"], mines["scope"], mines["key"], mines["may_edit"]) == ("Mines", "personal", f"c{mines['id']}", True)
    assert blaze.post("/api/game/waypoints/categories", json={"name": "mines"}).status_code == 409
    for number in range(7):
        assert blaze.post("/api/game/waypoints/categories", json={"name": f"Own {number}"}).status_code == 200
    assert blaze.post("/api/game/waypoints/categories", json={"name": "One too many"}).status_code == 409
    assert alex.patch(f"/api/game/waypoints/categories/{mines['id']}", json={"name": "Alex's"}).status_code == 404  # another's is not there
    assert blaze.patch(f"/api/game/waypoints/categories/{mines['id']}", json={"name": "Own 0"}).status_code == 409
    assert blaze.patch(f"/api/game/waypoints/categories/{mines['id']}", json={"name": "Caves"}).json()["name"] == "Caves"

    # a team's: its leader's to set, four beside the two built in
    assert blaze.post("/api/game/waypoints/categories", json={"name": "Bases", "scope": "team"}).status_code == 403
    assert alex.post("/api/game/waypoints/categories", json={"name": "deaths", "scope": "team"}).status_code == 409
    bases = alex.post("/api/game/waypoints/categories", json={"name": "Bases", "scope": "team"}).json()
    for number in range(3):
        assert alex.post("/api/game/waypoints/categories", json={"name": f"Team {number}", "scope": "team"}).status_code == 200
    assert alex.post("/api/game/waypoints/categories", json={"name": "A seventh", "scope": "team"}).status_code == 409
    assert blaze.patch(f"/api/game/waypoints/categories/{bases['id']}", json={"name": "Ours"}).status_code == 403
    assert blaze.delete(f"/api/game/waypoints/categories/{bases['id']}").status_code == 403
    assert casey.delete(f"/api/game/waypoints/categories/{bases['id']}").status_code == 404
    assert [each["name"] for each in blaze.get("/api/game/waypoints").json()["categories"] if each["scope"] == "team"] == ["Bases", "Team 0", "Team 1", "Team 2", "Waystones", "Deaths"]

    # a waypoint goes in a category that fits whom it is for
    own = alex.post("/api/game/waypoints/categories", json={"name": "Mine"}).json()
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5, "category": bases["id"]}).status_code == 409  # a team's category, a personal waypoint
    assert alex.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5, "scope": "global", "category": own["id"]}).status_code == 409
    home = alex.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5, "category": own["id"]}).json()
    assert home["category"] == own["id"]
    at = f"/api/game/waypoints/{home['id']}"
    assert alex.patch(at, json={"scope": "team"}).json()["category"] is None  # whom it is for changed: in none
    assert blaze.patch(at, json={"category": mines["id"]}).status_code == 409
    assert blaze.patch(at, json={"category": bases["id"]}).json()["category"] == bases["id"]
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["waypoints"][0]["category"] == "Bases"
    assert blaze.patch(at, json={"name": "Home"}).json()["category"] == bases["id"]  # left out: kept
    # a category deleted leaves its waypoints, in none
    assert alex.delete(f"/api/game/waypoints/categories/{bases['id']}").json() == {"status": "ok"}
    assert alex.get("/api/game/waypoints").json()["waypoints"][0]["category"] is None


def test_what_a_player_hides_is_hidden_in_their_game_too(client):
    headers = key(client)
    alex, blaze = player(client, "Alex"), player(client, "Blaze")
    assert alex.put("/api/game/waypoints/view", json={}).status_code == 409  # no world is paired
    beat(client, headers)
    explored(client, headers, "Alex/overworld/0/0")
    mines = alex.post("/api/game/waypoints/categories", json={"name": "Mines", "scope": "team"}).json()
    iron = alex.post("/api/game/waypoints", json=HOME | {"x": 5, "z": 5, "scope": "team", "name": "Iron", "category": mines["id"]}).json()
    base = alex.post("/api/game/waypoints", json=HOME | {"x": 6, "z": 6, "scope": "team", "name": "Base"}).json()
    assert alex.get("/api/game/waypoints").json()["view"] == {"hidden_waypoints": [], "hidden_categories": [], "hidden_waystones": [], "deaths_players": None, "deaths_stamps": False}
    assert client.put("/api/game/waypoints/view", json={}).status_code == 403
    assert alex.put("/api/game/waypoints/view", json={"hidden_categories": ["everything"]}).status_code == 422

    # Blaze hides one waypoint, Alex a whole category: each is told to the game by name, and stays listed
    assert blaze.put("/api/game/waypoints/view", json={"hidden_waypoints": [base["id"], base["id"]]}).json()["hidden_waypoints"] == [base["id"]]
    assert alex.put("/api/game/waypoints/view", json={"hidden_categories": [mines["key"]]}).status_code == 200
    told = client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["waypoints"]
    assert [(each["name"], each["hidden_for"]) for each in told] == [("Iron", ["alex"]), ("Base", ["blaze"])]
    mine = alex.get("/api/game/waypoints").json()
    assert [each["id"] for each in mine["waypoints"]] == [iron["id"], base["id"]] and mine["view"]["hidden_categories"] == [mines["key"]]
    # shown again
    assert alex.put("/api/game/waypoints/view", json={}).status_code == 200
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["waypoints"][0]["hidden_for"] == []


def test_the_game_says_the_waystones_and_a_team_sees_those_it_has_found(client):
    headers = key(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    stones = [{"id": "w-1", "name": "Oakvale", "dimension": "minecraft:overworld", "x": 10, "y": 70, "z": -4, "global": False, "known_by": ["Blaze"]},
              {"id": "w-2", "name": "Spawn", "dimension": "minecraft:overworld", "x": 0, "y": 64, "z": 0, "global": True, "known_by": []},
              {"id": "w-3", "name": "", "dimension": "minecraft:the_nether", "x": 3, "z": 3, "known_by": ["Casey"]}, {"name": "no id"}]
    beat(client, headers, waystones=stones)
    seen = lambda who: [(each["id"], each["name"], each["dimension"], each["everyones"]) for each in who.get("/api/game/waypoints").json()["waystones"]]  # noqa: E731
    assert seen(alex) == [("w-1", "Oakvale", "overworld", False), ("w-2", "Spawn", "overworld", True)]  # found by a teammate, and everyone's
    assert seen(casey) == [("w-2", "Spawn", "overworld", True), ("w-3", "Waystone", "the_nether", False)]
    assert len(seen(client)) == 3
    # a heartbeat without them keeps what the app has; one with them replaces it
    beat(client, headers)
    assert len(seen(alex)) == 2
    # hidden one by one, or the whole category: the game is told which, by player
    assert alex.put("/api/game/waypoints/view", json={"hidden_waystones": ["w-1", "gone"]}).status_code == 200
    assert blaze.put("/api/game/waypoints/view", json={"hidden_categories": ["waystones"]}).status_code == 200
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["waystones_hidden"] == {"alex": ["w-1"], "blaze": ["w-1", "w-2", "w-3"]}
    beat(client, headers, waystones=[])
    assert seen(alex) == [] and client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["waystones_hidden"] == {}


def test_a_team_sees_where_its_own_players_died_as_each_has_chosen(client):
    headers = key(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    beat(client, headers)
    died = lambda id_, name, x: {"id": id_, "kind": "death", "text": f"{name} fell", "player": name, "place": {"dimension": "minecraft:overworld", "x": x, "y": 70, "z": -9}}  # noqa: E731
    beat(client, headers, clock={"day": 3, "time": 8500, "difficulty": 1.0}, events=[died("d1", "Alex", 40), died("d2", "Blaze", 41), died("d3", "Casey", 42),
                                                                                    {"id": "d4", "kind": "death", "text": "Alex fell", "player": "Alex"}])  # no place: not on the map
    seen = lambda who: [(each["player"], each["dimension"], each["x"], each["z"], each["day"], each["time"]) for each in who.get("/api/game/waypoints").json()["deaths"]]  # noqa: E731
    assert seen(alex) == [("Alex", "overworld", 40, -9, 3, 8500), ("Blaze", "overworld", 41, -9, 3, 8500)] and seen(casey) == [("Casey", "overworld", 42, -9, 3, 8500)]
    assert seen(client) == []
    told = lambda: [(each["player"], each["name"], each["name_stamped"], each["show_to"], each["stamped_for"]) for each in client.post("/api/game/heartbeat", json=WORLD, headers=headers).json()["deaths"]]  # noqa: E731
    assert told() == [("Alex", "Alex", "Alex (Day 3, 14:30)", ["alex", "blaze"], []), ("Blaze", "Blaze", "Blaze (Day 3, 14:30)", ["alex", "blaze"], []), ("Casey", "Casey", "Casey (Day 3, 14:30)", ["casey"], [])]
    # Alex sees Blaze's alone, with when; Blaze hides the category, which overrules whose they chose; Casey sees nobody's
    assert alex.put("/api/game/waypoints/view", json={"deaths_players": ["Blaze"], "deaths_stamps": True}).json()["deaths_players"] == ["blaze"]
    assert blaze.put("/api/game/waypoints/view", json={"hidden_categories": ["deaths"], "deaths_players": ["Alex"]}).status_code == 200
    assert casey.put("/api/game/waypoints/view", json={"deaths_players": []}).status_code == 200
    assert told() == [("Blaze", "Blaze", "Blaze (Day 3, 14:30)", ["alex"], ["alex"])]
    assert len(seen(alex)) == 2  # the page is given them all, and hides what the view says
