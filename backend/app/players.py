"""The players of this app: who may log in to it as a player. The host keeps the list, on the home page.

A player is added by Minecraft name and given a temporary password, made here, which the host sends them.
They log in with it and choose their own (auth.py); until they have, the host can read the temporary one
again. After that the host cannot see their password, only reset it: a new temporary one, which also logs
them out wherever they were logged in. Renaming or removing a player logs them out too.

The host is in the list as well, added the first time the list is asked for: that entry is the host as a
player, with a password of its own, not the host's login. It cannot be renamed or removed.

This is the app's list alone: it is not the game's whitelist, which is part of the game's setup (setup.py).
"""

import secrets
from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError, SQLAlchemyError
from sqlalchemy.orm import Session

from .auth import HostAccount, Login, Named, PlayerAccount, host, log_out_player, password_hash
from .db import aware, now, session

router = APIRouter(prefix="/api/players", tags=["players"])

# no 0, o, 1, i or l: it is read off one screen and typed into another
LETTERS = "abcdefghjkmnpqrstuvwxyz23456789"
MOST_PLAYERS = 200


def temporary_password() -> str:
    return "-".join("".join(secrets.choice(LETTERS) for _ in range(4)) for _ in range(3))


class Player(BaseModel):
    username: str = Field(description="Their Minecraft name.")
    is_host: bool = Field(description="Whether this is the host's own entry. It cannot be renamed or removed, and its password is not the host's login password.")
    temporary_password: str | None = Field(description="The password the host was given to send them, while they have not chosen their own; null once they have, and it cannot be read from then on.")
    added_at: datetime = Field(description="When they were added.")


def player_of(account: PlayerAccount, host_key: str) -> Player:
    return Player(username=account.username, is_host=account.key == host_key,
                  temporary_password=account.temporary_password, added_at=aware(account.created_at))


def add(db: Session, username: str) -> PlayerAccount:
    password = temporary_password()
    account = PlayerAccount(key=username.lower(), username=username, password_hash=password_hash(password),
                            temporary_password=password, created_at=now())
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
    name. A player still on the temporary password the host was given has it here, to be sent to them; the
    password a player chose is never given. The host's own entry is made the first time this is asked for."""
    try:
        key = host_key(db)
        if key and db.get(PlayerAccount, key) is None:
            add(db, db.get(HostAccount, 1).username)
            db.commit()
        accounts = db.scalars(select(PlayerAccount)).all()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return [player_of(account, key) for account in sorted(accounts, key=lambda account: (account.key != key, account.key))]


@router.post("", response_model=Player, summary="Add a player",
             responses={**HOSTS, 409: {"description": "There is a player of that name already, or the list is full."}, **DOWN})
def add_player(sent: Named, db: Session = Depends(session), who: Login = Depends(host)) -> Player:
    """For the host: adds a player by Minecraft name and makes them a temporary password, given in the
    answer (and by GET /api/players until they choose their own). The host sends it to them; they log in
    with it on the Player tab and are asked to choose their own. 409 for a name already in the list,
    whatever its capitals."""
    try:
        if db.get(PlayerAccount, sent.username.lower()) is not None:
            raise HTTPException(status_code=409, detail=f'"{sent.username}" is one of the players already.')
        if len(db.scalars(select(PlayerAccount.key)).all()) >= MOST_PLAYERS:
            raise HTTPException(status_code=409, detail=f"There are {MOST_PLAYERS} players already, which is the most.")
        account = add(db, sent.username)
        db.commit()
        return player_of(account, host_key(db))
    except IntegrityError as problem:
        raise HTTPException(status_code=409, detail=f'"{sent.username}" is one of the players already.') from problem
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.put("/{username}", response_model=Player, summary="Change a player's name",
            responses={**HOSTS, **MISSING, 409: {"description": "Another player has the new name, or this is the host's own entry."}, **DOWN})
def rename_player(username: str, sent: Named, db: Session = Depends(session), who: Login = Depends(host)) -> Player:
    """For the host: gives a player another Minecraft name, for one typed wrong or changed since. Their
    password stays as it is, and they are logged out wherever they were logged in: they log in again
    with the new name. Not for the host's own entry."""
    try:
        account = found(db, username)
        not_the_hosts(db, account, "renamed")
        new_key = sent.username.lower()
        if new_key != account.key and db.get(PlayerAccount, new_key) is not None:
            raise HTTPException(status_code=409, detail=f'"{sent.username}" is one of the players already.')
        log_out_player(db, account.key)
        renamed = PlayerAccount(key=new_key, username=sent.username, password_hash=account.password_hash,
                                temporary_password=account.temporary_password, created_at=account.created_at)
        db.delete(account)
        db.flush()
        db.add(renamed)
        db.commit()
        return player_of(renamed, host_key(db))
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.post("/{username}/password", response_model=Player, summary="Give a player a new temporary password",
             responses={**HOSTS, **MISSING, **DOWN})
def reset_password(username: str, db: Session = Depends(session), who: Login = Depends(host)) -> Player:
    """For the host: replaces a player's password, which the host cannot see, with a new temporary one,
    given in the answer for the host to send them. The password they had stops working and they are logged
    out wherever they were logged in; they choose their own again the next time they log in. Works for the
    host's own entry too: it changes nothing about the host's login."""
    try:
        account = found(db, username)
        password = temporary_password()
        account.password_hash = password_hash(password)
        account.temporary_password = password
        log_out_player(db, account.key)
        db.commit()
        return player_of(account, host_key(db))
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


class Removed(BaseModel):
    status: str = Field(description='Always "ok".')


@router.delete("/{username}", response_model=Removed, summary="Remove a player",
               responses={**HOSTS, **MISSING, 409: {"description": "This is the host's own entry."}, **DOWN})
def remove_player(username: str, db: Session = Depends(session), who: Login = Depends(host)) -> Removed:
    """For the host: takes a player off the list. They can no longer log in, and are logged out wherever
    they were. Nothing in a game changes. Not for the host's own entry."""
    try:
        account = found(db, username)
        not_the_hosts(db, account, "removed")
        log_out_player(db, account.key)
        db.delete(account)
        db.commit()
        return Removed(status="ok")
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
