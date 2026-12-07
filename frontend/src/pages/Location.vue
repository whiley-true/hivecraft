<script setup lang="ts">
// The View Location window: a small window of its own, opened from the sidebar, that shows a player where
// they stand in the game and the block they look at, live. The game shows no coordinates, and a stream or
// a recording of it shows none either: this window is the player's alone, and shows nothing until clicked.
// While it shows, it asks GET /api/game/location a few times a second; that asking is what has the game
// say where the player is (backend/app/location.py), so the first answers have no place in them.
// At the top a compass, north up, with an arrow turned the way the player faces, beside the dimension and
// the biome they stand in (the game no longer writes the biome under its minimap); under it their x, y and
// z, each with what it measures. With a Nature's Compass in hand that has found its biome, a third panel shows where that is: the game
// writes "Coords in HiveCraft" where the compass wrote its x and z.
import { computed, onMounted, onUnmounted, ref } from "vue";

type Target = { x: number; y: number; z: number; block: string; name: string };
type Compass = { biome: string; x: number; z: number };
type Place = { dimension: string; x: number; y: number; z: number; facing: string; yaw?: number | null; biome?: string; target: Target | null; compass: Compass | null };

const EVERY = 100; // milliseconds between askings

const shown = ref(false);
const place = ref<Place | null>(null);
const problem = ref(""); // why nothing can be shown, in words
const asked = ref(0); // answers without a place since it was last shown
const copied = ref("");
let timer = 0;
let alive = true;

const DIMENSIONS: Record<string, string> = { "minecraft:overworld": "Overworld", "minecraft:the_nether": "Nether", "minecraft:the_end": "The End" };

const here = computed(() => (place.value ? { x: Math.floor(place.value.x), y: Math.floor(place.value.y), z: Math.floor(place.value.z) } : null));
const dimension = computed(() => (place.value ? (DIMENSIONS[place.value.dimension] ?? place.value.dimension) : ""));
const exact = computed(() => (place.value ? [place.value.x, place.value.y, place.value.z].map((n) => n.toFixed(2)).join("  ") : ""));
// "minecraft:cherry_grove" as "Cherry Grove": the game's own name for a biome is in the player's language, which the server has not
const words = (id: string) => id.replace(/^.*:/, "").split("_").filter(Boolean).map((word) => word[0].toUpperCase() + word.slice(1)).join(" ");
const biome = computed(() => words(place.value?.compass?.biome ?? "")); // the one the compass found
const standing = computed(() => words(place.value?.biome ?? "")); // the one the player stands in
// the way the player faces, in degrees clockwise from north, for the compass's arrow: the game counts from
// south (yaw 0); an older game says only north, east, south or west
const TURNS: Record<string, number> = { north: 0, east: 90, south: 180, west: 270 };
const heading = computed(() => {
  const yaw = place.value?.yaw;
  if (typeof yaw === "number") return (((yaw + 180) % 360) + 360) % 360;
  return TURNS[place.value?.facing ?? ""] ?? null;
});
const POINTS = ["N", "NE", "E", "SE", "S", "SW", "W", "NW"];
const point = computed(() => (heading.value === null ? "" : POINTS[Math.round(heading.value / 45) % 8]));
// what each number measures, under it
const AXES = [
  { key: "x", name: "X", means: "East", less: "West" },
  { key: "y", name: "Y", means: "Height", less: "" },
  { key: "z", name: "Z", means: "South", less: "North" },
] as const;
// the game takes up to five seconds to hear that the window is open; after eight, something else is the matter
const waiting = computed(() => (asked.value * EVERY > 8000 ? "The game is not saying where you are. Is it running, and are you in it?" : "Waiting for the game…"));

async function ask() {
  if (!alive || !shown.value) return;
  try {
    const response = await fetch("/api/game/location");
    if (response.ok) {
      const answer = await response.json();
      place.value = answer.place;
      asked.value = answer.place ? 0 : asked.value + 1;
      problem.value = "";
    } else {
      place.value = null;
      problem.value = response.status === 401 ? "You are logged out. Log in to the app again, then open this window from it." : response.status === 403 ? "Only a player has a place in the game." : "The app is not well. Trying again…";
    }
  } catch {
    place.value = null;
    problem.value = "The app is not answering. Trying again…";
  }
  if (alive && shown.value) timer = window.setTimeout(ask, EVERY);
}

function show() {
  shown.value = true;
  asked.value = 0;
  ask();
}

function hide() {
  shown.value = false;
  place.value = null;
  problem.value = "";
  window.clearTimeout(timer);
}

async function copy(what: string, at: { x: number; y?: number; z: number }) {
  try {
    await navigator.clipboard.writeText([at.x, at.y, at.z].filter((n) => n !== undefined).join(" "));
    copied.value = what;
    window.setTimeout(() => (copied.value = copied.value === what ? "" : copied.value), 1200);
  } catch {
    /* a browser that will not: the numbers are there to read */
  }
}

onMounted(() => (document.title = "Location · HiveCraft"));
onUnmounted(() => {
  alive = false;
  window.clearTimeout(timer);
});
</script>

<template>
  <main class="location">
    <button v-if="!shown" type="button" class="reveal" @click="show">
      <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M1.5 12S5.5 4.5 12 4.5 22.5 12 22.5 12 18.5 19.5 12 19.5 1.5 12 1.5 12Z" /><circle cx="12" cy="12" r="3.2" /></svg>
      <strong>Show my location</strong>
      <span>Hidden until you click. Only you are shown it.</span>
    </button>

    <template v-else>
      <p v-if="problem" class="note err" role="status">{{ problem }}</p>
      <p v-else-if="!place || !here" class="note" role="status">{{ waiting }}</p>
      <template v-else>
        <section class="you">
          <div class="top">
            <svg class="compass" viewBox="-50 -50 100 100" role="img" :aria-label="heading === null ? 'Compass' : `Facing ${point}, ${Math.round(heading)} degrees`">
              <circle class="rim" r="46" />
              <g class="ticks">
                <line v-for="n in 16" :key="n" :class="{ major: n % 4 === 0 }" x1="0" :y1="n % 4 === 0 ? -46 : -46" x2="0" :y2="n % 4 === 0 ? -38 : -42" :transform="`rotate(${n * 22.5})`" />
              </g>
              <text class="north" y="-25">N</text>
              <text x="29" y="4">E</text>
              <text y="33">S</text>
              <text x="-29" y="4">W</text>
              <g v-if="heading !== null" class="arrow" :style="{ transform: `rotate(${heading}deg)` }">
                <path d="M0 -30 L10 12 L0 5 L-10 12 Z" />
              </g>
              <circle class="hub" r="2.5" />
            </svg>
            <dl class="where">
              <div>
                <dt>Dimension</dt>
                <dd>{{ dimension }}</dd>
              </div>
              <div>
                <dt>Biome</dt>
                <dd :title="place.biome">{{ standing || "–" }}</dd>
              </div>
              <div>
                <dt>Facing</dt>
                <dd>
                  <template v-if="heading !== null">{{ point }} <span class="deg">{{ Math.round(heading) }}°</span></template>
                  <template v-else>–</template>
                </dd>
              </div>
            </dl>
          </div>
          <button type="button" class="xyz" :title="copied === 'you' ? 'Copied' : 'Copy x y z'" @click="copy('you', here)">
            <span v-for="axis in AXES" :key="axis.key" class="axis">
              <i>{{ axis.name }}</i>
              <b>{{ here[axis.key] }}</b>
              <small>{{ axis.less && here[axis.key] < 0 ? axis.less : axis.means }}</small>
            </span>
          </button>
          <p class="sub">{{ copied === "you" ? "Copied" : `Exact  ${exact}` }}</p>
        </section>
        <section>
          <h2>Looking at <span v-if="place.target">{{ place.target.name || place.target.block }}</span></h2>
          <button v-if="place.target" type="button" class="xyz small" :title="copied === 'target' ? 'Copied' : 'Copy x y z'" @click="copy('target', place.target)">
            <span class="axis"><i>X</i><b>{{ place.target.x }}</b></span>
            <span class="axis"><i>Y</i><b>{{ place.target.y }}</b></span>
            <span class="axis"><i>Z</i><b>{{ place.target.z }}</b></span>
          </button>
          <p v-else class="none">No block in reach</p>
          <p class="sub">{{ copied === "target" ? "Copied" : place.target ? place.target.block : "Within 20 blocks" }}</p>
        </section>
        <section v-if="place.compass">
          <h2>Nature's Compass <span>{{ biome }}</span></h2>
          <button type="button" class="xyz small two" :title="copied === 'compass' ? 'Copied' : 'Copy x z'" @click="copy('compass', place.compass)">
            <span class="axis"><i>X</i><b>{{ place.compass.x }}</b></span>
            <span class="axis"><i>Z</i><b>{{ place.compass.z }}</b></span>
          </button>
          <p class="sub">{{ copied === "compass" ? "Copied" : place.compass.biome || "The biome your compass found" }}</p>
        </section>
      </template>
      <button type="button" class="hide secondary" @click="hide">Hide</button>
    </template>
  </main>
</template>

<style scoped>
/* the whole of a small window: everything is sized from the window, so it reads at any size it is dragged to */
.location { min-height: 100%; display: flex; flex-direction: column; gap: 10px; padding: 12px; background: var(--bg); container-type: inline-size; }
.reveal {
  flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 6px; font: inherit; color: var(--text);
  background: var(--panel); border: 1px dashed var(--border); border-radius: 10px; cursor: pointer; padding: 12px; text-align: center;
}
.reveal:hover { border-color: var(--accent); }
.reveal svg { width: 34px; height: 34px; fill: none; stroke: var(--accent); stroke-width: 1.8; stroke-linejoin: round; }
.reveal strong { font-size: 16px; }
.reveal span { color: var(--muted); font-size: 12px; }
section { flex: 0 0 auto; min-height: 0; display: flex; flex-direction: column; justify-content: center; gap: 6px; background: var(--panel); border: 1px solid var(--border); border-radius: 10px; padding: 10px 12px; }
section.you { flex: 1 1 auto; gap: 10px; border-top: 3px solid var(--accent); }
h2 { margin: 0; display: flex; align-items: baseline; justify-content: space-between; gap: 10px; font-size: 11px; font-weight: 700; text-transform: uppercase; letter-spacing: 0.08em; color: var(--muted); }
h2 span { font-weight: 600; text-transform: none; letter-spacing: 0; color: var(--text); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
/* the compass, north up, and beside it where the player is */
.top { display: flex; align-items: center; gap: 14px; }
.compass { flex: 0 0 auto; width: clamp(84px, 32cqw, 150px); height: auto; aspect-ratio: 1; }
.compass .rim { fill: var(--panel-2); stroke: var(--border); stroke-width: 2; }
.compass .ticks line { stroke: var(--muted); stroke-width: 1; opacity: 0.6; }
.compass .ticks line.major { stroke-width: 2; opacity: 1; }
.compass text { fill: var(--muted); font-size: 11px; font-weight: 700; text-anchor: middle; }
.compass text.north { fill: var(--accent); }
.compass .arrow { transition: transform 0.12s linear; }
.compass .arrow path { fill: var(--accent); stroke: var(--panel); stroke-width: 1.5; stroke-linejoin: round; }
.compass .hub { fill: var(--panel); stroke: var(--accent); stroke-width: 1.5; }
.where { flex: 1 1 auto; min-width: 0; margin: 0; display: grid; gap: 6px; }
.where div { display: grid; gap: 1px; min-width: 0; }
.where dt { font-size: 10px; font-weight: 700; text-transform: uppercase; letter-spacing: 0.08em; color: var(--muted); }
.where dd { margin: 0; font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.where .deg { color: var(--muted); font-weight: 500; font-variant-numeric: tabular-nums; }
/* x, y and z: a tile each, its letter over the number and what it measures under */
.xyz { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 6px; width: 100%; margin: 0; padding: 0; border: 0; background: none; color: var(--text); cursor: pointer; font: inherit; }
.xyz.two { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.axis { display: grid; justify-items: center; gap: 1px; min-width: 0; padding: 6px 4px; background: var(--panel-2); border: 1px solid var(--border); border-radius: 8px; }
.axis i { font-style: normal; font-size: 11px; font-weight: 700; color: var(--accent); letter-spacing: 0.08em; }
.axis b { max-width: 100%; overflow: hidden; text-overflow: ellipsis; font-family: ui-monospace, "Cascadia Mono", Consolas, monospace; font-size: clamp(16px, 7cqw, 34px); line-height: 1.1; font-variant-numeric: tabular-nums; }
.axis small { font-size: 10px; color: var(--muted); text-transform: uppercase; letter-spacing: 0.06em; }
.xyz:hover .axis { border-color: var(--accent); }
.xyz.small .axis { grid-template-columns: auto auto; justify-content: center; align-items: baseline; gap: 6px; padding: 4px; }
.xyz.small .axis b { font-size: clamp(13px, 4.6cqw, 22px); }
.none { margin: 0; color: var(--muted); }
.sub { margin: 0; color: var(--muted); font-size: 11px; font-family: ui-monospace, "Cascadia Mono", Consolas, monospace; overflow: hidden; text-overflow: ellipsis; white-space: pre; text-align: center; }
.note { flex: 1; margin: 0; display: flex; align-items: center; justify-content: center; text-align: center; color: var(--muted); background: var(--panel); border: 1px solid var(--border); border-radius: 10px; padding: 12px; }
.note.err { color: var(--danger); }
.hide { flex: 0 0 auto; align-self: stretch; }
</style>
