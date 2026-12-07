"""Social: each player's reel, the photos they have taken in the game with a camera, and the feed, where
players post them for every team to see.

A player takes a photo with a digital camera or a selfie camera (the mod's camera/Cameras). Their own game
makes the picture, a JPEG or PNG no wider than 854 pixels, and sends it to the server, which hands it to
the app with the pairing key (PUT /api/game/pairing/reel/{player}). The app keeps it in that player's reel,
in the paired world: a reel is kept by world, as a map is.

A reel is its player's own. They see it and may delete from it; the host sees every player's and may delete
from any. Nothing in a reel is shown to other players until its player posts it.

A post is a photo of a player's reel put on the feed (POST /api/game/reel/{id}/post, or at once from the
game with "post" on the hand-over), or words alone, a title and a body (or the title alone), written on the Social page
(POST /api/game/feed), under their name and the team they were on. Either counts as a post. Everyone logged in reads
the feed (GET /api/game/feed), newest first, with every team's declarations (events.py) among the posts,
and may read one team's alone. A post says the day and time of the world, never where it was taken.

    how many     a player may post only so many in a day of the world: the setup's player_daily_post_limit
                 (5 unless the host changed it; 0 = any number), counted on the day of the world a post was
                 made, and still counted when the post is deleted. Nothing is counted while the game has
                 sent no time
    reactions    a player gives a post one reaction of a few kinds, changes it, or takes it back
    comments     a player writes a line under a post, 200 letters at most, 100 to a post
    deleting     a player deletes their own post or comment; the host any. A deleted post's photo stays
                 in its player's reel; deleting the photo from the reel takes its post down with it
    freezing     the host stops a player posting for 1 to 7 days of the world (PUT
                 /api/game/social/freezes/{player}), or lifts it. A frozen player still reads, reacts
                 and comments

A camera also takes clips: short videos, ten seconds at most. A clip comes as its frames, each a JPEG
picture, in one file (the mod's camera/Clips says how it is laid out; `frames_of` reads it here). It is in
a reel and on the feed as a photo is; its picture is its first frame, and the whole of it is fetched to be
played (GET /api/game/reel/{id}/clip, GET /api/game/feed/{id}/clip).

The pictures are kept in the database. A picture comes from a player's own game, so it is whatever that
game sent: the app checks only that it is a picture, and how big.
"""

import json
import re
import struct
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response
from pydantic import BaseModel, Field
from sqlalchemy import Boolean, DateTime, Integer, LargeBinary, String, delete, func, select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .auth import Login, host, signed_in
from .db import Base, aware, now, session
from .events import Declaration, roster
from .game import GameLink, keyed, link_of
from .setup import GameSetup, known

router = APIRouter(prefix="/api/game", tags=["social"])

PLAYER = r"^[A-Za-z0-9_]{1,16}$"
LARGEST = 1536 * 1024  # bytes: a photo 854 pixels wide is a few hundred thousand at most
LARGEST_CLIP = 3 * 1024 * 1024  # a clip: a hundred frames 427 pixels wide
CLIP = "application/vnd.hivecraft.clip"
MOST_FRAMES = 100
MOST = 200  # photos in one player's reel in one world
CAPTION = 100  # letters
FILTERS = ["none", "warm", "mono", "sepia", "vivid", "night"]  # as the mod names them (client/Viewfinder)
KINDS = {b"\xff\xd8\xff": "image/jpeg", b"\x89PNG\r\n\x1a\n": "image/png", b"HCV1": CLIP}


def frames_of(clip: bytes) -> list[tuple[int, int]] | None:
    """Where each frame of a clip is in its file, as (from, to); None where the bytes are no clip, or not a
    whole one. A clip is "HCV1", a byte of frames a second, then how many frames, how wide and how tall
    (two bytes each, big end first), then each frame: four bytes of how long its JPEG is, and the JPEG."""
    if len(clip) < 11 or not clip.startswith(b"HCV1"):
        return None
    fps, count, _width, _height = struct.unpack(">BHHH", clip[4:11])
    if not 1 <= fps <= 30 or not 1 <= count <= MOST_FRAMES:
        return None
    at, frames = 11, []
    for _ in range(count):
        if at + 4 > len(clip):
            return None
        (length,) = struct.unpack(">I", clip[at:at + 4])
        at += 4
        if length < 3 or at + length > len(clip) or not clip.startswith(b"\xff\xd8\xff", at):
            return None
        frames.append((at, at + length))
        at += length
    return frames if at == len(clip) else None


def still(row) -> Response:
    """A photo as its picture, and a clip as its first frame."""
    if row.media_type != CLIP:
        return Response(content=row.picture, media_type=row.media_type, headers={"Cache-Control": "private, max-age=86400"})
    first = (frames_of(row.picture) or [(0, 0)])[0]
    return Response(content=row.picture[first[0]:first[1]], media_type="image/jpeg", headers={"Cache-Control": "private, max-age=86400"})


def moving(row) -> Response:
    """A clip as the file it is; 404 for a photo."""
    if row is None or row.media_type != CLIP:
        raise HTTPException(status_code=404, detail="That is a photo: it has no clip.")
    return Response(content=row.picture, media_type=CLIP, headers={"Cache-Control": "private, max-age=86400"})

REACTIONS = ["like", "laugh", "wow", "sad", "fire"]
COMMENT = 200  # letters
MOST_COMMENTS = 100  # under one post
LONGEST_FREEZE = 7  # days of the world
TITLE = 80  # letters in a text post's title
BODY = 1000  # and in its body

DOWN = {503: {"description": "The database is not answering."}}
IN = {401: {"description": "Nobody is logged in."}}


class ReelPhoto(Base):
    """One photo in one player's reel, in one world."""

    __tablename__ = "reel_photo"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    player: Mapped[str] = mapped_column(String(16), index=True)  # the name in lower case
    username: Mapped[str] = mapped_column(String(16))  # the name as the game gave it
    picture: Mapped[bytes] = mapped_column(LargeBinary)
    media_type: Mapped[str] = mapped_column(String(20))  # "image/jpeg" or "image/png"
    caption: Mapped[str] = mapped_column(String(CAPTION))
    filter: Mapped[str] = mapped_column(String(20))
    selfie: Mapped[bool] = mapped_column(Boolean)
    day: Mapped[int | None] = mapped_column(Integer)  # the day of the world it was taken on, as the game last said
    time: Mapped[int | None] = mapped_column(Integer)  # and the ticks into that day
    taken_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    # where its player stood when it was taken, where the game said: for the game's record (record.py), shown nowhere else
    dimension: Mapped[str | None] = mapped_column(String(80))
    x: Mapped[int | None] = mapped_column(Integer)
    y: Mapped[int | None] = mapped_column(Integer)
    z: Mapped[int | None] = mapped_column(Integer)
    in_frame: Mapped[str | None] = mapped_column(String(400))  # the players it shows, as the game said: names with commas between; for the game's record


class SocialPost(Base):
    """A photo put on the feed. Kept, without its photo, once it is deleted: it still counts for its day."""

    __tablename__ = "social_post"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    world_id: Mapped[str] = mapped_column(String(64), index=True)
    photo_id: Mapped[int | None] = mapped_column(Integer, index=True)  # the reel's photo; null for a text post, and once the post is deleted
    title: Mapped[str | None] = mapped_column(String(TITLE))  # a text post's; null for a photo's
    body: Mapped[str | None] = mapped_column(String(BODY))
    player: Mapped[str] = mapped_column(String(16), index=True)  # the name in lower case
    username: Mapped[str] = mapped_column(String(16))
    team: Mapped[int | None] = mapped_column(Integer)  # the team its player was on when it was posted
    day: Mapped[int | None] = mapped_column(Integer)  # the day of the world it was posted on, which it counts for
    time: Mapped[int | None] = mapped_column(Integer)
    posted_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))


class SocialReaction(Base):
    __tablename__ = "social_reaction"

    post_id: Mapped[int] = mapped_column(Integer, primary_key=True)
    player: Mapped[str] = mapped_column(String(16), primary_key=True)  # the name in lower case
    kind: Mapped[str] = mapped_column(String(10))


class SocialComment(Base):
    __tablename__ = "social_comment"

    id: Mapped[int] = mapped_column(primary_key=True, autoincrement=True)
    post_id: Mapped[int] = mapped_column(Integer, index=True)
    player: Mapped[str] = mapped_column(String(16))  # the name in lower case
    username: Mapped[str] = mapped_column(String(16))
    text: Mapped[str] = mapped_column(String(COMMENT))
    day: Mapped[int | None] = mapped_column(Integer)
    time: Mapped[int | None] = mapped_column(Integer)
    at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class SocialFreeze(Base):
    """A player the host has stopped from posting, in one world, until a day of that world."""

    __tablename__ = "social_freeze"

    world_id: Mapped[str] = mapped_column(String(64), primary_key=True)
    player: Mapped[str] = mapped_column(String(16), primary_key=True)  # the name in lower case
    username: Mapped[str] = mapped_column(String(16))
    until_day: Mapped[int] = mapped_column(Integer)  # the first day of the world they may post again
    set_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class Photo(BaseModel):
    id: int = Field(description="The photo's number: its picture is GET /api/game/reel/{id}/picture.")
    player: str = Field(description="The Minecraft name of the player whose reel it is in.")
    caption: str = Field(description="What its player wrote under it; empty where they wrote nothing.")
    filter: str = Field(description='The filter it was taken with: "none", "warm", "mono", "sepia", "vivid" or "night". The picture already has it.')
    selfie: bool = Field(description="Whether it was taken from the end of a selfie stick, looking back at its player.")
    day: int | None = Field(description="The day of the world it was taken on. Null where the game had sent no time.")
    time: int | None = Field(description="Ticks into that day, 0 to 23999: 0 is six in the morning.")
    taken_at: datetime = Field(description="When the app was handed it.")
    bytes: int = Field(description="How big the picture is.")
    posted: int | None = Field(default=None, description="The number of the post it is on the feed as (DELETE /api/game/feed/{id} takes it down); null while it is not posted.")
    video: bool = Field(default=False, description="Whether it is a clip, a short video: its picture is then its first frame, and GET /api/game/reel/{id}/clip the whole of it.")


class Reel(BaseModel):
    photos: list[Photo] = Field(description="The photos, newest first: for a player their own, for the host every player's (or one player's, with ?player=).")
    most: int = Field(description="How many photos one player's reel holds in one world. A full reel takes no more until some are deleted.")
    posting: "Posting | None" = Field(default=None, description="For a player: how many posts they may still make today, and whether the host has stopped them. Null for the host.")


class Taken(BaseModel):
    status: str = Field(description='Always "ok".')
    id: int = Field(description="The number the photo was kept under.")
    posted: bool = Field(default=False, description='Whether it was put on the feed as well, where "post" asked for that.')
    why: str = Field(default="", description="Where it was asked to be posted and was not: why not, in a line to show the player. The photo is in their reel all the same.")


class Posting(BaseModel):
    daily: int = Field(description="How many posts a player may make in a day of the world (the setup's player_daily_post_limit). 0 = any number.")
    left_today: int | None = Field(description="How many more this player may make today. Null where there is no limit, or the game has sent no time yet.")
    frozen_until: int | None = Field(description="The first day of the world this player may post again, where the host has stopped them. Null where they are not stopped.")


class Comment(BaseModel):
    id: int
    player: str = Field(description="The Minecraft name of whoever wrote it.")
    text: str
    day: int | None = Field(description="The day of the world it was written on. Null where the game had sent no time.")
    time: int | None = Field(description="Ticks into that day.")
    at: datetime
    mine: bool = Field(description="Whether whoever is logged in may delete it: its writer, or the host.")


class FeedItem(BaseModel):
    kind: str = Field(description='"post" (a player\'s photo) or "declaration" (a line a team made on the Events page).')
    id: int = Field(description="A post's number, or a declaration's.")
    at: datetime = Field(description="When it was posted, or the declaration made.")
    day: int | None = Field(description="The day of the world. Null where the game had sent no time.")
    time: int | None = Field(description="Ticks into that day; null for a declaration.")
    team: int | None = Field(description="The team its player was on when they posted, or the team that declared. Null for a player on none.")
    team_name: str = Field(description="What that team is called now; empty for none.")
    team_colour: str = Field(description='Its colour, as the setup names it ("red"); empty for none.')
    player: str | None = Field(description="A post's player; null for a declaration.")
    text: str = Field(description="A photo's caption, a text post's body (its lines parted by line breaks), or what the team declared.")
    title: str = Field(default="", description="A text post's title; empty for anything else.")
    picture: bool = Field(default=False, description="A post: whether it has a photo or clip (GET /api/game/feed/{id}/picture). False for a text post.")
    selfie: bool = Field(default=False, description="A post: whether it was taken from the end of a selfie stick.")
    filter: str = Field(default="none", description="A post: the filter its photo has.")
    video: bool = Field(default=False, description="A post: whether it is a clip, a short video: its picture is then its first frame, and GET /api/game/feed/{id}/clip the whole of it.")
    reactions: dict[str, int] = Field(default={}, description="A post: how many players gave it each kind of reaction; a kind nobody gave is left out.")
    my_reaction: str | None = Field(default=None, description="A post: the reaction whoever is logged in gave it, or null.")
    comments: list[Comment] = Field(default=[], description="A post: the lines under it, oldest first.")
    mine: bool = Field(default=False, description="A post: whether whoever is logged in may delete it: its player, or the host.")


class Feed(BaseModel):
    items: list[FeedItem] = Field(description="Posts and declarations, newest first.")
    more: bool = Field(description='Whether there are older ones: ask again with "before" set to the last one\'s "at".')
    reactions: list[str] = Field(description="The kinds of reaction there are.")
    posting: Posting | None = Field(description="For a player: how many posts they may still make today, and whether the host has stopped them. Null for the host.")


class Reacted(BaseModel):
    reactions: dict[str, int] = Field(description="How many players gave the post each kind of reaction now.")
    my_reaction: str | None = Field(description="The reaction whoever is logged in gave it now, or null.")


class Reaction(BaseModel):
    kind: str | None = Field(description='One of the kinds GET /api/game/feed lists ("like", "laugh", "wow", "sad", "fire"), or null to take the reaction back.')


class Words(BaseModel):
    title: str = Field(min_length=1, max_length=TITLE, description="The post's title, in a line: 80 letters at most.")
    body: str = Field(default="", max_length=BODY, description="What it says, where it says more than its title: 1000 letters at most. Line breaks are kept. It may be left out, or empty.")


class Written(BaseModel):
    text: str = Field(min_length=1, max_length=COMMENT, description="The comment, in a line.")


class Freeze(BaseModel):
    days: int = Field(ge=1, le=LONGEST_FREEZE, description="How many days of the world the player may not post for, counted from today: 1 to 7.")


class Frozen(BaseModel):
    player: str = Field(description="The Minecraft name of the player.")
    until_day: int = Field(description="The first day of the world they may post again.")
    days_left: int = Field(description="How many days of the world are left of it, as the game last said the day.")


class Freezes(BaseModel):
    day: int | None = Field(description="The day of the world, as the game last said. Null while it has sent no time: nobody can be stopped until it has.")
    frozen: list[Frozen] = Field(description="The players stopped from posting now, by name.")


class Gone(BaseModel):
    status: str = Field(description='Always "ok".')


def broken(problem: SQLAlchemyError) -> HTTPException:
    return HTTPException(status_code=503, detail="The database is not answering.")


def shown(row, posted: dict[int, int]) -> Photo:
    return Photo(id=row.id, player=row.username, caption=row.caption, filter=row.filter, selfie=row.selfie, day=row.day, time=row.time,
                 taken_at=aware(row.taken_at), bytes=row.bytes, posted=posted.get(row.id), video=row.media_type == CLIP)


COLUMNS = (ReelPhoto.id, ReelPhoto.username, ReelPhoto.caption, ReelPhoto.filter, ReelPhoto.selfie, ReelPhoto.day, ReelPhoto.time, ReelPhoto.taken_at,
           func.length(ReelPhoto.picture).label("bytes"), ReelPhoto.media_type)


# ---------------------------------------------------------------- who may post, and how many


def clock_of(link: GameLink) -> dict:
    return json.loads(link.clock) if link.clock else {}


def post_limit(db: Session) -> int:
    """How many posts a player may make in a day of the world: the submitted setup's
    player_daily_post_limit, or its starting value while none is submitted. 0 = any number."""
    row = db.get(GameSetup, 1)
    return int(known(json.loads(row.submitted) if row is not None and row.submitted else {})["player_daily_post_limit"])


def posted_today(db: Session, link: GameLink, player: str) -> int:
    """How many posts a player has made today, the deleted ones too."""
    day = clock_of(link).get("day")
    if day is None:
        return 0
    return db.scalar(select(func.count()).select_from(SocialPost).where(SocialPost.world_id == link.world_id, SocialPost.player == player.lower(), SocialPost.day == day)) or 0


def frozen_until(db: Session, link: GameLink, player: str) -> int | None:
    """The first day a player the host has stopped may post again; None where they are not stopped (any more)."""
    freeze = db.get(SocialFreeze, (link.world_id or "", player.lower()))
    day = clock_of(link).get("day")
    if freeze is None or day is not None and day >= freeze.until_day:
        return None
    return freeze.until_day


def posting(db: Session, link: GameLink, player: str) -> Posting:
    limit = post_limit(db)
    counted = limit and clock_of(link).get("day") is not None
    return Posting(daily=limit, left_today=max(0, limit - posted_today(db, link, player)) if counted else None, frozen_until=frozen_until(db, link, player))


def cannot_post(db: Session, link: GameLink, player: str) -> str:
    """Why a player may not post now, in a line to show them; empty where they may."""
    state = posting(db, link, player)
    if state.frozen_until is not None:
        return f"The host has stopped you posting until day {state.frozen_until}."
    if state.left_today == 0:
        return f"You have made {'your post' if state.daily == 1 else f'your {state.daily} posts'} for today. You can post again on the next day of the world."
    return ""


def post_of(db: Session, link: GameLink, photo: ReelPhoto | None, username: str = "", title: str | None = None, body: str | None = None) -> SocialPost:
    """Puts a photo, or a text post's words, on the feed (not committed), under its player's name and the team they are on."""
    username = photo.username if photo is not None else username
    team = next((one["team"] for one in roster(link) if one["team"] > 0 and any(each["name"].lower() == username.lower() for each in one["players"])), None)
    clock = clock_of(link)
    post = SocialPost(world_id=link.world_id, photo_id=photo.id if photo is not None else None, title=title, body=body, player=username.lower(), username=username, team=team,
                      day=clock.get("day"), time=clock.get("time"), posted_at=now())
    db.add(post)
    db.flush()
    return post


def take_down(db: Session, post: SocialPost) -> None:
    """Deletes a post (not committed): it leaves the feed with its reactions and comments, and still counts for its day."""
    db.execute(delete(SocialReaction).where(SocialReaction.post_id == post.id))
    db.execute(delete(SocialComment).where(SocialComment.post_id == post.id))
    post.photo_id, post.deleted_at = None, now()


# ---------------------------------------------------------------- the reel


@router.put("/pairing/reel/{player}", response_model=Taken, summary="The game hands over a photo or a clip a player has taken",
            responses={401: {"description": "The key sent is not this app's pairing key."},
                       409: {"description": "The app is paired with no world yet (a heartbeat pairs it), or the player's reel is full."},
                       413: {"description": "The photo is over 1.5 MB, or the clip over 3 MB."},
                       422: {"description": "The name is not a Minecraft name, the filter is not one, the caption is over 100 letters, or the body is not a JPEG or PNG picture or a whole clip."}, **DOWN})
async def put_photo(player: str, request: Request,
                    caption: str = Query(default="", max_length=CAPTION, description="What the player wrote under it."),
                    filter: str = Query(default="none", description='The filter it was taken with: "none", "warm", "mono", "sepia", "vivid" or "night".'),
                    selfie: bool = Query(default=False, description="Whether it was taken from the end of a selfie stick."),
                    post: bool = Query(default=False, description="Whether to put it on the feed as well, for every team to see (the game's Save and post)."),
                    dimension: str | None = Query(default=None, max_length=80, description='Where its player stood when it was taken: the dimension ("minecraft:overworld"). With x, y and z, kept for the game\'s record (the routes under /api/game/record) and shown nowhere else. Since mod 2.70.0.'),
                    x: int | None = Query(default=None, ge=-40_000_000, le=40_000_000, description="And the block they stood in: its x."),
                    y: int | None = Query(default=None, ge=-4096, le=4096, description="Its y."),
                    z: int | None = Query(default=None, ge=-40_000_000, le=40_000_000, description="Its z."),
                    seen: str | None = Query(default=None, max_length=400, description="The players the photo shows, as the game worked out from where its player looked: Minecraft names with commas between. Kept for the game's record. Since mod 2.71.0."),
                    link: GameLink = Depends(keyed), db: Session = Depends(session)) -> Taken:
    """For the game, with the pairing key as "Authorization: Bearer <key>": a photo a player took with a
    camera, as the JPEG or PNG picture their own game made, in the body. "player" is their Minecraft name.
    It is kept in that player's reel in the paired world, with the day and time of the world as the game
    last said them. 1.5 MB at most, and a reel holds 200 photos: a full one refuses more. With "post" it is
    put on the feed too, where the player may post now; where they may not (their posts for today are made,
    or the host has stopped them) it is kept in the reel all the same, and "why" says why it was not posted.
    The answer gives the number it was kept under. Where the game says where its player
    stood ("dimension", "x", "y", "z"), that is kept with it for the game's record, and shown nowhere else. A clip is handed over the same way, as the one file
    the game makes of its frames ("HCV1", then the frames, each a JPEG: 100 frames and 3 MB at most)."""
    if not re.match(PLAYER, player):
        raise HTTPException(status_code=422, detail="A Minecraft name is needed.")
    if filter not in FILTERS:
        raise HTTPException(status_code=422, detail=f"The filter is one of {', '.join(FILTERS)}.")
    picture = await request.body()
    kind = next((media for magic, media in KINDS.items() if picture.startswith(magic)), None)
    if len(picture) > (LARGEST_CLIP if kind == CLIP else LARGEST):
        raise HTTPException(status_code=413, detail="A photo is 1.5 MB at most, and a clip 3 MB.")
    if kind is None or kind == CLIP and frames_of(picture) is None:
        raise HTTPException(status_code=422, detail="A photo is a JPEG or PNG picture, and a clip a whole one.")
    if not link.world_id:
        raise HTTPException(status_code=409, detail="The app is paired with no world yet: send a heartbeat first.")
    try:
        held = db.scalar(select(func.count()).select_from(ReelPhoto).where(ReelPhoto.world_id == link.world_id, ReelPhoto.player == player.lower())) or 0
        if held >= MOST:
            raise HTTPException(status_code=409, detail=f"A reel holds {MOST} photos: delete some first.")
        clock = clock_of(link)
        row = ReelPhoto(world_id=link.world_id, player=player.lower(), username=player, picture=picture, media_type=kind, caption=" ".join(caption.split()),
                        filter=filter, selfie=selfie, day=clock.get("day"), time=clock.get("time"), taken_at=now(),
                        in_frame=",".join(name for name in (seen or "").split(",") if re.match(PLAYER, name)) or None,
                        **({"dimension": dimension, "x": x, "y": y, "z": z} if dimension and None not in (x, y, z) else {}))
        db.add(row)
        db.flush()
        why = cannot_post(db, link, player) if post else ""
        if post and not why:
            post_of(db, link, row)
        db.commit()
        return Taken(status="ok", id=row.id, posted=post and not why, why=why)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.get("/reel", response_model=Reel, summary="A player's reel: the photos they have taken", responses={**IN, **DOWN})
def reel(player: str | None = Query(default=None, description="For the host: only this player's. A player is always given their own, whatever this says."),
         db: Session = Depends(session), who: Login = Depends(signed_in)) -> Reel:
    """For a player: the photos in their own reel in the paired world, newest first, each with the post
    it is on the feed as, if it is; and how many posts they may still make today. For the host: every
    player's, or one player's. The pictures themselves are fetched one by one
    (GET /api/game/reel/{id}/picture). A photo is shown to other players only once it is posted."""
    try:
        link = link_of(db)
        world = link.world_id or ""
        query = select(*COLUMNS).where(ReelPhoto.world_id == world).order_by(ReelPhoto.id.desc())
        if who.role != "host":
            query = query.where(ReelPhoto.player == who.username.lower())
        elif player:
            query = query.where(ReelPhoto.player == player.lower())
        posted = dict(db.execute(select(SocialPost.photo_id, SocialPost.id).where(SocialPost.world_id == world, SocialPost.photo_id.is_not(None))).all())
        return Reel(photos=[shown(row, posted) for row in db.execute(query).all()], most=MOST, posting=posting(db, link, who.username) if who.role == "player" else None)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


def found(db: Session, who: Login, photo_id: int) -> ReelPhoto:
    """A photo of the paired world that whoever is logged in may see: their own, or for the host any. 404 otherwise."""
    row = db.get(ReelPhoto, photo_id)
    if row is None or row.world_id != (link_of(db).world_id or "") or who.role != "host" and row.player != who.username.lower():
        raise HTTPException(status_code=404, detail="There is no such photo in your reel.")
    return row


GONE = {404: {"description": "There is no such photo in the reel of whoever is logged in (the host: in any reel)."}, **IN, **DOWN}


@router.get("/reel/{photo_id}/picture", summary="One photo, as a picture", response_class=Response,
            responses={200: {"content": {"image/jpeg": {}, "image/png": {}}, "description": "The photo, as the player's game made it: no wider than 854 pixels."}, **GONE})
def picture(photo_id: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Response:
    """For the player whose reel it is in, or the host: the picture itself, a JPEG or a PNG; for a clip,
    its first frame. A photo never changes, so the browser may keep it for a day."""
    try:
        row = found(db, who, photo_id)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return still(row)


@router.get("/reel/{photo_id}/clip", summary="One clip, to be played", response_class=Response,
            responses={200: {"content": {CLIP: {}}, "description": 'The clip as the game made it: "HCV1", a byte of frames a second, how many frames, how wide and how tall (two bytes each, big end first), then each frame as four bytes of length and a JPEG.'},
                       404: {"description": "There is no such clip in the reel of whoever is logged in (the host: in any reel): none of that number, or it is a photo."}, **IN, **DOWN})
def clip(photo_id: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Response:
    """For the player whose reel it is in, or the host: the whole of a clip, its frames in one file, which
    the Social page plays by drawing them one after another."""
    try:
        row = found(db, who, photo_id)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return moving(row)


@router.delete("/reel/{photo_id}", response_model=Gone, summary="Delete a photo from a reel", responses=GONE)
def delete_photo(photo_id: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Gone:
    """For the player whose reel it is in, or the host: the photo is deleted, for good. If it is posted,
    its post leaves the feed with it."""
    try:
        row = found(db, who, photo_id)
        for post in db.scalars(select(SocialPost).where(SocialPost.photo_id == row.id)).all():
            take_down(db, post)
        db.delete(row)
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return Gone(status="ok")


# ---------------------------------------------------------------- the feed


PLAYERS = {403: {"description": "Whoever is logged in is the host: only a player does this."}}
NO_POST = {404: {"description": "There is no such post on the feed."}}


def player_only(who: Login) -> None:
    if who.role != "player":
        raise HTTPException(status_code=403, detail="Only a player does this.")


def on_feed(db: Session, post_id: int) -> SocialPost:
    post = db.get(SocialPost, post_id)
    if post is None or post.deleted_at is not None or post.world_id != (link_of(db).world_id or ""):
        raise HTTPException(status_code=404, detail="There is no such post on the feed.")
    return post


def counts(db: Session, post_ids: list[int]) -> dict[int, dict[str, int]]:
    given: dict[int, dict[str, int]] = {}
    if post_ids:
        for post_id, kind, how_many in db.execute(select(SocialReaction.post_id, SocialReaction.kind, func.count()).where(SocialReaction.post_id.in_(post_ids))
                                                  .group_by(SocialReaction.post_id, SocialReaction.kind)).all():
            given.setdefault(post_id, {})[kind] = how_many
    return given


def items(db: Session, link: GameLink, who: Login, posts: list[SocialPost], declared: list[Declaration]) -> list[FeedItem]:
    """Posts and declarations as the feed shows them, newest first."""
    teams = {team["team"]: team for team in roster(link)}
    name = lambda number: teams.get(number, {}).get("name", "") if number is not None else ""  # noqa: E731
    colour = lambda number: teams.get(number, {}).get("colour", "") if number is not None else ""  # noqa: E731
    ids = [post.id for post in posts]
    photos = {row.id: row for row in db.execute(select(ReelPhoto.id, ReelPhoto.caption, ReelPhoto.filter, ReelPhoto.selfie, ReelPhoto.media_type)
                                                 .where(ReelPhoto.id.in_([post.photo_id for post in posts]))).all()} if posts else {}
    given = counts(db, ids)
    me = who.username.lower()
    mine = dict(db.execute(select(SocialReaction.post_id, SocialReaction.kind).where(SocialReaction.post_id.in_(ids), SocialReaction.player == me)).all()) if ids and who.role == "player" else {}
    under: dict[int, list[Comment]] = {}
    if ids:
        for row in db.scalars(select(SocialComment).where(SocialComment.post_id.in_(ids)).order_by(SocialComment.id)).all():
            under.setdefault(row.post_id, []).append(Comment(id=row.id, player=row.username, text=row.text, day=row.day, time=row.time, at=aware(row.at),
                                                             mine=who.role == "host" or row.player == me))
    out = []
    for post in posts:
        photo = photos.get(post.photo_id)
        if photo is None and post.title is None:
            continue  # its photo is gone
        said = dict(text=photo.caption, selfie=photo.selfie, filter=photo.filter, video=photo.media_type == CLIP, picture=True) if photo is not None else dict(text=post.body or "", title=post.title)
        out.append(FeedItem(kind="post", id=post.id, at=aware(post.posted_at), day=post.day, time=post.time, team=post.team, team_name=name(post.team), team_colour=colour(post.team),
                            player=post.username, reactions=given.get(post.id, {}), my_reaction=mine.get(post.id), comments=under.get(post.id, []),
                            mine=who.role == "host" or post.player == me, **said))
    out += [FeedItem(kind="declaration", id=row.id, at=aware(row.settled_at or row.proposed_at), day=row.day, time=None, team=row.team, team_name=name(row.team),
                     team_colour=colour(row.team), player=None, text=row.text) for row in declared]
    return sorted(out, key=lambda item: item.at, reverse=True)


@router.post("/reel/{photo_id}/post", response_model=FeedItem, summary="Post a photo of your reel to the feed",
             responses={**PLAYERS, 404: {"description": "There is no such photo in your reel."},
                        409: {"description": "detail says why not: the photo is posted already, your posts for today are made, or the host has stopped you posting."}, **IN, **DOWN})
def post_photo(photo_id: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> FeedItem:
    """For a player: puts a photo of their own reel on the feed, for every team to see, under their name,
    the team they are on, and the day and time of the world. A photo is posted once. It counts as one of
    the player's posts for today (the setup's player_daily_post_limit; GET /api/game/reel says how many are
    left), and goes on counting if it is deleted."""
    player_only(who)
    try:
        link = link_of(db)
        photo = found(db, who, photo_id)
        if db.scalar(select(SocialPost.id).where(SocialPost.photo_id == photo.id)) is not None:
            raise HTTPException(status_code=409, detail="That photo is posted already.")
        why = cannot_post(db, link, who.username)
        if why:
            raise HTTPException(status_code=409, detail=why)
        post = post_of(db, link, photo)
        item = items(db, link, who, [post], [])[0]
        db.commit()
        return item
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.post("/feed", response_model=FeedItem, summary="Post words to the feed: a title and a body",
             responses={**PLAYERS, 409: {"description": "detail says why not: no world is paired, your posts for today are made, or the host has stopped you posting."},
                        422: {"description": "The title is empty, or the title or the body is too long (80 and 1000 letters)."}, **IN, **DOWN})
def post_words(words: Words, db: Session = Depends(session), who: Login = Depends(signed_in)) -> FeedItem:
    """For a player: a text post, a title and a body with no photo, put on the feed for every team to see
    under their name, the team they are on, and the day and time of the world. The body may be left
    empty: the title alone is a post. It counts as one of the player's posts for today, as a photo does,
    and goes on counting if it is deleted."""
    player_only(who)
    title = " ".join(words.title.split())
    body = "\n".join(line for line in (" ".join(each.split()) for each in words.body.splitlines()) if line)
    if not title:
        raise HTTPException(status_code=422, detail="A post has a title.")
    try:
        link = link_of(db)
        if not link.world_id:
            raise HTTPException(status_code=409, detail="The app is paired with no world.")
        why = cannot_post(db, link, who.username)
        if why:
            raise HTTPException(status_code=409, detail=why)
        post = post_of(db, link, None, who.username, title, body)
        item = items(db, link, who, [post], [])[0]
        db.commit()
        return item
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.get("/feed", response_model=Feed, summary="The feed: every team's posts and declarations", responses={**IN, **DOWN})
def feed(team: int | None = Query(default=None, description="Only this team's: the posts of players who were on it when they posted, and its declarations."),
         before: datetime | None = Query(default=None, description='Only what is older than this: the "at" of the last one given, for the next page.'),
         limit: int = Query(default=30, ge=1, le=100, description="How many at most."),
         db: Session = Depends(session), who: Login = Depends(signed_in)) -> Feed:
    """For anyone logged in: the posts players have made in the paired world and the declarations its
    teams have made (POST /api/game/declarations), newest first, each with its team, the day and time of
    the world, and for a post its caption, the reactions it has, the comments under it, and whether whoever
    asks may delete it. A post's picture is GET /api/game/feed/{id}/picture. None says where it was taken.
    For a player it also says how many posts they may still make today."""
    try:
        link = link_of(db)
        world = link.world_id or ""
        posts = select(SocialPost).where(SocialPost.world_id == world, SocialPost.deleted_at.is_(None))
        declared = select(Declaration).where(Declaration.world_id == world, Declaration.status == "made")
        if team is not None:
            posts, declared = posts.where(SocialPost.team == team), declared.where(Declaration.team == team)
        if before is not None:
            posts, declared = posts.where(SocialPost.posted_at < before), declared.where(Declaration.settled_at < before)
        found_posts = db.scalars(posts.order_by(SocialPost.posted_at.desc(), SocialPost.id.desc()).limit(limit + 1)).all()
        found_declared = db.scalars(declared.order_by(Declaration.settled_at.desc(), Declaration.id.desc()).limit(limit + 1)).all()
        everything = items(db, link, who, list(found_posts), list(found_declared))
        return Feed(items=everything[:limit], more=len(everything) > limit, reactions=REACTIONS, posting=posting(db, link, who.username) if who.role == "player" else None)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.get("/feed/{post_id}/picture", summary="A post's photo, as a picture", response_class=Response,
            responses={200: {"content": {"image/jpeg": {}, "image/png": {}}, "description": "The photo: no wider than 854 pixels."},
                       404: {"description": "There is no such post on the feed, or it is a text post, which has no picture."}, **IN, **DOWN})
def post_picture(post_id: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Response:
    """For anyone logged in: the photo of a post on the feed, a JPEG or a PNG; for a clip, its first
    frame. It never changes, so the browser may keep it for a day."""
    try:
        post = on_feed(db, post_id)
        row = db.get(ReelPhoto, post.photo_id) if post.photo_id is not None else None
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    if row is None:
        raise HTTPException(status_code=404, detail="That post has no picture.")
    return still(row)


@router.get("/feed/{post_id}/clip", summary="A post's clip, to be played", response_class=Response,
            responses={200: {"content": {CLIP: {}}, "description": "The clip, as GET /api/game/reel/{id}/clip gives one."},
                       404: {"description": "There is no such post on the feed, or it is a photo."}, **IN, **DOWN})
def post_clip(post_id: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Response:
    """For anyone logged in: the whole of a clip that is posted, its frames in one file."""
    try:
        post = on_feed(db, post_id)
        row = db.get(ReelPhoto, post.photo_id) if post.photo_id is not None else None
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return moving(row)


@router.delete("/feed/comments/{comment_id}", response_model=Gone, summary="Delete a comment",
               responses={403: {"description": "The comment is another player's."}, 404: {"description": "There is no such comment."}, **IN, **DOWN})
def delete_comment(comment_id: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Gone:
    """For the player who wrote the comment, or the host: it is deleted."""
    try:
        row = db.get(SocialComment, comment_id)
        if row is None:
            raise HTTPException(status_code=404, detail="There is no such comment.")
        on_feed(db, row.post_id)
        if who.role != "host" and row.player != who.username.lower():
            raise HTTPException(status_code=403, detail="That comment is another player's.")
        db.delete(row)
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return Gone(status="ok")


@router.delete("/feed/{post_id}", response_model=Gone, summary="Delete a post from the feed",
               responses={403: {"description": "The post is another player's."}, **NO_POST, **IN, **DOWN})
def delete_post(post_id: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Gone:
    """For the player who made the post, or the host: it leaves the feed, with its reactions and comments.
    Its photo stays in its player's reel, and it still counts as one of their posts for the day it was made."""
    try:
        post = on_feed(db, post_id)
        if who.role != "host" and post.player != who.username.lower():
            raise HTTPException(status_code=403, detail="That post is another player's.")
        take_down(db, post)
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return Gone(status="ok")


@router.put("/feed/{post_id}/reaction", response_model=Reacted, summary="React to a post, or take the reaction back",
            responses={**PLAYERS, **NO_POST, 422: {"description": "The kind is not one of the reactions there are."}, **IN, **DOWN})
def react(post_id: int, body: Reaction, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Reacted:
    """For a player: gives a post their one reaction, changes it to another kind, or with null takes it
    back. The answer says how the post's reactions stand."""
    player_only(who)
    if body.kind is not None and body.kind not in REACTIONS:
        raise HTTPException(status_code=422, detail=f"A reaction is one of {', '.join(REACTIONS)}.")
    try:
        post = on_feed(db, post_id)
        me = who.username.lower()
        mine = db.get(SocialReaction, (post.id, me))
        if body.kind is None:
            if mine is not None:
                db.delete(mine)
        elif mine is None:
            db.add(SocialReaction(post_id=post.id, player=me, kind=body.kind))
        else:
            mine.kind = body.kind
        db.flush()
        answer = Reacted(reactions=counts(db, [post.id]).get(post.id, {}), my_reaction=body.kind)
        db.commit()
        return answer
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.post("/feed/{post_id}/comments", response_model=Comment, summary="Write a comment under a post",
             responses={**PLAYERS, **NO_POST, 409: {"description": "The post has 100 comments already."}, 422: {"description": "The comment is empty or longer than 200 letters."}, **IN, **DOWN})
def comment(post_id: int, body: Written, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Comment:
    """For a player: writes a line under a post, 200 letters at most, with the day and time of the world.
    A post takes 100 comments."""
    player_only(who)
    text = " ".join(body.text.split())
    if not text:
        raise HTTPException(status_code=422, detail="A comment says something.")
    try:
        link = link_of(db)
        post = on_feed(db, post_id)
        if (db.scalar(select(func.count()).select_from(SocialComment).where(SocialComment.post_id == post.id)) or 0) >= MOST_COMMENTS:
            raise HTTPException(status_code=409, detail=f"A post takes {MOST_COMMENTS} comments.")
        clock = clock_of(link)
        row = SocialComment(post_id=post.id, player=who.username.lower(), username=who.username, text=text, day=clock.get("day"), time=clock.get("time"), at=now())
        db.add(row)
        db.commit()
        return Comment(id=row.id, player=row.username, text=row.text, day=row.day, time=row.time, at=aware(row.at), mine=True)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


# ---------------------------------------------------------------- the host stops a player posting


HOSTS = {401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}}


def freezes_now(db: Session, link: GameLink) -> Freezes:
    day = clock_of(link).get("day")
    rows = db.scalars(select(SocialFreeze).where(SocialFreeze.world_id == (link.world_id or "")).order_by(SocialFreeze.player)).all()
    return Freezes(day=day, frozen=[Frozen(player=row.username, until_day=row.until_day, days_left=row.until_day - day if day is not None else 0)
                                    for row in rows if day is None or day < row.until_day])


@router.get("/social/freezes", response_model=Freezes, summary="The players the host has stopped from posting", responses={**HOSTS, **DOWN})
def freezes(db: Session = Depends(session), who: Login = Depends(host)) -> Freezes:
    """For the host: who may not post in the paired world now, and until which day of the world."""
    try:
        return freezes_now(db, link_of(db))
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.put("/social/freezes/{player}", response_model=Freezes, summary="Stop a player posting for some days of the world",
            responses={**HOSTS, 409: {"description": "No world is paired, or its game has sent no time yet: days cannot be counted."},
                       422: {"description": "The name is not a Minecraft name, or the days are not 1 to 7."}, **DOWN})
def freeze(player: str, body: Freeze, db: Session = Depends(session), who: Login = Depends(host)) -> Freezes:
    """For the host: the player may not post for this many days of the world, 1 to 7, counted from today:
    with 1 they may post again tomorrow. It replaces any stop there was. They still read the feed, react
    and comment, and take photos for their reel."""
    if not re.match(PLAYER, player):
        raise HTTPException(status_code=422, detail="A Minecraft name is needed.")
    try:
        link = link_of(db)
        day = clock_of(link).get("day")
        if not link.world_id or day is None:
            raise HTTPException(status_code=409, detail="The game has not said what day it is yet, so days cannot be counted.")
        row = db.get(SocialFreeze, (link.world_id, player.lower()))
        if row is None:
            row = SocialFreeze(world_id=link.world_id, player=player.lower())
            db.add(row)
        row.username, row.until_day, row.set_at = player, day + body.days, now()
        db.flush()
        answer = freezes_now(db, link)
        db.commit()
        return answer
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.delete("/social/freezes/{player}", response_model=Freezes, summary="Let a player post again", responses={**HOSTS, **DOWN})
def unfreeze(player: str, db: Session = Depends(session), who: Login = Depends(host)) -> Freezes:
    """For the host: the player may post again at once. Nothing happens where they were not stopped."""
    try:
        link = link_of(db)
        row = db.get(SocialFreeze, (link.world_id or "", player.lower()))
        if row is not None:
            db.delete(row)
            db.flush()
        answer = freezes_now(db, link)
        db.commit()
        return answer
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


Reel.model_rebuild()
