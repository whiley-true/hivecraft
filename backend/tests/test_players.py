from datetime import timedelta

from fastapi.testclient import TestClient

from app import auth
from app.main import app
from test_game import client  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)


def token_of(player: dict) -> str:
    assert player["invite_link"].startswith("/invite/")  # no address in App config: a path alone
    return player["invite_link"].removeprefix("/invite/")


def invited(client, username: str) -> str:
    """Adds a player; the answer is the word in their invite link."""
    return token_of(client.post("/api/players", json={"username": username}).json())


def accepted(token: str, password: str, **more) -> TestClient:
    browser = TestClient(app)
    assert browser.post(f"/api/auth/invite/{token}", json={"password": password, **more}).status_code == 200
    return browser


def logged_in(username: str, password: str) -> TestClient:
    browser = TestClient(app)
    assert browser.post("/api/auth/player", json={"username": username, "password": password}).status_code == 200
    return browser


def test_the_host_is_the_first_player_and_cannot_be_renamed_or_removed(client):
    players = client.get("/api/players").json()
    assert [(p["username"], p["is_host"]) for p in players] == [("Hosty", True)]
    assert players[0]["invite_link"] and players == client.get("/api/players").json()
    assert client.delete("/api/players/Hosty").status_code == 409
    assert client.put("/api/players/Hosty", json={"username": "Other"}).status_code == 409
    assert client.post("/api/players/Hosty/invite").status_code == 200


def test_players_are_added_once_a_name_and_listed_by_name(client):
    assert client.post("/api/players", json={"username": "not a name"}).status_code == 422
    assert client.post("/api/players", json={"username": "Zed"}).status_code == 200
    assert client.post("/api/players", json={"username": "alice"}).status_code == 200
    assert client.post("/api/players", json={"username": "ALICE"}).status_code == 409
    assert [p["username"] for p in client.get("/api/players").json()] == ["Hosty", "alice", "Zed"]


def test_a_player_accepts_their_invite_and_the_host_never_sees_a_password(client):
    token = invited(client, "Steve")
    stranger = TestClient(app)
    assert stranger.get(f"/api/auth/invite/{token}").json()["username"] == "Steve"
    assert stranger.get("/api/auth/invite/not-a-link").status_code == 404
    # until the link is used there is no password to log in with
    assert stranger.post("/api/auth/player", json={"username": "Steve", "password": ""}).status_code in (401, 422)
    assert stranger.post("/api/auth/player", json={"username": "Steve", "password": token}).status_code == 401
    assert stranger.post(f"/api/auth/invite/{token}", json={"password": "short"}).status_code == 422

    steve = accepted(token, "my own password")
    assert steve.get("/api/auth").json()["me"] == {"role": "player", "username": "Steve"}
    listed = next(p for p in client.get("/api/players").json() if p["username"] == "Steve")
    assert listed["invite_link"] is None and "my own password" not in client.get("/api/players").text
    # the link is used up
    assert stranger.get(f"/api/auth/invite/{token}").status_code == 404
    assert stranger.post(f"/api/auth/invite/{token}", json={"password": "someone else's"}).status_code == 404
    # a change needs the password they have
    assert steve.post("/api/auth/password", json={"new": "another password"}).status_code == 422
    assert steve.post("/api/auth/password", json={"current": "wrong", "new": "another password"}).status_code == 401
    assert steve.post("/api/auth/password", json={"current": "my own password", "new": "another password"}).status_code == 200
    logged_in("Steve", "another password")
    assert client.post("/api/auth/password", json={"current": "x", "new": "another password"}).status_code == 403  # the host


def test_a_new_invite_replaces_the_old_one_and_the_password(client):
    first = invited(client, "Steve")
    second = token_of(client.post("/api/players/steve/invite").json())
    assert second != first and TestClient(app).get(f"/api/auth/invite/{first}").status_code == 404
    steve = accepted(second, "my own password")

    third = token_of(client.post("/api/players/steve/invite").json())
    assert steve.get("/api/auth").json()["me"] is None
    assert TestClient(app).post("/api/auth/player", json={"username": "Steve", "password": "my own password"}).status_code == 401
    assert accepted(third, "a newer password").get("/api/auth").json()["me"]["username"] == "Steve"
    assert client.get("/api/auth").json()["me"]["role"] == "host"  # the host's own login is untouched


def test_an_invite_runs_out_and_its_link_is_written_with_the_apps_address(client, monkeypatch):
    token = invited(client, "Steve")
    assert client.put("/api/config", json={"domain": "Hive.Example.com", "url_prefix": "hivecraft/", "invite_days": 2}).json()["base_url"] == "https://hive.example.com/hivecraft"
    listed = next(p for p in client.get("/api/players").json() if p["username"] == "Steve")
    assert listed["invite_link"] == f"https://hive.example.com/hivecraft/invite/{token}" and listed["invite_expired"] is False

    later = auth.now() + timedelta(days=3)
    monkeypatch.setattr(auth, "now", lambda: later)
    assert TestClient(app).get(f"/api/auth/invite/{token}").status_code == 404
    assert TestClient(app).post(f"/api/auth/invite/{token}", json={"password": "my own password"}).status_code == 404
    client.put("/api/config", json={"invite_days": 0})  # never runs out
    assert TestClient(app).get(f"/api/auth/invite/{token}").json()["expires_at"] is None


def test_a_player_says_they_will_spectate(client):
    token = invited(client, "Steve")
    spectating = lambda: next(p for p in client.get("/api/players").json() if p["username"] == "Steve")["spectator"]  # noqa: E731
    assert spectating() is False
    accepted(token, "my own password", spectator=True)
    assert spectating() is True
    assert TestClient(app).post("/api/auth/player", json={"username": "Steve", "password": "my own password"}).status_code == 200
    assert spectating() is False
    assert TestClient(app).post("/api/auth/player", json={"username": "Steve", "password": "my own password", "spectator": True}).status_code == 200
    assert spectating() is True


def test_a_player_is_renamed_and_removed(client):
    token = invited(client, "Stve")
    client.post("/api/players", json={"username": "Alex"})

    assert client.put("/api/players/Stve", json={"username": "Alex"}).status_code == 409
    assert client.put("/api/players/Nobody", json={"username": "Steve"}).status_code == 404
    assert token_of(client.put("/api/players/Stve", json={"username": "Steve"}).json()) == token  # the link they were sent still works
    steve = accepted(token, "my own password")
    assert client.put("/api/players/Steve", json={"username": "Steve2"}).status_code == 200
    assert steve.get("/api/auth").json()["me"] is None
    steve = logged_in("Steve2", "my own password")

    assert client.delete("/api/players/Steve2").json() == {"status": "ok"}
    assert steve.get("/api/auth").json()["me"] is None and steve.get("/api/game").status_code == 401
    assert TestClient(app).post("/api/auth/player", json={"username": "Steve2", "password": "my own password"}).status_code == 401
    assert client.delete("/api/players/Steve2").status_code == 404


def test_app_config_is_the_hosts_and_checked(client):
    start = client.get("/api/config").json()
    assert start["domain"] == "" and start["base_url"] == "" and start["https"] is True and start["invite_days"] == 7 and start["login_days"] == 30
    assert TestClient(app).get("/api/config").status_code == 401
    for wrong in ({"domain": "https://hive.example.com"}, {"domain": "hive.example.com/app"}, {"url_prefix": "a b"}, {"invite_days": -1},
                  {"login_days": 0}, {"support_link": "discord.gg/x"}, {"game_address": "play example"}):
        assert client.put("/api/config", json=wrong).status_code == 422, wrong
    saved = client.put("/api/config", json={"domain": "203.0.113.7:8200", "https": False, "support_link": "https://discord.gg/x", "game_address": "play.example.com"}).json()
    assert saved["base_url"] == "http://203.0.113.7:8200" and client.get("/api/config").json() == saved
    assert TestClient(app).get("/api/config/public").json() == {"support_link": "https://discord.gg/x"}


def test_a_login_lasts_the_days_in_app_config(client, monkeypatch):
    client.put("/api/config", json={"login_days": 1})
    later = auth.now() + timedelta(days=2)
    monkeypatch.setattr(auth, "now", lambda: later)
    assert client.get("/api/auth").json()["me"] is None
