from datetime import timedelta

from app import events, game, scores
from test_game import client, key  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)
from test_teams import TEAMS, beat, player, submit  # Reds: Alex (leader) and Blaze; Blues: Casey

ALEX, BLAZE, CASEY = (next(one["id"] for team in TEAMS for one in team["players"] if one["name"] == name) for name in ("Alex", "Blaze", "Casey"))


def said(id_, name, **counts):
    """What the game says of a player. "xp" is what they have earned, and hold, unless "held" says they hold another amount."""
    earned = counts.pop("xp", 0)
    return {"id": id_, "name": name, "xp": counts.pop("held", earned), "xp_earned": earned, "mob_kills": 0, "player_kills": 0, "deaths": 0, "life_ticks": 0} | counts


def hold(team, founded=False, modules=(), components=()):
    return {"team": team, "hive": {"founded": founded, "modules": list(modules), "components": list(components)}, "chest": {"rows": 3, "slots": []}}


def test_a_teams_score_is_its_players_experience_its_hive_and_its_combat(client):
    headers = key(client)
    alex = player(client, "Alex")
    assert alex.get("/api/game/scores").json() == {"counted": False, "teams": None}  # the game has sent no teams
    beat(client, headers, holdings=[hold(1, True, ["rc", "gps"], ["power"]), hold(2)],
         stats=[said(ALEX, "Alex", xp=1395, mob_kills=40, player_kills=1, deaths=2, life_ticks=1200), said(CASEY, "Casey", xp=55), {"id": "broken"}])
    beat(client, headers, stats=[said(BLAZE, "Blaze", xp=107, mob_kills=3)])  # Alex has logged off: what they had still counts
    answer = alex.get("/api/game/scores").json()
    reds, blues = answer["teams"]
    assert answer["counted"] and [team["name"] for team in answer["teams"]] == ["Reds", "Blues"]  # the team of the defeated has no score
    assert {part["id"]: part["points"] for part in reds["parts"]} == {"experience": 150, "hive": 350, "combat": 48} and reds["total"] == 548
    assert reds["parts"][2]["lines"] == [{"name": "Mob kills", "count": 43, "points": 43}, {"name": "Player kills", "count": 1, "points": 25}, {"name": "Deaths", "count": 2, "points": -20}]
    assert blues["total"] == 5 and client.get("/api/game/scores").json()["teams"][0]["total"] == 548  # the host sees them too
    # each player with what they have brought their team, the most first: their experience and their combat, not the hive's
    assert [(one["name"], one["points"]) for one in reds["players"]] == [("Alex", 184), ("Blaze", 13)] and blues["players"] == [{"id": CASEY, "name": "Casey", "points": 5}]
    # what scores is what was earned, not what is held: spending levels and dying cost nothing, and a
    # game older than mod 2.51.0, which says only what is held, scores none
    beat(client, headers, stats=[said(ALEX, "Alex", xp=1395, held=0, mob_kills=40, player_kills=1, deaths=3), {"id": CASEY, "name": "Casey", "xp": 5000}])
    reds, blues = alex.get("/api/game/scores").json()["teams"]
    assert reds["parts"][0]["lines"] == [{"name": "Experience earned", "count": 1502, "points": 150}] and blues["parts"][0]["points"] == 0
    client.cookies.clear()
    assert client.get("/api/game/scores").status_code == 401 and client.get("/api/game/scores/history").status_code == 401


def test_the_scores_are_written_down_every_five_minutes(client, monkeypatch):
    headers = key(client)
    alex = player(client, "Alex")
    assert alex.get("/api/game/scores/history").json()["points"] == []
    beat(client, headers, stats=[said(ALEX, "Alex", xp=100)], clock={"day": 2, "time": 13000})
    beat(client, headers, stats=[said(ALEX, "Alex", xp=900)])  # too soon for another point
    history = alex.get("/api/game/scores/history").json()
    assert [series["id"] for series in history["series"]][:2] == ["score", "experience"]
    assert [(point["team"], point["score"], point["xp"]) for point in history["points"]] == [(1, 10, 100), (2, 0, 0)]
    assert (history["points"][0]["day"], history["points"][0]["time"]) == (2, 13000)  # the game's own time
    real = scores.now
    monkeypatch.setattr(scores, "now", lambda: real() + timedelta(minutes=6))
    beat(client, headers, stats=[said(ALEX, "Alex", xp=900, mob_kills=5)])
    points = alex.get("/api/game/scores/history").json()["points"]
    assert [(point["team"], point["score"], point["mob_kills"]) for point in points] == [(1, 10, 0), (2, 0, 0), (1, 95, 5), (2, 0, 0)]
    assert points[2]["at"] > points[0]["at"]


def test_the_timeline_keeps_what_the_game_says_once_and_what_the_app_sees_change(client):
    headers = key(client)
    casey = player(client, "Casey")
    assert casey.get("/api/game/events").json() == {"events": [], "more": False}
    death = {"id": "e1", "kind": "death", "text": "Alex was slain by Zombie", "player": "Alex"}
    nether = {"id": "e2", "kind": "travel", "text": "Reds reached the Nether: Alex was the first of them through", "player": "Alex", "once": "travel:the_nether:1"}
    beat(client, headers, holdings=[hold(1), hold(2)], clock={"day": 3, "time": 100, "difficulty": 1.9}, events=[death, nether])
    again = nether | {"id": "e3", "text": "Reds reached the Nether: Blaze was the first of them through", "player": "Blaze"}
    beat(client, headers, holdings=[hold(1), hold(2)], clock={"day": 3, "time": 200, "difficulty": 1.9}, events=[death, again, {"id": "bad"}])  # sent again: taken once
    seen = casey.get("/api/game/events").json()["events"]
    assert [(event["kind"], event["text"], event["team"], event["day"], event["time"]) for event in reversed(seen)] == [
        ("death", "A Player died", None, 3, 100), ("travel", "Reds reached the Nether: Alex was the first of them through", 1, 3, 100)]

    # what the app sees for itself: a hive, modules, an alliance, a team out, the difficulty
    allied = [team | ({"alliance": "North"} if team["team"] == 1 else {}) | ({"defeated": True} if team["team"] == 2 else {}) for team in TEAMS]
    beat(client, headers, teams_=allied, holdings=[hold(1, True, ["rc", "gps"]), hold(2)], clock={"day": 4, "time": 0, "difficulty": 2.1})
    beat(client, headers, teams_=allied, holdings=[hold(1, True, ["rc", "gps"]), hold(2)], clock={"day": 4, "time": 100, "difficulty": 2.1})  # nothing new
    texts = [event["text"] for event in reversed(casey.get("/api/game/events").json()["events"])][2:]
    assert texts == ["Reds joined the alliance North", "Blues are out of the game", "Reds founded their hive", "Reds fitted their 1st module", "Reds fitted their 2nd module", "The mobs grow stronger: difficulty 2"]
    assert not any("rc" in text or "gps" in text for text in texts)  # which module is the team's own business

    page = casey.get("/api/game/events?limit=3").json()
    assert len(page["events"]) == 3 and page["more"]
    older = casey.get(f'/api/game/events?limit=10&before={page["events"][-1]["id"]}').json()
    assert len(older["events"]) == 5 and not older["more"]


def test_the_stats_are_the_bests_among_the_players(client):
    headers = key(client)
    alex = player(client, "Alex")
    assert all(record["player"] is None for record in alex.get("/api/game/events/stats").json()["records"])
    beat(client, headers, stats=[said(ALEX, "Alex", xp=500, mob_kills=40, deaths=2, life_ticks=24000), said(CASEY, "Casey", xp=900, mob_kills=12, player_kills=1, life_ticks=400)])
    beat(client, headers, stats=[said(ALEX, "Alex", xp=0, mob_kills=40, deaths=3, life_ticks=20)])  # Alex died: their longest life stays
    answer = alex.get("/api/game/events/stats").json()
    assert {record["id"]: (record["player"], record["team"], record["value"]) for record in answer["records"]} == {
        "mob_kills": ("Alex", 1, 40), "player_kills": ("Casey", 2, 1), "deaths": ("Alex", 1, 3), "xp": ("Casey", 2, 900), "life": ("Alex", 1, 1200)}
    assert [(line["name"], line["team"], line["longest_life"]) for line in answer["players"]] == [("Alex", 1, 1200), ("Casey", 2, 20)]
    # every player's counts are for everyone: a player of another team, and the host, are told the same
    assert player(client, "Casey").get("/api/game/events/stats").json() == answer and client.get("/api/game/events/stats").json() == answer


def test_a_death_names_nobody_but_to_the_team_that_may_know(client):
    headers = key(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    place = {"dimension": "minecraft:overworld", "x": 10, "y": 64, "z": -4}
    pvp = {"id": "k1", "player": "Alex", "victim": "minecraft:player", "victim_player": "Casey"} | place

    def told(who, team=None):
        events_ = who.get("/api/game/events", params={} if team is None else {"team": team}).json()["events"]
        return [(event["kind"], event["text"], event["player"], event["team"]) for event in reversed(events_)]

    # Alex of the Reds kills Casey of the Blues: the kill of the same heartbeat says who killed
    beat(client, headers, clock={"day": 2, "time": 500}, events=[{"id": "e1", "kind": "death", "text": "Casey was slain by Alex", "player": "Casey"}],
         kills=[pvp, {"id": "k2", "player": "Alex", "victim": "minecraft:zombie"} | place, {"id": "k3", "victim_player": "Casey"}])
    beat(client, headers, clock={"day": 2, "time": 600}, kills=[pvp])  # said again: nothing more is written
    nameless = [("kill", "A Player died at the hands of another Player", None, None)]
    assert told(alex) == told(casey) == told(client) == nameless  # to everyone: no names, no team
    theirs, ours = [("kill", "Casey was killed by a player of another team", "Casey", 2)], [("kill", "Alex killed a player of another team", "Alex", 1)]
    assert told(casey, 2) == theirs and told(casey, 1) == nameless  # the Blues are told who died, never who killed
    assert told(alex, 1) == told(blaze, 1) == ours and told(alex, 2) == nameless  # the Reds who killed, never whom
    assert told(client, 2) == theirs and told(client, 1) == ours  # the host is told both, each in its team's
    assert not any(name in str(casey.get("/api/game/events", params=asked).json()) for name, asked in (("Alex", {}), ("Alex", {"team": 1}), ("Alex", {"team": 2})))
    assert casey.get("/api/game/events", params={"team": 9}).json() == {"events": [], "more": False}

    # the game says who killed ("killer"), or only the line does; one of a player's own team is named to that team
    beat(client, headers, clock={"day": 3, "time": 0}, events=[{"id": "e2", "kind": "death", "text": "Blaze was blown up", "player": "Blaze", "killer": "Casey"},
                                                               {"id": "e3", "kind": "death", "text": "Alex was doomed to fall by Blaze", "player": "Alex"},
                                                               {"id": "e4", "kind": "death", "text": "Casey fell from a high place", "player": "Casey"}])
    assert told(casey)[1:] == [nameless[0], nameless[0], ("death", "A Player died", None, None)]
    assert told(casey, 2)[1:] == [("kill", "Casey killed a player of another team", "Casey", 2), ("death", "Casey fell from a high place", "Casey", 2)]
    assert told(alex, 1)[1:] == [("kill", "Blaze was killed by a player of another team", "Blaze", 1), ("kill", "Alex was killed by Blaze", "Alex", 1)]
    assert told(alex, 2)[1:] == [nameless[0], ("death", "A Player died", None, None)]  # another team's: as everyone is told it


def test_a_declaration_takes_two_thirds_of_its_team(client):
    assert [events.needed(count) for count in (1, 2, 3, 4, 5, 6)] == [1, 2, 2, 3, 4, 4]
    headers = key(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    assert alex.post("/api/game/declarations", json={"text": "War!"}).status_code == 409  # no world yet
    beat(client, headers)
    assert client.post("/api/game/declarations", json={"text": "War!"}).status_code == 403  # the host is on no team
    assert blaze.post("/api/game/declarations", json={"text": "   "}).status_code == 422

    # anyone on the team puts one up, and has voted for it; the Reds are two, so it takes both
    put = blaze.post("/api/game/declarations", json={"text": "  The Reds   claim the north. "}).json()
    assert put["status"] == "voting" and put["text"] == "The Reds claim the north." and (put["yes"], put["no"], put["voters"], put["needed"], put["my_vote"]) == (1, 0, 2, 2, True)
    assert alex.post("/api/game/declarations", json={"text": "Another"}).status_code == 409  # one at a time
    assert casey.post(f'/api/game/declarations/{put["id"]}/vote', json={"yes": True}).status_code == 404  # not Casey's team's
    assert casey.get("/api/game/declarations").json() == {"team": 2, "declarations": [], "daily": 1, "left_today": None} and casey.get("/api/game/events").json()["events"] == []
    assert [notice["id"] for notice in alex.get("/api/game/notices").json()["notices"]] == [f'vote:{put["id"]}']
    assert blaze.get("/api/game/notices").json()["notices"] == [] and casey.get("/api/game/notices").json()["notices"] == []  # Blaze has voted; it is not Casey's
    made = alex.post(f'/api/game/declarations/{put["id"]}/vote', json={"yes": True}).json()
    assert made["status"] == "made" and made["yes"] == 2
    assert [(event["kind"], event["text"], event["team"]) for event in casey.get("/api/game/events").json()["events"]] == [("declaration", "Reds declare: “The Reds claim the north.”", 1)]
    assert alex.post(f'/api/game/declarations/{put["id"]}/vote', json={"yes": False}).status_code == 409 and alex.get("/api/game/notices").json()["notices"] == []

    # one that can no longer have its votes fails, and is never on the timeline
    lost = alex.post("/api/game/declarations", json={"text": "Peace"}).json()
    assert blaze.post(f'/api/game/declarations/{lost["id"]}/vote', json={"yes": False}).json()["status"] == "failed"
    assert [(one["text"], one["status"]) for one in alex.get("/api/game/declarations").json()["declarations"]] == [("Peace", "failed"), ("The Reds claim the north.", "made")]
    # a player alone on a team makes theirs at once; the host reads every team's
    assert casey.post("/api/game/declarations", json={"text": "Blues stand alone"}).json()["status"] == "made"
    assert len(client.get("/api/game/declarations").json()["declarations"]) == 3 and client.get("/api/game/declarations").json()["team"] is None
    assert len(casey.get("/api/game/events").json()["events"]) == 2


def test_a_team_makes_only_so_many_declarations_in_a_day_of_the_world(client):
    headers = key(client)
    alex, casey = player(client, "Alex"), player(client, "Casey")
    alone = [TEAMS[0], TEAMS[1] | {"players": [TEAMS[1]["players"][0]]}, TEAMS[2]]  # Alex alone on the Reds: what he puts up is made at once
    clock = lambda day: {"day": day, "time": 100}  # noqa: E731
    beat(client, headers, alone)  # the game has sent no time: nothing is counted
    assert alex.get("/api/game/declarations").json()["daily"] == 1 and alex.get("/api/game/declarations").json()["left_today"] is None
    assert alex.post("/api/game/declarations", json={"text": "Before the clock"}).status_code == 200
    beat(client, headers, alone, clock=clock(3))
    assert alex.get("/api/game/declarations").json()["left_today"] == 1
    assert alex.post("/api/game/declarations", json={"text": "One"}).json()["status"] == "made"
    assert alex.get("/api/game/declarations").json()["left_today"] == 0
    refused = alex.post("/api/game/declarations", json={"text": "Two"})
    assert refused.status_code == 409 and "for today" in refused.json()["detail"]
    assert casey.post("/api/game/declarations", json={"text": "The Blues' own"}).status_code == 200  # each team has its own
    beat(client, headers, alone, clock=clock(4))  # the next day of the world
    assert alex.post("/api/game/declarations", json={"text": "Two"}).status_code == 200

    # the host sets how many: it counts at once, and the game is not held for it
    submit(client, daily_declarations=3)
    stamp = client.get("/api/game/pairing/setup", headers=headers).json()["stamp"]
    assert alex.get("/api/game/declarations").json() | {"declarations": []} == {"team": 1, "declarations": [], "daily": 3, "left_today": 2}
    changed = client.put("/api/game/settings", json={"values": {"daily_declarations": 0, "player_daily_post_limit": 2}}).json()
    assert changed["restart"] is False and changed["sent"] == 0 and client.get("/api/game/pairing/setup", headers=headers).json()["stamp"] == stamp
    assert alex.get("/api/game/declarations").json()["left_today"] is None
    for text in ("Three", "Four", "Five"):
        assert alex.post("/api/game/declarations", json={"text": text}).status_code == 200
    game = client.get("/api/game/pairing/setup", headers=headers).json()["setup"]
    assert game["teams"]["daily_declarations"] == "unlimited" and game["teams"]["social"] == {"player_daily_post_limit": 2}


def test_a_declaration_fails_after_a_day(client, monkeypatch):
    headers = key(client)
    alex = player(client, "Alex")
    beat(client, headers)
    put = alex.post("/api/game/declarations", json={"text": "Soon"}).json()
    real = events.now
    monkeypatch.setattr(events, "now", lambda: real() + timedelta(hours=25))
    assert alex.get("/api/game/declarations").json()["declarations"][0]["status"] == "failed"
    assert alex.post(f'/api/game/declarations/{put["id"]}/vote', json={"yes": True}).status_code == 409


def test_a_leader_is_told_of_an_alliance_offered_and_may_refuse_it(client):
    headers = key(client)
    submit(client, alliances=True)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    offered = [team | ({"offers": [2]} if team["team"] == 1 else {}) for team in TEAMS]  # the Blues have offered the Reds an alliance
    beat(client, headers, teams_=offered)
    waits = alex.get("/api/game/notices").json()["notices"]
    assert [(notice["id"], notice["kind"], notice["team"], notice["other"], notice["text"]) for notice in waits] == [("alliance:1:2", "alliance", 1, 2, "Blues offers Reds an alliance.")]
    assert blaze.get("/api/game/notices").json()["notices"] == [] and casey.get("/api/game/notices").json()["notices"] == [] and client.get("/api/game/notices").json()["notices"] == []
    assert blaze.delete("/api/game/teams/1/alliance/offers/from/2").status_code == 403  # only the leader
    assert casey.delete("/api/game/teams/2/alliance/offers/from/1").status_code == 409  # the Reds have offered the Blues none
    refused = alex.delete("/api/game/teams/1/alliance/offers/from/2")
    assert refused.status_code == 200 and refused.json()["kind"] == "ally_withdraw"
    handed = beat(client, headers, teams_=offered)
    assert [(order["kind"], order["team"], order["to"]) for order in handed] == [("ally_withdraw", 2, 1)]  # the game takes the Blues' offer back


def test_the_game_beginning_is_an_event(client):
    headers = key(client)
    casey = player(client, "Casey")
    beat(client, headers, clock={"day": 1, "time": 0})  # the players are held: nothing has begun
    assert casey.get("/api/game/events").json()["events"] == []
    beat(client, headers, clock={"day": 1, "time": 40, "played_ticks": 5})
    beat(client, headers, clock={"day": 1, "time": 140, "played_ticks": 105})
    assert [(event["kind"], event["text"], event["day"], event["time"]) for event in casey.get("/api/game/events").json()["events"]] == [("start", "The game begins", 1, 40)]


def test_a_world_met_late_in_its_game_has_no_beginning_written(client):
    headers = key(client)
    casey = player(client, "Casey")
    beat(client, headers, clock={"day": 9, "time": 500, "played_ticks": 200000})
    beat(client, headers, clock={"day": 9, "time": 600, "played_ticks": 200100})
    assert casey.get("/api/game/events").json()["events"] == []


def test_a_team_renamed_is_an_event_once(client):
    headers = key(client)
    casey = player(client, "Casey")
    beat(client, headers)
    renamed = [TEAMS[0], TEAMS[1] | {"name": "Crimson"}, TEAMS[2]]
    beat(client, headers, teams_=renamed, clock={"day": 2, "time": 500, "difficulty": 1.0})
    beat(client, headers, teams_=renamed, clock={"day": 2, "time": 600, "difficulty": 1.0})  # nothing new
    seen = casey.get("/api/game/events").json()["events"]
    assert [(event["kind"], event["text"], event["team"], event["day"], event["time"]) for event in seen if event["kind"] == "rename"] == [("rename", "Reds are now called Crimson", 1, 2, 500)]
    # and again when it is named back, whoever did it
    beat(client, headers, clock={"day": 2, "time": 700, "difficulty": 1.0})
    assert [event["text"] for event in casey.get("/api/game/events").json()["events"] if event["kind"] == "rename"] == ["Crimson are now called Reds", "Reds are now called Crimson"]
