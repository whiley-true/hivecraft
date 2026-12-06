from fastapi.testclient import TestClient

from app.main import app
from test_game import HOST, client  # noqa: F401  (client is the fixture: it is logged in as the host, Hosty)
from test_teams import player


def logs_in(name, password) -> int:
    return TestClient(app).post("/api/auth/host", json={"username": name, "password": password}).status_code


def test_the_host_gives_their_login_a_name_and_a_password_of_its_own(client):
    assert client.get("/api/auth/host/login").json() == {"minecraft_name": "Hosty", "login_name": None}
    # the password as it is now is needed, and a name is a name
    assert client.put("/api/auth/host/login", json={"current": "wrong", "login_name": "hosty_admin"}).status_code == 401
    assert client.put("/api/auth/host/login", json={"current": HOST["password"], "login_name": "not a name!"}).status_code == 422
    assert client.put("/api/auth/host/login", json={"current": HOST["password"], "new_password": "short"}).status_code == 422
    assert client.get("/api/auth/host/login").json()["login_name"] is None

    changed = client.put("/api/auth/host/login", json={"current": HOST["password"], "login_name": "hosty_admin", "new_password": "another good one"})
    assert changed.json() == {"minecraft_name": "Hosty", "login_name": "hosty_admin"}
    # the new name logs in, whatever its capitals, and so does the Minecraft name still; the old password does not
    assert logs_in("Hosty_Admin", "another good one") == 200 and logs_in("Hosty", "another good one") == 200
    assert logs_in("hosty_admin", HOST["password"]) == 401 and logs_in("someone", "another good one") == 401
    # the host is who they were, everywhere else: this browser is still logged in, by their Minecraft name
    assert client.get("/api/auth").json()["me"] == {"role": "host", "username": "Hosty"}
    assert TestClient(app).post("/api/auth/host/ticket", json={"username": "hosty_admin", "password": "another good one"}).status_code == 200

    # the name alone, the password kept; and the Minecraft name, or nothing, takes the chosen name away
    assert client.put("/api/auth/host/login", json={"current": "another good one", "login_name": "boss"}).json()["login_name"] == "boss"
    assert logs_in("boss", "another good one") == 200 and logs_in("hosty_admin", "another good one") == 401
    assert client.put("/api/auth/host/login", json={"current": "another good one", "login_name": "HOSTY"}).json()["login_name"] is None
    assert logs_in("boss", "another good one") == 401 and logs_in("Hosty", "another good one") == 200


def test_only_the_host_changes_the_hosts_login(client):
    alex = player(client, "Alex")
    assert alex.get("/api/auth/host/login").status_code == 403
    assert alex.put("/api/auth/host/login", json={"current": HOST["password"], "login_name": "mine_now"}).status_code == 403
    assert TestClient(app).get("/api/auth/host/login").status_code == 401
