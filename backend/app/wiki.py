"""The wiki: Markdown files in the repo's wiki/ folder, served as they are. The frontend renders them, and
the website builds the same folder, so this stays a thin reader: a list of the pages and one page's text.

A page is wiki/<slug>.md, or wiki/<folder>/<slug>.md one folder down: a folder only keeps files together,
and is no part of a page's name or address, so a slug is used once across them all (a page in wiki/ itself
wins over one in a folder). wiki/temp/ holds the pages from before the wiki was begun again, each to be
deleted once it has been rewritten. A page may start with a header between two '---' lines holding 'key: value' lines
(title, order, category); the rest is the Markdown. A page's pictures are files in wiki/images/, which it
names as images/<file>, whichever folder the page is in. wiki/temp/writing-wiki-pages.md is the guide for authors."""

import re
from pathlib import Path

from fastapi import APIRouter, HTTPException
from fastapi.responses import FileResponse

from .config import settings

router = APIRouter(prefix="/api/wiki")

SLUG = re.compile(r"[a-z0-9]+(-[a-z0-9]+)*")
LAST = 1_000_000  # the order of a page that names none
# pictures a page may show. No SVG: one opened on its own could run script as if it were the app
IMAGE = re.compile(r"[a-z0-9]+(-[a-z0-9]+)*\.(png|jpg|jpeg|gif|webp)")


def read_page(path: Path) -> dict:
    text = path.read_text(encoding="utf-8")
    meta: dict[str, str] = {}
    lines = text.splitlines()
    if lines and lines[0].strip() == "---":
        for index, line in enumerate(lines[1:], 1):
            if line.strip() == "---":
                text = "\n".join(lines[index + 1 :]).lstrip("\n")
                break
            key, separator, value = line.partition(":")
            if separator:
                meta[key.strip().lower()] = value.strip()
        else:
            meta = {}  # the header never closed: the file is all Markdown
    try:
        order = int(meta.get("order", ""))
    except ValueError:
        order = LAST
    return {
        "slug": path.stem,
        "title": meta.get("title") or path.stem.replace("-", " ").capitalize(),
        "category": meta.get("category", ""),
        "order": order,
        "markdown": text,
    }


def page_files() -> list[Path]:
    folder = settings.wiki_path
    if not folder.is_dir():
        return []
    found: dict[str, Path] = {}
    for path in [*sorted(folder.glob("*.md")), *sorted(folder.glob("*/*.md"))]:
        if SLUG.fullmatch(path.stem) and path.parent.name != "images":
            found.setdefault(path.stem, path)
    return list(found.values())


@router.get("")
def list_pages() -> list[dict]:
    """Every page without its text, in the order the list of pages shows them."""
    pages = [read_page(p) for p in page_files()]
    pages.sort(key=lambda p: (p["order"], p["title"].lower()))
    return [{k: v for k, v in page.items() if k != "markdown"} for page in pages]


@router.get("/images/{name}")
def get_image(name: str) -> FileResponse:
    """A picture from the wiki's images folder, by its file name: lower case, a picture's ending. 404 for
    anything else."""
    path = settings.wiki_path / "images" / name
    if not IMAGE.fullmatch(name) or not path.is_file():
        raise HTTPException(status_code=404, detail="No such wiki image")
    return FileResponse(path)


@router.get("/{slug}")
def get_page(slug: str) -> dict:
    """One page by its name, whichever folder of the wiki it is in: its title, category and order, and its
    text as Markdown without the header.
    404 when there is no such page."""
    path = next((p for p in page_files() if p.stem == slug), None) if SLUG.fullmatch(slug) else None
    if path is None:
        raise HTTPException(status_code=404, detail="No such wiki page")
    return read_page(path)
