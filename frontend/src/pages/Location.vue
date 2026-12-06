<script setup lang="ts">
// The View Location window: a small window of its own, opened from the sidebar, that shows a player where
// they stand in the game and the block they look at, live. The game shows no coordinates, and a stream or
// a recording of it shows none either: this window is the player's alone, and shows nothing until clicked.
// While it shows, it asks GET /api/game/location a few times a second; that asking is what has the game
// say where the player is (backend/app/location.py), so the first answers have no place in them.
// With a Nature's Compass in hand that has found its biome, a third panel shows where that is: the game
// writes "Coords in HiveCraft" where the compass wrote its x and z.
import { computed, onMounted, onUnmounted, ref } from "vue";

type Target = { x: number; y: number; z: number; block: string; name: string };
type Compass = { biome: string; x: number; z: number };
type Place = { dimension: string; x: number; y: number; z: number; facing: string; target: Target | null; compass: Compass | null };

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
const biome = computed(() => (place.value?.compass?.biome ?? "").replace(/^.*:/, "").split("_").filter(Boolean).map((word) => word[0].toUpperCase() + word.slice(1)).join(" "));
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
        <section>
          <h2>You <span>{{ dimension }}<template v-if="place.facing"> · facing {{ place.facing }}</template></span></h2>
          <button type="button" class="xyz" :title="copied === 'you' ? 'Copied' : 'Copy x y z'" @click="copy('you', here)">
            <span><i>X</i>{{ here.x }}</span><span><i>Y</i>{{ here.y }}</span><span><i>Z</i>{{ here.z }}</span>
          </button>
          <p class="sub">{{ copied === "you" ? "Copied" : exact }}</p>
        </section>
        <section>
          <h2>Looking at <span v-if="place.target">{{ place.target.name || place.target.block }}</span></h2>
          <button v-if="place.target" type="button" class="xyz" :title="copied === 'target' ? 'Copied' : 'Copy x y z'" @click="copy('target', place.target)">
            <span><i>X</i>{{ place.target.x }}</span><span><i>Y</i>{{ place.target.y }}</span><span><i>Z</i>{{ place.target.z }}</span>
          </button>
          <p v-else class="xyz none">No block in reach</p>
          <p class="sub">{{ copied === "target" ? "Copied" : place.target ? place.target.block : "Within 20 blocks" }}</p>
        </section>
        <section v-if="place.compass">
          <h2>Nature's Compass <span>{{ biome }}</span></h2>
          <button type="button" class="xyz" :title="copied === 'compass' ? 'Copied' : 'Copy x z'" @click="copy('compass', place.compass)">
            <span><i>X</i>{{ place.compass.x }}</span><span><i>Z</i>{{ place.compass.z }}</span>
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
.location { height: 100%; display: flex; flex-direction: column; gap: 10px; padding: 12px; background: var(--bg); container-type: inline-size; }
.reveal {
  flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 6px; font: inherit; color: var(--text);
  background: var(--panel); border: 1px dashed var(--border); border-radius: 10px; cursor: pointer; padding: 12px; text-align: center;
}
.reveal:hover { border-color: var(--accent); }
.reveal svg { width: 34px; height: 34px; fill: none; stroke: var(--accent); stroke-width: 1.8; stroke-linejoin: round; }
.reveal strong { font-size: 16px; }
.reveal span { color: var(--muted); font-size: 12px; }
section { flex: 1 1 0; min-height: 0; display: flex; flex-direction: column; justify-content: center; gap: 2px; background: var(--panel); border: 1px solid var(--border); border-radius: 10px; padding: 8px 12px; }
h2 { margin: 0; display: flex; align-items: baseline; justify-content: space-between; gap: 10px; font-size: 11px; font-weight: 700; text-transform: uppercase; letter-spacing: 0.08em; color: var(--muted); }
h2 span { font-weight: 500; text-transform: none; letter-spacing: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.xyz {
  display: flex; justify-content: space-between; gap: 6px; width: 100%; margin: 0; padding: 2px 0; border: 0; background: none; color: var(--text); cursor: pointer; text-align: left;
  font-family: ui-monospace, "Cascadia Mono", Consolas, monospace; font-size: clamp(14px, 6.5cqw, 34px); font-weight: 700; line-height: 1.15; font-variant-numeric: tabular-nums;
}
.xyz span { white-space: nowrap; }
.xyz i { font-style: normal; font-size: 0.5em; font-weight: 700; color: var(--accent); margin-right: 0.35em; }
.xyz:hover span { color: var(--accent-2); }
.xyz.none { display: block; cursor: default; color: var(--muted); font-family: inherit; font-weight: 500; font-size: clamp(14px, 5.5cqw, 22px); }
.sub { margin: 0; color: var(--muted); font-size: 11px; font-family: ui-monospace, "Cascadia Mono", Consolas, monospace; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.note { flex: 1; margin: 0; display: flex; align-items: center; justify-content: center; text-align: center; color: var(--muted); background: var(--panel); border: 1px solid var(--border); border-radius: 10px; padding: 12px; }
.note.err { color: var(--danger); }
.hide { flex: 0 0 auto; align-self: stretch; }
</style>
