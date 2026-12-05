// The world a player chose after logging in (pages/Worlds.vue). The app is paired with one world at a time
// (backend/app/game.py), so the choice is among what it knows, by the world's id; it is kept for this tab,
// and asked for again after the next login.
import { ref } from "vue";

const KEY = "hc.world";

function kept(): string {
  try {
    return sessionStorage.getItem(KEY) ?? "";
  } catch {
    return ""; // a browser that keeps nothing: the choice lasts until the page is loaded again
  }
}

/** The id of the world chosen, or "": none yet. */
export const chosenWorld = ref(kept());

/** Chooses a world by its id; "" forgets the choice. */
export function chooseWorld(id: string) {
  chosenWorld.value = id;
  try {
    if (id) sessionStorage.setItem(KEY, id);
    else sessionStorage.removeItem(KEY);
  } catch {
    /* ignore */
  }
}
