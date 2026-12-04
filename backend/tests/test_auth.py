import json

import pytest
from fastapi.testclient import TestClient

from app import auth
from app.config import settings
from app.main import app
from test_game import HOST, client  # noqa: F401  (client is the fixture: it is logged in as the host)


@pytest.fixture
def stranger(client):
    """A browser nobody has logged in on, at the same app."""
    return TestClient(app)


@pytest.fixture
def no_host(client):
    """The app before its host's login is made."""
    client.post("/api/auth/logout")
    session = next(app.dependency_overrides[auth.session]())
    session.delete(session.get(auth.HostAccount, 1))
    session.commit()
    return TestClient(app)


def test_a_new_app_has_no_host_and_offers_the_names_found(no_host, monkeypatch):
    monkeypatch.setattr(settings, "host_names", "Alice, not a name!, Bob_2, Alice")
    assert no_host.get("/api/auth").json() == {"me": None, "host_exists": False, "host_names": ["Alice", "Bob_2"]}


def test_the_host_is_made_once(no_host, stranger):
    assert no_host.post("/api/auth/host/setup", json={"username": "Alice", "password": "short"}).status_code == 422
    assert no_host.post("/api/auth/host/setup", json={"username": "not a name", "password": "long enough"}).status_code == 422
    made = no_host.post("/api/auth/host/setup", json={"username": "Alice", "password": "long enough"})
    assert made.json() == {"role": "host", "username": "Alice"}
    assert no_host.get("/api/auth").json() == {"me": {"role": "host", "username": "Alice"}, "host_exists": True, "host_names": []}
    assert stranger.post("/api/auth/host/setup", json={"username": "Mallory", "password": "long enough"}).status_code == 409


def test_only_the_hosts_name_and_password_log_in_as_the_host(stranger):
    assert stranger.post("/api/auth/host", json={"username": "Hosty", "password": "wrong"}).status_code == 401
    assert stranger.post("/api/auth/host", json={"username": "Other", "password": HOST["password"]}).status_code == 401
    assert stranger.get("/api/auth").json()["me"] is None
    assert stranger.post("/api/auth/host", json={"username": "hosty", "password": HOST["password"]}).json() == {"role": "host", "username": "Hosty"}
    assert stranger.get("/api/game/setup").status_code == 200


def test_the_password_is_kept_as_a_hash(client):
    session = next(app.dependency_overrides[auth.session]())
    kept = session.get(auth.HostAccount, 1).password_hash
    assert HOST["password"] not in kept and kept.startswith("scrypt$")


def test_a_player_the_host_added_logs_in_and_is_not_the_host(client, stranger):
    assert stranger.get("/api/game").status_code == 401
    assert stranger.post("/api/auth/player", json={"username": "Steve", "password": "anything"}).status_code == 401
    token = client.post("/api/players", json={"username": "Steve"}).json()["invite_link"].removeprefix("/invite/")
    password = "steve's password"
    assert TestClient(app).post(f"/api/auth/invite/{token}", json={"password": password}).status_code == 200
    assert stranger.post("/api/auth/player", json={"username": "Steve", "password": "wrong"}).status_code == 401
    assert stranger.post("/api/auth/player", json={"username": "steve", "password": password}).json() == {"role": "player", "username": "Steve"}
    assert stranger.get("/api/players").status_code == 403
    assert stranger.get("/api/game").status_code == 200
    assert stranger.get("/api/game/setup").status_code == 403
    assert stranger.put("/api/game/setup", json={}).status_code == 403
    assert stranger.post("/api/game/key").status_code == 403


def test_nobody_logged_in_reaches_no_host_route_but_the_game_still_does(client, stranger):
    key = client.post("/api/game/key").json()["pairing_key"]
    assert stranger.get("/api/game/setup").status_code == 401
    assert stranger.post("/api/game/key").status_code == 401
    assert stranger.get("/api/game/pairing", headers={"Authorization": f"Bearer {key}"}).status_code == 200
    assert stranger.get("/api/health").status_code == 200


def test_logging_out_ends_the_login(client):
    assert client.get("/api/auth").json()["me"]["role"] == "host"
    assert client.post("/api/auth/logout").json() == {"status": "ok"}
    assert client.get("/api/auth").json()["me"] is None
    assert client.get("/api/game/setup").status_code == 401


def test_prism_names_are_read_with_the_account_in_use_first(tmp_path):
    accounts = [{"profile": {"name": "Second"}}, {"profile": {"name": "First"}, "active": True}, {"type": "MSA"}]
    (tmp_path / "accounts.json").write_text(json.dumps({"accounts": accounts}), encoding="utf-8")
    assert auth.prism_names([tmp_path, tmp_path / "missing"]) == ["First", "Second"]


def test_a_ticket_logs_one_browser_in_as_the_host_once(stranger):
    assert stranger.post("/api/auth/host/ticket", json={"username": "Hosty", "password": "wrong"}).status_code == 401
    ticket = stranger.post("/api/auth/host/ticket", json=HOST).json()
    assert stranger.get("/api/auth").json()["me"] is None  # asking for one logs nobody in
    assert stranger.post("/api/auth/host/ticket/login", json={"ticket": "made up"}).status_code == 401
    assert stranger.post("/api/auth/host/ticket/login", json=ticket).json() == {"role": "host", "username": "Hosty"}
    assert TestClient(app).post("/api/auth/host/ticket/login", json=ticket).status_code == 401


def test_a_ticket_runs_out(stranger, monkeypatch):
    ticket = stranger.post("/api/auth/host/ticket", json=HOST).json()
    later = auth.now() + auth.TICKET_LASTS * 2
    monkeypatch.setattr(auth, "now", lambda: later)
    assert stranger.post("/api/auth/host/ticket/login", json=ticket).status_code == 401
