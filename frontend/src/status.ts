// What the app says about itself, asked for every few seconds and shared by the sidebar and the pages:
// whether the API and its database answer (GET /api/health), the pairing key and the paired world
// (GET /api/game, for anyone logged in), and whether a setup has been submitted (GET /api/game/setup, which
// is the host's: nobody else is told).
import { reactive } from "vue";
import { auth } from "./auth";

export type Health = { status: string; database: string };
export type World = { id: string; name: string; paired_at: string; last_heard_at: string; online: boolean; frozen: boolean; setup_current: boolean };
export type Game = { has_key: boolean; world: World | null };
// the setup a game is given: when it was submitted (null = none yet), and the world name in it; and the
// draft, where one is saved that is not what was submitted
export type SavedSetup = { submitted_at: string | null; world_name: string; draft: { world_name: string; saved_at: string } | null };

// a player's own hive, for the foot of the sidebar: its tier (0, and 1 once the team has founded its hive, of
// the six there will be) and how many of the modules there are it has fitted (GET /api/game/teams/{team}/limits)
export const TIERS = 6;
export type Hive = { tier: number; modules: number; of: number };
type Limits = { limits: { kind: string; count: number; limit: number | null }[] | null };

export const status = reactive<{ health: Health | null; failed: boolean; game: Game | null; setup: SavedSetup | null; hive: Hive | null }>({
  health: null,
  failed: false, // the API did not answer the last time it was asked
  game: null,
  setup: null,
  hive: null, // null = not a player on a team, or the game has said nothing of the team yet
});

async function lookAtHive(): Promise<Hive | null> {
  const mine = await ask<{ team: number | null }>("/api/game/teams/mine");
  if (!mine?.team || mine.team < 1) return null;
  const rows = (await ask<Limits>(`/api/game/teams/${mine.team}/limits`))?.limits;
  const modules = rows?.find((row) => row.kind === "modules");
  if (!rows || !modules) return null;
  return { tier: rows.find((row) => row.kind === "hivemind")?.count ? 1 : 0, modules: modules.count, of: modules.limit ?? 0 };
}

async function ask<T>(path: string): Promise<T | null> {
  try {
    const response = await fetch(path);
    return response.ok ? await response.json() : null;
  } catch {
    return null;
  }
}

export async function look() {
  const [health, game, setup, hive] = await Promise.all([
    ask<Health>("/api/health"),
    auth.me ? ask<Game>("/api/game") : null,
    auth.me?.role === "host" ? ask<{ submitted_at: string | null; submitted_world_name: string | null; saved: boolean; saved_at: string; submitted_is_draft: boolean; choices: { world_name: string } }>("/api/game/setup") : null,
    auth.me?.role === "player" ? lookAtHive() : null,
  ]);
  status.hive = hive;
  status.health = health;
  status.failed = health === null;
  status.game = game;
  status.setup = setup && {
    submitted_at: setup.submitted_at,
    world_name: setup.submitted_world_name ?? "",
    draft: setup.saved && !setup.submitted_is_draft ? { world_name: setup.choices.world_name, saved_at: setup.saved_at } : null,
  };
}

/** Starts asking; the answer is a function that stops it. */
export function watchStatus(): () => void {
  look();
  const timer = window.setInterval(look, 5000); // the game sends its heartbeat as often
  return () => window.clearInterval(timer);
}
