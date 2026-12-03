from app import performance, setup
from app.config import settings
from test_game import client  # noqa: F401  (client is the fixture: it is logged in as the host)

GAME = {"players": 8, "spectators": 0, "game_gb": 16}


def test_the_machine_is_what_the_menu_read(client, monkeypatch):
    monkeypatch.setattr(settings, "machine_threads", 12)
    monkeypatch.setattr(settings, "machine_memory_gb", 32)
    monkeypatch.setattr(settings, "game_memory_gb", 0)
    assert client.get("/api/game/setup/machine").json() == {"threads": 12, "memory_gb": 32, "game_gb": 16, "game_gb_known": False, "read_by": "menu"}
    monkeypatch.setattr(settings, "game_memory_gb", 10)
    assert client.get("/api/game/setup/machine").json()["game_gb"] == 10
    monkeypatch.setattr(settings, "machine_threads", 0)
    assert client.get("/api/game/setup/machine").json()["read_by"] == "app"


def test_the_impact_is_the_games_old_sum(client):
    # 8 players at simulation 8: 8 * 17 * 17 = 2312 chunks, and one hive's 125 kept running
    impact = client.post("/api/game/setup/impact", json=GAME | {"view_distance": 10, "simulation_distance": 8, "max_hives": 1,
                                                                 "active_chunks_per_team": 125, "computer_ms_per_tick": 10}).json()
    assert impact["ticking_chunks"] == 2437
    assert impact["tick_percent"] == round((2437 * 0.004 + 10) / 50 * 100) == 39
    assert impact["memory_gb"] == round(5 + (8 * 21 * 21 + 125) * 0.00015, 1)
    assert impact["level"] == 0 and impact["level_name"] == "Low" and impact["ticks_per_second"] == 20
    assert set(impact["settings"]) == {"view_distance", "simulation_distance", "max_hives", "active_chunks_per_team", "computer_ms_per_tick"}

    heavy = client.post("/api/game/setup/impact", json=GAME | {"players": 50, "view_distance": 24, "simulation_distance": 24,
                                                                "max_hives": 5, "active_chunks_per_team": 500}).json()
    assert heavy["level"] == 3 and heavy["ticks_per_second"] < 20
    assert client.post("/api/game/setup/impact", json=GAME | {"view_distance": 99}).status_code == 422


def test_a_recommendation_fits_every_range_and_rates_the_load_asked_for(client):
    for load in range(4):
        answer = client.post("/api/game/setup/recommend", json=GAME | {"teams": 3, "load": load}).json()
        assert answer["impact"]["level"] <= load
        assert answer["values"]["max_hives"] == 3 and set(answer["guessed"]) == set(performance.GUESSES)
        assert answer["values"]["simulation_distance"] < answer["values"]["view_distance"]
        # every value is one the setup takes
        assert client.put("/api/game/setup", json=answer["values"]).status_code == 200, answer["values"]
    lean = client.post("/api/game/setup/recommend", json=GAME | {"teams": 1, "load": 0}).json()["values"]
    full = client.post("/api/game/setup/recommend", json=GAME | {"teams": 1, "load": 3}).json()["values"]
    assert lean["view_distance"] < full["view_distance"] and lean["computers_per_team"] < full["computers_per_team"]
    assert "pregeneration_radius" not in full and set(full) <= set(setup.FIELDS)
