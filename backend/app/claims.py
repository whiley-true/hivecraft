"""A team's claimed chunks, on the app's Map page.

In the game a team claims chunks with FTB Chunks, and keeps some of them loaded while none of its players
is near; only its leader may (the mod's FtbClaims), up to the numbers the setup gives a team. The game says
which chunks each team holds with its heartbeat ("claims": when they change, and once a minute), and the
app keeps the last it was told.

A team's players, and the host, see the team's own claims drawn on its map; no team is shown another's.
The team's leader, and the host, change them from the page: claim, give up, keep loaded, stop keeping
loaded. Like every change to the game asked for here (teams.py) each is an order: handed to the game with
its next heartbeat, carried out there by FTB Chunks, and answered with the heartbeat after.

A chunk is 16 blocks square: chunk x, z covers blocks x*16 to x*16+15 and z*16 to z*16+15, so a map tile
of 512 blocks is 32 chunks across. A chunk is claimed only where the team's map has a tile, as a waypoint
is set only on what has been explored; and only a claimed chunk is kept loaded.
"""

import json

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from .auth import Login, signed_in
from .db import session
from .maps import DIMENSION, FARTHEST, TEAMS_OWN, TILE_BLOCKS, TeamTile, broken, team_seen
from .teams import REFUSALS, Order, leads, order, running, team_of

router = APIRouter(prefix="/api/game/teams", tags=["maps"])

CHUNK_BLOCKS = 16
TILE_CHUNKS = TILE_BLOCKS // CHUNK_BLOCKS  # chunks across a map tile: 32
MOST_AT_ONCE = 200  # chunks one order may name
FARTHEST_CHUNK = FARTHEST * TILE_CHUNKS


class Chunk(BaseModel):
    x: int = Field(ge=-FARTHEST_CHUNK, le=FARTHEST_CHUNK, description="The chunk's x: it covers blocks x*16 to x*16+15, west to east.")
    z: int = Field(ge=-FARTHEST_CHUNK, le=FARTHEST_CHUNK, description="The chunk's z: it covers blocks z*16 to z*16+15, north to south.")


class ClaimedChunk(Chunk):
    dimension: str = Field(description='The dimension, as the map names it: "overworld".')
    loaded: bool = Field(description="Whether the team keeps it loaded: it runs while none of its players is near.")


class Claims(BaseModel):
    team: int = Field(description="The team's number.")
    name: str = Field(description="What the team is called.")
    colour: str = Field(description='Its colour, as the setup names it ("red"): its claims are drawn in it.')
    known: bool = Field(description="Whether the game has said what the team holds. False = no claims have come from the game: it is older than mod 2.66.0, has no FTB Chunks, or has not run since.")
    chunk_blocks: int = Field(description="How many blocks a chunk is across: 16.")
    claimed: int = Field(description="How many chunks the team has claimed, over every dimension.")
    claim_limit: int = Field(description="How many it may claim; 0 = the game sets no number.")
    loaded: int = Field(description="How many of them it keeps loaded.")
    load_limit: int = Field(description="How many it may keep loaded; 0 = the game sets no number.")
    may_manage: bool = Field(description="Whether the one asking may claim and give up chunks for the team and have them kept loaded: its leader, or the host.")
    chunks: list[ClaimedChunk] = Field(description="Every chunk the team has claimed, by dimension and then by place.")


class Change(BaseModel):
    action: str = Field(pattern="^(claim|unclaim|load|unload)$", description='"claim": claims the chunks for the team. "unclaim": gives them up, and stops keeping them loaded. "load": keeps them loaded; each must be claimed. "unload": stops keeping them loaded; they stay claimed.')
    dimension: str = Field(default="overworld", pattern=DIMENSION, description='The dimension, as the map names it: "overworld".')
    chunks: list[Chunk] = Field(min_length=1, max_length=MOST_AT_ONCE, description="The chunks, 200 at most.")


def held(link, team: int) -> dict | None:
    """What the game last said a team has claimed, or None: it has said nothing of it."""
    for claims in json.loads(link.claims) if link.claims else []:
        if claims["team"] == team:
            return claims
    return None


@router.get("/{team}/claims", response_model=Claims, summary="The chunks a team has claimed, and which it keeps loaded", responses=TEAMS_OWN)
def claims(team: int, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Claims:
    """For the players of the team of this number, and the host: every chunk the team has claimed in the
    game, with whether it is kept loaded, as the game last said (within a few seconds of a change while it
    runs), and how many of each the team may have. The Map page draws them over the team's map. "known" is
    false, and there are no chunks, while the game has sent none. "may_manage" says whether the one asking
    may change them (POST /api/game/teams/{team}/claims): the team's leader, or the host. A team's claims
    are never shown to another team."""
    try:
        link, found, _ = team_seen(db, who, team)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    has = held(link, team)
    chunks = [ClaimedChunk(dimension=dimension, x=x, z=z, loaded=bool(loaded))
              for dimension, places in sorted((has or {}).get("dimensions", {}).items()) for x, z, loaded in sorted(places, key=lambda at: (at[1], at[0]))]
    teams = json.loads(link.roster) if link.roster else []
    return Claims(team=team, name=found["name"], colour=found["colour"], known=has is not None, chunk_blocks=CHUNK_BLOCKS,
                  claimed=len(chunks), claim_limit=has["claim_limit"] if has else 0, loaded=sum(chunk.loaded for chunk in chunks),
                  load_limit=has["load_limit"] if has else 0, may_manage=who.role == "host" or leads(teams, who, team), chunks=chunks)


@router.post("/{team}/claims", response_model=Order, summary="Claim chunks for a team, give them up, or have them kept loaded",
             responses={**REFUSALS, 409: {"description": "It cannot be asked now: the game is not running or has said nothing of the team's claims, a chunk is not on the team's map, is not the team's (to give up or keep loaded), or the team may have no more. detail says which."}})
def change_claims(team: int, body: Change, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Order:
    """For the leader of the team of this number, and the host: changes what the team has claimed, for up to
    200 chunks of one dimension at once. "claim" takes chunks that lie on the team's map (a tile of it
    covers each); "unclaim" gives up chunks the team has; "load" has claimed chunks kept loaded, and
    "unload" stops that. Only a claimed chunk can be kept loaded. The team may claim and keep loaded as many
    as the game says (GET /api/game/teams/{team}/claims: "claim_limit", "load_limit"). Answers with the
    order, waiting: the game carries it out with FTB Chunks within two heartbeats and says how it went
    (GET /api/game/teams/orders/{order_id}), chunk by chunk, so some may be done and others not (one that is
    another team's cannot be claimed). The team's claims as the game then has them come with its next
    heartbeat."""
    link, teams = running(db)
    target = team_of(teams, team)
    if team == 0:
        raise HTTPException(status_code=404, detail="The team of the defeated claims nothing.")
    if who.role != "host" and not leads(teams, who, team):
        raise HTTPException(status_code=403, detail="Only the team's leader, and the host, claim chunks for it and have them kept loaded.")
    has = held(link, team)
    if has is None:
        raise HTTPException(status_code=409, detail="The game has not said what this team has claimed: it needs mod 2.66.0 and FTB Chunks.")
    wanted = sorted({(chunk.x, chunk.z) for chunk in body.chunks}, key=lambda at: (at[1], at[0]))
    theirs = {(x, z): bool(loaded) for x, z, loaded in has["dimensions"].get(body.dimension, [])}
    every = [bool(loaded) for places in has["dimensions"].values() for _, _, loaded in places]
    if body.action == "claim":
        wanted = [at for at in wanted if at not in theirs]  # one it has already is no change
        if not wanted:
            raise HTTPException(status_code=409, detail=f'{target["name"]} has claimed these already.')
        if has["claim_limit"] and len(every) + len(wanted) > has["claim_limit"]:
            left = max(0, has["claim_limit"] - len(every))
            raise HTTPException(status_code=409, detail=f'{target["name"]} may claim {has["claim_limit"]} chunks and has {len(every)}: {left} more, not {len(wanted)}.')
        tiles = {(x // TILE_CHUNKS, z // TILE_CHUNKS) for x, z in wanted}
        try:
            mapped = {(x, z) for x, z in db.execute(select(TeamTile.x, TeamTile.z).where(
                TeamTile.world_id == link.world_id, TeamTile.team == team, TeamTile.dimension == body.dimension).distinct())}
        except SQLAlchemyError as problem:
            raise broken(problem) from problem
        if not tiles <= mapped:
            raise HTTPException(status_code=409, detail="A chunk is claimed on what the team has explored: one of these is not on its map.")
    else:
        if any(at not in theirs for at in wanted):
            raise HTTPException(status_code=409, detail="Only a claimed chunk can be kept loaded." if body.action == "load" else f'One of these is not claimed by {target["name"]}.')
        if body.action == "load":
            wanted = [at for at in wanted if not theirs[at]]
            if not wanted:
                raise HTTPException(status_code=409, detail="These are kept loaded already.")
            if has["load_limit"] and sum(every) + len(wanted) > has["load_limit"]:
                left = max(0, has["load_limit"] - sum(every))
                raise HTTPException(status_code=409, detail=f'{target["name"]} may keep {has["load_limit"]} chunks loaded and keeps {sum(every)}: {left} more, not {len(wanted)}.')
        elif body.action == "unload":
            wanted = [at for at in wanted if theirs[at]]
            if not wanted:
                raise HTTPException(status_code=409, detail="None of these is kept loaded.")
    return order(db, link, who, body.action, team=team, dimension=body.dimension, chunks=[list(at) for at in wanted])
