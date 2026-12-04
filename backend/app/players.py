"""The players of this app: who may log in to it as a player. The host keeps the list, on the home page.

A player is added by Minecraft name and given an invite link, made here, which the host sends them. They
open it and choose their password (auth.py); until they have, the host can read the link again, or replace
it with a new one. Once it is used the host can only invite the player again: a new link, which ends the
password they chose and logs them out wherever they were logged in. Renaming or removing a player logs
them out too. The host never sees a password.

The link is written with the address in App config (appconfig.py); while none is set it is given as a path
alone, and the page puts the address of the host's own browser before it.

The host is in the list as well, added the first time the list is asked for: that entry is the host as a
player, with a password of its own, not the host's login. It cannot be renamed or removed.

This is the app's list alone: it is not the game's whitelist, which is part of the game's setup (setup.py).
"""

from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError, SQLAlchemyError
from sqlalchemy.orm import Session

from .appconfig import config_of
from .auth import HostAccount, Login, Named, PlayerAccount, host, invite_runs_out, log_out_player, new_invite
from .db import aware, now, session

router = APIRouter(prefix="/api/players", tags=["players"])

MOST_PLAYERS = 200


class Player(BaseModel):
    username: str = Field(description="Their Minecraft name.")
    is_host: bool = Field(description="Whether this is the host's own entry. It cannot be renamed or removed, and its password is not the host's login password.")
    invite_link: str | None = Field(description="The link to send them, where they choose their password, while they have not used it; null once they have. A whole address where App config has the app's domain, else a path (/invite/...) to put the app's address before.")
    invite_expires_at: datetime | None = Field(description="When that link stops working; null for no link, or one that never runs out.")
    invite_expired: bool = Field(description="Whether the link has run out: it no longer works, and a new one has to be made (POST /api/players/{username}/invite).")
    spectator: bool = Field(description="Whether they said, the last time they logged in, that they mean to watch the game in spectator mode and not play.")
    added_at: datetime = Field(description="When they were added.")


def player_of(db: Session, account: PlayerAccount, host_key: str) -> Player:
    until = invite_runs_out(db, account)
    link = f"{config_of(db).link_base}/invite/{account.invite_token}" if account.invite_token else None
    return Player(username=account.username, is_host=account.key == host_key, invite_link=link, invite_expires_at=until,
                  invite_expired=bool(until and until < now()), spectator=bool(account.spectator), added_at=aware(account.created_at))


def add(db: Session, username: str) -> PlayerAccount:
    account = PlayerAccount(key=username.lower(), username=username, password_hash="", spectator=False, created_at=now())
    new_invite(account)
    db.add(account)
    return account


def host_key(db: Session) -> str:
    account = db.get(HostAccount, 1)
    return account.username.lower() if account else ""


def found(db: Session, username: str) -> PlayerAccount:
    account = db.get(PlayerAccount, username.lower())
    if account is None:
        raise HTTPException(status_code=404, detail=f'"{username}" is not one of the players.')
    return account


def not_the_hosts(db: Session, account: PlayerAccount, what: str) -> None:
    if account.key == host_key(db):
        raise HTTPException(status_code=409, detail=f"The host's own entry cannot be {what}.")


DOWN = {503: {"description": "The database is not answering."}}
HOSTS = {401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}}
MISSING = {404: {"description": "There is no player of that name."}}


def broken(problem: SQLAlchemyError) -> HTTPException:
    return HTTPException(status_code=503, detail="The database is not answering.")


@router.get("", response_model=list[Player], summary="The players who may log in", responses={**HOSTS, **DOWN})
def players(db: Session = Depends(session), who: Login = Depends(host)) -> list[Player]:
    """For the host: every player who may log in to the app, the host's own entry first and the rest by
    name. A player who has not used their invite link yet has it here, to be sent to them; a password is
    never given. Each has whether they said they mean to watch the game as a spectator. The host's own
    entry is made the first time this is asked for."""
    try:
        key = host_key(db)
        if key and db.get(PlayerAccount, key) is None:
            add(db, db.get(HostAccount, 1).username)
            db.commit()
        accounts = db.scalars(select(PlayerAccount)).all()
        return [player_of(db, account, key) for account in sorted(accounts, key=lambda account: (account.key != key, account.key))]
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.post("", response_model=Player, summary="Add a player",
             responses={**HOSTS, 409: {"description": "There is a player of that name already, or the list is full."}, **DOWN})
def add_player(sent: Named, db: Session = Depends(session), who: Login = Depends(host)) -> Player:
    """For the host: adds a player by Minecraft name and makes them an invite link, given in the answer
    (and by GET /api/players until they use it). The host sends it to them; they open it, choose their
    password and are logged in. The host is never shown a password. 409 for a name already in the list,
    whatever its capitals."""
    try:
        if db.get(PlayerAccount, sent.username.lower()) is not None:
            raise HTTPException(status_code=409, detail=f'"{sent.username}" is one of the players already.')
        if len(db.scalars(select(PlayerAccount.key)).all()) >= MOST_PLAYERS:
            raise HTTPException(status_code=409, detail=f"There are {MOST_PLAYERS} players already, which is the most.")
        account = add(db, sent.username)
        db.commit()
        return player_of(db, account, host_key(db))
    except IntegrityError as problem:
        raise HTTPException(status_code=409, detail=f'"{sent.username}" is one of the players already.') from problem
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.put("/{username}", response_model=Player, summary="Change a player's name",
            responses={**HOSTS, **MISSING, 409: {"description": "Another player has the new name, or this is the host's own entry."}, **DOWN})
def rename_player(username: str, sent: Named, db: Session = Depends(session), who: Login = Depends(host)) -> Player:
    """For the host: gives a player another Minecraft name, for one typed wrong or changed since. Their
    password, or the invite link they have not used yet, stays as it is, and they are logged out wherever
    they were logged in: they log in again with the new name. Not for the host's own entry."""
    try:
        account = found(db, username)
        not_the_hosts(db, account, "renamed")
        new_key = sent.username.lower()
        if new_key != account.key and db.get(PlayerAccount, new_key) is not None:
            raise HTTPException(status_code=409, detail=f'"{sent.username}" is one of the players already.')
        log_out_player(db, account.key)
        renamed = PlayerAccount(key=new_key, username=sent.username, password_hash=account.password_hash,
                                invite_token=account.invite_token, invite_at=account.invite_at, spectator=account.spectator,
                                created_at=account.created_at)
        db.delete(account)
        db.flush()
        db.add(renamed)
        db.commit()
        return player_of(db, renamed, host_key(db))
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.post("/{username}/invite", response_model=Player, summary="Make a player a new invite link",
             responses={**HOSTS, **MISSING, **DOWN})
def invite_again(username: str, db: Session = Depends(session), who: Login = Depends(host)) -> Player:
    """For the host: makes a player a new invite link, given in the answer for the host to send them. The
    link they had, used or not, stops working. For a player who had chosen a password this is how a
    forgotten one is replaced: the password stops working and they are logged out wherever they were
    logged in, until they choose another from the new link. Works for the host's own entry too: it changes
    nothing about the host's login."""
    try:
        account = found(db, username)
        new_invite(account)
        log_out_player(db, account.key)
        db.commit()
        return player_of(db, account, host_key(db))
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


class Removed(BaseModel):
    status: str = Field(description='Always "ok".')


@router.delete("/{username}", response_model=Removed, summary="Remove a player",
               responses={**HOSTS, **MISSING, 409: {"description": "This is the host's own entry."}, **DOWN})
def remove_player(username: str, db: Session = Depends(session), who: Login = Depends(host)) -> Removed:
    """For the host: takes a player off the list. They can no longer log in, their invite link stops
    working, and they are logged out wherever they were. Nothing in a game changes. Not for the host's own
    entry."""
    try:
        account = found(db, username)
        not_the_hosts(db, account, "removed")
        log_out_player(db, account.key)
        db.delete(account)
        db.commit()
        return Removed(status="ok")
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
