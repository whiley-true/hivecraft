<script setup lang="ts">
// The map. A team has one of its own: what each of its players' JourneyMaps has brought it, as the game
// fetched it from that player's game (backend/app/maps.py), laid one over another. A tile is clear wherever
// its player has not been, so what one has seen shows through what another has not; the newest is on top.
// What a player brought stays the team's when they leave it. The page can show the whole team's or what
// one player brought. A player sees their own team's (their own alone while on no team); the
// host picks a team. A map is tiles 512 blocks square, laid out here by where they are, north at the top;
// the page scrolls over them, and the size they are drawn at can be changed.
import { computed, onMounted, ref, watch } from "vue";
import { auth } from "../auth";
import TeamPick from "../components/TeamPick.vue";
import { get, useMyTeam } from "../myteam";

type Layer = { player: string; updated_at: string };
type Tile = { dimension: string; x: number; z: number; layers: Layer[] };
type Mapper = { player: string; tiles: number; left?: boolean };

const SIZES = [
  { px: 128, words: "Far" },
  { px: 256, words: "Middle" },
  { px: 512, words: "Near: a pixel a block" },
];
const EVERYONE = "";

const { teams, team, number, picked, isHost, loaded, down, load: loadTeam } = useMyTeam();
const players = ref<Mapper[]>([]);
const tiles = ref<Tile[]>([]);
const got = ref(false); // the map has been asked for and answered
const whose = ref(EVERYONE); // whose map is shown: the whole team's, or one player's
const dimension = ref("overworld");
const size = ref(256);
const problem = ref("");

const mappers = computed(() => players.value.filter((each) => each.tiles > 0));
const leavers = computed(() => mappers.value.filter((each) => each.left).length);
const dimensions = computed(() => [...new Set(tiles.value.map((tile) => tile.dimension))]);
// the tiles of the dimension shown, each with the layers of whoever is shown
const shown = computed(() =>
  tiles.value
    .filter((tile) => tile.dimension === dimension.value)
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

async function load() {
  problem.value = "";
  await loadTeam();
  const of = number.value;
  let answer: { players: Mapper[]; tiles: Tile[] } | null = null;
  if (of !== null) answer = await get(`/api/game/teams/${of}/map`);
  else if (!isHost.value && auth.me) {
    // on no team: a player's own map, alone
    const own = await get<{ player: string; tiles: { dimension: string; x: number; z: number; updated_at: string }[] }>(`/api/game/maps/${auth.me.username}`);
    answer = own && { players: [{ player: own.player, tiles: own.tiles.length }], tiles: own.tiles.map((tile) => ({ ...tile, layers: [{ player: own.player, updated_at: tile.updated_at }] })) };
  } else answer = { players: [], tiles: [] };
  if (of !== number.value) return; // another team was picked meanwhile
  if (!answer) {
    problem.value = "The app would not give the map. Try again.";
    return;
  }
  players.value = answer.players;
  tiles.value = answer.tiles;
  got.value = true;
  if (!mappers.value.some((each) => each.player === whose.value)) whose.value = EVERYONE;
  if (!dimensions.value.includes(dimension.value)) dimension.value = dimensions.value[0] ?? "overworld";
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

function picture(tile: Tile, layer: Layer) {
  // the time it came in is part of the address, so a newer picture is fetched and an old one is not
  const from = number.value === null ? `/api/game/maps/${layer.player}` : `/api/game/teams/${number.value}/map/${layer.player}`;
  return `${from}/${tile.dimension}/${tile.x}/${tile.z}?at=${encodeURIComponent(layer.updated_at)}`;
}

/** A picture that did not come is asked for once more: a busy app may miss one of many asked for together. */
function again(event: Event) {
  const img = event.target as HTMLImageElement;
  if (img.dataset.again) return;
  img.dataset.again = "1";
  img.src = img.src + "&again=1";
}

watch(picked, load);
onMounted(load);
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
              <option v-for="each in mappers" :key="each.player" :value="each.player">{{ each.player }} ({{ each.tiles }}){{ each.left ? ", left the team" : "" }}</option>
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
          <button v-if="isHost && whose" type="button" class="secondary danger" @click="remove">Delete {{ whose }}'s map</button>
        </div>
      </div>
      <p v-if="problem" class="err" role="alert">{{ problem }}</p>
      <p v-if="shown.length" class="hint facts-line">
        <template v-if="players.length > 1">From {{ mappers.length }} of {{ players.length }} players{{ leavers ? `, ${leavers} of whom left the team` : "" }}. </template>
        {{ shown.length }} {{ shown.length === 1 ? "tile" : "tiles" }}, {{ bounds.wide * 512 }} by {{ bounds.deep * 512 }} blocks. Last fetched {{ latest }}. North is
        at the top.
      </p>

      <div v-if="shown.length" class="view">
        <div class="sheet" :style="{ width: bounds.wide * size + 'px', height: bounds.deep * size + 'px' }">
          <template v-for="tile in shown" :key="`${tile.x},${tile.z}`">
            <img
              v-for="layer in tile.layers"
              :key="layer.player"
              :src="picture(tile, layer)"
              :width="size"
              :height="size"
              :style="{ left: (tile.x - bounds.x) * size + 'px', top: (tile.z - bounds.z) * size + 'px' }"
              :title="`Blocks ${tile.x * 512} to ${tile.x * 512 + 511} east, ${tile.z * 512} to ${tile.z * 512 + 511} south. Seen by ${tile.layers.map((each) => each.player).join(', ')}`"
              :alt="`Map tile ${tile.x}, ${tile.z}, as ${layer.player} saw it`"
              loading="lazy"
              draggable="false"
              @error="again"
            />
          </template>
        </div>
      </div>
      <p v-else-if="got" class="empty">
        <template v-if="isHost && !teams.length">The game has sent no teams yet. A team's map shows here once its world is running.</template>
        <template v-else-if="isHost">
          No map yet for this team. The game fetches each player's own JourneyMap from their game while they are online, as often as the setup's
          <strong>The app fetches the map</strong> says. To fetch them now, run <code>/hivecraft map pull</code> in the game.
        </template>
        <template v-else>No map yet. Each player's map is fetched from their game while they are playing, as often as your host has set.</template>
      </p>
      <p v-else-if="!problem" class="muted">Loading…</p>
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
