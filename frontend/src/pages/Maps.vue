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
// the list.
//
// Waypoints (backend/app/waypoints.py): a player marks a place on the map, for themself or for their team;
// they are drawn on the map and listed beside it. The host sees the picked team's and may delete them.
//
// Chunks (backend/app/claims.py): Chunk grid draws the lines between chunks, 16 blocks apart, once the map is
// zoomed in far enough to tell them apart. Claims draws the chunks the team has claimed in the game, in the
// team's colour, and marks those it keeps loaded. Both are off until switched on, and the browser remembers.
// The team's leader, and the host, can Manage claims: chunks are picked on the map (a click picks or drops
// one, a shift-click the block of them from the last one picked), then claimed, given up, kept loaded or
// no longer. Each is an order the game carries out within a few seconds and answers in a line.
//
// The page keeps itself up to date: it asks again every quarter of a minute while it is in view, and a
// tile that came in newer is drawn over the one shown once its picture has loaded, so nothing blinks.
import { computed, nextTick, onMounted, onUnmounted, reactive, ref, watch } from "vue";
import { auth } from "../auth";
import TeamPick from "../components/TeamPick.vue";
import { get, HEX, useMyTeam } from "../myteam";

type Layer = { player: string; updated_at: string };
type Kind = "day" | "topo";
type Tile = { dimension: string; kind: Kind; x: number; z: number; layers: Layer[] };
type Mapper = { player: string; tiles: number; left?: boolean };
type Claimed = { dimension: string; x: number; z: number; loaded: boolean };
type Claims = { known: boolean; colour: string; claimed: number; claim_limit: number; loaded: number; load_limit: number; may_manage: boolean; chunks: Claimed[] };
type Waypoint = { id: number; name: string; scope: "personal" | "team"; team: number | null; made_by: string; colour: string; dimension: string; x: number; z: number };

const BLOCKS = 512; // blocks across a tile
const CHUNK = 16; // blocks across a chunk
const CHUNKS = BLOCKS / CHUNK; // chunks across a tile
const GRID_FROM = 4; // pixels a chunk must be drawn at for the grid to be told apart
const MOST_PICKED = 200; // chunks one order takes
const SMALLEST = 32; // pixels a tile is drawn at, zoomed all the way out
const LARGEST = 2048; // and all the way in: four pixels a block
const STEP = 1.25;
const EVERYONE = "";
const AGAIN_EVERY = 15000; // milliseconds between askings for what is new
const COLOURS: Record<string, string> = { red: "#e5484d", orange: "#f08c2e", yellow: "#e9c62b", green: "#3fb265", aqua: "#2fb9c9", blue: "#3f7fe8", purple: "#9b59d0", white: "#f4f5f7" };

const { teams, team, number, picked, isHost, loaded, down, load: loadTeam } = useMyTeam();
const players = ref<Mapper[]>([]);
const tiles = ref<Tile[]>([]);
const marks = ref<Waypoint[]>([]);
const got = ref(false); // the map has been asked for and answered
const whose = ref(EVERYONE); // whose map is shown: the whole team's, or one player's
const dimension = ref("overworld");
const kind = ref<Kind>("day"); // which map is shown: the day map, or the topography map
const size = ref(256); // pixels a tile is drawn at
const problem = ref("");
const fetched = ref(""); // what Refresh did, in a line
const asking = ref(false); // Refresh is asking the game
const coords = ref(false); // whether coordinates are shown: never when the page loads
const pointer = ref<{ x: number; z: number } | null>(null); // the block under the pointer
const warning = ref<HTMLDialogElement | null>(null); // asked before coordinates are shown, until the player says not to be
const noMore = ref(false); // the tick in it: do not show this again
const WARNED = "hc.map.coords.warned";

function toggleCoords() {
  if (coords.value) {
    coords.value = false;
    return;
  }
  let warned = false;
  try {
    warned = localStorage.getItem(WARNED) === "1";
  } catch {
    /* a browser that keeps nothing: it is asked every time */
  }
  if (warned) coords.value = true;
  else {
    noMore.value = false;
    warning.value?.showModal();
  }
}
function showCoords() {
  if (noMore.value) {
    try {
      localStorage.setItem(WARNED, "1");
    } catch {
      /* ignore */
    }
  }
  warning.value?.close();
  coords.value = true;
}

// --- the chunk grid, and the team's claims ---

function kept(name: string) {
  try {
    return localStorage.getItem(name) === "1";
  } catch {
    return false;
  }
}
function keep(name: string, on: boolean) {
  try {
    localStorage.setItem(name, on ? "1" : "0");
  } catch {
    /* a browser that keeps nothing: it is off the next time */
  }
}
const grid = ref(kept("hc.map.grid")); // whether the lines between chunks are drawn
const claimsOn = ref(kept("hc.map.claims")); // whether the team's claimed chunks are drawn
kind.value = kept("hc.map.topo") ? "topo" : "day";
watch(grid, (on) => keep("hc.map.grid", on));
watch(claimsOn, (on) => keep("hc.map.claims", on));
const claims = ref<Claims | null>(null); // what the team has claimed; null on no team, or while not known
const managing = ref(false); // chunks are being picked, to change the team's claims
const pickedChunks = ref<string[]>([]); // the chunks picked, each "x,z"
const working = ref(false); // an order is with the game
const claimSaid = ref<{ ok: boolean; text: string } | null>(null); // how the last change went
let lastPick: { x: number; z: number } | null = null;

const chunkPixels = computed(() => size.value / CHUNKS);
const teamColour = computed(() => HEX[claims.value?.colour ?? ""] ?? "#ffffff");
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

function manage() {
  managing.value = !managing.value;
  pickedChunks.value = [];
  lastPick = null;
  claimSaid.value = null;
  if (managing.value) {
    grid.value = claimsOn.value = true;
    placing.value = false;
    draft.value = null;
  }
}
/** A click on the map while managing: picks the chunk there, or drops it; with shift, the block of chunks from the last one picked. */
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
  if (now.size > MOST_PICKED) {
    claimSaid.value = { ok: false, text: `${MOST_PICKED} chunks at most are changed at once.` };
    return;
  }
  lastPick = { x, z };
  pickedChunks.value = [...now];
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
    if (order?.status === "done") pickedChunks.value = [];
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
const leavers = computed(() => mappers.value.filter((each) => each.left).length);
const dimensions = computed(() => [...new Set(tiles.value.map((tile) => tile.dimension))]);
// whether the dimension shown has a topography map to switch to
const hasTopo = computed(() => tiles.value.some((tile) => tile.dimension === dimension.value && tile.kind === "topo"));
// the map shown: the one picked, or the day map where there is no topography yet
const showKind = computed<Kind>(() => (kind.value === "topo" && hasTopo.value ? "topo" : "day"));
function pickKind(to: Kind) {
  kind.value = to;
  keep("hc.map.topo", to === "topo");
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
const latest = computed(() => {
  const times = shown.value.flatMap((tile) => tile.layers.map((layer) => layer.updated_at)).sort();
  return times.length ? new Date(times[times.length - 1]).toLocaleString() : "";
});
const title = computed(() => (team.value ? "Team map" : isHost.value ? "Map" : "My map"));
// the waypoints of the dimension shown: a player's own and their team's; for the host, the picked team's
const waypoints = computed(() => marks.value.filter((mark) => mark.dimension === dimension.value && (!isHost.value || mark.team === number.value)));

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
  const marked = await get<{ waypoints: Waypoint[] }>("/api/game/waypoints");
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
  if (marked) marks.value = marked.waypoints;
  if (held || of === null) claims.value = held;
  if (!claims.value?.may_manage && managing.value) manage();
  got.value = true;
  if (!mappers.value.some((each) => each.player === whose.value)) whose.value = EVERYONE;
  if (!dimensions.value.includes(dimension.value)) dimension.value = dimensions.value[0] ?? "overworld";
  if (first) nextTick(middle);
}

// Refresh: has the game fetch the map of every player of the team now (it would ask one of them a minute),
// then shows what the app holds. What their games send comes in over the next quarter of a minute, and the
// page shows it as it asks again by itself.
async function refresh() {
  if (asking.value) return;
  asking.value = true;
  fetched.value = "";
  try {
    const of = number.value;
    if (of !== null) {
      try {
        const response = await fetch(`/api/game/teams/${of}/map/pull`, { method: "POST" });
        const answer = await response.json().catch(() => null);
        if (response.ok && answer?.asked) fetched.value = `Asked the game for ${answer.players.length === 1 ? "1 player's map" : `all ${answer.players.length} players' maps`}. What is new shows here within a minute.`;
        else if (response.ok && answer) fetched.value = `The game was asked for every player's map a moment ago. It can be asked again in ${answer.again_in} ${answer.again_in === 1 ? "second" : "seconds"}.`;
        else if (response.status === 409) fetched.value = "The game is not running, so no new map can be fetched. This is what the app holds.";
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

function centre(mark: Waypoint) {
  const el = view.value;
  if (!el || !sheet.value) return;
  const frame = el.getBoundingClientRect();
  const box = sheet.value.getBoundingClientRect();
  const left = box.left + (mark.x / BLOCKS - bounds.value.x) * size.value - (frame.left + el.clientWidth / 2);
  const top = box.top + (mark.z / BLOCKS - bounds.value.z) * size.value - (frame.top + el.clientHeight / 2);
  el.scrollBy({ left, top, behavior: "smooth" });
  lit.value = mark.id;
  window.setTimeout(() => (lit.value = lit.value === mark.id ? 0 : lit.value), 1600);
}
const lit = ref(0); // the waypoint just gone to: its mark is drawn larger for a moment

// dragging: the map follows the pointer; a press that does not move is a click (which places a waypoint)
let drag: { x: number; y: number; left: number; top: number; moved: boolean } | null = null;
const dragging = ref(false);
function press(event: PointerEvent) {
  if (event.button !== 0 || !view.value) return;
  drag = { x: event.clientX, y: event.clientY, left: view.value.scrollLeft, top: view.value.scrollTop, moved: false };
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
  drag.moved = dragging.value = true;
  view.value.scrollLeft = drag.left - dx;
  view.value.scrollTop = drag.top - dy;
}
function release(event: PointerEvent) {
  const was = drag;
  drag = null;
  dragging.value = false;
  if (was && !was.moved && placing.value) place(event);
  else if (was && !was.moved && managing.value) pick(event);
}

// --- waypoints ---

const placing = ref(false); // the next click on the map is where a waypoint goes
const draft = ref<{ x: number; z: number; name: string; scope: "personal" | "team"; colour: string } | null>(null);
const saving = ref(false);
const said = ref(""); // why a waypoint could not be set or deleted

function begin() {
  said.value = "";
  draft.value = null;
  placing.value = !placing.value;
  if (placing.value && managing.value) manage();
}
function place(event: PointerEvent) {
  const at = blockAt(event.clientX, event.clientY);
  if (!at.on) return;
  draft.value = { x: at.x, z: at.z, name: draft.value?.name ?? "", scope: draft.value?.scope ?? "personal", colour: draft.value?.colour ?? "red" };
  nextTick(() => document.getElementById("waypoint-name")?.focus());
}
function cancel() {
  draft.value = null;
  placing.value = false;
  said.value = "";
}
async function save() {
  if (!draft.value || saving.value) return;
  saving.value = true;
  said.value = "";
  try {
    const response = await fetch("/api/game/waypoints", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ ...draft.value, dimension: dimension.value }) });
    if (response.ok) {
      marks.value = [...marks.value, await response.json()];
      draft.value = null;
      placing.value = false;
    } else {
      const detail = (await response.json().catch(() => null))?.detail;
      said.value = typeof detail === "string" ? detail : "A waypoint needs a name, of 40 letters at most.";
    }
  } catch {
    said.value = "The app is not answering. Try again.";
  }
  saving.value = false;
}
async function unmark(mark: Waypoint) {
  if (!confirm(`Delete the waypoint "${mark.name}"${mark.scope === "team" ? " for the whole team" : ""}?`)) return;
  said.value = "";
  try {
    const response = await fetch(`/api/game/waypoints/${mark.id}`, { method: "DELETE" });
    if (response.ok || response.status === 404) marks.value = marks.value.filter((each) => each.id !== mark.id);
    else said.value = "That waypoint could not be deleted.";
  } catch {
    said.value = "The app is not answering. Try again.";
  }
}
/** Where a block is drawn on the sheet. */
function spot(at: { x: number; z: number }) {
  return { left: (at.x / BLOCKS - bounds.value.x) * size.value + "px", top: (at.z / BLOCKS - bounds.value.z) * size.value + "px" };
}

let timer = 0;
watch(picked, () => {
  got.value = false; // another team's map: it starts from its middle
  claims.value = null;
  if (managing.value) manage();
  load();
});
onMounted(() => {
  load();
  // a page nobody is looking at asks nothing; it asks at once when it is looked at again
  timer = window.setInterval(() => document.hidden || load(true), AGAIN_EVERY);
  document.addEventListener("visibilitychange", seen);
});
function seen() {
  if (!document.hidden) load(true);
}
onUnmounted(() => {
  window.clearInterval(timer);
  document.removeEventListener("visibilitychange", seen);
});
</script>

<template>
  <main class="page maps">
    <section class="card whole">
      <div class="card-head row-between">
        <div class="head">
          <h2>{{ title }}</h2>
          <TeamPick v-if="isHost || !loaded" v-model="picked" :teams="teams" :team="team" :is-host="isHost" :loaded="loaded" :down="down" />
          <strong v-else-if="team">{{ team.name }}</strong>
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
          <button
            v-if="shown.length"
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
          <div v-if="shown.length" class="zoom" role="group" aria-label="Chunks">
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
            <button v-if="claims" type="button" class="secondary" :class="{ on: claimsOn }" :aria-pressed="claimsOn" title="The chunks the team has claimed, and those it keeps loaded" @click="claimsOn = !claimsOn">Claims</button>
          </div>
          <button v-if="shown.length && !isHost" type="button" class="secondary" :class="{ on: placing }" :aria-pressed="placing" @click="begin">{{ placing ? "Cancel waypoint" : "Add waypoint" }}</button>
          <button type="button" class="secondary" :disabled="asking" title="Fetches every team member's map from the game now, where it would fetch one of them a minute" @click="refresh">Refresh</button>
          <button v-if="isHost && whose" type="button" class="secondary danger" @click="remove">Delete {{ whose }}'s map</button>
        </div>
      </div>
      <p v-if="problem" class="err" role="alert">{{ problem }}</p>
      <p v-else-if="fetched" class="hint facts-line" role="status">{{ fetched }}</p>
      <p v-if="shown.length" class="hint facts-line">
        <template v-if="players.length > 1">From {{ mappers.length }} of {{ players.length }} players{{ leavers ? `, ${leavers} of whom left the team` : "" }}. </template>
        {{ shown.length }} {{ shown.length === 1 ? "tile" : "tiles" }}. Last fetched {{ latest }}. North is at the top. Drag to move, scroll to zoom.
      </p>

      <div v-if="shown.length" class="body">
        <div class="frame">
          <div
            ref="view"
            class="view"
            :class="{ dragging, placing: placing || managing }"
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
              <div v-if="grid && chunkPixels >= GRID_FROM" class="grid" :style="{ backgroundSize: `${chunkPixels}px ${chunkPixels}px` }" />
              <svg
                v-if="(claimsOn && claims) || managing"
                class="claims"
                :viewBox="`${bounds.x * CHUNKS} ${bounds.z * CHUNKS} ${bounds.wide * CHUNKS} ${bounds.deep * CHUNKS}`"
                preserveAspectRatio="none"
                :style="{ '--team': teamColour }"
                aria-hidden="true"
              >
                <template v-if="claimsOn">
                  <rect v-for="[at, chunk] in claimed" :key="at" :x="chunk.x" :y="chunk.z" width="1" height="1" :class="{ loaded: chunk.loaded }" />
                  <template v-for="[at, chunk] in claimed" :key="`l${at}`">
                    <rect v-if="chunk.loaded" class="core" :x="chunk.x + 0.3" :y="chunk.z + 0.3" width="0.4" height="0.4" />
                  </template>
                </template>
                <rect v-for="chunk in selection" :key="`p${chunk.at}`" class="picked" :x="chunk.x" :y="chunk.z" width="1" height="1" />
              </svg>
              <button
                v-for="mark in waypoints"
                :key="mark.id"
                type="button"
                class="mark"
                :class="{ lit: lit === mark.id, team: mark.scope === 'team' }"
                :style="{ ...spot(mark), '--mark': COLOURS[mark.colour] ?? COLOURS.red }"
                :title="mark.name"
                @pointerdown.stop
                @click="centre(mark)"
              >
                <i /><span>{{ mark.name }}</span>
              </button>
              <div v-if="draft" class="mark draft" :style="{ ...spot(draft), '--mark': COLOURS[draft.colour] }"><i /><span>{{ draft.name || "New waypoint" }}</span></div>
            </div>
          </div>
          <output v-if="coords" class="readout">{{ pointer ? `X ${pointer.x}   Z ${pointer.z}` : "X —   Z —" }}</output>
          <p v-if="placing && !draft" class="readout prompt">Click the map where the waypoint goes</p>
          <p v-else-if="managing && !pickedChunks.length" class="readout prompt">Click chunks to pick them. Shift-click picks a block of them.</p>
          <p v-else-if="grid && chunkPixels < GRID_FROM" class="readout prompt">Zoom in to see the chunk grid</p>
        </div>

        <aside class="side">
          <form v-if="draft" class="new" @submit.prevent="save">
            <h3>New waypoint</h3>
            <label
              >Name
              <input id="waypoint-name" v-model="draft.name" type="text" maxlength="40" required placeholder="Iron mine" />
            </label>
            <label
              >For
              <select v-model="draft.scope">
                <option value="personal">Only me</option>
                <option v-if="team" value="team">My team: {{ team.name }}</option>
              </select>
            </label>
            <div class="swatches" role="radiogroup" aria-label="Colour">
              <button v-for="(hex, name) in COLOURS" :key="name" type="button" role="radio" :aria-checked="draft.colour === name" :title="name" :style="{ background: hex }" @click="draft.colour = name" />
            </div>
            <p v-if="coords" class="where">X {{ draft.x }} &nbsp; Z {{ draft.z }}</p>
            <p v-if="said" class="err" role="alert">{{ said }}</p>
            <div class="btns">
              <button type="submit" class="primary" :disabled="saving">Save</button>
              <button type="button" class="secondary" @click="cancel">Cancel</button>
            </div>
          </form>
          <section v-if="claims && (claimsOn || managing)" class="claimed">
            <h3>Claims</h3>
            <template v-if="claims.known">
              <dl>
                <div>
                  <dt><i class="key" :style="{ '--team': teamColour }" />Claimed</dt>
                  <dd>{{ claims.claimed }}<template v-if="claims.claim_limit"> of {{ claims.claim_limit }}</template></dd>
                </div>
                <div>
                  <dt><i class="key loaded" :style="{ '--team': teamColour }" />Kept loaded</dt>
                  <dd>{{ claims.loaded }}<template v-if="claims.load_limit"> of {{ claims.load_limit }}</template></dd>
                </div>
              </dl>
              <template v-if="claims.may_manage">
                <template v-if="managing">
                  <p class="picked-line">{{ pickedChunks.length ? `${pickedChunks.length} ${pickedChunks.length === 1 ? "chunk" : "chunks"} picked` : "No chunks picked" }}</p>
                  <div class="acts">
                    <button type="button" class="primary" :disabled="working || !can.claim.length" @click="change('claim')">Claim{{ can.claim.length ? ` ${can.claim.length}` : "" }}</button>
                    <button type="button" class="secondary danger" :disabled="working || !can.unclaim.length" @click="change('unclaim')">Give up{{ can.unclaim.length ? ` ${can.unclaim.length}` : "" }}</button>
                    <button type="button" class="secondary" :disabled="working || !can.load.length" title="A claimed chunk kept loaded runs while none of the team is near" @click="change('load')">
                      Keep loaded{{ can.load.length ? ` ${can.load.length}` : "" }}
                    </button>
                    <button type="button" class="secondary" :disabled="working || !can.unload.length" @click="change('unload')">Stop loading{{ can.unload.length ? ` ${can.unload.length}` : "" }}</button>
                  </div>
                  <p v-if="working" class="muted none" role="status">Waiting for the game…</p>
                  <p v-else-if="claimSaid" :class="claimSaid.ok ? 'muted none' : 'err'" role="status">{{ claimSaid.text }}</p>
                  <div class="acts">
                    <button type="button" class="secondary" :disabled="working || !pickedChunks.length" @click="pickedChunks = []">Clear</button>
                    <button type="button" class="secondary" :disabled="working" @click="manage">Done</button>
                  </div>
                </template>
                <button v-else type="button" class="secondary" @click="manage">Manage claims</button>
              </template>
              <p v-else class="muted none">Only the team's leader claims chunks and has them kept loaded.</p>
            </template>
            <p v-else class="muted none">The game has not said what the team has claimed yet. It does while it is running.</p>
          </section>
          <h3>Waypoints <span class="muted">{{ waypoints.length }}</span></h3>
          <p v-if="said && !draft" class="err" role="alert">{{ said }}</p>
          <ul v-if="waypoints.length" class="list">
            <li v-for="mark in waypoints" :key="mark.id">
              <button type="button" class="go" :title="`Go to ${mark.name}`" @click="centre(mark)">
                <i :style="{ background: COLOURS[mark.colour] ?? COLOURS.red }" />
                <span class="name">{{ mark.name }}</span>
                <span class="sub">{{ mark.scope === "team" ? `Team · ${mark.made_by}` : "Only me" }}<template v-if="coords"> · {{ mark.x }}, {{ mark.z }}</template></span>
              </button>
              <button type="button" class="del" :title="`Delete ${mark.name}`" :aria-label="`Delete ${mark.name}`" @click="unmark(mark)">×</button>
            </li>
          </ul>
          <p v-else class="muted none">{{ isHost ? "This team has set none." : "None yet. Add waypoint marks a place for you, or for your team." }}</p>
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
.head {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}
.head :deep(p) {
  margin: 0;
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
/* the claims, beside the map */
.claimed {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--border);
}
.claimed dl {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12px;
}
.claimed dl div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.claimed dt {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--muted);
}
.claimed dd {
  margin: 0;
  font-variant-numeric: tabular-nums;
}
.key {
  position: relative;
  flex: 0 0 auto;
  width: 14px;
  height: 14px;
  border: 1.5px solid var(--team);
  background: color-mix(in srgb, var(--team) 32%, transparent);
}
.key.loaded {
  background: color-mix(in srgb, var(--team) 52%, transparent);
}
.key.loaded::after {
  content: "";
  position: absolute;
  inset: 3px;
  background: #fff;
  outline: 1px solid rgba(0, 0, 0, 0.7);
}
.acts {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
}
.acts button,
.claimed > button {
  width: 100%;
  white-space: nowrap;
}
.picked-line {
  margin: 0;
  font-size: 12px;
}
/* a waypoint: a dot on its block with its name beside it */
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
  transform: translate(-7px, -50%);
  white-space: nowrap;
}
.mark i {
  flex: 0 0 auto;
  width: 14px;
  height: 14px;
  border-radius: 50%;
  background: var(--mark);
  border: 2px solid #fff;
  box-shadow: 0 0 0 1px rgba(0, 0, 0, 0.55), 0 1px 4px rgba(0, 0, 0, 0.5);
  transition: transform 0.15s ease;
}
.mark.team i {
  border-radius: 3px;
}
.mark span {
  padding: 1px 6px;
  border-radius: 4px;
  background: rgba(15, 17, 21, 0.78);
}
.mark.lit i {
  transform: scale(1.7);
}
.mark.draft {
  pointer-events: none;
}
.mark.draft i {
  border-style: dashed;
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
/* the waypoints, beside the map */
.side {
  flex: 0 0 240px;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
}
.side h3 {
  margin: 0;
  font-size: 11px;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.08em;
  color: var(--muted);
}
.side .none,
.side .err,
.side .where {
  margin: 0;
  font-size: 12px;
}
.side .where {
  font-family: ui-monospace, "Cascadia Mono", Consolas, monospace;
}
.new {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--border);
}
.new label {
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 12px;
  color: var(--muted);
}
.new input,
.new select {
  width: 100%;
}
.swatches {
  display: flex;
  gap: 6px;
}
.swatches button {
  flex: 1 1 0;
  height: 20px;
  padding: 0;
  border: 1px solid var(--border);
  border-radius: 4px;
  cursor: pointer;
}
.swatches button[aria-checked="true"] {
  outline: 2px solid var(--text);
  outline-offset: 1px;
}
.list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.list li {
  display: flex;
  align-items: stretch;
  border-radius: 6px;
}
.list li:hover {
  background: var(--panel);
}
.list button {
  font: inherit;
  border: 0;
  background: none;
  color: var(--text);
  cursor: pointer;
}
.list .go {
  flex: 1 1 auto;
  min-width: 0;
  display: grid;
  grid-template-columns: 12px minmax(0, 1fr);
  column-gap: 8px;
  align-items: center;
  padding: 5px 6px;
  text-align: left;
}
.list .go i {
  width: 12px;
  height: 12px;
  border-radius: 50%;
  border: 1px solid var(--border);
}
.list .name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.list .sub {
  grid-column: 2;
  font-size: 11px;
  color: var(--muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.list .del {
  flex: 0 0 auto;
  width: 28px;
  color: var(--muted);
  font-size: 16px;
  border-radius: 6px;
}
.list .del:hover {
  color: var(--danger);
}
.empty code {
  font-size: 12px;
}
.danger:hover {
  border-color: var(--danger);
  color: var(--danger);
}
/* a narrow window: the waypoints go under the map */
@media (max-width: 900px) {
  .body {
    flex-direction: column;
  }
  .side {
    flex: 0 0 auto;
    max-height: 40%;
  }
}
</style>
