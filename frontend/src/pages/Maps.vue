<script setup lang="ts">
// The maps: each player's own JourneyMap, as the game last fetched it from that player's game
// (backend/app/maps.py). There is a map to a player and none of the world: the host picks whose to look at,
// a player sees their own. A map is tiles 512 blocks square, laid out here by where they are, north at the
// top; the page scrolls over them, and the size they are drawn at can be changed.
import { computed, onMounted, ref, watch } from "vue";
import { auth } from "../auth";

type PlayerMap = { player: string; tiles: number; updated_at: string };
type Tile = { dimension: string; x: number; z: number; updated_at: string };

const SIZES = [
  { px: 128, words: "Far" },
  { px: 256, words: "Middle" },
  { px: 512, words: "Near: a pixel a block" },
];

const isHost = computed(() => auth.me?.role === "host");
const maps = ref<PlayerMap[] | null>(null);
const player = ref("");
const tiles = ref<Tile[]>([]);
const dimension = ref("overworld");
const size = ref(256);
const problem = ref("");

const dimensions = computed(() => [...new Set(tiles.value.map((tile) => tile.dimension))]);
const shown = computed(() => tiles.value.filter((tile) => tile.dimension === dimension.value));
// the corner the tiles are laid out from, and how far they reach
const bounds = computed(() => {
  const xs = shown.value.map((tile) => tile.x);
  const zs = shown.value.map((tile) => tile.z);
  if (!xs.length) return { x: 0, z: 0, wide: 0, deep: 0 };
  return { x: Math.min(...xs), z: Math.min(...zs), wide: Math.max(...xs) - Math.min(...xs) + 1, deep: Math.max(...zs) - Math.min(...zs) + 1 };
});
const chosen = computed(() => maps.value?.find((each) => each.player === player.value) ?? null);

async function ask(path: string, method = "GET"): Promise<any> {
  problem.value = "";
  try {
    const response = await fetch(path, { method });
    if (response.ok) return await response.json();
    problem.value = "The app would not give the map. Try again.";
  } catch {
    problem.value = "The app is not answering. Try again.";
  }
  return null;
}

async function load() {
  const answer = await ask("/api/game/maps");
  if (!answer) return;
  maps.value = answer;
  if (!answer.some((each: PlayerMap) => each.player === player.value)) player.value = answer[0]?.player ?? "";
  else await loadTiles();
}

async function loadTiles() {
  tiles.value = [];
  if (!player.value) return;
  const answer = await ask(`/api/game/maps/${player.value}`);
  if (!answer) return;
  tiles.value = answer.tiles;
  if (!dimensions.value.includes(dimension.value)) dimension.value = dimensions.value[0] ?? "overworld";
}

async function remove() {
  if (!confirm(`Delete ${player.value}'s map from this app? Their own map, in their game, is not touched; only what changes from now on is sent again.`)) return;
  await ask(`/api/game/maps/${player.value}`, "DELETE");
  await load();
}

function picture(tile: Tile) {
  // the time it came in is part of the address, so a newer picture is fetched and an old one is not
  return `/api/game/maps/${player.value}/${tile.dimension}/${tile.x}/${tile.z}?at=${encodeURIComponent(tile.updated_at)}`;
}

/** A picture that did not come is asked for once more: a busy app may miss one of many asked for together. */
function again(event: Event) {
  const img = event.target as HTMLImageElement;
  if (img.dataset.again) return;
  img.dataset.again = "1";
  img.src = img.src + "&again=1";
}

watch(player, loadTiles);
onMounted(load);
</script>

<template>
  <main class="page maps">
    <section class="card whole">
      <div class="card-head row-between">
        <h2>{{ isHost ? "Maps" : "My map" }}</h2>
        <div class="btns">
          <label v-if="isHost && maps?.length"
            >Player
            <select v-model="player">
              <option v-for="each in maps" :key="each.player" :value="each.player">{{ each.player }} ({{ each.tiles }})</option>
            </select>
          </label>
          <label v-if="dimensions.length > 1"
            >Dimension
            <select v-model="dimension">
              <option v-for="each in dimensions" :key="each" :value="each">{{ each.replace(/_/g, " ") }}</option>
            </select>
          </label>
          <label v-if="shown.length"
            >Size
            <select v-model.number="size">
              <option v-for="each in SIZES" :key="each.px" :value="each.px">{{ each.words }}</option>
            </select>
          </label>
          <button type="button" class="secondary" @click="load">Refresh</button>
          <button v-if="isHost && chosen" type="button" class="secondary danger" @click="remove">Delete map</button>
        </div>
      </div>
      <p v-if="problem" class="err" role="alert">{{ problem }}</p>
      <p v-if="chosen" class="hint facts-line">
        {{ chosen.player }}: {{ shown.length }} {{ shown.length === 1 ? "tile" : "tiles" }}, {{ bounds.wide * 512 }} by {{ bounds.deep * 512 }} blocks. Last
        fetched {{ new Date(chosen.updated_at).toLocaleString() }}. North is at the top.
      </p>

      <div v-if="shown.length" class="view">
        <div class="sheet" :style="{ width: bounds.wide * size + 'px', height: bounds.deep * size + 'px' }">
          <img
            v-for="tile in shown"
            :key="`${tile.x},${tile.z}`"
            :src="picture(tile)"
            :width="size"
            :height="size"
            :style="{ left: (tile.x - bounds.x) * size + 'px', top: (tile.z - bounds.z) * size + 'px' }"
            :title="`Blocks ${tile.x * 512} to ${tile.x * 512 + 511} east, ${tile.z * 512} to ${tile.z * 512 + 511} south`"
            :alt="`Map tile ${tile.x}, ${tile.z}`"
            loading="lazy"
            draggable="false"
            @error="again"
          />
        </div>
      </div>
      <p v-else-if="maps && !maps.length" class="empty">
        <template v-if="isHost">
          No maps yet. The game fetches each player's own JourneyMap from their game while they are online, as often as the setup's
          <strong>The app fetches the map</strong> says. To fetch them now, run <code>/hivecraft map pull</code> in the game.
        </template>
        <template v-else>No map yet. It is fetched from your game while you are playing, as often as your host has set.</template>
      </p>
      <p v-else-if="!maps && !problem" class="muted">Loading…</p>
    </section>
  </main>
</template>

<style scoped>
/* the page is the map: the card fills what the window has, and the map scrolls inside it */
.maps {
  grid-template-rows: minmax(0, 1fr);
  height: 100%;
}
.whole {
  display: flex;
  flex-direction: column;
  min-height: 0;
}
.btns label {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--muted);
}
.facts-line {
  margin: 0 0 10px;
}
.view {
  flex: 1 1 auto;
  min-height: 240px;
  overflow: auto;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
}
.sheet {
  position: relative;
}
.sheet img {
  position: absolute;
  display: block;
  image-rendering: pixelated;
  user-select: none;
}
.empty code {
  font-size: 12px;
}
.danger:hover {
  border-color: var(--danger);
  color: var(--danger);
}
</style>
