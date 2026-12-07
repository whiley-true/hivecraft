<script setup lang="ts">
// Where a player lands after logging in: a small box to choose the world they are here for, and then the
// app's pages. The worlds are the ones the app knows (GET /api/game): it is paired with one at a time, so
// today the box lists that one, or says there is none yet. It is asked again every few seconds, so a world
// that is paired, or whose game starts or stops, shows without the page being loaded again. The choice is
// kept for this tab (world.ts).
import { onMounted, onUnmounted, ref } from "vue";
import { useRouter } from "vue-router";
import { auth, logOut } from "../auth";
import type { Game, World } from "../status";
import GameConfig from "../components/GameConfig.vue";
import { chooseWorld } from "../world";

const router = useRouter();
const worlds = ref<World[] | null>(null); // null = not asked yet
const failed = ref(false);
const busy = ref(false);
const config = ref<InstanceType<typeof GameConfig> | null>(null); // how the game is set up, before they go in

async function load() {
  if (busy.value) return;
  busy.value = true;
  try {
    const response = await fetch("/api/game", { cache: "no-store" });
    if (!response.ok) throw new Error();
    const game: Game = await response.json();
    worlds.value = game.world ? [game.world] : [];
    failed.value = false;
  } catch {
    failed.value = true;
  }
  busy.value = false;
}

function choose(world: World) {
  chooseWorld(world.id);
  router.push("/game"); // Score is where a player starts
}

async function leave() {
  await logOut();
  if (!auth.me) router.push("/login");
}

// as often as the game sends its heartbeat (status.ts)
let timer = 0;
onMounted(() => {
  load();
  timer = window.setInterval(load, 5000);
});
onUnmounted(() => window.clearInterval(timer));
</script>

<template>
  <main class="first">
    <h1 class="name"><span>HIVE</span>CRAFT</h1>
    <section class="card box">
      <h2>Choose a world</h2>
      <p v-if="failed" class="err" role="alert">The app is not answering.</p>
      <p v-else-if="!worlds" class="muted">Looking for worlds…</p>
      <p v-else-if="!worlds.length" class="muted">There is no world yet. Your host sets one up and pairs it with this app.</p>
      <ul v-else class="worlds">
        <li v-for="world in worlds" :key="world.id">
          <button type="button" class="world" :title="world.online ? 'Its game is running' : 'Its game is not running'" @click="choose(world)">
            <span class="led" :class="world.online ? 'world-on' : 'world-off'" />
            <span class="title">{{ world.name || "A world with no name" }}</span>
            <span class="state">{{ world.online ? "Running" : "Not running" }}</span>
          </button>
        </li>
      </ul>
      <button v-if="worlds?.length" type="button" class="secondary config" title="How the host has set this game up: every setting, in words" @click="config?.open()">View Game Config</button>
      <div class="foot">
        <span class="muted who" :title="`Logged in as ${auth.me?.username}`">{{ auth.me?.username }}</span>
        <button type="button" class="secondary" @click="leave">Log out</button>
      </div>
    </section>
    <GameConfig ref="config" />
  </main>
</template>

<style scoped>
.first {
  min-height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 18px;
  padding: 20px;
}
.name {
  margin: 0;
  font-size: 26px;
  letter-spacing: 0.08em;
}
.name span {
  color: var(--accent);
}
.box {
  width: 100%;
  max-width: 380px;
  display: grid;
  gap: 14px;
  padding: 18px 20px 20px;
}
.box h2,
.box p {
  margin: 0;
}
.worlds {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 8px;
}
.world {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  padding: 10px 12px;
  font: inherit;
  text-align: left;
  color: var(--text);
  background: var(--panel-2);
  border: 1px solid var(--border);
  border-radius: 6px;
  cursor: pointer;
}
.world:hover {
  border-color: var(--accent);
}
.world .title {
  flex: 1;
  min-width: 0;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.world .state {
  flex: 0 0 auto;
  font-size: 12px;
  color: var(--muted);
}
.config {
  padding: 8px;
}
.foot {
  display: flex;
  align-items: center;
  gap: 8px;
}
.foot .who {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.foot button {
  padding: 5px 10px;
  white-space: nowrap;
}
</style>
