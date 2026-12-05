from fastapi.testclient import TestClient

from app.main import app
from test_game import client  # noqa: F401  (client is the fixture: it is logged in as the host)


def test_a_preset_is_saved_without_its_seed_and_loaded_whole(client):
    assert client.get("/api/game/presets").json() == []
    saved = client.post("/api/game/presets", json={"name": "  Big   game ", "choices": {"world_name": "Arena", "seed": "12345", "max_players": 20, "approved": ["world"]}})
    assert saved.status_code == 200 and saved.json()["name"] == "Big game"
    preset = client.get(f"/api/game/presets/{saved.json()['id']}").json()
    assert preset["choices"]["max_players"] == 20 and preset["choices"]["seed"] == "" and preset["choices"]["view_distance"] == 10
    assert "approved" not in preset["choices"]
    assert client.get("/api/game/setup").json()["saved"] is False  # the draft is not touched
    assert [p["name"] for p in client.get("/api/game/presets").json()] == ["Big game"]


def test_presets_are_checked_and_named_once(client):
    assert client.post("/api/game/presets", json={"name": "A", "choices": {"max_players": 5000}}).status_code == 422
    assert client.post("/api/game/presets", json={"name": "   ", "choices": {}}).status_code == 422
    assert client.post("/api/game/presets", json={"name": "Small", "choices": {}}).status_code == 200
    assert client.post("/api/game/presets", json={"name": "small", "choices": {}}).status_code == 409


def test_a_preset_is_renamed_updated_and_deleted(client):
    first = client.post("/api/game/presets", json={"name": "First", "choices": {}}).json()["id"]
    second = client.post("/api/game/presets", json={"name": "Second", "choices": {}}).json()["id"]
    assert client.put(f"/api/game/presets/{second}", json={"name": "first"}).status_code == 409
    assert client.put(f"/api/game/presets/{second}", json={"name": "Second"}).status_code == 200  # its own name
    renamed = client.put(f"/api/game/presets/{second}", json={"name": "Renamed"}).json()
    assert renamed["name"] == "Renamed" and renamed["choices"]["max_players"] == 8
    updated = client.put(f"/api/game/presets/{second}", json={"choices": {"max_players": 12}}).json()
    assert updated["name"] == "Renamed" and updated["choices"]["max_players"] == 12
    assert client.delete(f"/api/game/presets/{first}").json() == {"status": "ok"}
    assert client.delete(f"/api/game/presets/{first}").status_code == 404
    assert client.get(f"/api/game/presets/{first}").status_code == 404
    assert [p["name"] for p in client.get("/api/game/presets").json()] == ["Renamed"]


def test_presets_and_the_machine_are_the_hosts(client):
    stranger = TestClient(app)
    for path in ("/api/game/presets", "/api/game/setup/machine"):
        assert stranger.get(path).status_code == 401
    assert stranger.post("/api/game/setup/submit").status_code == 401
