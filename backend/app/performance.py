"""What a game's settings are predicted to cost the host's machine, and the settings recommended for it:
the first page of the Set up game page.

The machine is read by cli.py, which runs on it, and handed to the app when it starts (MACHINE_THREADS,
MACHINE_MEMORY_GB, GAME_MEMORY_GB): the app is in a container and cannot see the machine itself. Run
outside Docker with none of those set, the app reads the processor's threads and says the rest is not known.

Everything here is a rough sum, not a measurement, carried over from the game's own setup pages (mod 2.19,
HostChoices and SystemTest): a chunk that is running is taken to cost a fixed slice of a tick, and a chunk
in memory a fixed amount of it. Five settings have such a sum (view distance, simulation distance, hives,
active chunks per team, computer time per tick). The rest of a recommendation goes by the load asked for
alone: first guesses, named as such in the answer, until the game has been measured under load (the stress
tests in docs/v2.md, not built).
"""

import os

from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field

from .auth import Login, host
from .config import settings
from .setup import FIELDS, MAX_TEAMS, MOST_PEOPLE

router = APIRouter(prefix="/api/game/setup", tags=["game setup"])

TICK_MS = 50.0
TICK_MS_PER_CHUNK = 0.004  # a running chunk's slice of a tick
GB_PER_CHUNK = 0.00015  # 150 KB a chunk in memory
PACK_GB = 5.0  # what the pack needs before anyone has joined
LEVELS = ["Low", "Moderate", "High", "Ultra-High"]
STEPS = 18  # from the leanest settings a recommendation weighs to the fullest
# the settings a recommendation sets by the load asked for alone, Low to Ultra-High
GUESSES: dict[str, list[float]] = {
    "max_active_citizens": [100, 150, 250, 400],
    "block_scan_cooldown": [3, 2, 1, 1],
    "entity_scan_cooldown": [3, 2, 1, 1],
    "scan_free_radius": [8, 8, 12, 16],
    "scan_max_radius": [16, 24, 32, 48],
    "computers_per_team": [20, 50, 100, 150],
    "turtles_per_team": [20, 50, 100, 150],
    "geo_scanners_per_team": [2, 8, 16, 32],
    "environment_detectors_per_team": [2, 8, 16, 32],
    "geo_scans_per_minute_per_team": [30, 60, 120, 240],
    "environment_scans_per_minute_per_team": [30, 60, 120, 240],
    "chunk_loading_turtles_per_team": [2, 4, 8, 16],
}
HOSTS = {401: {"description": "Nobody is logged in."}, 403: {"description": "Whoever is logged in is not the host."}}


def level(share: float) -> int:
    """0 Low to 3 Ultra-High, from a share of what there is: of a tick, or of the game's memory."""
    return 0 if share < 0.4 else 1 if share < 0.7 else 2 if share < 1.0 else 3


class Machine(BaseModel):
    threads: int = Field(description="The processor's threads.")
    memory_gb: int | None = Field(description="The machine's memory, or null: not known.")
    game_gb: int = Field(description="The memory the game is given to run in. When it was not read, a guess: half the machine's, 16 at most, or 8.")
    game_gb_known: bool = Field(description="Whether game_gb was read from the machine (the server's memory setting, or the Prism Launcher instance's) and is not a guess.")
    read_by: str = Field(description='"menu": cli.py read the machine it runs on. "app": the app read what it could see itself, which in a container is not the host\'s machine.')


def machine_now() -> Machine:
    memory = settings.machine_memory_gb or None
    guess = min(16, max(4, memory // 2)) if memory else 8
    return Machine(threads=settings.machine_threads or os.cpu_count() or 4, memory_gb=memory,
                   game_gb=settings.game_memory_gb or guess, game_gb_known=settings.game_memory_gb > 0,
                   read_by="menu" if settings.machine_threads > 0 else "app")


def number(name: str, description: str):
    f = FIELDS[name]
    return Field(default=f.start, ge=f.low, le=f.high, description=description)


class Size(BaseModel):
    players: int = Field(ge=1, le=MOST_PEOPLE, description="Players in the game.")
    spectators: int = Field(default=0, ge=0, le=MOST_PEOPLE, description="Spectators the game has room for; 0 when there are none.")
    game_gb: int | None = Field(default=None, ge=1, le=1024, description="The memory the game is given, to weigh against; left out, the machine's own (GET /api/game/setup/machine).")


class Weighed(Size):
    view_distance: int = number("view_distance", "View distance, in chunks.")
    simulation_distance: int = number("simulation_distance", "Simulation distance, in chunks.")
    max_hives: int = number("max_hives", "Hives at most.")
    active_chunks_per_team: int = number("active_chunks_per_team", "Active chunks per team.")
    computer_ms_per_tick: int = number("computer_ms_per_tick", "Computer time per tick, in ms.")


class Impact(BaseModel):
    ticking_chunks: int = Field(description="Chunks kept running: everyone's simulation distance, and every hive's active chunks.")
    tick_percent: int = Field(description="How much of each 50 ms tick the world and the computers are predicted to use.")
    ticks_per_second: int = Field(description="The ticks a second the game is predicted to manage: 20 while a tick fits in its 50 ms.")
    memory_gb: float = Field(description="The memory the game is predicted to need.")
    game_gb: int = Field(description="The memory it was weighed against.")
    level: int = Field(description="0 Low, 1 Moderate, 2 High, 3 Ultra-High: the worse of the tick and the memory.")
    level_name: str = Field(description="The level in words.")
    settings: dict[str, int] = Field(description="What each setting that has a sum costs alone, as a level, by its id. Hives and active chunks per team share one.")


def impact_of(slots: int, view: int, simulation: int, kept: int, computer_ms: int, game_gb: int) -> Impact:
    """The cost of a full game at its worst: everyone online, spectators too, and far from the others.
    `kept` is the chunks all hives keep running with nobody near."""
    running, seen = (2 * simulation + 1) ** 2, (2 * view + 1) ** 2
    ticking = slots * running + kept
    tick_percent = round((ticking * TICK_MS_PER_CHUNK + computer_ms) / TICK_MS * 100)
    memory = PACK_GB + (slots * seen + kept) * GB_PER_CHUNK
    worst = level(max(tick_percent / 100, memory / game_gb))
    kept_level = level(max(kept * TICK_MS_PER_CHUNK / TICK_MS, kept * GB_PER_CHUNK / game_gb))
    return Impact(
        ticking_chunks=ticking, tick_percent=tick_percent,
        ticks_per_second=20 if tick_percent <= 100 else max(1, round(2000 / tick_percent)),
        memory_gb=round(memory, 1), game_gb=game_gb, level=worst, level_name=LEVELS[worst],
        settings={"view_distance": level(slots * seen * GB_PER_CHUNK / game_gb),
                  "simulation_distance": level(slots * running * TICK_MS_PER_CHUNK / TICK_MS),
                  "max_hives": kept_level, "active_chunks_per_team": kept_level,
                  "computer_ms_per_tick": level(computer_ms / TICK_MS)})


def fitted(name: str, value: float) -> float:
    """A value put inside the setting's range, on one of its steps."""
    f = FIELDS[name]
    value = min(f.high, max(f.low, f.low + round((value - f.low) / f.step) * f.step))
    return round(value, 1) if f.step < 1 else int(value)


@router.get("/machine", response_model=Machine, summary="The machine the game is hosted on", responses=HOSTS)
def machine(who: Login = Depends(host)) -> Machine:
    """For the host's Set up game page: the processor's threads, the machine's memory and the memory the
    game is given, as cli.py read them when it started the app. A reading, not a measurement of the game.
    What could not be read is said to be a guess. Needs the host's login."""
    return machine_now()


@router.post("/impact", response_model=Impact, summary="What these settings are predicted to cost the machine", responses=HOSTS)
def impact(sent: Weighed, who: Login = Depends(host)) -> Impact:
    """For the host's Set up game page: the predicted cost of a full game with these settings, as a share
    of each tick and of the game's memory, a level from Low to Ultra-High, and the level of each setting
    that has a sum of its own. Rough sums, not measurements. Nothing is saved. Needs the host's login."""
    return impact_of(sent.players + sent.spectators, sent.view_distance, sent.simulation_distance,
                     sent.max_hives * sent.active_chunks_per_team, sent.computer_ms_per_tick, sent.game_gb or machine_now().game_gb)


class Wanted(Size):
    teams: int = Field(ge=1, le=MAX_TEAMS, description="Teams in the game.")
    load: int = Field(ge=0, le=3, description="The server load aimed for, 0 Low to 3 Ultra-High: an aim, not a limit. The settings recommended are the fullest that still rate it.")


class Recommended(BaseModel):
    values: dict[str, float] = Field(description="The settings recommended, by id, each inside its range.")
    guessed: list[str] = Field(description="The ids among them that have no sum yet and go by the load asked for alone: first guesses.")
    impact: Impact = Field(description="What the recommended settings are predicted to cost.")


@router.post("/recommend", response_model=Recommended, summary="The performance settings recommended for a game of this size", responses=HOSTS)
def recommend(sent: Wanted, who: Login = Depends(host)) -> Recommended:
    """For the host's Set up game page: the performance settings recommended on this machine for so many
    teams, players and spectators, at the server load asked for. View distance, simulation distance, active
    chunks per team and computer time are raised together, step by step, and the fullest step that still
    rates the load asked for is taken (the leanest, if even that rates worse); hives are one a team. The
    rest are first guesses by the load alone, listed in "guessed". Pregeneration is not among them: it is
    done before anyone plays and costs a running game nothing. Nothing is saved. Needs the host's login."""
    slots, game_gb = sent.players + sent.spectators, sent.game_gb or machine_now().game_gb

    def at(step: int) -> dict[str, float]:
        return {"view_distance": fitted("view_distance", 6 + step),
                "simulation_distance": fitted("simulation_distance", 5 + (step * 2 + 1) // 3),  # always under the view distance
                "max_hives": sent.teams,
                "active_chunks_per_team": fitted("active_chunks_per_team", 25 * (step + 1)),
                "computer_ms_per_tick": fitted("computer_ms_per_tick", 4 + step)}

    def cost(values: dict[str, float]) -> Impact:
        return impact_of(slots, values["view_distance"], values["simulation_distance"],
                         sent.teams * values["active_chunks_per_team"], values["computer_ms_per_tick"], game_gb)

    step = STEPS
    while step > 0 and cost(at(step)).level > sent.load:
        step -= 1
    values = at(step)
    guesses = {name: fitted(name, by_load[sent.load]) for name, by_load in GUESSES.items()}
    return Recommended(values=values | guesses, guessed=list(guesses), impact=cost(values))
