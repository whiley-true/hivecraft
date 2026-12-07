"""The teams' own files: a flag (a PNG picture the size of a Minecraft banner's face, BANNER: the Set up
game page makes one from any PNG the host picks, cut and sized as they like), an anthem and a war cry (OGG
sound). A flag is kept in the colours of Minecraft's wool, the sixteen a banner can be made of: whatever
picture is sent, each of its pixels becomes the wool nearest it, or clear (wool.py). The host uploads one on the Set up game page's Teams page and is given its id; the team in the setup names the file by that id
and its file name (setup.py), so a draft, a submitted setup and a preset can all name the same file. The
game fetches each with the pairing key when it creates the world.

A file that no setup names any more is not cleaned away yet: they are small, and few.
"""

from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response
from pydantic import BaseModel, Field
from sqlalchemy import DateTime, LargeBinary, String
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, host
from .db import Base, now, session
from .game import GameLink, keyed
from .wool import woolen

router = APIRouter(prefix="/api/game", tags=["game setup"])

# what each kind of file is: its type, the bytes every such file starts with, and the most it may weigh
KINDS: dict[str, tuple[str, bytes, int]] = {
    "flag": ("image/png", b"\x89PNG\r\n\x1a\n", 512 * 1024),
    "anthem": ("audio/ogg", b"OggS", 4 * 1024 * 1024),
    "war_cry": ("audio/ogg", b"OggS", 1024 * 1024),
}
# a banner's face in Minecraft, in pixels across and down: a flag is exactly this, so the game can show it as one
BANNER = (20, 40)
WORDS = {"flag": "A flag is a PNG picture", "anthem": "An anthem is an OGG sound file", "war_cry": "A war cry is an OGG sound file"}


class TeamFile(Base):
    __tablename__ = "team_file"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    kind: Mapped[str] = mapped_column(String(16))
    name: Mapped[str] = mapped_column(String(100))
    data: Mapped[bytes] = mapped_column(LargeBinary)
    uploaded_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class Uploaded(BaseModel):
    id: int = Field(description="The file's id: a team names the file by it.")
    name: str = Field(description="Its file name, as it was uploaded.")
    kind: str = Field(description='"flag", "anthem" or "war_cry".')
    size: int = Field(description="Its size in bytes.")


HOSTS = {401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}}
DOWN = {503: {"description": "The database is not answering."}}
MISSING = {404: {"description": "There is no such file."}}


def found(db: Session, file_id: int) -> Response:
    try:
        file = db.get(TeamFile, file_id)
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    if file is None:
        raise HTTPException(status_code=404, detail="There is no such file.")
    return Response(content=file.data, media_type=KINDS[file.kind][0], headers={"Cache-Control": "private, max-age=3600"})


def kept(db: Session, kind: str, name: str, data: bytes) -> TeamFile:
    """A file of this kind, checked and added to the database (not committed): a 422 or 413 for one that is
    not what its kind has to be. A flag is kept in wool colours, whatever colours it came in. Shared by the host's upload here and a team leader's (teamlook.py)."""
    if kind not in KINDS:
        raise HTTPException(status_code=422, detail=f"The kind is one of {', '.join(KINDS)}.")
    name = name.replace("\\", "/").rsplit("/", 1)[-1].strip()
    if not name:
        raise HTTPException(status_code=422, detail="The file needs a name.")
    _, starts, most = KINDS[kind]
    if len(data) > most:
        raise HTTPException(status_code=413, detail=f"{WORDS[kind]} of {most // 1024} KB at most.")
    if not data.startswith(starts):
        raise HTTPException(status_code=422, detail=f"{WORDS[kind]}: this file is not one.")
    if kind == "flag" and (data[12:16] != b"IHDR" or (int.from_bytes(data[16:20], "big"), int.from_bytes(data[20:24], "big")) != BANNER):
        raise HTTPException(status_code=422, detail=f"A flag is {BANNER[0]} by {BANNER[1]} pixels, the size of a banner's face: this picture is not.")
    if kind == "flag":
        try:
            data = woolen(data)  # every pixel a wool colour, or clear: a banner is made of nothing else
        except ValueError as problem:
            raise HTTPException(status_code=422, detail=f"{WORDS[kind]}: this one cannot be read. Save it again as a plain PNG.") from problem
    file = TeamFile(kind=kind, name=name, data=data, uploaded_at=now())
    try:
        db.add(file)
        db.flush()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return file


@router.put("/setup/files", response_model=Uploaded, summary="Upload a team's flag, anthem or war cry",
            responses={**HOSTS, **DOWN, 413: {"description": "The file is larger than its kind may be."},
                       422: {"description": "The kind is not one there is, the name is empty, or the file is not a PNG picture (flag) or an OGG sound (anthem, war cry), or a flag is not 20 by 40 pixels or cannot be read."}})
async def upload(request: Request, kind: str = Query(description='"flag" (a PNG picture of 20 by 40 pixels, the face of a Minecraft banner; 512 KB at most), "anthem" (OGG sound, 4 MB at most) or "war_cry" (OGG sound, 1 MB at most).'),
                 name: str = Query(max_length=100, description="The file's name, to show beside the team."),
                 db: Session = Depends(session), who: Login = Depends(host)) -> Uploaded:
    """For the host: keeps a file for a team. Send the file itself as the request's body, nothing around it.
    A flag has to be the size of a Minecraft banner's face already, 20 pixels across and 40 down: the Set up
    game page cuts and sizes the host's picture to that before it sends it. A flag is kept in the sixteen colours of Minecraft's wool: each pixel becomes the
    wool nearest its colour, and one less than half solid becomes clear, so the file given back under the
    id can differ from the one sent (the answer's size is that of the one kept). The answer's id and name go into the team in the setup, as its "flag", "anthem" or "war_cry" (PUT
    /api/game/setup); uploading alone changes no setup. Needs the host's login."""
    file = kept(db, kind, name, await request.body())
    try:
        db.commit()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return Uploaded(id=file.id, name=file.name, kind=file.kind, size=len(file.data))


@router.get("/setup/files/{file_id}", summary="A team's file, for the host", response_class=Response,
            responses={200: {"description": "The file itself: image/png or audio/ogg.", "content": {"image/png": {}, "audio/ogg": {}}}, **HOSTS, **MISSING, **DOWN})
def file_for_host(file_id: int, db: Session = Depends(session), who: Login = Depends(host)) -> Response:
    """For the host's Set up game page: an uploaded flag to show, or an anthem or war cry to play. Needs the
    host's login."""
    return found(db, file_id)


@router.get("/pairing/files/{file_id}", summary="A team's file, for the game", response_class=Response,
            responses={200: {"description": "The file itself: image/png or audio/ogg.", "content": {"image/png": {}, "audio/ogg": {}}},
                       401: {"description": "The key sent is not this app's pairing key."}, **MISSING, **DOWN})
def file_for_game(file_id: int, link: GameLink = Depends(keyed), db: Session = Depends(session)) -> Response:
    """For whoever holds the pairing key ("Authorization: Bearer <key>"): a flag, anthem or war cry that a
    team in the setup names by this id (GET /api/game/pairing/setup). Nothing is changed by asking."""
    return found(db, file_id)
