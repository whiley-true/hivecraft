<script setup lang="ts">
// The Preview window: a window of its own, opened from the Map page's Preview, that shows the map as the
// page showed it then (the team, the dimension, which map, whose tiles; handed over in the browser's own
// storage) with the points the player has not hidden, and along the bottom a key to them and when it was
// made. The map is drawn once, whole, at up to a pixel a block, so it stays sharp zoomed in; it is dragged
// about and zoomed like the page's. Save and Copy make a picture of it, the points and the key with it:
// the whole map, or only what is in view; Print prints the whole.
import { computed, nextTick, onMounted, onUnmounted, ref } from "vue";
import { auth } from "../auth";
import { BLOCKS, CHUNKS, ICONS, NO_MARKS, ink, pointsSeen, previewHanded, type Claims, type Kind, type Marks, type Point, type Scope } from "../components/map/shared";
import WaypointIcon from "../components/map/WaypointIcon.vue";
import { get, HEX } from "../myteam";

type Layer = { player: string; updated_at: string };
type Tile = { dimension: string; kind: Kind; x: number; z: number; layers: Layer[] };
type Entry = { key: string; label: string; icon?: string; hex: string; shape?: Scope; claim?: "claimed" | "loaded" };

const WIDEST = 8192; // pixels the drawn map is across at most
const STEP = 1.25;
const DARK = "#14161a";

const user = auth.me?.username ?? "";
const handed = previewHanded(user);

const view = ref<HTMLElement | null>(null);
const canvas = ref<HTMLCanvasElement | null>(null);
const state = ref<"loading" | "ready" | "empty" | "failed">("loading");
const drawn = ref(0); // tiles drawn so far, of
const toDraw = ref(0);
const name = ref(""); // whose map it is
const made = ref(new Date());
const marks = ref<Marks>(NO_MARKS);
const claims = ref<Claims | null>(null);
const bounds = ref({ x: 0, z: 0, wide: 0, deep: 0 }); // in tiles
const tilePixels = ref(BLOCKS); // pixels a tile is drawn at on the canvas
const scale = ref(1); // how large the canvas is shown
const offset = ref({ x: 0, y: 0 }); // where its corner is in the view
const told = ref(""); // what Save, Copy or Print did
const printed = ref(""); // the picture that is printed

const width = computed(() => bounds.value.wide * tilePixels.value);
const height = computed(() => bounds.value.deep * tilePixels.value);
const teamColour = computed(() => HEX[claims.value?.colour ?? ""] ?? "#ffffff");
const held = computed(() => (handed.claims ? (claims.value?.chunks ?? []).filter((chunk) => chunk.dimension === handed.dimension) : []));
// where a block is on the canvas
const across = (x: number) => (x / BLOCKS - bounds.value.x) * tilePixels.value;
const downward = (z: number) => (z / BLOCKS - bounds.value.z) * tilePixels.value;
const points = computed(() => pointsSeen(marks.value, handed.dimension).filter((point) => across(point.x) >= 0 && downward(point.z) >= 0 && across(point.x) < width.value && downward(point.z) < height.value));
const subtitle = computed(() => [name.value, handed.dimension.replace(/_/g, " "), handed.kind === "topo" ? "topography" : "", handed.whose ? `${handed.whose}'s tiles` : ""].filter(Boolean).join(" · "));

// the key: what is on the map, by category, then what a badge's shape says, then the claims
const entries = computed<Entry[]>(() => {
  const groups = new Map<string, Point[]>();
  for (const point of points.value) groups.set(point.group, [...(groups.get(point.group) ?? []), point]);
  const named = new Map(marks.value.categories.map((each) => [each.key, each.name]));
  const key: Entry[] = [...groups].map(([group, among]) => ({ key: `g${group}`, label: `${named.get(group) ?? "Waypoints"} (${among.length})`, icon: among[0].icon, hex: among[0].hex, shape: among[0].shape }));
  const shapes: [Scope, string][] = [["personal", "Mine"], ["team", "Team's"], ["global", "Everyone's"]];
  for (const [shape, label] of shapes) if (points.value.some((point) => point.sort === "waypoint" && point.shape === shape)) key.push({ key: `s${shape}`, label, icon: "pin", hex: "#8b93a1", shape });
  if (held.value.length) {
    key.push({ key: "claimed", label: "Claimed", hex: teamColour.value, claim: "claimed" });
    if (held.value.some((chunk) => chunk.loaded)) key.push({ key: "loaded", label: "Kept loaded", hex: teamColour.value, claim: "loaded" });
  }
  return key;
});
const stamp = computed(() => `${subtitle.value} · ${made.value.toLocaleString()}`);

function picture(address: string): Promise<HTMLImageElement | null> {
  return new Promise((done) => {
    const img = new Image();
    img.onload = () => done(img);
    img.onerror = () => done(null); // one that will not come leaves its place clear
    img.src = address;
  });
}

async function load() {
  const team = handed.team;
  let tiles: Tile[] | null = null;
  if (team !== null) {
    const answer = await get<{ name: string; tiles: Tile[] }>(`/api/game/teams/${team}/map`);
    tiles = answer?.tiles ?? null;
    name.value = answer?.name ?? "";
  } else {
    const own = await get<{ player: string; tiles: { dimension: string; kind: Kind; x: number; z: number; updated_at: string }[] }>(`/api/game/maps/${user}`);
    tiles = own && own.tiles.map((tile) => ({ ...tile, layers: [{ player: own.player, updated_at: tile.updated_at }] }));
    name.value = "My map";
  }
  const [marked, claimed] = await Promise.all([get<Marks>("/api/game/waypoints"), team !== null && handed.claims ? get<Claims>(`/api/game/teams/${team}/claims`) : null]);
  if (!tiles) {
    state.value = "failed";
    return;
  }
  marks.value = marked ?? NO_MARKS;
  claims.value = claimed;
  made.value = new Date();
  const shown = tiles
    .filter((tile) => tile.dimension === handed.dimension && tile.kind === handed.kind)
    .map((tile) => ({ ...tile, layers: handed.whose ? tile.layers.filter((layer) => layer.player === handed.whose) : tile.layers }))
    .filter((tile) => tile.layers.length);
  if (!shown.length) {
    state.value = "empty";
    return;
  }
  const xs = shown.map((tile) => tile.x);
  const zs = shown.map((tile) => tile.z);
  bounds.value = { x: Math.min(...xs), z: Math.min(...zs), wide: Math.max(...xs) - Math.min(...xs) + 1, deep: Math.max(...zs) - Math.min(...zs) + 1 };
  tilePixels.value = Math.max(16, Math.min(BLOCKS, Math.floor(WIDEST / Math.max(bounds.value.wide, bounds.value.deep))));
  toDraw.value = shown.length;
  state.value = "ready";
  await nextTick();
  const sheet = canvas.value;
  const pen = sheet?.getContext("2d");
  if (!sheet || !pen) return;
  sheet.width = width.value;
  sheet.height = height.value;
  fit();
  pen.imageSmoothingEnabled = tilePixels.value < BLOCKS;
  const from = team === null ? "/api/game/maps" : `/api/game/teams/${team}/map`;
  await Promise.all(
    shown.map(async (tile) => {
      // a tile's layers one over another, the newest on top, as the page lays them
      const layers = await Promise.all(tile.layers.map((layer) => picture(`${from}/${layer.player}/${tile.dimension}/${tile.x}/${tile.z}?kind=${tile.kind}&at=${encodeURIComponent(layer.updated_at)}`)));
      for (const img of layers) if (img) pen.drawImage(img, (tile.x - bounds.value.x) * tilePixels.value, (tile.z - bounds.value.z) * tilePixels.value, tilePixels.value, tilePixels.value);
      drawn.value++;
    }),
  );
  over(pen);
}

/** The chunk grid and the team's claims, over the tiles. */
function over(pen: CanvasRenderingContext2D) {
  const chunk = tilePixels.value / CHUNKS;
  if (handed.grid && chunk >= 4) {
    pen.fillStyle = "rgba(255, 255, 255, 0.22)";
    for (let x = 0; x < width.value; x += chunk) pen.fillRect(Math.round(x), 0, 1, height.value);
    for (let y = 0; y < height.value; y += chunk) pen.fillRect(0, Math.round(y), width.value, 1);
  }
  const line = Math.max(1, chunk / 12);
  for (const each of held.value) {
    const x = (each.x / CHUNKS - bounds.value.x) * tilePixels.value;
    const y = (each.z / CHUNKS - bounds.value.z) * tilePixels.value;
    pen.globalAlpha = each.loaded ? 0.52 : 0.32;
    pen.fillStyle = teamColour.value;
    pen.fillRect(x, y, chunk, chunk);
    pen.globalAlpha = 1;
    pen.strokeStyle = teamColour.value;
    pen.lineWidth = line;
    pen.strokeRect(x + line / 2, y + line / 2, chunk - line, chunk - line);
    if (each.loaded) {
      pen.fillStyle = "#fff";
      pen.fillRect(x + chunk * 0.3, y + chunk * 0.3, chunk * 0.4, chunk * 0.4);
    }
  }
}

// --- moving about ---

function fit() {
  const el = view.value;
  if (!el || !width.value) return;
  scale.value = Math.min(el.clientWidth / width.value, el.clientHeight / height.value);
  offset.value = { x: (el.clientWidth - width.value * scale.value) / 2, y: (el.clientHeight - height.value * scale.value) / 2 };
}
/** Shows the map at another size, keeping what is at this place of the view (its middle, unless told) where it is. */
function zoom(to: number, clientX?: number, clientY?: number) {
  const el = view.value;
  if (!el) return;
  const next = Math.min(8, Math.max(Math.min(0.05, scale.value), to));
  const frame = el.getBoundingClientRect();
  const atX = (clientX ?? frame.left + frame.width / 2) - frame.left;
  const atY = (clientY ?? frame.top + frame.height / 2) - frame.top;
  offset.value = { x: atX - ((atX - offset.value.x) / scale.value) * next, y: atY - ((atY - offset.value.y) / scale.value) * next };
  scale.value = next;
}
function wheel(event: WheelEvent) {
  zoom(scale.value * (event.deltaY < 0 ? STEP : 1 / STEP), event.clientX, event.clientY);
}
let drag: { x: number; y: number; left: number; top: number } | null = null;
const dragging = ref(false);
function press(event: PointerEvent) {
  if (event.button !== 0 || !view.value) return;
  drag = { x: event.clientX, y: event.clientY, left: offset.value.x, top: offset.value.y };
  dragging.value = true;
  view.value.setPointerCapture(event.pointerId);
}
function move(event: PointerEvent) {
  if (drag) offset.value = { x: drag.left + event.clientX - drag.x, y: drag.top + event.clientY - drag.y };
}
function release() {
  drag = null;
  dragging.value = false;
}
const spot = (point: Point) => ({ left: offset.value.x + across(point.x) * scale.value + "px", top: offset.value.y + downward(point.z) * scale.value + "px" });

// --- the picture that is saved, copied and printed ---

/** A badge as WaypointIcon draws it, on a canvas: its middle at x, y, 20 units across. */
function badge(pen: CanvasRenderingContext2D, x: number, y: number, unit: number, icon: string, hex: string, shape: Scope = "personal") {
  pen.save();
  pen.translate(x, y);
  pen.scale((unit * 20) / 24, (unit * 20) / 24);
  pen.fillStyle = hex;
  pen.strokeStyle = "#fff";
  pen.lineWidth = 1.5;
  pen.shadowColor = "rgba(0, 0, 0, 0.7)";
  pen.shadowBlur = unit;
  pen.beginPath();
  if (shape === "team") pen.roundRect(-9.5, -9.5, 19, 19, 4);
  else if (shape === "global") {
    pen.rotate(Math.PI / 4);
    pen.roundRect(-8, -8, 16, 16, 2.5);
    pen.rotate(-Math.PI / 4);
  } else pen.arc(0, 0, 10, 0, Math.PI * 2);
  pen.fill();
  pen.shadowColor = "transparent";
  pen.stroke();
  const glyph = shape === "global" ? 0.7 : 1;
  pen.scale(glyph, glyph);
  pen.translate(-8, -8);
  pen.fillStyle = ink(hex);
  pen.fill(new Path2D((ICONS[icon] ?? ICONS.pin).path), "evenodd");
  pen.restore();
}

/** The picture: the whole map, or what is in view, with its points, and the key and when it was made along the bottom. */
function compose(whole: boolean): HTMLCanvasElement | null {
  const sheet = canvas.value;
  const el = view.value;
  if (!sheet || !el) return null;
  // the part of the drawn map that is taken, and how large it comes out
  let part = { x: 0, y: 0, wide: sheet.width, deep: sheet.height };
  let wide = sheet.width;
  if (!whole) {
    const left = Math.max(0, -offset.value.x / scale.value);
    const top = Math.max(0, -offset.value.y / scale.value);
    const right = Math.min(sheet.width, (el.clientWidth - offset.value.x) / scale.value);
    const bottom = Math.min(sheet.height, (el.clientHeight - offset.value.y) / scale.value);
    if (right <= left || bottom <= top) return null;
    part = { x: left, y: top, wide: right - left, deep: bottom - top };
    wide = Math.round(Math.min(WIDEST, Math.max(part.wide, part.wide * scale.value * 2))); // twice what the screen shows, where that is more
  }
  wide = Math.max(wide, 640); // room for the key under a small map
  const grow = wide / part.wide;
  const deep = Math.round(part.deep * grow);
  const unit = Math.max(1, wide / 1400);

  // the key is laid out first: how many lines it takes says how tall the picture is
  const measure = document.createElement("canvas").getContext("2d");
  if (!measure) return null;
  const letters = `${Math.round(13 * unit)}px system-ui, "Segoe UI", sans-serif`;
  measure.font = letters;
  const pad = 14 * unit;
  const line = 28 * unit;
  const placed: { entry: Entry; x: number; y: number }[] = [];
  let x = pad;
  let y = pad;
  for (const entry of entries.value) {
    const span = 26 * unit + measure.measureText(entry.label).width + 18 * unit;
    if (x + span > wide - pad && x > pad) {
      x = pad;
      y += line;
    }
    placed.push({ entry, x, y });
    x += span;
  }
  const stampY = entries.value.length ? y + line : pad;
  const band = stampY + line - 4 * unit;

  const out = document.createElement("canvas");
  out.width = wide;
  out.height = deep + Math.round(band);
  const pen = out.getContext("2d");
  if (!pen) return null;
  pen.fillStyle = DARK;
  pen.fillRect(0, 0, out.width, out.height);
  pen.imageSmoothingEnabled = grow < 1;
  pen.drawImage(sheet, part.x, part.y, part.wide, part.deep, 0, 0, wide, deep);

  // the points: each a badge on its block with its name beside it
  pen.font = `600 ${Math.round(12 * unit)}px system-ui, "Segoe UI", sans-serif`;
  pen.textBaseline = "middle";
  pen.save();
  pen.beginPath();
  pen.rect(0, 0, wide, deep);
  pen.clip();
  for (const point of points.value) {
    const px = (across(point.x) - part.x) * grow;
    const py = (downward(point.z) - part.y) * grow;
    if (px < -20 * unit || py < -20 * unit || px > wide + 20 * unit || py > deep + 20 * unit) continue;
    const label = pen.measureText(point.name).width;
    pen.fillStyle = "rgba(15, 17, 21, 0.78)";
    pen.beginPath();
    pen.roundRect(px + 15 * unit, py - 9 * unit, label + 12 * unit, 18 * unit, 4 * unit);
    pen.fill();
    pen.fillStyle = "#fff";
    pen.fillText(point.name, px + 21 * unit, py + unit / 2);
    badge(pen, px, py, unit, point.icon, point.hex, point.shape);
  }
  pen.restore();

  // the key, and under it what the map is of and when it was made
  pen.font = letters;
  for (const { entry, x: ex, y: ey } of placed) {
    const mid = deep + ey + 10 * unit;
    if (entry.claim) {
      const side = 14 * unit;
      pen.globalAlpha = entry.claim === "loaded" ? 0.52 : 0.32;
      pen.fillStyle = entry.hex;
      pen.fillRect(ex + 3 * unit, mid - side / 2, side, side);
      pen.globalAlpha = 1;
      pen.strokeStyle = entry.hex;
      pen.lineWidth = 1.5 * unit;
      pen.strokeRect(ex + 3 * unit, mid - side / 2, side, side);
      if (entry.claim === "loaded") {
        pen.fillStyle = "#fff";
        pen.fillRect(ex + 7 * unit, mid - 3 * unit, 6 * unit, 6 * unit);
      }
    } else badge(pen, ex + 10 * unit, mid, unit, entry.icon ?? "pin", entry.hex, entry.shape);
    pen.fillStyle = "#e6e8ec";
    pen.fillText(entry.label, ex + 26 * unit, mid + unit / 2);
  }
  pen.fillStyle = "#9aa1ad";
  pen.fillText(stamp.value, pad, deep + stampY + 8 * unit);
  return out;
}

const blobOf = (picture: HTMLCanvasElement) => new Promise<Blob | null>((done) => picture.toBlob(done, "image/png"));
function say(text: string) {
  told.value = text;
  window.setTimeout(() => (told.value = told.value === text ? "" : told.value), 2500);
}
async function save(whole: boolean) {
  const picture = compose(whole);
  const blob = picture && (await blobOf(picture));
  if (!blob) return say("The picture could not be made.");
  const link = document.createElement("a");
  link.href = URL.createObjectURL(blob);
  const at = made.value;
  link.download = `hivecraft-map-${handed.dimension}-${at.getFullYear()}-${String(at.getMonth() + 1).padStart(2, "0")}-${String(at.getDate()).padStart(2, "0")}.png`;
  link.click();
  window.setTimeout(() => URL.revokeObjectURL(link.href), 10000);
  say("Saved.");
}
async function copy() {
  const picture = compose(false);
  const blob = picture && (await blobOf(picture));
  try {
    if (!blob) throw new Error();
    await navigator.clipboard.write([new ClipboardItem({ "image/png": blob })]);
    say("Copied what is in view.");
  } catch {
    say("This browser would not copy a picture. Save it instead.");
  }
}
async function print() {
  const picture = compose(true);
  const blob = picture && (await blobOf(picture));
  if (!blob) return say("The picture could not be made.");
  if (printed.value) URL.revokeObjectURL(printed.value);
  printed.value = URL.createObjectURL(blob); // printed once it has loaded
}
function printNow() {
  window.print();
}

onMounted(() => {
  document.title = "Map preview · HiveCraft";
  load();
  window.addEventListener("resize", fit);
});
onUnmounted(() => {
  window.removeEventListener("resize", fit);
  if (printed.value) URL.revokeObjectURL(printed.value);
});
</script>

<template>
  <main class="preview">
    <header class="bar">
      <div class="what">
        <strong>Map preview</strong>
        <span>{{ subtitle }}</span>
      </div>
      <span v-if="told" class="told" role="status">{{ told }}</span>
      <span v-else-if="state === 'ready' && drawn < toDraw" class="told" role="status">Drawing {{ drawn }} of {{ toDraw }} tiles…</span>
      <div v-if="state === 'ready'" class="btns">
        <div class="joined" role="group" aria-label="Zoom">
          <button type="button" class="secondary" title="Zoom out" aria-label="Zoom out" @click="zoom(scale / STEP)">−</button>
          <button type="button" class="secondary" title="The whole map in view" @click="fit">Fit</button>
          <button type="button" class="secondary" title="Zoom in" aria-label="Zoom in" @click="zoom(scale * STEP)">+</button>
        </div>
        <div class="joined" role="group" aria-label="Save or export">
          <button type="button" class="primary" :disabled="drawn < toDraw" title="A PNG picture of the whole map, at full size, with its points and the key" @click="save(true)">Save PNG</button>
          <button type="button" class="secondary" :disabled="drawn < toDraw" title="A PNG picture of only what is in view" @click="save(false)">Save view</button>
          <button type="button" class="secondary" :disabled="drawn < toDraw" title="Copies a picture of what is in view" @click="copy">Copy</button>
          <button type="button" class="secondary" :disabled="drawn < toDraw" title="Prints the whole map, with its points and the key" @click="print">Print</button>
        </div>
      </div>
    </header>

    <div v-if="state === 'ready'" ref="view" class="view" :class="{ dragging }" @wheel.prevent="wheel" @pointerdown="press" @pointermove="move" @pointerup="release" @pointercancel="release">
      <canvas ref="canvas" :class="{ sharp: scale >= 1 }" :style="{ width: width + 'px', height: height + 'px', transform: `translate(${offset.x}px, ${offset.y}px) scale(${scale})` }" />
      <div v-for="point in points" :key="point.key" class="mark" :style="spot(point)">
        <WaypointIcon :icon="point.icon" :hex="point.hex" :shape="point.shape" /><span>{{ point.name }}</span>
      </div>
    </div>
    <p v-else class="note" role="status">
      {{ state === "loading" ? "Loading the map…" : state === "empty" ? "There is no map to preview. Open Preview from the Map page once it shows one." : "The app would not give the map. Close this window and open Preview again." }}
    </p>

    <footer v-if="state === 'ready'" class="key">
      <ul>
        <li v-for="entry in entries" :key="entry.key">
          <i v-if="entry.claim" class="claim" :class="entry.claim" :style="{ '--team': entry.hex }" />
          <WaypointIcon v-else :icon="entry.icon ?? 'pin'" :hex="entry.hex" :shape="entry.shape" :size="18" />
          {{ entry.label }}
        </li>
        <li v-if="!entries.length" class="muted">No points are shown: none are set here, or all are hidden.</li>
      </ul>
      <time :datetime="made.toISOString()">{{ made.toLocaleString() }}</time>
    </footer>

    <img v-if="printed" class="printed" :src="printed" alt="The map, as it is printed" @load="printNow" />
  </main>
</template>

<style scoped>
.preview {
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--bg, var(--panel-2));
  color: var(--text);
}
.bar {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 14px;
  border-bottom: 1px solid var(--border);
  background: var(--panel);
}
.what {
  flex: 1 1 auto;
  min-width: 0;
  display: flex;
  align-items: baseline;
  gap: 10px;
  white-space: nowrap;
}
.what span {
  overflow: hidden;
  text-overflow: ellipsis;
  font-size: 12px;
  color: var(--muted);
}
.told {
  flex: 0 0 auto;
  font-size: 12px;
  color: var(--muted);
}
.btns {
  flex: 0 0 auto;
  flex-wrap: nowrap;
}
.joined {
  display: inline-flex;
}
.joined button {
  border-radius: 0;
  min-width: 34px;
  margin-left: -1px;
  white-space: nowrap;
}
.joined button:first-child {
  border-radius: 6px 0 0 6px;
  margin-left: 0;
}
.joined button:last-child {
  border-radius: 0 6px 6px 0;
}
.view {
  position: relative;
  flex: 1 1 auto;
  min-height: 0;
  overflow: hidden;
  background: #14161a;
  cursor: grab;
  touch-action: none;
}
.view.dragging {
  cursor: grabbing;
}
.view canvas {
  position: absolute;
  left: 0;
  top: 0;
  transform-origin: 0 0;
}
.view canvas.sharp {
  image-rendering: pixelated;
}
.mark {
  position: absolute;
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  font-weight: 600;
  color: #fff;
  transform: translate(-10px, -50%);
  white-space: nowrap;
  pointer-events: none;
}
.mark span {
  padding: 1px 6px;
  border-radius: 4px;
  background: rgba(15, 17, 21, 0.78);
}
.note {
  flex: 1 1 auto;
  display: grid;
  place-items: center;
  margin: 0;
  padding: 24px;
  color: var(--muted);
  text-align: center;
}
/* the key, along the bottom, and when the preview was made */
.key {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 8px 14px;
  border-top: 1px solid var(--border);
  background: var(--panel);
  font-size: 12px;
}
.key ul {
  flex: 1 1 auto;
  min-width: 0;
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  list-style: none;
  margin: 0;
  padding: 0;
}
.key li {
  display: flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
}
.key time {
  flex: 0 0 auto;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
}
.claim {
  position: relative;
  width: 14px;
  height: 14px;
  border: 1.5px solid var(--team);
  background: color-mix(in srgb, var(--team) 32%, transparent);
}
.claim.loaded {
  background: color-mix(in srgb, var(--team) 52%, transparent);
}
.claim.loaded::after {
  content: "";
  position: absolute;
  inset: 3px;
  background: #fff;
  outline: 1px solid rgba(0, 0, 0, 0.7);
}
.printed {
  display: none;
}
/* printed, the window is the picture alone */
@media print {
  .bar,
  .view,
  .key,
  .note {
    display: none;
  }
  .preview {
    height: auto;
    background: none;
  }
  .printed {
    display: block;
    max-width: 100%;
    max-height: 100vh;
    margin: 0 auto;
  }
}
</style>
