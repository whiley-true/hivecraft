import pytest
from fastapi.testclient import TestClient

from app.config import settings
from app.main import app

client = TestClient(app)


@pytest.fixture
def wiki(tmp_path, monkeypatch):
    monkeypatch.setattr(settings, "wiki_dir", str(tmp_path))
    return tmp_path


def test_pages_are_listed_by_order_then_title_without_their_text(wiki):
    (wiki / "zebra.md").write_text("---\ntitle: Zebra\norder: 1\ncategory: Animals\n---\n# Zebra\n", encoding="utf-8")
    (wiki / "index.md").write_text("---\ntitle: Home\norder: 0\n---\n# Home\n", encoding="utf-8")
    (wiki / "no-header.md").write_text("# Just text\n", encoding="utf-8")
    (wiki / "Not A Slug.md").write_text("# ignored\n", encoding="utf-8")

    pages = client.get("/api/wiki").json()

    assert [p["slug"] for p in pages] == ["index", "zebra", "no-header"]
    assert pages[1] == {"slug": "zebra", "title": "Zebra", "category": "Animals", "order": 1}
    assert pages[2]["title"] == "No header"


def test_a_page_comes_back_without_its_header(wiki):
    (wiki / "iron-farm.md").write_text("---\ntitle: Iron farm\n---\n\n# Iron farm\n\nText.\n", encoding="utf-8")

    page = client.get("/api/wiki/iron-farm").json()

    assert page["title"] == "Iron farm"
    assert page["markdown"] == "# Iron farm\n\nText."


def test_a_header_that_never_closes_is_part_of_the_page(wiki):
    (wiki / "broken.md").write_text("---\ntitle: Broken\n# Text\n", encoding="utf-8")

    page = client.get("/api/wiki/broken").json()

    assert page["title"] == "Broken".capitalize() and page["markdown"].startswith("---")


@pytest.mark.parametrize("slug", ["missing", "..%2Fsecret", "UPPER", "a.b"])
def test_unknown_and_unsafe_names_are_not_found(wiki, slug):
    (wiki.parent / "secret.md").write_text("no", encoding="utf-8")
    assert client.get(f"/api/wiki/{slug}").status_code == 404


def test_a_picture_in_the_images_folder_is_served(wiki):
    (wiki / "images").mkdir()
    (wiki / "images" / "iron-farm.png").write_bytes(b"PNG fake")

    response = client.get("/api/wiki/images/iron-farm.png")

    assert response.status_code == 200
    assert response.headers["content-type"] == "image/png"
    assert response.content == b"PNG fake"


@pytest.mark.parametrize("name", ["missing.png", "drawing.svg", "..%2Findex.md", "Upper.png", "notes.md"])
def test_other_files_are_not_served_as_pictures(wiki, name):
    (wiki / "images").mkdir()
    (wiki / "images" / "drawing.svg").write_text("<svg/>", encoding="utf-8")
    (wiki / "images" / "notes.md").write_text("no", encoding="utf-8")
    (wiki / "index.md").write_text("# Home", encoding="utf-8")
    assert client.get(f"/api/wiki/images/{name}").status_code == 404


def test_every_picture_the_real_wiki_names_exists():
    import re

    for path in settings.wiki_path.glob("*.md"):
        text = re.sub(r"```.*?```", "", path.read_text(encoding="utf-8"), flags=re.S)  # examples do not count
        for name in re.findall(r"!\[[^\]]*\]\(images/([^)\s]+)\)", text):
            assert client.get(f"/api/wiki/images/{name}").status_code == 200, f"{path.name} names {name}"


def test_the_real_wiki_has_a_front_page():
    assert client.get("/api/wiki/index").status_code == 200


def test_a_page_in_a_folder_is_listed_and_found_by_its_name_alone(wiki):
    (wiki / "temp").mkdir()
    (wiki / "images").mkdir()
    (wiki / "temp" / "old-page.md").write_text("---\ntitle: Old page\ncategory: Wiki pages (temp)\n---\n# Old\n", encoding="utf-8")
    (wiki / "temp" / "index.md").write_text("# not the front page\n", encoding="utf-8")
    (wiki / "index.md").write_text("# Home\n", encoding="utf-8")
    (wiki / "images" / "notes.md").write_text("# not a page\n", encoding="utf-8")

    assert sorted(p["slug"] for p in client.get("/api/wiki").json()) == ["index", "old-page"]
    assert client.get("/api/wiki/old-page").json()["category"] == "Wiki pages (temp)"
    assert client.get("/api/wiki/index").json()["markdown"].strip() == "# Home"
    assert client.get("/api/wiki/notes").status_code == 404
