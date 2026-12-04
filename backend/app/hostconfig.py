"""The routes of the app's own settings (appconfig.py): the host reads and changes them on the home page,
under App config; what anyone may know of them is given to the login and invite pages."""

from fastapi import APIRouter, Depends, HTTPException
from pydantic import BaseModel, Field
from sqlalchemy.exc import SQLAlchemyError
from sqlalchemy.orm import Session

from .appconfig import AppConfig, config_of, save
from .auth import Login, host
from .db import session

router = APIRouter(prefix="/api/config", tags=["app config"])

HOSTS = {401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}}
DOWN = {503: {"description": "The database is not answering."}}


class Config(AppConfig):
    base_url: str = Field(description="The address links are written with, made of the three settings above, as in https://hive.example.com/hivecraft. Empty while no address is set.")


class PublicConfig(BaseModel):
    support_link: str = Field(description="Where players ask the host for help, or empty.")


def shown(config: AppConfig) -> Config:
    return Config(**config.model_dump(), base_url=config.link_base)


@router.get("", response_model=Config, summary="The app's own settings", responses={**HOSTS, **DOWN})
def read_config(db: Session = Depends(session), who: Login = Depends(host)) -> Config:
    """For the host: the app's own settings: the address it is reached at from outside (domain, https and
    path prefix, which invite links are written with), the address players join the game on, how long an
    invite link and a login last, and where players ask for help. The starting values while none were
    saved. Needs the host's login."""
    return shown(config_of(db))


@router.put("", response_model=Config, summary="Change the app's own settings",
            responses={**HOSTS, 422: {"description": "Something sent is not a value the setting can have."}, **DOWN})
def write_config(sent: AppConfig, db: Session = Depends(session), who: Login = Depends(host)) -> Config:
    """For the host: replaces the app's own settings; any left out take their starting value. The links
    the app writes from then on, the invite links already made among them, use the new address. A shorter
    login or invite time counts from when each was made, so some may run out at once. Needs the host's
    login."""
    try:
        save(db, sent)
        db.commit()
    except SQLAlchemyError as problem:
        raise HTTPException(status_code=503, detail="The database is not answering.") from problem
    return shown(sent)


@router.get("/public", response_model=PublicConfig, summary="What anyone may know of the app's settings")
def public_config(db: Session = Depends(session)) -> PublicConfig:
    """For the login and invite pages, before anyone is logged in: where players ask the host for help.
    Nothing else of the app's settings is given. Anyone may ask."""
    return PublicConfig(support_link=config_of(db).support_link)
