// The host's worlds (backend/app/worlds.py): the active one, which every page shows and whose game alone
// runs, and those put aside. Making another world the active one, or starting a new one, puts the active
// world aside: its game freezes until it is active again. So both are always asked first, in a window of
// their own (components/WorldSwitch.vue), which this holds the question for.
import { ref } from "vue";
import { look } from "./status";

export type Aside = { id: number; name: string; paired: boolean; has_key: boolean; submitted: boolean; put_aside_at: string };
export type Worlds = { active: { name: string | null; paired: boolean; running: boolean }; aside: Aside[] };
/** What the host is being asked: to make a world put aside the active one, or to start a new one. */
export type Question = { to: Aside | null; then?: () => void };

export const worlds = ref<Worlds | null>(null);
export const question = ref<Question | null>(null);

export async function loadWorlds() {
  try {
    const response = await fetch("/api/game/worlds");
    if (response.ok) worlds.value = await response.json();
  } catch {
    /* what is shown stays */
  }
}

/** Asks whether a world put aside is to be the active one. */
export function askSwitch(to: Aside) {
  question.value = { to };
}

/** Asks whether a new world is to be started, which puts the active one aside; with nothing active there is nothing to ask. */
export async function askNew(then: () => void) {
  await loadWorlds(); // what is active now, not what was when the page was opened
  if (!worlds.value?.active.name) then();
  else question.value = { to: null, then };
}

/** Does what was asked. The answer is what went wrong, in words, or "" when it worked. */
export async function answerYes(): Promise<string> {
  const asked = question.value;
  if (!asked) return "";
  try {
    const response = asked.to
      ? await fetch("/api/game/worlds/active", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ id: asked.to.id }) })
      : await fetch("/api/game/worlds/new", { method: "POST" });
    if (!response.ok) return response.status === 404 ? "That world is no longer there." : "The app would not do it. Try again.";
    worlds.value = await response.json();
  } catch {
    return "The app is not answering. Try again.";
  }
  question.value = null;
  await look();
  asked.then?.();
  return "";
}

export async function deleteAside(aside: Aside): Promise<boolean> {
  try {
    const response = await fetch(`/api/game/worlds/${aside.id}`, { method: "DELETE" });
    if (response.ok) worlds.value = await response.json();
    return response.ok;
  } catch {
    return false;
  }
}
