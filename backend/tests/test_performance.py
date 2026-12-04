from app import performance, setup
from app.config import settings
from test_game import client  # noqa: F401  (client is the fixture: it is logged in as the host)

GAME = {"players": 8, "spectators": 0, "game_gb": 16}


def test_the_machine_is_what_the_menu_read(client, monkeypatch):
    monkeypatch.setattr(settings, "machine_threads", 12)
    monkeypatch.setattr(settings, "machine_memory_gb", 32)
    monkeypatch.setattr(settings, "game_memory_gb", 0)
    assert client.get("/api/game/setup/machine").json() == {"threads": 12, "memory_gb": 32, "game_gb": 16, "game_gb_known": False, "read_by": "menu",
                                                           "pregeneration_chunks_per_second": 44.0}
    monkeypatch.setattr(settings, "game_memory_gb", 10)
    assert client.get("/api/game/setup/machine").json()["game_gb"] == 10
    monkeypatch.setattr(settings, "machine_threads", 0)
    assert client.get("/api/game/setup/machine").json()["read_by"] == "app"


def test_the_impact_is_the_measured_sum(client):
    # 8 players at simulation 8: 8 * 17 * 17 = 2312 chunks, one hive's 125, and one team's 4 chunk-loading turtles
    sent = GAME | {"teams": 1, "view_distance": 10, "simulation_distance": 8, "max_hives": 1, "active_chunks_per_team": 125,
                   "computer_ms_per_tick": 10, "turtles_per_team": 50, "geo_scanners_per_team": 8, "geo_scans_per_minute_per_team": 60,
                   "block_scan_cooldown": 1, "scan_max_radius": 24, "environment_detectors_per_team": 8,
                   "environment_scans_per_minute_per_team": 60, "entity_scan_cooldown": 1}
    impact = client.post("/api/game/setup/impact", json=sent).json()
    assert impact["ticking_chunks"] == 2441
    # the computers' work: 50 turtles, one geo scan a second at radius 24 and one environment scan a second
    work = 50 * 0.0068 + 1.65 + 0.019
    assert impact["computer_percent"] == round(work / 10 * 100) == 20
    assert impact["tick_percent"] == round((2441 * 0.003 + work) / 50 * 100) == 19
    assert impact["memory_gb"] == round(1 + (8 * 21 * 21 + 129) * 0.00015 + 50 * 0.0009 + 8 * 0.028 + 8 * 0.0013, 1)
    assert impact["level"] == 0 and impact["level_name"] == "Low" and impact["ticks_per_second"] == 20
    assert impact["computer_cores"] == 1.1 and impact["threads"] >= 1
    weighed = {"computers_per_team", "view_distance", "simulation_distance", "max_hives", "active_chunks_per_team", "chunk_loading_turtles_per_team",
               "computer_ms_per_tick", "turtles_per_team", "geo_scanners_per_team", "geo_scans_per_minute_per_team", "block_scan_cooldown",
               "scan_max_radius", "environment_detectors_per_team", "environment_scans_per_minute_per_team", "entity_scan_cooldown"}
    assert set(impact["settings"]) == weighed and not weighed & set(performance.GUESSES)

    # the limits are per team, and work past the computer time waits instead of slowing the tick
    teams = client.post("/api/game/setup/impact", json=sent | {"teams": 5, "turtles_per_team": 200}).json()
    assert teams["computer_percent"] == round(5 * (work + 150 * 0.0068) / 10 * 100) and teams["tick_percent"] == round((2461 * 0.003 + 10) / 50 * 100)
    # 0 geo scanners is no limit on them: their scans a minute still hold, and their memory is priced as 32 of them
    free = client.post("/api/game/setup/impact", json=sent | {"geo_scanners_per_team": 0, "chunk_loading_turtles_per_team": 0}).json()
    assert free["ticking_chunks"] == 2437 and free["computer_percent"] == impact["computer_percent"]
    assert free["memory_gb"] == round(1 + (8 * 21 * 21 + 125) * 0.00015 + 50 * 0.0009 + 32 * 0.028 + 8 * 0.0013, 1)

    heavy = client.post("/api/game/setup/impact", json=GAME | {"teams": 5, "players": 50, "view_distance": 24, "simulation_distance": 24,
                                                                "max_hives": 5, "active_chunks_per_team": 500}).json()
    assert heavy["level"] == 3 and heavy["ticks_per_second"] < 20
    assert client.post("/api/game/setup/impact", json=GAME | {"teams": 1, "view_distance": 99}).status_code == 422
    assert client.post("/api/game/setup/impact", json=GAME).status_code == 422  # the teams are needed


def test_computers_cost_a_share_of_the_machine_however_many_there_are(client, monkeypatch):
    sent = GAME | {"teams": 1}
    for threads, wanted in ((16, 0), (2, 1), (1, 3)):
        monkeypatch.setattr(settings, "machine_threads", threads)
        for computers in (5, 200):
            impact = client.post("/api/game/setup/impact", json=sent | {"computers_per_team": computers}).json()
            assert impact["settings"]["computers_per_team"] == wanted and impact["threads"] == threads


def test_a_geo_scan_costs_about_the_volume_it_scans():
    assert performance.geo_ms_per_scan(8) == 0.105 and performance.geo_ms_per_scan(24) == 1.65
    assert 0.105 < performance.geo_ms_per_scan(12) < 0.58 < performance.geo_ms_per_scan(20) < 1.65
    assert round(performance.geo_ms_per_scan(48), 1) == round(1.65 * (97 / 49) ** 3, 1)
    assert performance.scans_a_second(8, 1, 60) == 1 and performance.scans_a_second(2, 2, 600) == 1 and performance.scans_a_second(0, 1, 60) == 1  # 0 scanners is no limit on them


def test_a_recommendation_fits_every_range_and_rates_the_load_asked_for(client):
    for load in range(4):
        answer = client.post("/api/game/setup/recommend", json=GAME | {"teams": 3, "max_hives": 2, "load": load}).json()
        assert answer["impact"]["level"] <= load and answer["impact"]["computer_percent"] <= 100
        assert "max_hives" not in answer["values"] and set(answer["guessed"]) == set(performance.GUESSES)
        assert answer["values"]["simulation_distance"] < answer["values"]["view_distance"]
        # every value is one the setup takes
        assert client.put("/api/game/setup", json=answer["values"]).status_code == 200, answer["values"]
    lean = client.post("/api/game/setup/recommend", json=GAME | {"teams": 1, "load": 0}).json()["values"]
    full = client.post("/api/game/setup/recommend", json=GAME | {"teams": 1, "load": 3}).json()["values"]
    assert lean["view_distance"] < full["view_distance"] and lean["computers_per_team"] < full["computers_per_team"]
    assert lean["turtles_per_team"] <= full["turtles_per_team"] and lean["scan_max_radius"] <= full["scan_max_radius"]
    assert "pregeneration_radius" not in full and set(full) <= set(setup.FIELDS)
