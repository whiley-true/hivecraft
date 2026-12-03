"""Who is using the app. Two kinds of login, both by Minecraft name:

A player has a name and a password. The host adds them by name on the home page (players.py), which makes
them a temporary password for the host to send them; the first time they log in with it they choose their
own, and from then on the host cannot see it, only replace it with a new temporary one. The temporary one
is kept as it is, so the host can read it again, until the player has chosen their own. Nobody the host has
not added can log in as a player. The host has an entry among the players too, for playing: it is not the
host's login, and its password is not the host's password.

The host has a name and a password. The app starts with no host: the host's login is made once, with the
name (the ones found in Prism Launcher on the host's machine are offered) and the password, either by
cli.py when it first starts the app, which asks for both, or on the login page's Host tab. From then on only that name and password log in as the host, and
the host's routes (the game's setup, the pairing key) answer nobody else. Only a salted scrypt hash of the
password is kept. A lost password has no way back yet short of emptying the host_account table.

A login is a cookie, hc_session, holding a random token; the app keeps the token's hash, with the name and
whether it is the host's. It lasts 30 days, or until Log out.

cli.py, having just been typed the host's name and password, sends the host's browser to the login page
already filled in. The password is not put in that address: cli.py asks for a ticket (POST
/api/auth/host/ticket), a random word that logs a browser in as the host once, within five minutes, and
the address carries that instead. Tickets are kept in memory only: restarting the app forgets them.

Until a host exists anyone who can reach the app can become it. That is safe only because
docker-compose.yml publishes the app on this machine alone.
"""

import hashlib
import json
import os
import re
import secrets
import sys
from datetime import datetime, timedelta
from pathlib import Path

from fastapi import APIRouter, Cookie, Depends, HTTPException, Response
from pydantic import BaseModel, Field
from sqlalchemy import DateTime, String, delete, func
from sqlalchemy.exc import IntegrityError, SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .config import settings
from .db import Base, aware, now, session

router = APIRouter(prefix="/api/auth", tags=["login"])

COOKIE = "hc_session"
LASTS = timedelta(days=30)
PLAYER_NAME = r"^[A-Za-z0-9_]{1,16}$"
TICKET_LASTS = timedelta(minutes=5)
TICKETS: dict[str, datetime] = {}  # a ticket's hash, and when it runs out
SHORTEST_PASSWORD = 8
LONGEST_PASSWORD = 200


class HostAccount(Base):
    """The one row: the host's Minecraft name and their password's hash."""

    __tablename__ = "host_account"

    id: Mapped[int] = mapped_column(primary_key=True)
    username: Mapped[str] = mapped_column(String(16))
    password_hash: Mapped[str] = mapped_column(String(200))  # scrypt$<salt>$<hash>, both in hex
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class PlayerAccount(Base):
    """A player the host has added."""

    __tablename__ = "player_account"

    key: Mapped[str] = mapped_column(String(16), primary_key=True)  # the name in lower case: one player a name
    username: Mapped[str] = mapped_column(String(16))
    password_hash: Mapped[str] = mapped_column(String(200))
    # the password the host was given for them, until they choose their own; null from then on
    temporary_password: Mapped[str | None] = mapped_column(String(20))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


class LoginRow(Base):
    """One login: a browser holding the token this is the hash of."""

    __tablename__ = "login"

    token_hash: Mapped[str] = mapped_column(String(64), primary_key=True)
    role: Mapped[str] = mapped_column(String(10))  # host or player
    username: Mapped[str] = mapped_column(String(16))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))


# ---------------------------------------------------------------- passwords and tokens


def scrypt(password: str, salt: bytes) -> str:
    return hashlib.scrypt(password.encode(), salt=salt, n=2**14, r=8, p=1).hex()


def password_hash(password: str) -> str:
    salt = secrets.token_bytes(16)
    return f"scrypt${salt.hex()}${scrypt(password, salt)}"


def password_is(password: str, kept: str) -> bool:
    _, salt, wanted = kept.split("$")
    return secrets.compare_digest(scrypt(password, bytes.fromhex(salt)), wanted)


def token_hash(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


# ---------------------------------------------------------------- the names found on the host's machine


def prism_folders() -> list[Path]:
    if sys.platform == "win32":
        return [Path(os.environ.get("APPDATA", "")) / "PrismLauncher"]
    return [Path.home() / "Library/Application Support/PrismLauncher", Path.home() / ".local/share/PrismLauncher",
            Path.home() / ".var/app/org.prismlauncher.PrismLauncher/data/PrismLauncher"]


def prism_names(folders: list[Path] | None = None) -> list[str]:
    """The Minecraft names of the accounts in Prism Launcher (accounts.json), the one in use first. Only
    the names are read. cli.py has the same search for the app in its container, which cannot see them."""
    names: list[str] = []
    for folder in prism_folders() if folders is None else folders:
        try:
            accounts = json.loads((folder / "accounts.json").read_text(encoding="utf-8"))["accounts"]
            accounts = sorted(accounts, key=lambda account: not account.get("active"))
            names += [account["profile"]["name"] for account in accounts if account.get("profile", {}).get("name")]
        except (OSError, ValueError, KeyError, TypeError, AttributeError):
            continue
    return names


def host_names() -> list[str]:
    """The names to offer for the host's login: those the CLI passed in (HOST_NAMES), else Prism's."""
    found = [name.strip() for name in settings.host_names.split(",")] if settings.host_names.strip() else prism_names()
    return list(dict.fromkeys(name for name in found if re.match(PLAYER_NAME, name)))[:10]


# ---------------------------------------------------------------- who is asking


class Login(BaseModel):
    role: str = Field(description='"host" or "player".')
    username: str = Field(description="Their Minecraft name.")
    temporary: bool = Field(default=False, description="For a player: whether they are still on the password the host gave them, and have to choose their own (POST /api/auth/password) before anything else.")


def current(db: Session = Depends(session), hc_session: str | None = Cookie(default=None)) -> Login | None:
    """Whoever the request's cookie belongs to, or None."""
    if not hc_session:
        return None
    try:
        row = db.get(LoginRow, token_hash(hc_session))
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    if row is None or now() - aware(row.created_at) > LASTS:
        return None
    return Login(role=row.role, username=row.username)


def signed_in(who: Login | None = Depends(current)) -> Login:
    if who is None:
        raise HTTPException(status_code=401, detail="Log in first.")
    return who


def host(who: Login = Depends(signed_in)) -> Login:
    if who.role != "host":
        raise HTTPException(status_code=403, detail="Only the host can do that.")
    return who


def log_in(db: Session, response: Response, role: str, username: str, temporary: bool = False) -> Login:
    token = secrets.token_urlsafe(32)
    db.execute(delete(LoginRow).where(LoginRow.created_at < now() - LASTS))  # the ones that have run out
    db.add(LoginRow(token_hash=token_hash(token), role=role, username=username, created_at=now()))
    db.commit()
    response.set_cookie(COOKIE, token, max_age=int(LASTS.total_seconds()), httponly=True, samesite="lax")
    return Login(role=role, username=username, temporary=temporary)


def log_out_player(db: Session, key: str) -> None:
    """Ends every login of one player (not committed): they were removed, renamed, or given a new password."""
    db.execute(delete(LoginRow).where(LoginRow.role == "player", func.lower(LoginRow.username) == key))


# ---------------------------------------------------------------- the routes


class State(BaseModel):
    me: Login | None = Field(description="Whoever is logged in on this browser, or null.")
    host_exists: bool = Field(description="Whether the host's login has been made. False = the Host tab makes it.")
    host_names: list[str] = Field(description="While there is no host: the Minecraft names found on the host's machine (Prism Launcher), the one in use first. Empty once there is a host.")


class Named(BaseModel):
    username: str = Field(pattern=PLAYER_NAME, description="A Minecraft name: letters, numbers and _, 16 at most.")


class NamePassword(Named):
    password: str = Field(min_length=1, max_length=LONGEST_PASSWORD)


class NewHost(Named):
    password: str = Field(min_length=SHORTEST_PASSWORD, max_length=LONGEST_PASSWORD, description="8 letters at least.")


DOWN = {503: {"description": "The database is not answering."}}


def broken(problem: SQLAlchemyError) -> HTTPException:
    return HTTPException(status_code=503, detail="The database is not answering.")


@router.get("", response_model=State, summary="Who is logged in, and whether there is a host yet", responses=DOWN)
def state(db: Session = Depends(session), who: Login | None = Depends(current)) -> State:
    """For the app's login page and every page after it: who this browser is logged in as, and whether the
    host's login has been made. While it has not, the Minecraft names found on the host's machine are given
    too, to choose the host's name from. Anyone may ask."""
    try:
        exists = db.get(HostAccount, 1) is not None
        if who and who.role == "player":
            account = db.get(PlayerAccount, who.username.lower())
            who = account and Login(role="player", username=account.username, temporary=account.temporary_password is not None)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return State(me=who, host_exists=exists, host_names=[] if exists else host_names())


@router.post("/player", response_model=Login, summary="Log in as a player",
             responses={401: {"description": "That is not the name and password of a player the host has added."}, **DOWN})
def player_login(sent: NamePassword, response: Response, db: Session = Depends(session)) -> Login:
    """Logs this browser in as a player the host has added (POST /api/players), with their Minecraft name,
    whatever its capitals, and their password. Sets the hc_session cookie. While the password is still the
    temporary one the host gave them, "temporary" is true in the answer: the app's pages then ask them to
    choose their own first (POST /api/auth/password). A player can read the wiki and see the paired world;
    the game's setup, the pairing key and the players stay the host's."""
    try:
        account = db.get(PlayerAccount, sent.username.lower())
        if account is None or not password_is(sent.password, account.password_hash):
            raise HTTPException(status_code=401, detail="That is not a player's name and password. The host adds players and gives each their first password.")
        return log_in(db, response, "player", account.username, account.temporary_password is not None)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


class NewPassword(BaseModel):
    current: str = Field(default="", max_length=LONGEST_PASSWORD, description="The password they have now. Not needed while that is the temporary one the host gave them.")
    new: str = Field(min_length=SHORTEST_PASSWORD, max_length=LONGEST_PASSWORD, description="The password they want: 8 letters at least.")


@router.post("/password", response_model=Login, summary="A player chooses their own password",
             responses={401: {"description": "Nobody is logged in, or the current password sent is not theirs."},
                        403: {"description": "The host is logged in: this is for players."}, **DOWN})
def choose_password(sent: NewPassword, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Login:
    """For the player logged in: replaces their password with one of their own, of which only a salted hash
    is kept. While they are on the temporary password the host gave them nothing more is needed, and the
    host can no longer read their password afterwards; later changes need their current password too.
    They stay logged in. Not for the host's own login."""
    if who.role != "player":
        raise HTTPException(status_code=403, detail="This is for players. The host's password cannot be changed here yet.")
    try:
        account = db.get(PlayerAccount, who.username.lower())
        if account is None:
            raise HTTPException(status_code=401, detail="Log in first.")
        if account.temporary_password is None and not password_is(sent.current, account.password_hash):
            raise HTTPException(status_code=401, detail="That is not your current password.")
        account.password_hash = password_hash(sent.new)
        account.temporary_password = None
        db.commit()
        return Login(role="player", username=account.username)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.post("/host/setup", response_model=Login, summary="Make the host's login, once",
             responses={409: {"description": "There is a host already."}, **DOWN})
def host_setup(sent: NewHost, response: Response, db: Session = Depends(session)) -> Login:
    """Makes the host's login, when the app has none: their Minecraft name and a password of 8 letters or
    more, of which only a salted hash is kept. Logs this browser in as the host (the hc_session cookie).
    409 once a host exists: there is one host, and this cannot replace them."""
    try:
        if db.get(HostAccount, 1) is not None:
            raise HTTPException(status_code=409, detail="This app has a host already. Log in as them.")
        db.add(HostAccount(id=1, username=sent.username, password_hash=password_hash(sent.password), created_at=now()))
        db.flush()
        return log_in(db, response, "host", sent.username)
    except IntegrityError as problem:  # two at once: the other one won
        raise HTTPException(status_code=409, detail="This app has a host already. Log in as them.") from problem
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.post("/host", response_model=Login, summary="Log in as the host",
             responses={401: {"description": "That is not the host's name and password."}, **DOWN})
def host_login(sent: NamePassword, response: Response, db: Session = Depends(session)) -> Login:
    """Logs this browser in as the host, with the name and password the host's login was made with
    (POST /api/auth/host/setup). The name is matched whatever its capitals. Sets the hc_session cookie.
    401 for anything else, and while there is no host."""
    try:
        return log_in(db, response, "host", the_host(db, sent).username)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


def the_host(db: Session, sent: NamePassword) -> HostAccount:
    """The host's account, for whoever sent its name and password; 401 for anyone else."""
    try:
        account = db.get(HostAccount, 1)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    if account is None or account.username.lower() != sent.username.lower() or not password_is(sent.password, account.password_hash):
        raise HTTPException(status_code=401, detail="That is not the host's name and password.")
    return account


class Ticket(BaseModel):
    ticket: str = Field(min_length=1, max_length=100, description="A word that logs one browser in as the host, once, within five minutes of being made.")


@router.post("/host/ticket", response_model=Ticket, summary="Make a ticket that logs a browser in as the host, once",
             responses={401: {"description": "That is not the host's name and password."}, **DOWN})
def host_ticket(sent: NamePassword, db: Session = Depends(session)) -> Ticket:
    """For cli.py, which has just been typed the host's name and password and opens the host's browser on
    the login page: answers with a ticket to put in that page's address in place of the password. The
    ticket logs one browser in as the host (POST /api/auth/host/ticket/login), once, within five minutes.
    Nobody is logged in by asking. 401 unless the host's name and password are sent."""
    the_host(db, sent)
    for kept, until in list(TICKETS.items()):
        if until < now():
            del TICKETS[kept]
    ticket = secrets.token_urlsafe(32)
    TICKETS[token_hash(ticket)] = now() + TICKET_LASTS
    return Ticket(ticket=ticket)


@router.post("/host/ticket/login", response_model=Login, summary="Log in as the host with a ticket",
             responses={401: {"description": "The ticket is not one this app made, was used already, or has run out."}, **DOWN})
def ticket_login(sent: Ticket, response: Response, db: Session = Depends(session)) -> Login:
    """Logs this browser in as the host with a ticket from POST /api/auth/host/ticket, which is used up by
    it. Sets the hc_session cookie. 401 for a ticket that was never made, was used before, or is more than
    five minutes old: the host's name and password still log in (POST /api/auth/host)."""
    until = TICKETS.pop(token_hash(sent.ticket), None)
    try:
        account = db.get(HostAccount, 1)
        if until is None or until < now() or account is None:
            raise HTTPException(status_code=401, detail="That login link was used already or has run out. Type the host's password instead.")
        return log_in(db, response, "host", account.username)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


class LoggedOut(BaseModel):
    status: str = Field(description='Always "ok".')


@router.post("/logout", response_model=LoggedOut, summary="Log out", responses=DOWN)
def logout(response: Response, db: Session = Depends(session), hc_session: str | None = Cookie(default=None)) -> LoggedOut:
    """Ends this browser's login: the app forgets it and the hc_session cookie is taken away. Answers "ok"
    whether or not anyone was logged in."""
    if hc_session:
        try:
            db.execute(delete(LoginRow).where(LoginRow.token_hash == token_hash(hc_session)))
            db.commit()
        except SQLAlchemyError as problem:
            raise broken(problem) from problem
    response.delete_cookie(COOKIE)
    return LoggedOut(status="ok")
