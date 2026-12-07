// What whoever is logged in has chosen for themself, kept in this browser under their own name: so two
// people who share a browser each keep their own. Their colours (theme.ts), the pages they have starred
// and the order they have put the sidebar's pages in (App.vue), and the warnings they have asked not to be
// shown again (the Settings page brings those back).
//   prefs.quiet["global-waypoint"] = true    "do not show this again", by the warning's own key
import { reactive, watch } from "vue";
import { auth } from "./auth";

export type Prefs = {
  theme: "light" | "dark";
  favourites: string[]; // the ids of the starred pages, in the order they show
  order: Record<string, string[]>; // for each section of the sidebar, the ids of its pages in their order
  quiet: Record<string, boolean>; // the warnings not to show again
};

/** The warnings a player can silence, for the Settings page: each key with what it warns of. */
export const WARNINGS: Record<string, string> = {
  "global-waypoint": "Setting a waypoint global: every player will see it",
  "map-coords": "Showing coordinates on the World Map: anyone who can see your screen sees them too",
};

function lastTheme(): Prefs["theme"] {
  try {
    return localStorage.getItem("hc.theme") === "dark" ? "dark" : "light"; // what this browser last showed
  } catch {
    return "light";
  }
}
const blank = (): Prefs => ({ theme: lastTheme(), favourites: [], order: {}, quiet: {} });

export const prefs = reactive<Prefs>(blank());

let key = ""; // "" while nobody is logged in: nothing is kept then
function read(): Partial<Prefs> {
  try {
    const kept = JSON.parse(localStorage.getItem(key) ?? "{}");
    return kept && typeof kept === "object" ? kept : {};
  } catch {
    return {};
  }
}

watch(
  () => (auth.me ? `hc.prefs.${auth.me.role}.${auth.me.username.toLowerCase()}` : ""),
  (now) => {
    key = "";
    const kept = now ? ((key = now), read()) : {};
    const fresh = blank();
    prefs.theme = kept.theme === "dark" || kept.theme === "light" ? kept.theme : fresh.theme;
    prefs.favourites = Array.isArray(kept.favourites) ? kept.favourites.filter((id) => typeof id === "string") : [];
    prefs.order = kept.order && typeof kept.order === "object" ? kept.order : {};
    prefs.quiet = kept.quiet && typeof kept.quiet === "object" ? kept.quiet : {};
  },
  { immediate: true },
);

watch(
  prefs,
  () => {
    try {
      localStorage.setItem("hc.theme", prefs.theme); // the login page keeps the colours last shown
      if (key) localStorage.setItem(key, JSON.stringify(prefs));
    } catch {
      /* a browser that keeps nothing */
    }
  },
  { deep: true },
);
