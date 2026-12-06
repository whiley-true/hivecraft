"""Who is using the app. Two kinds of login, both by Minecraft name:

A player has a name and a password. The host adds them by name on the home page (players.py), which makes
them an invite link for the host to send them: a page of this app, with a random word in its address, where
they choose their password. The host never sees a password. Until the link is used the host can read it
again, or replace it with a new one; once it is used it is gone, and the host can only invite the player
again, which ends the password they chose. A link runs out after the days set in App config (appconfig.py).
Nobody the host has not added can log in as a player. The host has an entry among the players too, for
playing: it is not the host's login, and its password is not the host's password. A player logging in may
say they mean to watch the game and not play it: that is kept with them, for the host to see.

The host has a name and a password. The app starts with no host: the host's login is made once, with the
name (the ones found in Prism Launcher on the host's machine are offered) and the password, either by
cli.py when it first starts the app, which asks for both, or on the login page's Host tab. From then on only that name and password log in as the host, and
the host's routes (the game's setup, the pairing key) answer nobody else. Only a salted scrypt hash of the
password is kept. A lost password has no way back yet short of emptying the host_account table.

The host plays too, under the same Minecraft name, so a browser that keeps passwords would keep one for
that name and offer it for both logins. The host can therefore give their host login a name of its own
(PUT /api/auth/host/login) and a new password: the login name is then what logs in as the host, beside the
Minecraft name, which still does. It changes nothing else: the host is still known by their Minecraft
name everywhere in the app.

A login is a cookie, hc_session, holding a random token; the app keeps the token's hash, with the name and
whether it is the host's. It lasts the days set in App config (30 unless changed), or until Log out.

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
from sqlalchemy import Boolean, DateTime, String, delete, func, select
from sqlalchemy.exc import IntegrityError, SQLAlchemyError
from sqlalchemy.orm import Mapped, Session, mapped_column

from .appconfig import config_of
from .config import settings
from .db import Base, aware, now, session

router = APIRouter(prefix="/api/auth", tags=["login"])

COOKIE = "hc_session"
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
    # a name of the host's own choosing to log in with, in place of their Minecraft name; null = none chosen
    login_name: Mapped[str | None] = mapped_column(String(16))


class PlayerAccount(Base):
    """A player the host has added."""

    __tablename__ = "player_account"

    key: Mapped[str] = mapped_column(String(16), primary_key=True)  # the name in lower case: one player a name
    username: Mapped[str] = mapped_column(String(16))
    password_hash: Mapped[str] = mapped_column(String(200))  # empty while they have not chosen one
    # the word in their invite link, until they use it to choose a password; null from then on
    invite_token: Mapped[str | None] = mapped_column(String(64), unique=True)
    invite_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True))  # when that link was made
    spectator: Mapped[bool] = mapped_column(Boolean, default=False)  # they said, logging in, that they mean to watch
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
    if not kept:  # invited, and no password chosen yet
        return False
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


def current(db: Session = Depends(session), hc_session: str | None = Cookie(default=None)) -> Login | None:
    """Whoever the request's cookie belongs to, or None."""
    if not hc_session:
        return None
    try:
        row = db.get(LoginRow, token_hash(hc_session))
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    if row is None or now() - aware(row.created_at) > config_of(db).login_lasts:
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


def log_in(db: Session, response: Response, role: str, username: str) -> Login:
    token = secrets.token_urlsafe(32)
    lasts = config_of(db).login_lasts
    db.execute(delete(LoginRow).where(LoginRow.created_at < now() - lasts))  # the ones that have run out
    db.add(LoginRow(token_hash=token_hash(token), role=role, username=username, created_at=now()))
    db.commit()
    response.set_cookie(COOKIE, token, max_age=int(lasts.total_seconds()), httponly=True, samesite="lax")
    return Login(role=role, username=username)


def log_out_player(db: Session, key: str) -> None:
    """Ends every login of one player (not committed): they were removed, renamed, or invited again."""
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
            who = account and Login(role="player", username=account.username)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return State(me=who, host_exists=exists, host_names=[] if exists else host_names())


class PlayerLogin(NamePassword):
    spectator: bool = Field(default=False, description="Whether they mean to join the game to watch it, in spectator mode, and not to play. Kept with the player, for the host to see.")


@router.post("/player", response_model=Login, summary="Log in as a player",
             responses={401: {"description": "That is not the name and password of a player the host has added."}, **DOWN})
def player_login(sent: PlayerLogin, response: Response, db: Session = Depends(session)) -> Login:
    """Logs this browser in as a player the host has added (POST /api/players), with their Minecraft name,
    whatever its capitals, and the password they chose from their invite link (POST /api/auth/invite/{token}).
    Sets the hc_session cookie. "spectator" says whether they mean to watch the game and not play it: it is
    kept with the player, replacing what they said the time before, and the host sees it among the players.
    A player who has not used their invite link yet has no password, and cannot log in here. A player can
    read the wiki and see the paired world; the game's setup, the pairing key and the players stay the
    host's."""
    try:
        account = db.get(PlayerAccount, sent.username.lower())
        if account is None or not password_is(sent.password, account.password_hash):
            raise HTTPException(status_code=401, detail="That is not a player's name and password. The host adds players and sends each an invite link, where they choose their password.")
        account.spectator = sent.spectator
        return log_in(db, response, "player", account.username)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


class NewPassword(BaseModel):
    current: str = Field(max_length=LONGEST_PASSWORD, description="The password they have now.")
    new: str = Field(min_length=SHORTEST_PASSWORD, max_length=LONGEST_PASSWORD, description="The password they want: 8 letters at least.")


@router.post("/password", response_model=Login, summary="A player changes their password",
             responses={401: {"description": "Nobody is logged in, or the current password sent is not theirs."},
                        403: {"description": "The host is logged in: this is for players."}, **DOWN})
def choose_password(sent: NewPassword, db: Session = Depends(session), who: Login = Depends(signed_in)) -> Login:
    """For the player logged in: replaces their password with another, of which only a salted hash is kept.
    Needs the password they have now. They stay logged in. Not for the host's own login. A player who has
    forgotten theirs asks the host to invite them again (POST /api/players/{username}/invite)."""
    if who.role != "player":
        raise HTTPException(status_code=403, detail="This is for players. The host's password cannot be changed here yet.")
    try:
        account = db.get(PlayerAccount, who.username.lower())
        if account is None:
            raise HTTPException(status_code=401, detail="Log in first.")
        if not password_is(sent.current, account.password_hash):
            raise HTTPException(status_code=401, detail="That is not your current password.")
        account.password_hash = password_hash(sent.new)
        db.commit()
        return Login(role="player", username=account.username)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


# ---------------------------------------------------------------- invite links


def new_invite(account: PlayerAccount) -> None:
    """Gives a player a new invite link (not committed). The link before it, and any password, stop working."""
    account.invite_token = secrets.token_urlsafe(24)
    account.invite_at = now()
    account.password_hash = ""


def invite_runs_out(db: Session, account: PlayerAccount) -> datetime | None:
    """When a player's invite link stops working; None for no link, or one that never does."""
    lasts = config_of(db).invite_lasts
    return aware(account.invite_at) + lasts if account.invite_token and account.invite_at and lasts else None


def invited(db: Session, token: str) -> PlayerAccount:
    """The player an invite link is for; 404 for a link that was never made, was used, was replaced, or has run out."""
    account = db.scalars(select(PlayerAccount).where(PlayerAccount.invite_token == token)).first() if token else None
    until = account and invite_runs_out(db, account)
    if account is None or (until and until < now()):
        raise HTTPException(status_code=404, detail="That invite link does not work: it was used already, was replaced by a newer one, or has run out. Ask your host for a new one.")
    return account


class Invite(BaseModel):
    username: str = Field(description="The Minecraft name of the player the link is for.")
    expires_at: datetime | None = Field(description="When the link stops working, or null: it never runs out.")


class Accept(BaseModel):
    password: str = Field(min_length=SHORTEST_PASSWORD, max_length=LONGEST_PASSWORD, description="The password they want: 8 letters at least.")
    spectator: bool = Field(default=False, description="Whether they mean to join the game to watch it, in spectator mode, and not to play.")


NO_INVITE = {404: {"description": "The link was never made, was used already, was replaced by a newer one, or has run out."}}


@router.get("/invite/{token}", response_model=Invite, summary="Who an invite link is for", responses={**NO_INVITE, **DOWN})
def read_invite(token: str, db: Session = Depends(session)) -> Invite:
    """For the invite page, which a player opens from the link their host sent them: the Minecraft name the
    link is for, and when it runs out. Nothing is changed by asking. Anyone holding the link may ask: the
    random word in it is what lets them."""
    try:
        account = invited(db, token)
        return Invite(username=account.username, expires_at=invite_runs_out(db, account))
    except SQLAlchemyError as problem:
        raise broken(problem) from problem


@router.post("/invite/{token}", response_model=Login, summary="Accept an invite: choose a password and log in",
             responses={**NO_INVITE, **DOWN})
def accept_invite(token: str, sent: Accept, response: Response, db: Session = Depends(session)) -> Login:
    """For a player holding an invite link: sets their password, of which only a salted hash is kept, and
    logs this browser in as them (the hc_session cookie). The link is used up by it: it cannot be opened
    again, and the host can no longer read it. The host never sees the password."""
    try:
        account = invited(db, token)
        account.password_hash = password_hash(sent.password)
        account.invite_token = account.invite_at = None
        account.spectator = sent.spectator
        return log_in(db, response, "player", account.username)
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
    (POST /api/auth/host/setup), or the login name and password the host has chosen since (PUT
    /api/auth/host/login). The name is matched whatever its capitals. Sets the hc_session cookie.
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
    names = {account.username.lower(), (account.login_name or account.username).lower()} if account is not None else set()
    if account is None or sent.username.lower() not in names or not password_is(sent.password, account.password_hash):
        raise HTTPException(status_code=401, detail="That is not the host's name and password.")
    return account


class HostLogin(BaseModel):
    minecraft_name: str = Field(description="The host's Minecraft name: what they are known by in the app, and a name that always logs them in.")
    login_name: str | None = Field(description="The name of their own choosing that also logs them in as the host; null = they have chosen none.")


class ChangedHostLogin(BaseModel):
    current: str = Field(max_length=LONGEST_PASSWORD, description="The host's password as it is now.")
    login_name: str | None = Field(default=None, pattern=PLAYER_NAME, description="The name to log in as the host with: letters, numbers and _, 16 at most. Null, or the Minecraft name itself, for none of their own.")
    new_password: str | None = Field(default=None, min_length=SHORTEST_PASSWORD, max_length=LONGEST_PASSWORD, description="A new password, 8 letters at least; null to keep the one they have.")


@router.get("/host/login", response_model=HostLogin, summary="The names the host logs in with",
            responses={401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}, **DOWN})
def host_login_names(db: Session = Depends(session), who: Login = Depends(host)) -> HostLogin:
    """For the host: their Minecraft name, and the login name of their own choosing if they have one. Needs
    the host's login."""
    try:
        account = db.get(HostAccount, 1)
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return HostLogin(minecraft_name=account.username, login_name=account.login_name)


@router.put("/host/login", response_model=HostLogin, summary="Change the name and password the host logs in with",
            responses={401: {"description": "Nobody is logged in, or the current password sent is not the host's."},
                       403: {"description": "Whoever is logged in is not the host."}, **DOWN})
def change_host_login(sent: ChangedHostLogin, db: Session = Depends(session), who: Login = Depends(host)) -> HostLogin:
    """For the host: gives their host login a name of its own, a new password, or both. The host plays under
    the same Minecraft name as they host under, so a browser that keeps passwords cannot tell the two
    logins apart: with a login name of its own (and a password of its own) it keeps both. The login name
    logs in as the host from then on, and so does the Minecraft name still; the host is known by the
    Minecraft name everywhere else, as before. Sending the Minecraft name, or null, takes the chosen name
    away. Needs the password as it is now. Every browser logged in as the host stays logged in."""
    try:
        account = db.get(HostAccount, 1)
        if account is None or not password_is(sent.current, account.password_hash):
            raise HTTPException(status_code=401, detail="That is not the host's current password.")
        account.login_name = sent.login_name if sent.login_name and sent.login_name.lower() != account.username.lower() else None
        if sent.new_password:
            account.password_hash = password_hash(sent.new_password)
        db.commit()
    except SQLAlchemyError as problem:
        raise broken(problem) from problem
    return HostLogin(minecraft_name=account.username, login_name=account.login_name)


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
