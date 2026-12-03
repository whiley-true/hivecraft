from datetime import timedelta

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

from app import game
from app.db import Base
from app.main import app

WORLD = {"world_id": "11111111-1111-1111-1111-111111111111", "world_name": "First"}
OTHER = {"world_id": "22222222-2222-2222-2222-222222222222", "world_name": "Second"}
HOST = {"username": "Hosty", "password": "a good password"}


@pytest.fixture
def client():
    """The app on a database of its own, in memory: the tests need no PostgreSQL."""
    engine = create_engine("sqlite://", connect_args={"check_same_thread": False}, poolclass=StaticPool)
    Base.metadata.create_all(engine)
    sessions = sessionmaker(engine, expire_on_commit=False)

    def session():
        with sessions() as db:
            yield db

    app.dependency_overrides[game.session] = session
    client = TestClient(app)
    # the tests here are the host's: this makes the host's login, and the client keeps its cookie
    assert client.post("/api/auth/host/setup", json=HOST).status_code == 200
    yield client
    app.dependency_overrides.clear()


def key(client) -> dict[str, str]:
    """Has the app make a new key, and gives it as a game sends it."""
    return {"Authorization": "Bearer " + client.post("/api/game/key").json()["pairing_key"]}


def test_a_new_app_has_no_key_and_no_world(client):
    assert client.get("/api/game").json() == {"has_key": False, "world": None}
    assert client.post("/api/game/heartbeat", json=WORLD, headers={"Authorization": "Bearer "}).status_code == 401


def test_a_key_is_given_once_and_never_again(client):
    made = client.post("/api/game/key").json()["pairing_key"]
    assert len(made) == 19 and made.count("-") == 3
    assert client.get("/api/game").json() == {"has_key": True, "world": None}
    assert made not in client.get("/api/game").text


@pytest.mark.parametrize("headers", [{}, {"Authorization": "Bearer WRONG-KEY"}, {"Authorization": "Basic abc"}])
def test_a_game_without_the_key_is_refused(client, headers):
    key(client)
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).status_code == 401
    assert client.get("/api/game/pairing", headers=headers).status_code == 401
    assert client.get("/api/game").json()["world"] is None


def test_the_first_world_with_the_key_is_paired_and_another_is_refused(client):
    headers = key(client)
    assert client.get("/api/game/pairing", headers=headers).json()["paired"] is False

    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).json() == {"status": "ok"}
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).status_code == 200
    assert client.post("/api/game/heartbeat", json=OTHER, headers=headers).status_code == 409

    world = client.get("/api/game").json()["world"]
    assert (world["id"], world["name"], world["online"]) == (WORLD["world_id"], "First", True)
    assert client.get("/api/game/pairing", headers=headers).json() == {
        "paired": True, "world_id": WORLD["world_id"], "world_name": "First"}


def test_the_key_is_the_key_however_it_is_typed(client):
    typed = key(client)["Authorization"].lower().replace("-", "")
    assert client.post("/api/game/heartbeat", json=WORLD, headers={"Authorization": typed}).status_code == 200


def test_a_new_key_replaces_the_old_and_lets_go_of_the_world(client):
    old = key(client)
    client.post("/api/game/heartbeat", json=WORLD, headers=old)

    new = key(client)

    assert new != old and client.get("/api/game").json() == {"has_key": True, "world": None}
    assert client.post("/api/game/heartbeat", json=WORLD, headers=old).status_code == 401
    assert client.post("/api/game/heartbeat", json=OTHER, headers=new).status_code == 200
    assert client.get("/api/game").json()["world"]["name"] == "Second"


def test_a_world_not_heard_from_is_offline(client, monkeypatch):
    client.post("/api/game/heartbeat", json=WORLD, headers=key(client))
    later = game.now() + timedelta(seconds=16)
    monkeypatch.setattr(game, "now", lambda: later)
    assert client.get("/api/game").json()["world"]["online"] is False


def test_deleting_the_world_forgets_it_and_its_key(client):
    headers = key(client)
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).status_code == 200
    assert client.get("/api/game").json()["world"]["name"] == "First"
    assert client.delete("/api/game/world").json() == {"has_key": False, "world": None}
    # the world cannot pair itself again with the key it has
    assert client.post("/api/game/heartbeat", json=WORLD, headers=headers).status_code == 401
    client.post("/api/auth/logout")
    assert client.delete("/api/game/world").status_code == 401
