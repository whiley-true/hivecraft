from fastapi.testclient import TestClient

from app.main import app
from test_game import client  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)


def logged_in(username: str, password: str) -> TestClient:
    browser = TestClient(app)
    assert browser.post("/api/auth/player", json={"username": username, "password": password}).status_code == 200
    return browser


def test_the_host_is_the_first_player_and_cannot_be_renamed_or_removed(client):
    players = client.get("/api/players").json()
    assert [(p["username"], p["is_host"]) for p in players] == [("Hosty", True)]
    assert players[0]["temporary_password"] and players == client.get("/api/players").json()
    assert client.delete("/api/players/Hosty").status_code == 409
    assert client.put("/api/players/Hosty", json={"username": "Other"}).status_code == 409
    assert client.post("/api/players/Hosty/password").status_code == 200


def test_players_are_added_once_a_name_and_listed_by_name(client):
    assert client.post("/api/players", json={"username": "not a name"}).status_code == 422
    assert client.post("/api/players", json={"username": "Zed"}).status_code == 200
    assert client.post("/api/players", json={"username": "alice"}).status_code == 200
    assert client.post("/api/players", json={"username": "ALICE"}).status_code == 409
    assert [p["username"] for p in client.get("/api/players").json()] == ["Hosty", "alice", "Zed"]


def test_a_player_chooses_a_password_the_host_then_cannot_see(client):
    temporary = client.post("/api/players", json={"username": "Steve"}).json()["temporary_password"]
    steve = logged_in("Steve", temporary)
    assert steve.get("/api/auth").json()["me"] == {"role": "player", "username": "Steve", "temporary": True}
    assert steve.post("/api/auth/password", json={"new": "short"}).status_code == 422
    assert steve.post("/api/auth/password", json={"new": "my own password"}).json()["temporary"] is False
    assert steve.get("/api/auth").json()["me"]["temporary"] is False

    listed = next(p for p in client.get("/api/players").json() if p["username"] == "Steve")
    assert listed["temporary_password"] is None and "my own password" not in client.get("/api/players").text
    assert TestClient(app).post("/api/auth/player", json={"username": "Steve", "password": temporary}).status_code == 401
    # from now on a change needs the password they have
    assert steve.post("/api/auth/password", json={"new": "another password"}).status_code == 401
    assert steve.post("/api/auth/password", json={"current": "my own password", "new": "another password"}).status_code == 200
    logged_in("Steve", "another password")
    assert client.post("/api/auth/password", json={"new": "another password"}).status_code == 403  # the host


def test_a_reset_gives_a_new_temporary_password_and_logs_the_player_out(client):
    first = client.post("/api/players", json={"username": "Steve"}).json()["temporary_password"]
    steve = logged_in("Steve", first)
    steve.post("/api/auth/password", json={"new": "my own password"})

    second = client.post("/api/players/steve/password").json()["temporary_password"]
    assert second and second != first
    assert steve.get("/api/auth").json()["me"] is None
    assert TestClient(app).post("/api/auth/player", json={"username": "Steve", "password": "my own password"}).status_code == 401
    assert logged_in("Steve", second).get("/api/auth").json()["me"]["temporary"] is True
    assert client.get("/api/auth").json()["me"]["role"] == "host"  # the host's own login is untouched


def test_a_player_is_renamed_and_removed(client):
    password = client.post("/api/players", json={"username": "Stve"}).json()["temporary_password"]
    client.post("/api/players", json={"username": "Alex"})
    steve = logged_in("Stve", password)

    assert client.put("/api/players/Stve", json={"username": "Alex"}).status_code == 409
    assert client.put("/api/players/Nobody", json={"username": "Steve"}).status_code == 404
    assert client.put("/api/players/Stve", json={"username": "Steve"}).json()["temporary_password"] == password
    assert steve.get("/api/auth").json()["me"] is None
    steve = logged_in("Steve", password)

    assert client.delete("/api/players/Steve").json() == {"status": "ok"}
    assert steve.get("/api/auth").json()["me"] is None and steve.get("/api/game").status_code == 401
    assert TestClient(app).post("/api/auth/player", json={"username": "Steve", "password": password}).status_code == 401
    assert client.delete("/api/players/Steve").status_code == 404
