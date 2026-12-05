from app.main import app
from app.openapi import PATH, text


def test_openapi_json_is_up_to_date():
    assert PATH.read_text(encoding="utf-8") == text(), "run: python -m app.openapi (from backend/)"


def test_every_route_has_a_description():
    for path, methods in app.openapi()["paths"].items():
        for method, route in methods.items():
            assert route.get("description", "").strip(), f"{method.upper()} {path} has no description"
