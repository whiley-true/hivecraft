from fastapi.testclient import TestClient

from app import setup, wool
from app.main import app
from test_game import client, key  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)
from test_teams import TEAMS, beat, player  # Reds: Alex (leader) and Blaze; Blues: Casey

FLAG = wool.encoded(20, 40, [(0xA1, 0x27, 0x22, 255)] * 800)  # a banner's face, of red wool
NEWER = wool.encoded(20, 40, [(0x35, 0x39, 0x9D, 255)] * 800)  # and one of blue
WIDE = wool.encoded(64, 64, [(0xA1, 0x27, 0x22, 255)] * 4096)
SOUND = b"OggS" + b"a sound"


def submitted(client):
    """A setup of Reds and Blues is submitted, the Reds with a flag and an anthem of the host's."""
    flag = client.put("/api/game/setup/files?kind=flag&name=reds.png", content=FLAG).json()
    anthem = client.put("/api/game/setup/files?kind=anthem&name=reds.ogg", content=SOUND).json()
    two = [{"name": "Reds", "colour": "red", "flag": {"id": flag["id"], "name": flag["name"]}, "anthem": {"id": anthem["id"], "name": anthem["name"]}},
           {"name": "Blues", "colour": "blue"}]
    saved = client.put("/api/game/setup", json={"world_name": "Arena", "teams": two})
    assert saved.status_code == 200
    client.put("/api/game/setup", json=saved.json()["choices"] | {"approved": setup.SECTION_IDS})
    assert client.post("/api/game/setup/submit").status_code == 200
    return flag, anthem


def test_every_team_has_the_setups_files_until_its_leader_changes_them(client):
    headers = key(client)
    flag, anthem = submitted(client)
    alex, blaze, casey = player(client, "Alex"), player(client, "Blaze"), player(client, "Casey")
    assert alex.get("/api/game/teams/looks").json() == {"teams": []}  # the game has sent no teams yet
    beat(client, headers)

    seen = {look["team"]: look for look in casey.get("/api/game/teams/looks").json()["teams"]}
    assert seen[1]["flag"] == {"id": flag["id"], "name": "reds.png", "changed_by": None, "changed_at": None} and seen[1]["anthem"]["name"] == "reds.ogg"
    assert seen[1]["war_cry"] is None and seen[2]["flag"] is None and not seen[1]["may_change"] and seen[2]["may_change"]  # Casey leads the Blues, not the Reds
    # everyone logged in sees every team's flag and hears its anthem; nobody else does
    assert casey.get("/api/game/teams/1/files/flag").content == FLAG and casey.get("/api/game/teams/1/files/anthem").headers["content-type"] == "audio/ogg"
    assert casey.get("/api/game/teams/1/files/war_cry").status_code == 404 and casey.get("/api/game/teams/9/files/flag").status_code == 404
    assert TestClient(app).get("/api/game/teams/looks").status_code == 401 and TestClient(app).get("/api/game/teams/1/files/flag").status_code == 401

    # the leader changes their own team's, and only theirs; a team mate who does not lead changes nothing
    mine = {look["team"]: look["may_change"] for look in alex.get("/api/game/teams/looks").json()["teams"]}
    assert mine == {0: False, 1: True, 2: False}
    assert blaze.put("/api/game/teams/1/files/war_cry?name=cry.ogg", content=SOUND).status_code == 403
    assert alex.put("/api/game/teams/2/files/flag?name=x.png", content=FLAG).status_code == 403
    assert alex.put("/api/game/teams/1/files/flag?name=x.png", content=WIDE).status_code == 422  # not a banner's face
    assert alex.put("/api/game/teams/1/files/anthem?name=x.ogg", content=FLAG).status_code == 422  # not a sound
    assert alex.put("/api/game/teams/1/files/shield?name=x.png", content=FLAG).status_code == 422
    assert alex.put("/api/game/teams/0/files/flag?name=x.png", content=FLAG).status_code == 404  # the team of the defeated is nobody's
    changed = alex.put("/api/game/teams/1/files/war_cry?name=cry.ogg", content=SOUND + b"!")
    assert changed.status_code == 200 and changed.json()["war_cry"]["changed_by"] == "Alex" and changed.json()["flag"]["id"] == flag["id"]
    newer = alex.put("/api/game/teams/1/files/flag?name=newer.png", content=NEWER).json()
    assert newer["flag"]["name"] == "newer.png" and newer["flag"]["id"] != flag["id"]
    assert casey.get("/api/game/teams/1/files/flag").content == NEWER and casey.get("/api/game/teams/1/files/war_cry").content == SOUND + b"!"
    # a flag in any colours is kept in wool's: nearly red is red wool
    nearly = alex.put("/api/game/teams/1/files/flag?name=nearly.png", content=wool.encoded(20, 40, [(200, 30, 30, 255)] * 800))
    assert nearly.status_code == 200 and casey.get("/api/game/teams/1/files/flag").content == FLAG
    # the host may too; and the setup is as it was, so nothing holds the game for a restart
    assert client.put("/api/game/teams/2/files/flag?name=blues.png", content=FLAG).json()["flag"]["changed_by"] == "Hosty"
    assert client.get("/api/game/setup").json()["choices"]["teams"][0]["flag"]["id"] == flag["id"]
    assert client.post("/api/game/heartbeat", json={"world_id": "11111111-1111-1111-1111-111111111111", "teams": TEAMS}, headers=headers).json()["setup_current"] is True

    # taking one away brings the setup's back, or none where the setup gave none
    assert alex.delete("/api/game/teams/1/files/flag").json()["flag"]["id"] == flag["id"]
    assert alex.delete("/api/game/teams/1/files/war_cry").json()["war_cry"] is None
    assert blaze.delete("/api/game/teams/1/files/anthem").status_code == 403


def test_a_team_sees_what_it_has_of_what_is_limited(client):
    headers = key(client)
    alex, casey = player(client, "Alex"), player(client, "Casey")
    beat(client, headers)
    assert alex.get("/api/game/teams/1/limits").json() == {"team": 1, "name": "Reds", "limits": None, "counted": False}  # the game has not said
    hold = lambda team, limits=None: {"team": team, "hive": {"founded": team == 1, "modules": ["rc", "gps"] if team == 1 else [], "components": ["power"]}, "chest": {"rows": 3, "slots": []}} | ({"limits": limits} if limits is not None else {})
    beat(client, headers, holdings=[hold(1, [{"kind": "computer", "count": 3, "limit": 8}, {"kind": "chest", "count": 2, "limit": 0}, {"kind": "pocket_computer", "count": 2, "limit": 4}, {"kind": "something_new", "count": 1, "limit": 1}]), hold(2)])
    reds = alex.get("/api/game/teams/1/limits").json()
    assert reds["counted"] and reds["limits"] == [
        {"kind": "hivemind", "name": "HiveMind", "count": 1, "limit": 1}, {"kind": "hive_components", "name": "HiveMind components made", "count": 1, "limit": 4},
        {"kind": "modules", "name": "Modules fitted", "count": 2, "limit": 21},
        {"kind": "computer", "name": "Computers (all kinds)", "count": 3, "limit": 8}, {"kind": "chest", "name": "Team chests", "count": 2, "limit": None},
        {"kind": "pocket_computer", "name": "Pocket computers (one a player)", "count": 2, "limit": 4}, {"kind": "something_new", "name": "Something new", "count": 1, "limit": 1}]
    # a game that says nothing of what is placed (older than mod 2.45.0, or not restarted since): the hive's lines alone
    blues = casey.get("/api/game/teams/2/limits").json()
    assert not blues["counted"] and [(each["kind"], each["count"]) for each in blues["limits"]] == [("hivemind", 0), ("hive_components", 1), ("modules", 0)]
    assert casey.get("/api/game/teams/1/limits").status_code == 403 and client.get("/api/game/teams/1/limits").status_code == 200
