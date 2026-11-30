from fastapi.testclient import TestClient

from app.main import app


def test_health_answers_with_or_without_a_database():
    response = TestClient(app).get("/api/health")
    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "ok"
    assert body["database"] in ("ok", "unavailable")
