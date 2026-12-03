// What the app says about itself, asked for every few seconds and shared by the sidebar and the pages:
// whether the API and its database answer (GET /api/health), the pairing key and the paired world
// (GET /api/game, for anyone logged in), and whether a setup has been saved (GET /api/game/setup, which
// is the host's: nobody else is told).
import { reactive } from "vue";
import { auth } from "./auth";

export type Health = { status: string; database: string };
export type World = { id: string; name: string; paired_at: string; last_heard_at: string; online: boolean };
export type Game = { has_key: boolean; world: World | null };
export type SavedSetup = { saved: boolean; saved_at: string | null; world_name: string };

export const status = reactive<{ health: Health | null; failed: boolean; game: Game | null; setup: SavedSetup | null }>({
  health: null,
  failed: false, // the API did not answer the last time it was asked
  game: null,
  setup: null,
});

async function ask<T>(path: string): Promise<T | null> {
  try {
    const response = await fetch(path);
    return response.ok ? await response.json() : null;
  } catch {
    return null;
  }
}

export async function look() {
  const [health, game, setup] = await Promise.all([
    ask<Health>("/api/health"),
    auth.me ? ask<Game>("/api/game") : null,
    auth.me?.role === "host" ? ask<{ saved: boolean; saved_at: string | null; choices: { world_name: string } }>("/api/game/setup") : null,
  ]);
  status.health = health;
  status.failed = health === null;
  status.game = game;
  status.setup = setup && { saved: setup.saved, saved_at: setup.saved_at, world_name: setup.choices.world_name };
}

/** Starts asking; the answer is a function that stops it. */
export function watchStatus(): () => void {
  look();
  const timer = window.setInterval(look, 5000); // the game sends its heartbeat as often
  return () => window.clearInterval(timer);
}
