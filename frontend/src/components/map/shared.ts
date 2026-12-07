// What the Map page (pages/Maps.vue), its parts (this folder) and its Preview window (pages/MapPreview.vue)
// share: what the app says of waypoints (backend/app/waypoints.py), the colours and icons one is drawn
// in, which of them a player sees after what they have hidden, and what this browser keeps for a player.
import { timeOfDay } from "../../myteam";

export type Kind = "day" | "topo";
export type Scope = "personal" | "team" | "global";
export type Waypoint = {
  id: number;
  name: string;
  scope: Scope;
  team: number | null;
  made_by: string;
  colour: string;
  icon: string;
  category: number | null;
  dimension: string;
  x: number;
  z: number;
  may_edit: boolean;
  may_move: boolean;
  may_delete: boolean;
};
export type Category = { key: string; id: number | null; name: string; scope: "personal" | "team"; team: number | null; built_in: boolean; may_edit: boolean };
export type Waystone = { id: string; name: string; dimension: string; x: number; z: number; everyones: boolean };
export type Death = { id: number; player: string; dimension: string; x: number; z: number; at: string; day: number | null; time: number | null };
export type View = { hidden_waypoints: number[]; hidden_categories: string[]; hidden_waystones: string[]; deaths_players: string[] | null; deaths_stamps: boolean };
export type Marks = { waypoints: Waypoint[]; categories: Category[]; waystones: Waystone[]; deaths: Death[]; view: View; may_set_team_categories: boolean; icons: string[] };
/** What a new waypoint, or one being changed, is given. */
export type Fields = { name: string; scope: Scope; colour: string; icon: string; category: number | null };
export type Claimed = { dimension: string; x: number; z: number; loaded: boolean };
export type Claims = { known: boolean; colour: string; claimed: number; claim_limit: number; loaded: number; load_limit: number; may_manage: boolean; chunks: Claimed[] };

export const BLOCKS = 512; // blocks across a tile
export const CHUNK = 16; // blocks across a chunk
export const CHUNKS = BLOCKS / CHUNK; // chunks across a tile
export const NO_VIEW: View = { hidden_waypoints: [], hidden_categories: [], hidden_waystones: [], deaths_players: null, deaths_stamps: false };
export const NO_MARKS: Marks = { waypoints: [], categories: [], waystones: [], deaths: [], view: NO_VIEW, may_set_team_categories: false, icons: [] };

export const COLOURS: Record<string, string> = { red: "#e5484d", orange: "#f08c2e", yellow: "#e9c62b", green: "#3fb265", aqua: "#2fb9c9", blue: "#3f7fe8", purple: "#9b59d0", white: "#f4f5f7" };
const DARK = "#14161a";
/** What is drawn on a colour: dark on the light ones. */
export const ink = (hex: string) => (["#e9c62b", "#f4f5f7", "#2fb9c9", "#f08c2e", "#d0d3da"].includes(hex) ? DARK : "#ffffff");
export const WAYSTONE_COLOUR = "#9b59d0";
export const DEATH_COLOUR = "#d0d3da";

// A waypoint's icons, drawn here: each a shape on a square of 16, filled by the even-odd rule. The game is
// told an icon by its name (the heartbeat's answer), to show one of its own for it.
export const ICONS: Record<string, { label: string; path: string }> = {
  pin: { label: "Pin", path: "M8 4.2a3.8 3.8 0 1 0 0 7.6a3.8 3.8 0 0 0 0-7.6z" },
  house: { label: "House", path: "M8 2.3 1.9 8h1.9v5.6h3V10h2.4v3.6h3V8h1.9z" },
  mine: { label: "Mine", path: "M2.8 5.4C5.7 2.5 10.3 2.5 13.2 5.4l-1.2 1.2C9.8 4.6 6.2 4.6 4 6.6zM7.2 5.2h1.6v8.6H7.2z" },
  skull: { label: "Skull", path: "M8 2.4c-3 0-5.1 2-5.1 4.7 0 1.5.7 2.6 1.8 3.3v3h6.6v-3c1.1-.7 1.8-1.8 1.8-3.3 0-2.7-2.1-4.7-5.1-4.7zM5.9 6.3a1.3 1.3 0 1 0 0 2.6a1.3 1.3 0 0 0 0-2.6zM10.1 6.3a1.3 1.3 0 1 0 0 2.6a1.3 1.3 0 0 0 0-2.6z" },
  star: { label: "Star", path: "M8 1.8l1.9 4 4.3.5-3.2 3 .9 4.3L8 11.5l-3.9 2.1.9-4.3-3.2-3 4.3-.5z" },
  flag: { label: "Flag", path: "M3.6 2.3h1.6v11.4H3.6zM5.2 2.9h7.6l-2 2.7 2 2.7H5.2z" },
  portal: { label: "Portal", path: "M3.6 2.3h8.8v11.4H3.6zM5.8 4.5v7h4.4v-7z" },
  chest: { label: "Chest", path: "M2.8 4.6h10.4v2.8H2.8zM2.8 8.6h10.4v4.8H2.8zM7.1 6.8h1.8v2.8H7.1z" },
};
export const LEVELS: Record<Scope, string> = { personal: "Only me", team: "My team", global: "Everyone" };

/** One thing drawn on the map: a waypoint, a waystone, or where a player died. */
export type Point = {
  key: string;
  sort: "waypoint" | "waystone" | "death";
  name: string;
  hex: string;
  icon: string;
  shape: Scope; // a circle, a square, a diamond
  x: number;
  z: number;
  group: string; // the key of the category it is listed under: "c12", "waystones", "deaths", or "" for none
  waypoint?: Waypoint;
};

/** When a death was, as the world counts where the game said, else by the clock here. */
export function deathWhen(death: Death) {
  if (death.day !== null) return `Day ${death.day}, ${timeOfDay(death.time ?? 0)}`;
  return new Date(death.at).toLocaleString([], { dateStyle: "short", timeStyle: "short" });
}

export function showsDeath(view: View, death: Death) {
  return view.deaths_players === null || view.deaths_players.includes(death.player.toLowerCase());
}

export function hidden(view: View, mark: Waypoint) {
  return view.hidden_waypoints.includes(mark.id) || (mark.category !== null && view.hidden_categories.includes(`c${mark.category}`));
}

/** What a player sees in a dimension, after what they have hidden: the Map page draws these, and so does its Preview. */
export function pointsSeen(marks: Marks, dimension: string, team: number | null = null): Point[] {
  const view = marks.view;
  const seen: Point[] = [];
  for (const mark of marks.waypoints) {
    if (mark.dimension !== dimension || hidden(view, mark) || (team !== null && mark.scope === "team" && mark.team !== team)) continue;
    seen.push({ key: `p${mark.id}`, sort: "waypoint", name: mark.name, hex: COLOURS[mark.colour] ?? COLOURS.red, icon: mark.icon, shape: mark.scope, x: mark.x, z: mark.z, group: mark.category === null ? "" : `c${mark.category}`, waypoint: mark });
  }
  if (!view.hidden_categories.includes("waystones")) {
    for (const stone of marks.waystones) {
      if (stone.dimension !== dimension || view.hidden_waystones.includes(stone.id)) continue;
      seen.push({ key: `w${stone.id}`, sort: "waystone", name: stone.name, hex: WAYSTONE_COLOUR, icon: "portal", shape: stone.everyones ? "global" : "team", x: stone.x, z: stone.z, group: "waystones" });
    }
  }
  if (!view.hidden_categories.includes("deaths")) {
    for (const death of marks.deaths) {
      if (death.dimension !== dimension || !showsDeath(view, death)) continue;
      seen.push({ key: `d${death.id}`, sort: "death", name: view.deaths_stamps ? `${death.player} (${deathWhen(death)})` : death.player, hex: DEATH_COLOUR, icon: "skull", shape: "team", x: death.x, z: death.z, group: "deaths" });
    }
  }
  return seen;
}

// --- what this browser keeps for a player: how they left the page, not what the game follows ---

export type Kept = { grid: boolean; claims: boolean; topo: boolean; tab: string; locked: number };
const keyOf = (user: string) => `hc.map.${user.toLowerCase()}`;

export function kept(user: string): Kept {
  const fresh: Kept = { grid: false, claims: false, topo: false, tab: "waypoints", locked: 0 };
  try {
    const was = JSON.parse(localStorage.getItem(keyOf(user)) ?? "{}");
    return was && typeof was === "object" ? { ...fresh, ...was } : fresh;
  } catch {
    return fresh; // a browser that keeps nothing: the page starts as new each time
  }
}
export function keep(user: string, some: Partial<Kept>) {
  try {
    localStorage.setItem(keyOf(user), JSON.stringify({ ...kept(user), ...some }));
  } catch {
    /* ignore */
  }
}

/** What the Preview window is handed when it is opened: the map as the page showed it then. */
export type Previewed = { team: number | null; dimension: string; kind: Kind; whose: string; claims: boolean; grid: boolean };
const previewKey = (user: string) => `hc.map.preview.${user.toLowerCase()}`;
export function handPreview(user: string, state: Previewed) {
  try {
    localStorage.setItem(previewKey(user), JSON.stringify(state));
  } catch {
    /* the window then shows the whole team's day map of the overworld */
  }
}
export function previewHanded(user: string): Previewed {
  const fresh: Previewed = { team: null, dimension: "overworld", kind: "day", whose: "", claims: false, grid: false };
  try {
    const was = JSON.parse(localStorage.getItem(previewKey(user)) ?? "{}");
    return was && typeof was === "object" ? { ...fresh, ...was } : fresh;
  } catch {
    return fresh;
  }
}

/** Sends a change to the app and gives its answer, or why it was refused, in words. */
export async function send<T>(method: string, path: string, body?: unknown): Promise<{ ok: true; answer: T } | { ok: false; status: number; why: string }> {
  try {
    const response = await fetch(path, { method, headers: body === undefined ? undefined : { "Content-Type": "application/json" }, body: body === undefined ? undefined : JSON.stringify(body) });
    const answer = await response.json().catch(() => null);
    if (response.ok) return { ok: true, answer };
    return { ok: false, status: response.status, why: typeof answer?.detail === "string" ? answer.detail : "The app would not take that. Try again." };
  } catch {
    return { ok: false, status: 0, why: "The app is not answering. Try again." };
  }
}
