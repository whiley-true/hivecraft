<script setup lang="ts">
// The map. A team has one of its own: what each of its players' JourneyMaps has brought it, as the game
// fetched it from that player's game (backend/app/maps.py), laid one over another. A tile is clear wherever
// its player has not been, so what one has seen shows through what another has not; the newest is on top.
// What a player brought stays the team's when they leave it. The page can show the whole team's or what
// one player brought. A player sees their own team's (their own alone while on no team); the
// host picks a team. A map is tiles 512 blocks square, laid out here by where they are, north at the top.
//
// A map is of two kinds, each tiles of its own in the same places: the day map (Overworld), the world as it
// looks from above, and the topography map, drawn by height. One is shown at a time; the switch between
// them is there once the app holds topography tiles, and the browser remembers which was picked.
//
// The map is dragged about and zoomed with the wheel (or the buttons), about where the pointer is. It
// shows no coordinates, as the game shows none, unless Coordinates is switched on, which it never is when
// the page loads: then the block under the pointer is named in the corner, and each waypoint's place in
// the list. Chunk grid, joined to it, draws the lines between chunks, 16 blocks apart, once the map is
// zoomed in far enough to tell them apart.
//
// Under the title: when a tile of the map last came in, about when the game fetches next (it asks a player
// of each team a minute), and Refresh, which has the game fetch every player's now. Refresh is locked for a
// minute once pressed, here (the browser remembers until when) and in the app, which refuses a team asked
// sooner (429).
//
// Beside the map is a box of tabs (the parts are in components/map):
//   Waypoints  (backend/app/waypoints.py) a player marks a place on the map, for themself, their team or
//              everyone; they are drawn on the map and listed under their categories, with the waystones
//              the team has found. Each is hidden with its eye, and changed with its pencil.
//   Claims     (backend/app/claims.py) the chunks the team has claimed in the game, drawn in the team's
//              colour, those it keeps loaded marked. The team's leader, and the host, change them: Pan /
//              Select says what the mouse does on the map, and in Select chunks are picked (a click picks
//              or drops one, a drag the block it crosses, a shift-click the block from the last one
//              picked), then claimed, given up, kept loaded or no longer. Each is an order the game
//              carries out within a few seconds and answers in a line.
//   Deaths     where the team's players died: whose are shown, and whether with when.
// What a player hides is hidden in their own JourneyMap in the game as well: the app keeps it, and tells
// the game. Preview opens a window of its own with the map as it is shown here, to look over and save
// (pages/MapPreview.vue).
//
// The page keeps itself up to date: it asks again every quarter of a minute while it is in view, and a
// tile that came in newer is drawn over the one shown once its picture has loaded, so nothing blinks.
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from "vue";
import { auth } from "../auth";
import ClaimsTab from "../components/map/ClaimsTab.vue";
import DeathsTab from "../components/map/DeathsTab.vue";
import { BLOCKS, CHUNK, CHUNKS, COLOURS, NO_MARKS, handPreview, keep, kept, pointsSeen, send, type Claims, type Kind, type Marks, type Point, type View, type Waypoint } from "../components/map/shared";
import WaypointEditor from "../components/map/WaypointEditor.vue";
import WaypointIcon from "../components/map/WaypointIcon.vue";
import WaypointsTab, { type Draft } from "../components/map/WaypointsTab.vue";
import TeamPick from "../components/TeamPick.vue";
import { get, HEX, useMyTeam } from "../myteam";
import { prefs } from "../prefs";
import { status } from "../status";

type Layer = { player: string; updated_at: string };
type Tile = { dimension: string; kind: Kind; x: number; z: number; layers: Layer[] };
type Mapper = { player: string; tiles: number; left?: boolean };

const GRID_FROM = 4; // pixels a chunk must be drawn at for the grid to be told apart
const MOST_PICKED = 200; // chunks one order takes
const SMALLEST = 32; // pixels a tile is drawn at, zoomed all the way out
const LARGEST = 2048; // and all the way in: four pixels a block
const STEP = 1.25;
const EVERYONE = "";
const AGAIN_EVERY = 15000; // milliseconds between askings for what is new
const LOCKED_FOR = 60; // seconds Refresh is locked for once pressed
const FETCHED_EVERY = 60; // seconds between the game's own fetchings of a team's map

const user = auth.me?.username ?? "";
const mine = kept(user); // how this player left the page, in this browser

const { teams, team, number, picked, isHost, loaded, down, load: loadTeam } = useMyTeam();
const players = ref<Mapper[]>([]);
const tiles = ref<Tile[]>([]);
const marks = ref<Marks>(NO_MARKS); // the waypoints, their categories, the waystones and the deaths, and what is hidden
const got = ref(false); // the map has been asked for and answered
const whose = ref(EVERYONE); // whose map is shown: the whole team's, or one player's
const dimension = ref("overworld");
const kind = ref<Kind>(mine.topo ? "topo" : "day"); // which map is shown: the day map, or the topography map
const size = ref(256); // pixels a tile is drawn at
const problem = ref("");
const coords = ref(false); // whether coordinates are shown: never when the page loads
const pointer = ref<{ x: number; z: number } | null>(null); // the block under the pointer
const warning = ref<HTMLDialogElement | null>(null); // asked before coordinates are shown, until the player says not to be
const noMore = ref(false); // the tick in it: do not show this again
// "Don't show this again" is kept with the player's other choices (prefs.ts), so the Settings page can bring
// the warning back; a tick given before then, in this browser's own key, still counts once
const WARNED = "hc.map.coords.warned";
try {
  if (localStorage.getItem(WARNED) === "1") {
    prefs.quiet = { ...prefs.quiet, "map-coords": true };
    localStorage.removeItem(WARNED);
  }
} catch {
  /* a browser that keeps nothing */
}

function toggleCoords() {
  if (coords.value) {
    coords.value = false;
    return;
  }
  if (prefs.quiet["map-coords"]) coords.value = true;
  else {
    noMore.value = false;
    warning.value?.showModal();
  }
}
function showCoords() {
  if (noMore.value) prefs.quiet = { ...prefs.quiet, "map-coords": true };
  warning.value?.close();
  coords.value = true;
}

// --- the tabs beside the map ---

const tab = ref(mine.tab); // the tab last opened
const claims = ref<Claims | null>(null); // what the team has claimed; null on no team, or while not known
const tabs = computed(() => [{ id: "waypoints", name: "Waypoints" }, ...(claims.value ? [{ id: "claims", name: "Claims" }] : []), ...(isHost.value ? [] : [{ id: "deaths", name: "Deaths" }])]);
const open = computed(() => (tabs.value.some((each) => each.id === tab.value) ? tab.value : "waypoints"));
function openTab(id: string) {
  tab.value = id;
  keep(user, { tab: id });
}

// --- the chunk grid, and the team's claims ---

const grid = ref(mine.grid); // whether the lines between chunks are drawn
const claimsAlways = ref(mine.claims); // whether the team's claimed chunks are drawn while another tab is open
watch(grid, (on) => keep(user, { grid: on }));
watch(claimsAlways, (on) => keep(user, { claims: on }));
const selecting = ref(false); // Pan / Select: whether the mouse picks chunks while the Claims tab is open
const pickedChunks = ref<string[]>([]); // the chunks picked, each "x,z"
const band = ref<{ x: number; z: number; wide: number; deep: number } | null>(null); // the block of chunks a drag is crossing
const working = ref(false); // an order is with the game
const claimSaid = ref<{ ok: boolean; text: string } | null>(null); // how the last change went
let lastPick: { x: number; z: number } | null = null;

const chunkPixels = computed(() => size.value / CHUNKS);
const teamColour = computed(() => HEX[claims.value?.colour ?? ""] ?? "#ffffff");
const claimsShown = computed(() => !!claims.value && (open.value === "claims" || claimsAlways.value));
const picking = computed(() => open.value === "claims" && selecting.value && !!claims.value?.may_manage); // the mouse picks chunks
const gridShown = computed(() => grid.value || picking.value);
// the team's claims in the dimension shown, by "x,z"
const claimed = computed(() => new Map((claims.value?.chunks ?? []).filter((chunk) => chunk.dimension === dimension.value).map((chunk) => [`${chunk.x},${chunk.z}`, chunk])));
const selection = computed(() => pickedChunks.value.map((at) => ({ at, x: Number(at.split(",")[0]), z: Number(at.split(",")[1]), held: claimed.value.get(at) })));
// what can be done with the chunks picked: each button takes the ones it applies to
const can = computed(() => ({
  claim: selection.value.filter((chunk) => !chunk.held),
  unclaim: selection.value.filter((chunk) => chunk.held),
  load: selection.value.filter((chunk) => chunk.held && !chunk.held.loaded),
  unload: selection.value.filter((chunk) => chunk.held?.loaded),
}));
const canCount = computed(() => ({ claim: can.value.claim.length, unclaim: can.value.unclaim.length, load: can.value.load.length, unload: can.value.unload.length }));

function unpick() {
  pickedChunks.value = [];
  band.value = null;
  lastPick = null;
}
/** Takes these chunks as what is picked, unless they are more than one order takes. */
function take(now: Set<string>) {
  if (now.size > MOST_PICKED) {
    claimSaid.value = { ok: false, text: `${MOST_PICKED} chunks at most are changed at once.` };
    return false;
  }
  pickedChunks.value = [...now];
  return true;
}
/** A click on the map in Select: picks the chunk there, or drops it; with shift, the block of chunks from the last one picked. */
function pick(event: PointerEvent) {
  const at = blockAt(event.clientX, event.clientY);
  if (!at.on || working.value) return;
  const x = Math.floor(at.x / CHUNK);
  const z = Math.floor(at.z / CHUNK);
  const now = new Set(pickedChunks.value);
  claimSaid.value = null;
  if (event.shiftKey && lastPick) {
    for (let cz = Math.min(z, lastPick.z); cz <= Math.max(z, lastPick.z); cz++) for (let cx = Math.min(x, lastPick.x); cx <= Math.max(x, lastPick.x); cx++) now.add(`${cx},${cz}`);
  } else if (!now.delete(`${x},${z}`)) now.add(`${x},${z}`);
  if (take(now)) lastPick = { x, z };
}
/** A drag on the map in Select has ended: the block of chunks it crossed is picked too. */
function pickBand() {
  const block = band.value;
  band.value = null;
  if (!block || working.value) return;
  const now = new Set(pickedChunks.value);
  claimSaid.value = null;
  for (let cz = block.z; cz < block.z + block.deep; cz++) for (let cx = block.x; cx < block.x + block.wide; cx++) now.add(`${cx},${cz}`);
  take(now);
}
/** Asks the game to change the team's claims, and waits for it to say how it went. */
async function change(action: "claim" | "unclaim" | "load" | "unload") {
  const chunks = can.value[action];
  const of = number.value;
  if (!chunks.length || of === null || working.value) return;
  if (action === "unclaim" && !confirm(`Give up ${chunks.length === 1 ? "this chunk" : `these ${chunks.length} chunks`}? Anyone may then build there, and another team may claim ${chunks.length === 1 ? "it" : "them"}.`)) return;
  working.value = true;
  claimSaid.value = null;
  try {
    const response = await fetch(`/api/game/teams/${of}/claims`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ action, dimension: dimension.value, chunks: chunks.map(({ x, z }) => ({ x, z })) }),
    });
    const answer = await response.json().catch(() => null);
    if (!response.ok) {
      claimSaid.value = { ok: false, text: typeof answer?.detail === "string" ? answer.detail : "The app would not take that. Try again." };
      return;
    }
    // the game answers with its next heartbeat or the one after: asked for until it has, a minute at most
    let order: { status: string; message: string | null } | null = answer;
    for (let asked = 0; order?.status === "waiting" && asked < 50; asked++) {
      await new Promise((done) => window.setTimeout(done, 1500));
      order = (await get<{ status: string; message: string | null }>(`/api/game/teams/orders/${answer.id}`)) ?? order;
    }
    if (order?.status === "waiting") claimSaid.value = { ok: false, text: "The game has not answered yet." };
    else claimSaid.value = { ok: order?.status === "done", text: order?.message || (order?.status === "done" ? "Done." : "The game refused.") };
    if (order?.status === "done") unpick();
    await load(true);
  } catch {
    claimSaid.value = { ok: false, text: "The app is not answering. Try again." };
  } finally {
    working.value = false;
  }
}

const view = ref<HTMLElement | null>(null);
const sheet = ref<HTMLElement | null>(null); // the map itself, inside the view: in its middle while it is the smaller

const mappers = computed(() => players.value.filter((each) => each.tiles > 0));
const dimensions = computed(() => [...new Set(tiles.value.map((tile) => tile.dimension))]);
// whether the dimension shown has a topography map to switch to
const hasTopo = computed(() => tiles.value.some((tile) => tile.dimension === dimension.value && tile.kind === "topo"));
// the map shown: the one picked, or the day map where there is no topography yet
const showKind = computed<Kind>(() => (kind.value === "topo" && hasTopo.value ? "topo" : "day"));
function pickKind(to: Kind) {
  kind.value = to;
  keep(user, { topo: to === "topo" });
}
// how many tiles of the map shown each player brought
const brought = computed(() => {
  const counts = new Map<string, number>();
  for (const tile of tiles.value) {
    if (tile.dimension !== dimension.value || tile.kind !== showKind.value) continue;
    for (const layer of tile.layers) counts.set(layer.player, (counts.get(layer.player) ?? 0) + 1);
  }
  return counts;
});
// the tiles of the dimension and the kind shown, each with the layers of whoever is shown
const shown = computed(() =>
  tiles.value
    .filter((tile) => tile.dimension === dimension.value && tile.kind === showKind.value)
    .map((tile) => ({ ...tile, layers: whose.value === EVERYONE ? tile.layers : tile.layers.filter((layer) => layer.player === whose.value) }))
    .filter((tile) => tile.layers.length),
);
// the corner the tiles are laid out from, and how far they reach
const bounds = computed(() => {
  const xs = shown.value.map((tile) => tile.x);
  const zs = shown.value.map((tile) => tile.z);
  if (!xs.length) return { x: 0, z: 0, wide: 0, deep: 0 };
  return { x: Math.min(...xs), z: Math.min(...zs), wide: Math.max(...xs) - Math.min(...xs) + 1, deep: Math.max(...zs) - Math.min(...zs) + 1 };
});
const title = computed(() => (team.value ? "Team map" : isHost.value ? "Map" : "My map"));
// what is drawn on the map: the waypoints, waystones and deaths of the dimension shown that are not hidden and lie on it
const points = computed(() =>
  pointsSeen(marks.value, dimension.value, isHost.value ? number.value : null).filter((point) => {
    const x = point.x / BLOCKS - bounds.value.x;
    const z = point.z / BLOCKS - bounds.value.z;
    return x >= 0 && z >= 0 && x < bounds.value.wide && z < bounds.value.deep;
  }),
);
// the team's players, for the Deaths tab
const names = computed(() => players.value.filter((each) => !each.left).map((each) => each.player));

let choosing = 0; // changes to what is hidden that the app has not answered yet

/** @param quiet asked by the page itself: a miss says nothing, and what is shown stays */
async function load(quiet = false) {
  if (!quiet) problem.value = "";
  await loadTeam();
  const of = number.value;
  let answer: { players: Mapper[]; tiles: Tile[] } | null = null;
  if (of !== null) answer = await get(`/api/game/teams/${of}/map`);
  else if (!isHost.value && auth.me) {
    // on no team: a player's own map, alone
    const own = await get<{ player: string; tiles: { dimension: string; kind: Kind; x: number; z: number; updated_at: string }[] }>(`/api/game/maps/${auth.me.username}`);
    answer = own && { players: [{ player: own.player, tiles: own.tiles.length }], tiles: own.tiles.map((tile) => ({ ...tile, layers: [{ player: own.player, updated_at: tile.updated_at }] })) };
  } else answer = { players: [], tiles: [] };
  const before = choosing;
  const marked = await get<Marks>("/api/game/waypoints");
  const held = of === null ? null : await get<Claims>(`/api/game/teams/${of}/claims`);
  if (of !== number.value) return; // another team was picked meanwhile
  if (!answer) {
    if (!quiet) problem.value = "The app would not give the map. Try again.";
    return;
  }
  problem.value = "";
  const first = !got.value;
  players.value = answer.players;
  tiles.value = answer.tiles;
  // what was hidden while this was asked for stays as the player left it
  if (marked) marks.value = before === choosing ? marked : { ...marked, view: marks.value.view };
  if (held || of === null) claims.value = held;
  if (!claims.value?.may_manage) selecting.value = false;
  got.value = true;
  if (!mappers.value.some((each) => each.player === whose.value)) whose.value = EVERYONE;
  if (!dimensions.value.includes(dimension.value)) dimension.value = dimensions.value[0] ?? "overworld";
  if (first) nextTick(middle);
}

// --- when the map was fetched, and Refresh ---

// Refresh: has the game fetch the map of every player of the team now (it would ask one of them a minute),
// then shows what the app holds. What their games send comes in over the next quarter of a minute, and the
// page shows it as it asks again by itself. It is locked for a minute once pressed, here and in the app.
const clock = ref(Date.now()); // the time, for what counts down
const lockedUntil = ref(mine.locked);
const asking = ref(false); // Refresh is asking the game
const lockLeft = computed(() => Math.max(0, Math.ceil((lockedUntil.value - clock.value) / 1000)));
const latest = computed(() => {
  const times = tiles.value.flatMap((tile) => tile.layers.map((layer) => layer.updated_at)).sort();
  return times.length ? new Date(times[times.length - 1]) : null;
});
// The game asks a player of each team for their changed tiles once a minute while it runs, and the app is
// not told when: counted from when a tile last came in, so it is about right, not to the second.
const nextFetch = computed(() => {
  if (status.game && !status.game.world?.online) return "when the game is running";
  if (!latest.value) return "within a minute";
  const since = Math.max(0, Math.floor((clock.value - latest.value.getTime()) / 1000));
  return `in about ${FETCHED_EVERY - (since % FETCHED_EVERY)}s`;
});
function lock(seconds: number) {
  lockedUntil.value = Date.now() + seconds * 1000;
  keep(user, { locked: lockedUntil.value });
}
async function refresh() {
  if (asking.value || lockLeft.value) return;
  asking.value = true;
  lock(LOCKED_FOR);
  try {
    const of = number.value;
    if (of !== null) {
      try {
        const response = await fetch(`/api/game/teams/${of}/map/pull`, { method: "POST" });
        // asked for less than a minute ago, by anyone on the team: the app says how long is left
        if (response.status === 429) lock(Number(response.headers.get("Retry-After")) || LOCKED_FOR);
      } catch {
        /* the app did not answer: load says so */
      }
    }
    await load();
  } finally {
    asking.value = false;
  }
}

async function remove() {
  if (!confirm(`Delete ${whose.value}'s map from this app, and what they brought to any team's? Their own map, in their game, is not touched; only what changes from now on is sent again.`)) return;
  try {
    await fetch(`/api/game/maps/${whose.value}`, { method: "DELETE" });
  } catch {
    problem.value = "The app is not answering. Try again.";
  }
  await load();
}

function address(tile: Tile, layer: Layer) {
  // the time it came in is part of the address, so a newer picture is fetched and an old one is not
  const from = number.value === null ? `/api/game/maps/${layer.player}` : `/api/game/teams/${number.value}/map/${layer.player}`;
  return `${from}/${tile.dimension}/${tile.x}/${tile.z}?kind=${tile.kind}&at=${encodeURIComponent(layer.updated_at)}`;
}

// the picture each layer shows. A layer seen for the first time shows its picture at once; one that came
// in newer goes on showing the old picture until the new one has loaded, and is then swapped.
const showing = reactive(new Map<string, string>());
const loading = new Set<string>();
const key = (tile: Tile, layer: Layer) => `${number.value}/${layer.player}/${tile.dimension}/${tile.kind}/${tile.x}/${tile.z}`;
function picture(tile: Tile, layer: Layer) {
  return showing.get(key(tile, layer)) ?? address(tile, layer);
}
watch(tiles, (now) => {
  for (const tile of now) {
    for (const layer of tile.layers) {
      const of = key(tile, layer);
      const wanted = address(tile, layer);
      const shownNow = showing.get(of);
      if (shownNow === undefined) showing.set(of, wanted);
      else if (shownNow !== wanted && !loading.has(wanted)) {
        loading.add(wanted);
        const next = new Image();
        next.onload = next.onerror = () => {
          loading.delete(wanted);
          showing.set(of, wanted); // one that would not load is shown as any other that did not (again)
        };
        next.src = wanted;
      }
    }
  }
});

/** A picture that did not come is asked for once more: a busy app may miss one of many asked for together. */
function again(event: Event) {
  const img = event.target as HTMLImageElement;
  if (img.dataset.again) return;
  img.dataset.again = "1";
  img.src = img.src + "&again=1";
}

// --- moving about the map ---

/** The block at a place in the window, as the map is drawn now. */
function blockAt(clientX: number, clientY: number) {
  const box = sheet.value!.getBoundingClientRect();
  const across = (clientX - box.left) / size.value;
  const downward = (clientY - box.top) / size.value;
  return { x: Math.floor((bounds.value.x + across) * BLOCKS), z: Math.floor((bounds.value.z + downward) * BLOCKS), on: across >= 0 && downward >= 0 && across < bounds.value.wide && downward < bounds.value.deep };
}

/** Draws the map at another size, keeping what is at this place of the view (its middle, unless told) where it is. */
async function zoom(to: number, clientX?: number, clientY?: number) {
  const el = view.value;
  const next = Math.min(LARGEST, Math.max(SMALLEST, to));
  if (!el || !sheet.value || next === size.value) return;
  const frame = el.getBoundingClientRect();
  const atX = clientX ?? frame.left + el.clientWidth / 2;
  const atY = clientY ?? frame.top + el.clientHeight / 2;
  const before = sheet.value.getBoundingClientRect();
  const across = (atX - before.left) / size.value;
  const downward = (atY - before.top) / size.value;
  size.value = next;
  await nextTick();
  const after = sheet.value.getBoundingClientRect();
  el.scrollLeft += after.left + across * next - atX;
  el.scrollTop += after.top + downward * next - atY;
}

function wheel(event: WheelEvent) {
  zoom(size.value * (event.deltaY < 0 ? STEP : 1 / STEP), event.clientX, event.clientY);
}

/** The whole map in view. */
async function fit() {
  const el = view.value;
  if (!el || !bounds.value.wide) return;
  size.value = Math.min(LARGEST, Math.max(SMALLEST, Math.floor(Math.min(el.clientWidth / bounds.value.wide, el.clientHeight / bounds.value.deep))));
  await nextTick();
  middle();
}

function middle() {
  const el = view.value;
  if (!el) return;
  el.scrollLeft = (el.scrollWidth - el.clientWidth) / 2;
  el.scrollTop = (el.scrollHeight - el.clientHeight) / 2;
}

const lit = ref(""); // the point just gone to: its mark is drawn larger for a moment
function centre(point: Point) {
  const el = view.value;
  if (!el || !sheet.value) return;
  const frame = el.getBoundingClientRect();
  const box = sheet.value.getBoundingClientRect();
  const left = box.left + (point.x / BLOCKS - bounds.value.x) * size.value - (frame.left + el.clientWidth / 2);
  const top = box.top + (point.z / BLOCKS - bounds.value.z) * size.value - (frame.top + el.clientHeight / 2);
  el.scrollBy({ left, top, behavior: "smooth" });
  lit.value = point.key;
  window.setTimeout(() => (lit.value = lit.value === point.key ? "" : lit.value), 1600);
}

// The mouse on the map. A press that does not move is a click: it places a waypoint that is being added,
// or, in the Claims tab's Select, picks a chunk. A drag moves the map, but in Select, where it picks the
// block of chunks it crosses.
let drag: { x: number; y: number; left: number; top: number; moved: boolean; from: { x: number; z: number } | null } | null = null;
const dragging = ref(false);
function chunkAt(event: PointerEvent) {
  const at = blockAt(event.clientX, event.clientY);
  return at.on ? { x: Math.floor(at.x / CHUNK), z: Math.floor(at.z / CHUNK) } : null;
}
function press(event: PointerEvent) {
  if (event.button !== 0 || !view.value) return;
  drag = { x: event.clientX, y: event.clientY, left: view.value.scrollLeft, top: view.value.scrollTop, moved: false, from: picking.value && !event.shiftKey ? chunkAt(event) : null };
  view.value.setPointerCapture(event.pointerId);
}
function move(event: PointerEvent) {
  if (view.value && shown.value.length) {
    const at = blockAt(event.clientX, event.clientY);
    pointer.value = at.on ? at : null;
  }
  if (!drag || !view.value) return;
  const dx = event.clientX - drag.x;
  const dy = event.clientY - drag.y;
  if (!drag.moved && Math.abs(dx) + Math.abs(dy) < 5) return;
  drag.moved = true;
  if (picking.value) {
    const to = chunkAt(event);
    if (drag.from && to) band.value = { x: Math.min(drag.from.x, to.x), z: Math.min(drag.from.z, to.z), wide: Math.abs(drag.from.x - to.x) + 1, deep: Math.abs(drag.from.z - to.z) + 1 };
    return;
  }
  dragging.value = true;
  view.value.scrollLeft = drag.left - dx;
  view.value.scrollTop = drag.top - dy;
}
function release(event: PointerEvent) {
  const was = drag;
  drag = null;
  dragging.value = false;
  if (!was) return;
  if (was.moved) pickBand();
  else if (placing.value) place(event);
  else if (picking.value) pick(event);
}

// --- waypoints ---

const placing = ref(false); // the next click on the map is where a waypoint goes
const draft = ref<Draft | null>(null);
const editing = ref<Waypoint | null>(null); // the waypoint whose pencil was pressed
const said = ref(""); // why what is hidden could not be changed

function begin() {
  draft.value = null;
  placing.value = !placing.value;
}
function place(event: PointerEvent) {
  const at = blockAt(event.clientX, event.clientY);
  if (!at.on) return;
  draft.value = { name: "", scope: "personal", colour: "red", icon: "pin", category: null, ...draft.value, x: at.x, z: at.z };
  nextTick(() => document.getElementById("waypoint-name")?.focus());
}
function cancel() {
  draft.value = null;
  placing.value = false;
}
function added(mark: Waypoint) {
  marks.value = { ...marks.value, waypoints: [...marks.value.waypoints, mark] };
  cancel();
}
function saved(mark: Waypoint) {
  marks.value = { ...marks.value, waypoints: marks.value.waypoints.map((each) => (each.id === mark.id ? mark : each)) };
  editing.value = null;
}
function deleted(id: number) {
  marks.value = { ...marks.value, waypoints: marks.value.waypoints.filter((each) => each.id !== id) };
  editing.value = null;
}
/** What the player sees is changed: shown so at once, and kept by the app, which tells the game. */
async function choose(next: View) {
  marks.value = { ...marks.value, view: next };
  said.value = "";
  choosing++;
  const sent = await send<View>("PUT", "/api/game/waypoints/view", next);
  if (!sent.ok) {
    said.value = sent.why;
    await load(true);
  }
}
/** Where a block is drawn on the sheet. */
function spot(at: { x: number; z: number }) {
  return { left: (at.x / BLOCKS - bounds.value.x) * size.value + "px", top: (at.z / BLOCKS - bounds.value.z) * size.value + "px" };
}

/** Opens the Preview window on the map as it is shown here. */
function preview() {
  handPreview(user, { team: number.value, dimension: dimension.value, kind: showKind.value, whose: whose.value, claims: claimsShown.value, grid: grid.value });
  window.open("/map-preview", "hc-map-preview", "popup,width=1280,height=860")?.focus();
}

// the tab that is open says what the mouse does: one left takes its picking, or its placing, with it
watch(open, (now) => {
  if (now !== "claims") unpick();
  if (now !== "waypoints") cancel();
  claimSaid.value = null;
});

let timer = 0;
let ticker = 0;
watch(picked, () => {
  got.value = false; // another team's map: it starts from its middle
  claims.value = null;
  unpick();
  load();
});
onMounted(() => {
  load();
  // a page nobody is looking at asks nothing; it asks at once when it is looked at again
  timer = window.setInterval(() => document.hidden || load(true), AGAIN_EVERY);
  ticker = window.setInterval(() => (clock.value = Date.now()), 1000);
  document.addEventListener("visibilitychange", seen);
});
function seen() {
  if (!document.hidden) load(true);
}
onUnmounted(() => {
  window.clearInterval(timer);
  window.clearInterval(ticker);
  document.removeEventListener("visibilitychange", seen);
});
</script>

<template>
  <main class="page maps">
    <section class="card whole">
      <div class="card-head row-between">
        <div class="head">
          <div class="title">
            <h2>{{ title }}</h2>
            <TeamPick v-if="isHost || !loaded" v-model="picked" :teams="teams" :team="team" :is-host="isHost" :loaded="loaded" :down="down" />
            <strong v-else-if="team">{{ team.name }}</strong>
          </div>
          <div class="fetch">
            <button
              type="button"
              class="secondary"
              :disabled="asking || lockLeft > 0"
              :aria-label="lockLeft ? `Refresh, locked for ${lockLeft} more seconds` : 'Refresh'"
              :title="lockLeft ? `Refresh can be pressed again in ${lockLeft}s` : 'Fetches every team member\'s map from the game now, where it would fetch one of them a minute. Then locked for a minute.'"
              @click="refresh"
            >
              <span v-if="lockLeft">{{ lockLeft }}s</span>
              <svg v-else viewBox="0 0 24 24" aria-hidden="true"><path d="M20 12a8 8 0 1 1-2.3-5.6" /><path d="M20 4v5h-5" /></svg>
            </button>
            <p>Last Fetched: <span>{{ latest ? latest.toLocaleString() : "not yet" }}</span></p>
            <p title="The game fetches a player of each team a minute while it runs: this is about when.">Next Fetch: <span>{{ nextFetch }}</span></p>
          </div>
        </div>
        <div class="btns">
          <label v-if="mappers.length > 1"
            >Show
            <select v-model="whose">
              <option :value="EVERYONE">The whole team</option>
              <option v-for="each in mappers" :key="each.player" :value="each.player">{{ each.player }} ({{ brought.get(each.player) ?? 0 }}){{ each.left ? ", left the team" : "" }}</option>
            </select>
          </label>
          <label v-if="dimensions.length > 1"
            >Dimension
            <select v-model="dimension">
              <option v-for="each in dimensions" :key="each" :value="each">{{ each.replace(/_/g, " ") }}</option>
            </select>
          </label>
          <div v-if="hasTopo" class="zoom" role="group" aria-label="Which map">
            <button type="button" class="secondary" :class="{ on: showKind === 'day' }" :aria-pressed="showKind === 'day'" title="The world as it looks from above" @click="pickKind('day')">Overworld</button>
            <button type="button" class="secondary" :class="{ on: showKind === 'topo' }" :aria-pressed="showKind === 'topo'" title="The same places drawn by height, with contour lines" @click="pickKind('topo')">Topography</button>
          </div>
          <div v-if="shown.length" class="zoom" role="group" aria-label="Zoom">
            <button type="button" class="secondary" title="Zoom out" aria-label="Zoom out" :disabled="size <= SMALLEST" @click="zoom(size / STEP)">−</button>
            <button type="button" class="secondary" title="The whole map in view" @click="fit">Fit</button>
            <button type="button" class="secondary" title="Zoom in" aria-label="Zoom in" :disabled="size >= LARGEST" @click="zoom(size * STEP)">+</button>
          </div>
          <div v-if="shown.length" class="zoom" role="group" aria-label="What is drawn over the map">
            <button
              type="button"
              class="secondary eye"
              :class="{ on: coords }"
              :aria-pressed="coords"
              :title="coords ? 'Hide coordinates' : 'Show the block under the pointer and each waypoint\'s place. Hidden whenever the page loads.'"
              @click="toggleCoords"
            >
              <svg viewBox="0 0 24 24" aria-hidden="true">
                <path d="M1.5 12S5.5 4.5 12 4.5 22.5 12 22.5 12 18.5 19.5 12 19.5 1.5 12 1.5 12Z" />
                <circle cx="12" cy="12" r="3.2" />
                <path v-if="!coords" class="strike" d="M4 3.5l16 17" />
              </svg>
              Coordinates
            </button>
            <button
              type="button"
              class="secondary"
              :class="{ on: grid }"
              :aria-pressed="grid"
              :title="grid && chunkPixels < GRID_FROM ? 'Zoom in to tell the chunks apart: the lines are drawn from there' : 'The lines between chunks, 16 blocks apart'"
              @click="grid = !grid"
            >
              Chunk grid
            </button>
          </div>
          <button v-if="shown.length" type="button" class="secondary" title="Opens the map as it is shown here in a window of its own, to look over and save" @click="preview">Preview</button>
          <button v-if="isHost && whose" type="button" class="secondary danger" @click="remove">Delete {{ whose }}'s map</button>
        </div>
      </div>
      <p v-if="problem" class="err facts-line" role="alert">{{ problem }}</p>

      <div v-if="shown.length" class="body">
        <div class="frame">
          <div
            ref="view"
            class="view"
            :class="{ dragging, placing: placing || picking }"
            @wheel.prevent="wheel"
            @pointerdown="press"
            @pointermove="move"
            @pointerup="release"
            @pointercancel="release"
            @pointerleave="pointer = null"
          >
            <div ref="sheet" class="sheet" :style="{ width: bounds.wide * size + 'px', height: bounds.deep * size + 'px' }">
              <template v-for="tile in shown" :key="`${tile.kind}/${tile.x},${tile.z}`">
                <img
                  v-for="layer in tile.layers"
                  :key="layer.player"
                  :src="picture(tile, layer)"
                  :width="size"
                  :height="size"
                  :style="{ left: (tile.x - bounds.x) * size + 'px', top: (tile.z - bounds.z) * size + 'px' }"
                  :class="{ smooth: size < BLOCKS }"
                  alt=""
                  draggable="false"
                  @error="again"
                />
              </template>
              <div v-if="gridShown && chunkPixels >= GRID_FROM" class="grid" :style="{ backgroundSize: `${chunkPixels}px ${chunkPixels}px` }" />
              <svg
                v-if="claimsShown || picking"
                class="claims"
                :viewBox="`${bounds.x * CHUNKS} ${bounds.z * CHUNKS} ${bounds.wide * CHUNKS} ${bounds.deep * CHUNKS}`"
                preserveAspectRatio="none"
                :style="{ '--team': teamColour }"
                aria-hidden="true"
              >
                <template v-if="claimsShown">
                  <rect v-for="[at, chunk] in claimed" :key="at" :x="chunk.x" :y="chunk.z" width="1" height="1" :class="{ loaded: chunk.loaded }" />
                  <template v-for="[at, chunk] in claimed" :key="`l${at}`">
                    <rect v-if="chunk.loaded" class="core" :x="chunk.x + 0.3" :y="chunk.z + 0.3" width="0.4" height="0.4" />
                  </template>
                </template>
                <rect v-for="chunk in selection" :key="`p${chunk.at}`" class="picked" :x="chunk.x" :y="chunk.z" width="1" height="1" />
                <rect v-if="band" class="band" :x="band.x" :y="band.z" :width="band.wide" :height="band.deep" />
              </svg>
              <button
                v-for="point in points"
                :key="point.key"
                type="button"
                class="mark"
                :class="{ lit: lit === point.key }"
                :style="spot(point)"
                :title="point.name"
                @pointerdown.stop
                @click="centre(point)"
              >
                <WaypointIcon :icon="point.icon" :hex="point.hex" :shape="point.shape" /><span>{{ point.name }}</span>
              </button>
              <div v-if="draft" class="mark draft" :style="spot(draft)">
                <WaypointIcon :icon="draft.icon" :hex="COLOURS[draft.colour] ?? COLOURS.red" :shape="draft.scope" /><span>{{ draft.name || "New waypoint" }}</span>
              </div>
            </div>
          </div>
          <output v-if="coords" class="readout">{{ pointer ? `X ${pointer.x}   Z ${pointer.z}` : "X —   Z —" }}</output>
          <p v-if="placing && !draft" class="readout prompt">Click the map where the waypoint goes</p>
          <p v-else-if="picking && !pickedChunks.length && !band" class="readout prompt">Click or drag to pick chunks. Shift-click picks a block of them.</p>
          <p v-else-if="gridShown && chunkPixels < GRID_FROM" class="readout prompt">Zoom in to see the chunk grid</p>
        </div>

        <aside class="side">
          <nav class="tabs" role="tablist" aria-label="Beside the map">
            <button v-for="each in tabs" :key="each.id" type="button" role="tab" :aria-selected="open === each.id" :class="{ on: open === each.id }" @click="openTab(each.id)">{{ each.name }}</button>
          </nav>
          <div class="pane" role="tabpanel">
            <p v-if="said" class="err said" role="alert">{{ said }}</p>
            <ClaimsTab
              v-if="open === 'claims' && claims"
              v-model:selecting="selecting"
              v-model:always="claimsAlways"
              :claims="claims"
              :team-colour="teamColour"
              :picked="pickedChunks.length"
              :can="canCount"
              :working="working"
              :said="claimSaid"
              @change="change"
              @clear="unpick"
            />
            <DeathsTab v-else-if="open === 'deaths'" :marks="marks" :dimension="dimension" :names="names" :coords="coords" @view="choose" @go="centre" />
            <WaypointsTab
              v-else
              v-model:draft="draft"
              :marks="marks"
              :dimension="dimension"
              :coords="coords"
              :team="team"
              :is-host="isHost"
              :can-add="!isHost"
              :placing="placing"
              @begin="begin"
              @cancel="cancel"
              @added="added"
              @go="centre"
              @edit="editing = $event"
              @view="choose"
              @changed="load(true)"
              @tab="openTab"
            />
          </div>
        </aside>
      </div>
      <p v-else-if="got" class="empty">
        <template v-if="isHost && !teams.length">The game has sent no teams yet. A team's map shows here once its world is running.</template>
        <template v-else-if="isHost">
          No map yet for this team. The game fetches each player's own JourneyMap from their game while they are online, a player of each team every minute, unless the setup's
          <strong>The app fetches the map</strong> is Never. To fetch them all now, run <code>/hivecraft map pull</code> in the game.
        </template>
        <template v-else>No map yet. Each player's map is fetched from their game while they are playing, a player of each team every minute.</template>
      </p>
      <p v-else-if="!problem" class="muted">Loading…</p>
    </section>

    <WaypointEditor :mark="editing" :categories="marks.categories" :team="team?.name ?? null" @close="editing = null" @saved="saved" @deleted="deleted" />

    <dialog ref="warning" class="warn" aria-labelledby="coords-title">
      <h2 id="coords-title">Show coordinates?</h2>
      <p>The game hides coordinates. With this on, the block under your pointer and the place of every waypoint are shown on this page.</p>
      <p>If you are streaming or recording this window, everyone watching sees them too.</p>
      <label><input v-model="noMore" type="checkbox" /> Don't show this again</label>
      <div class="btns">
        <button type="button" class="primary" @click="showCoords">Show coordinates</button>
        <button type="button" class="secondary" @click="warning?.close()">Keep hidden</button>
      </div>
    </dialog>
  </main>
</template>

<style scoped>
/* the page is the map: the card fills what the window has, and the map moves inside it */
.maps {
  grid-template-rows: minmax(0, 1fr);
  height: 100%;
}
.whole {
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.card-head {
  align-items: flex-start;
}
.head {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
}
.title {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}
.title :deep(p) {
  margin: 0;
}
/* Refresh, as tall as the two lines beside it: when the map was fetched, and when it is next */
.fetch {
  display: grid;
  grid-template-columns: 36px auto;
  grid-template-rows: 18px 18px;
  column-gap: 10px;
  align-items: center;
  justify-content: start;
}
.fetch button {
  grid-row: 1 / 3;
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  padding: 0;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
}
.fetch button:disabled {
  cursor: default;
  color: var(--muted);
}
.fetch svg {
  width: 18px;
  height: 18px;
  fill: none;
  stroke: currentColor;
  stroke-width: 2;
  stroke-linecap: round;
  stroke-linejoin: round;
}
.fetch p {
  margin: 0;
  font-size: 12px;
  line-height: 18px;
  color: var(--muted);
  white-space: nowrap;
}
.fetch p span {
  color: var(--text);
  font-variant-numeric: tabular-nums;
}
.btns label {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--muted);
}
.btns .eye {
  display: inline-flex;
  align-items: center;
  gap: 7px;
}
.eye svg {
  width: 17px;
  height: 17px;
  fill: none;
  stroke: currentColor;
  stroke-width: 2;
  stroke-linecap: round;
  stroke-linejoin: round;
}
/* asked before coordinates are shown */
.warn {
  width: min(420px, calc(100vw - 32px));
  padding: 18px 20px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.35);
}
.warn::backdrop {
  background: rgba(0, 0, 0, 0.45);
}
.warn h2 {
  margin: 0 0 8px;
  font-size: 16px;
}
.warn p {
  margin: 0 0 8px;
  color: var(--muted);
}
.warn label {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 12px 0 14px;
  cursor: pointer;
}
.warn label input {
  width: auto;
  margin: 0;
}
/* buttons joined into one: the zoom, which map, and what is drawn over it */
.zoom {
  display: inline-flex;
}
.zoom button {
  border-radius: 0;
  min-width: 34px;
  margin-left: -1px;
}
.zoom button:first-child {
  border-radius: 6px 0 0 6px;
  margin-left: 0;
}
.zoom button:last-child {
  border-radius: 0 6px 6px 0;
}
.btns .on {
  position: relative; /* its own line over its neighbour's */
  border-color: var(--accent);
  color: var(--accent);
}
.facts-line {
  margin: 0 0 10px;
}
.body {
  flex: 1 1 auto;
  min-height: 0;
  display: flex;
  gap: 12px;
}
.frame {
  position: relative;
  flex: 1 1 auto;
  min-width: 0;
  min-height: 240px;
}
.view {
  position: absolute;
  inset: 0;
  overflow: auto;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
  display: grid;
  cursor: grab;
  touch-action: none;
  overscroll-behavior: contain;
}
.view.dragging {
  cursor: grabbing;
}
.view.placing {
  cursor: crosshair;
}
.sheet {
  position: relative;
  margin: auto; /* in the middle of the view while it is the smaller */
}
.sheet img {
  position: absolute;
  display: block;
  image-rendering: pixelated;
  user-select: none;
  pointer-events: none;
}
.sheet img.smooth {
  image-rendering: auto;
}
/* the lines between chunks: one along the top and the left of each */
.grid {
  position: absolute;
  inset: 0;
  pointer-events: none;
  background-image: linear-gradient(to right, rgba(255, 255, 255, 0.28) 1px, transparent 1px), linear-gradient(to bottom, rgba(255, 255, 255, 0.28) 1px, transparent 1px);
  mix-blend-mode: difference;
}
/* the team's claimed chunks, a unit a chunk: tinted in its colour, the ones kept loaded with a square at their middle */
.claims {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  pointer-events: none;
  overflow: hidden;
}
.claims rect {
  fill: color-mix(in srgb, var(--team) 32%, transparent);
  stroke: var(--team);
  stroke-width: 1.5;
  vector-effect: non-scaling-stroke;
}
.claims rect.loaded {
  fill: color-mix(in srgb, var(--team) 52%, transparent);
}
.claims rect.core {
  fill: #fff;
  stroke: rgba(0, 0, 0, 0.7);
  stroke-width: 1;
}
.claims rect.picked {
  fill: rgba(255, 255, 255, 0.22);
  stroke: #fff;
  stroke-width: 2;
  stroke-dasharray: 4 3;
}
/* the block of chunks a drag is crossing */
.claims rect.band {
  fill: rgba(255, 255, 255, 0.12);
  stroke: #fff;
  stroke-width: 1.5;
}
/* a waypoint: its badge on its block with its name beside it */
.mark {
  position: absolute;
  display: flex;
  align-items: center;
  gap: 5px;
  padding: 0;
  border: 0;
  background: none;
  font: inherit;
  font-size: 12px;
  font-weight: 600;
  color: #fff;
  cursor: pointer;
  transform: translate(-10px, -50%);
  white-space: nowrap;
}
.mark :deep(.pip) {
  transition: transform 0.15s ease;
}
.mark span {
  padding: 1px 6px;
  border-radius: 4px;
  background: rgba(15, 17, 21, 0.78);
}
.mark.lit :deep(.pip) {
  transform: scale(1.6);
}
.mark.draft {
  pointer-events: none;
  opacity: 0.85;
}
.readout {
  position: absolute;
  left: 10px;
  bottom: 24px;
  margin: 0;
  padding: 4px 10px;
  border-radius: 6px;
  background: rgba(15, 17, 21, 0.82);
  color: #fff;
  font-family: ui-monospace, "Cascadia Mono", Consolas, monospace;
  font-size: 13px;
  white-space: pre;
  pointer-events: none;
}
.readout.prompt {
  left: 50%;
  bottom: auto;
  top: 10px;
  transform: translateX(-50%);
  font-family: inherit;
}
/* the box beside the map: its tabs, three across, and the one that is open under them */
.side {
  flex: 0 0 290px;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
  overflow: hidden;
}
.tabs {
  flex: 0 0 auto;
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 1px;
  margin-bottom: 1px;
}
.tabs button {
  padding: 8px 4px;
  border: 0;
  outline: 1px solid var(--border); /* the line between two tabs, and under a row of them */
  background: var(--panel-2);
  font: inherit;
  font-size: 12px;
  font-weight: 600;
  color: var(--muted);
  cursor: pointer;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.tabs button:hover {
  color: var(--text);
}
.tabs button:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: -2px;
}
.tabs button.on {
  background: var(--panel);
  color: var(--accent);
  box-shadow: inset 0 -2px 0 var(--accent);
}
.pane {
  flex: 1 1 auto;
  min-height: 0;
  overflow-y: auto;
  padding: 10px;
}
.said {
  margin: 0 0 8px;
  font-size: 12px;
}
.empty code {
  font-size: 12px;
}
.danger:hover {
  border-color: var(--danger);
  color: var(--danger);
}
/* a narrow window: the tabs go under the map */
@media (max-width: 900px) {
  .body {
    flex-direction: column;
  }
  .side {
    flex: 0 0 auto;
    max-height: 45%;
  }
}
</style>
