from datetime import timedelta

from app import record, scores, setup
from test_events import ALEX, CASEY, said
from test_game import client, key  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)
from test_teams import beat, player, submit

PNG = b"\x89PNG\r\n\x1a\n" + b"a picture"
JPEG = b"\xff\xd8\xff" + b"a photo"
HOME = {"dimension": "minecraft:overworld", "x": 10, "y": 64, "z": -20}
READS = ["positions", "stats", "marks", "maps"]


def later(monkeypatch, **by):
    real = record.now
    monkeypatch.setattr(record, "now", lambda: real() + timedelta(**by))


def test_the_record_is_locked_until_the_game_ends(client):
    headers = key(client)
    submit(client)  # host_record_access is off unless the host turns it on
    alex = player(client, "Alex")
    beat(client, headers, stats=[said(ALEX, "Alex") | {"place": HOME}])
    stands = client.get("/api/game/record").json()
    assert (stands["world"], stands["ended"], stands["host_access"], stands["may_read"], stands["counts"]["positions"]) == (True, False, False, False, 1)
    assert client.post("/api/game/record/open").status_code == 403  # not even the host
    for what in READS:
        assert client.get(f"/api/game/record/{what}").status_code == 403 and alex.get(f"/api/game/record/{what}").status_code == 403
    assert alex.put("/api/game/record/ended", json={"ended": True}).status_code == 403  # only the host ends the game
    ended = client.put("/api/game/record/ended", json={"ended": True}).json()
    assert ended["ended"] and ended["may_read"] and ended["open"] and not ended["warn"]
    for what in READS:  # now it is everyone's, and nothing is counted as an early opening
        assert alex.get(f"/api/game/record/{what}").status_code == 200
    assert alex.get("/api/game/record").json()["views"] == 0
    assert client.put("/api/game/record/ended", json={"ended": False}).json()["ended"] is False
    assert alex.get("/api/game/record/positions").status_code == 403
    client.cookies.clear()
    assert client.get("/api/game/record").status_code == 401


def test_a_host_whose_world_lets_them_opens_it_early_and_the_players_are_told(client, monkeypatch):
    headers = key(client)
    submit(client, host_record_access=True)
    alex = player(client, "Alex")
    beat(client, headers, stats=[said(ALEX, "Alex") | {"place": HOME}])
    stands = client.get("/api/game/record").json()
    assert stands["host_access"] and stands["may_read"] and stands["warn"] and not stands["open"]
    assert client.get("/api/game/record/positions").status_code == 409  # the host has to open it first
    assert alex.post("/api/game/record/open").status_code == 403 and alex.get("/api/game/record").json()["may_read"] is False
    opened = client.post("/api/game/record/open").json()
    assert opened["open"] and opened["views"] == 1
    assert client.get("/api/game/record/positions").status_code == 200 and alex.get("/api/game/record/positions").status_code == 403
    answer = client.post("/api/game/heartbeat", json={"world_id": "11111111-1111-1111-1111-111111111111"}, headers=headers).json()
    assert answer["record_views"] == 1  # which the game tells its players of
    later(monkeypatch, minutes=16)
    assert client.get("/api/game/record/positions").status_code == 409  # and it shuts again
    assert client.post("/api/game/record/open").json()["views"] == 2


def test_record_access_is_fixed_once_a_world_is_paired_and_the_game_is_never_told_of_it(client):
    headers = key(client)
    submit(client)
    stamp = client.get("/api/game/pairing/setup", headers=headers).json()
    assert "host_record_access" not in stamp["setup"]["hivecraft"]
    submit(client, host_record_access=True)  # no world yet: it can still be chosen
    assert client.get("/api/game/pairing/setup", headers=headers).json()["stamp"] == stamp["stamp"]
    beat(client, headers)
    saved = client.put("/api/game/setup", json={"world_name": "Arena", "teams": [{"name": "Reds", "colour": "red"}, {"name": "Blues", "colour": "blue"}], "host_record_access": False})
    client.put("/api/game/setup", json=saved.json()["choices"] | {"approved": setup.SECTION_IDS})
    refused = client.post("/api/game/setup/submit")
    assert refused.status_code == 409 and "Fixed once the world is created" in refused.json()["detail"]
    assert client.get("/api/game/record").json()["host_access"] is True


def test_positions_are_kept_every_quarter_minute_and_stats_every_five(client, monkeypatch):
    headers = key(client)
    submit(client)
    more = {"play_ticks": 2400, "distance": {"walk": 5000}, "mined": {"minecraft:stone": 12}, "odd": "words", "nested": {"bad": []}}
    beat(client, headers, clock={"day": 3, "time": 100}, stats=[said(ALEX, "Alex", xp=50, mob_kills=2) | {"place": HOME, "more": more}, said(CASEY, "Casey") | {"place": {"x": "nowhere"}}])
    beat(client, headers, stats=[said(ALEX, "Alex", xp=60) | {"place": HOME | {"x": 11}}])  # too soon for either
    later(monkeypatch, seconds=20)
    beat(client, headers, clock={"day": 3, "time": 500}, stats=[said(ALEX, "Alex", xp=70) | {"place": HOME | {"x": 30, "dimension": "minecraft:the_nether"}}])
    client.put("/api/game/record/ended", json={"ended": True})
    found = client.get("/api/game/record/positions").json()
    assert found["dimensions"] == ["minecraft:overworld", "minecraft:the_nether"]
    (alex,) = found["players"]  # Casey's place could not be read
    assert alex["team"] == 1 and [point[:5] for point in alex["points"]] == [[48100, 0, 10, 64, -20], [48500, 1, 30, 64, -20]]
    snapshots = client.get("/api/game/record/stats").json()["snapshots"]
    assert [(one["player"], one["xp"], one["mob_kills"], one["day"]) for one in snapshots] == [("Alex", 50, 2, 3), ("Casey", 0, 0, 3)]
    assert snapshots[0]["more"] == {"play_ticks": 2400, "distance": {"walk": 5000}, "mined": {"minecraft:stone": 12}, "nested": {}}
    later(monkeypatch, minutes=6)
    beat(client, headers, stats=[said(ALEX, "Alex", xp=90)])  # no "more" this time: the last it said is kept
    snapshots = client.get("/api/game/record/stats").json()["snapshots"]
    assert len(snapshots) == 4 and snapshots[2]["xp"] == 90 and snapshots[2]["more"]["play_ticks"] == 2400


def test_kills_events_and_photos_are_kept_with_where_they_happened(client):
    headers = key(client)
    submit(client)
    kill = {"id": "k1", "player": "Alex", "victim": "minecraft:zombie"} | HOME
    beat(client, headers, clock={"day": 2, "time": 0}, kills=[kill, kill | {"id": "k2", "victim": "minecraft:player", "victim_player": "Casey"}, {"id": "k3"}],
         events=[{"id": "e1", "kind": "death", "text": "Casey was slain by Alex", "player": "Casey", "place": HOME | {"y": 70}}, {"id": "e2", "kind": "lunar", "text": "A Blood Moon rises"}])
    beat(client, headers, kills=[kill])  # said again: kept once
    assert client.put("/api/game/pairing/reel/Alex", content=JPEG, headers=headers, params={"caption": "Home", **HOME}).status_code == 200
    assert client.put("/api/game/pairing/reel/Alex", content=JPEG, headers=headers).status_code == 200  # an older game says no place
    alex = player(client, "Alex")
    timeline = alex.get("/api/game/events").json()["events"]
    assert all("x" not in event and "dimension" not in event for event in timeline)  # the timeline still says nothing of where
    client.put("/api/game/record/ended", json={"ended": True})
    marks = alex.get("/api/game/record/marks").json()["marks"]
    assert sorted((mark["kind"], mark["player"], mark["team"], mark["y"]) for mark in marks) == [("death", "Casey", 2, 70), ("kill", "Alex", 1, 64), ("photo", "Alex", 1, 64), ("player_kill", "Alex", 1, 64)]
    photo = next(mark for mark in marks if mark["kind"] == "photo")
    assert photo["text"] == "Home" and alex.get(f"/api/game/record/photos/{photo['photo']}").content == JPEG
    assert alex.get("/api/game/record/photos/999").status_code == 404


def test_a_teams_map_is_kept_as_it_was_on_each_day(client):
    headers = key(client)
    submit(client)
    beat(client, headers, clock={"day": 4, "time": 0})

    def tile(body, kind="day"):
        assert client.put("/api/game/pairing/maps/Alex/overworld/0/-1", content=PNG + body, headers=headers, params={"kind": kind}).status_code == 200

    tile(b"1")
    tile(b"1")  # nothing new
    tile(b"2")  # the same day: the copy of that day is replaced
    tile(b"topo", "topo")  # only the day map is kept
    beat(client, headers, clock={"day": 5, "time": 0})
    tile(b"3")
    client.put("/api/game/record/ended", json={"ended": True})
    kept = client.get("/api/game/record/maps").json()
    assert [team["name"] for team in kept["teams"]] == ["Reds", "Blues"] and kept["tile_blocks"] == 512
    assert [(one["team"], one["player"], one["x"], one["z"], one["day"]) for one in kept["tiles"]] == [(1, "Alex", 0, -1, 4), (1, "Alex", 0, -1, 5)]
    assert [client.get(f"/api/game/record/maps/{one['id']}").content for one in kept["tiles"]] == [PNG + b"2", PNG + b"3"]
    assert client.get("/api/game/record/maps/999").status_code == 404


def test_the_setup_is_shown_in_words_to_players_and_to_whoever_holds_an_invite(client):
    assert client.get("/api/game/setup/summary").json()["submitted"] is False
    submit(client, seed="secret seed", friendly_fire=False)
    token = client.post("/api/players", json={"username": "Dana"}).json()["invite_link"].removeprefix("/invite/")
    alex = player(client, "Alex")
    for answer in (alex.get("/api/game/setup/summary"), client.get(f"/api/game/setup/summary/invite/{token}")):
        shown = answer.json()
        rows = {row["id"]: row for section in shown["sections"] for row in section["rows"]}
        assert shown["submitted"] and shown["world_name"] == "Arena" and [team["name"] for team in shown["teams"]] == ["Reds", "Blues"]
        assert "seed" not in rows and "secret seed" not in answer.text
        assert rows["friendly_fire"]["value"] == "No" and rows["host_record_access"]["value"] == "No" and rows["max_players"]["label"]
        assert "length_days" not in rows  # a setting that does not apply is left out
    assert client.get("/api/game/setup/summary/invite/not-a-link").status_code == 404
    alex.cookies.clear()
    assert alex.get("/api/game/setup/summary").status_code == 401


def test_deaths_in_detail_near_misses_and_firsts_are_kept_once(client):
    headers = key(client)
    submit(client)
    death = {"id": "d1", "kind": "death", "player": "Alex", "text": "Alex fell from a high place", "place": HOME, "data": {"cause": "minecraft:fall", "killer": None, "items": 212, "levels": 17}}
    first = {"id": "first:Alex:minecraft:story/mine_diamond", "kind": "first", "player": "Alex", "text": "Alex earned Diamonds!", "place": HOME, "data": {"what": "minecraft:story/mine_diamond", "title": "Diamonds!"}}
    beat(client, headers, clock={"day": 6, "time": 10}, moments=[death, first, {"id": "n1", "kind": "near_miss", "player": "Casey", "text": "Casey was down to half a heart", "place": HOME, "data": {"health": 1}},
                                                                 {"id": "x", "kind": "nonsense", "player": "Alex", "text": "?"}])
    beat(client, headers, moments=[death, first, {"id": "r1", "kind": "return", "player": "Alex", "text": "Alex got back", "data": {"death": "d1", "ticks": 2400}}])
    client.put("/api/game/record/ended", json={"ended": True})
    kept = client.get("/api/game/record/moments").json()["moments"]
    assert [(one["kind"], one["player"], one["team"], one["day"]) for one in kept] == [("death", "Alex", 1, 6), ("first", "Alex", 1, 6), ("near_miss", "Casey", 2, 6)]
    assert kept[0]["data"] == {"cause": "minecraft:fall", "killer": None, "items": 212, "levels": 17, "return_ticks": 2400} and kept[1]["data"]["title"] == "Diamonds!"
    assert sorted(mark["kind"] for mark in client.get("/api/game/record/marks").json()["marks"]) == ["first", "near_miss"]
    assert client.get("/api/game/record").json()["counts"]["moments"] == 4


def test_habits_are_worked_out_from_the_positions(client, monkeypatch):
    headers = key(client)
    submit(client)

    def at(name, id_, x, y, biome=None, dimension="minecraft:overworld"):
        return said(id_, name) | {"place": {"dimension": dimension, "x": x, "y": y, "z": 0} | ({"biome": biome} if biome else {})}

    beat(client, headers, stats=[at("Alex", ALEX, 0, 70, "minecraft:plains"), at("Casey", CASEY, 30, 70, "minecraft:plains")])
    later(monkeypatch, seconds=20)
    beat(client, headers, stats=[at("Alex", ALEX, 0, -40, "minecraft:dripstone_caves"), at("Casey", CASEY, 500, 70)])
    later(monkeypatch, seconds=40)
    beat(client, headers, stats=[at("Alex", ALEX, 0, 70, dimension="minecraft:the_nether"), at("Casey", CASEY, 10, 70)])  # as near, in another dimension
    client.put("/api/game/record/ended", json={"ended": True})
    found = client.get("/api/game/record/habits").json()
    alex = next(one for one in found["players"] if one["player"] == "Alex")
    assert alex["seconds"] == 45 and alex["dimensions"] == {"minecraft:overworld": 30, "minecraft:the_nether": 15}
    assert alex["biomes"] == {"minecraft:plains": 15, "minecraft:dripstone_caves": 15} and alex["depth"] == {"64": 15, "-48": 15}
    assert found["together"] == [{"a": "Alex", "b": "Casey", "same_team": False, "seconds": 15}]


def test_politics_and_social_are_everyones_once_the_game_is_over(client):
    headers = key(client)
    submit(client)
    beat(client, headers, clock={"day": 2, "time": 0})
    alex, casey = player(client, "Alex"), player(client, "Casey")
    assert alex.post("/api/game/declarations", json={"text": "We come in peace"}).status_code == 200
    blaze = player(client, "Blaze")
    made = blaze.get("/api/game/declarations").json()["declarations"][0]
    assert blaze.post(f"/api/game/declarations/{made['id']}/vote", json={"yes": True}).status_code == 200
    photo = client.put("/api/game/pairing/reel/Alex", content=JPEG, headers=headers, params={"caption": "Us", "filter": "warm", "selfie": True, "post": True, "seen": "Alex,Casey,not a name"}).json()
    assert photo["posted"]
    post = casey.get("/api/game/feed").json()["items"][0]["id"]
    assert casey.put(f"/api/game/feed/{post}/reaction", json={"kind": "fire"}).status_code == 200
    client.put("/api/game/record/ended", json={"ended": True})
    told = casey.get("/api/game/record/politics").json()
    assert [(vote["text"], vote["status"], vote["yes"], vote["no"]) for vote in told["declarations"]] == [("We come in peace", "made", ["alex", "blaze"], [])]
    assert [stance["kind"] for stance in told["timeline"]] == ["declaration"]
    shown = casey.get("/api/game/record/social").json()
    by = {one["player"]: one for one in shown["players"]}
    assert (by["Alex"]["photos"], by["Alex"]["selfies"], by["Alex"]["filter"], by["Alex"]["posts"], by["Alex"]["reactions_received"], by["Alex"]["appearances"]) == (1, 1, "warm", 1, 1, 0)
    assert (by["Casey"]["reactions_given"], by["Casey"]["appearances"]) == (1, 1)
    assert [(one["player"], one["caption"], one["reactions"]) for one in shown["liked"]] == [("Alex", "Us", 1)]


def test_an_advancement_from_before_is_given_the_day_the_world_was_at(client, monkeypatch):
    headers = key(client)
    submit(client)
    real = scores.now
    beat(client, headers, clock={"day": 3, "time": 1000}, stats=[said(ALEX, "Alex")])  # a score is written down: day 3
    earlier, between = real() - timedelta(hours=1), real() + timedelta(minutes=2)
    monkeypatch.setattr(scores, "now", lambda: real() + timedelta(minutes=10))
    beat(client, headers, clock={"day": 9, "time": 0}, stats=[said(ALEX, "Alex")])  # and another, on day 9

    def first(what, when):
        return {"id": f"first:Alex:{what}", "kind": "first", "player": "Alex", "text": "Alex earned it", "data": {"what": what, "title": what, "earned_at": when}}

    beat(client, headers, clock={"day": 20, "time": 5}, moments=[first("stone", earlier.isoformat()), first("iron", between.isoformat().replace("+00:00", "Z")), first("odd", "not a time"),
                                                                 {"id": "first:Alex:now", "kind": "first", "player": "Alex", "text": "Alex earned it", "data": {"what": "now", "title": "now"}}])
    client.put("/api/game/record/ended", json={"ended": True})
    kept = {one["data"]["what"]: one for one in client.get("/api/game/record/moments").json()["moments"]}
    assert (kept["stone"]["day"], kept["stone"]["data"]["estimated"]) == (3, True)  # before any score: the world's first
    assert kept["iron"]["day"] == 4 and abs(kept["iron"]["tick"] - (49000 + (192000 - 49000) // 5)) < 300  # a fifth of the way from the score before it to the one after
    assert kept["odd"]["day"] == 20 and "estimated" not in kept["odd"]["data"] and kept["now"]["day"] == 20
