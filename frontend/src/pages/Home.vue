<script setup lang="ts">
import { onMounted, onUnmounted, ref } from "vue";

type Health = { status: string; database: string };
type World = { id: string; name: string; paired_at: string; last_heard_at: string; online: boolean };
type Game = { has_key: boolean; world: World | null };

const health = ref<Health | null>(null);
const failed = ref(false);
const game = ref<Game | null>(null);
const made = ref(""); // a key just made: shown until the page is left, and never again
const copied = ref(false);
let timer = 0;

async function look() {
  try {
    const response = await fetch("/api/health");
    if (!response.ok) throw new Error(String(response.status));
    health.value = await response.json();
    failed.value = false;
  } catch {
    failed.value = true;
  }
  try {
    const response = await fetch("/api/game");
    game.value = response.ok ? await response.json() : null;
  } catch {
    game.value = null;
  }
}

async function copy() {
  await navigator.clipboard.writeText(made.value);
  copied.value = true;
  setTimeout(() => (copied.value = false), 2000);
}

async function makeKey() {
  const world = game.value?.world;
  const warning = world
    ? `Make a new key? "${world.name}" is unpaired, and its game freezes until you type the new key into it.`
    : "Make a new key? The one you have stops working.";
  if (game.value?.has_key && !confirm(warning)) return;
  const response = await fetch("/api/game/key", { method: "POST" });
  if (!response.ok) return;
  made.value = (await response.json()).pairing_key;
  await look();
}

onMounted(() => {
  look();
  timer = window.setInterval(look, 5000); // the game sends its heartbeat as often
});
onUnmounted(() => window.clearInterval(timer));
</script>

<template>
  <main>
    <h1>HiveCraft</h1>
    <p v-if="failed">The API is not answering.</p>
    <p v-else-if="!health">Checking the API…</p>
    <ul v-else>
      <li>API: {{ health.status }}</li>
      <li>Database: {{ health.database }}</li>
    </ul>

    <section v-if="game">
      <h2>Game</h2>
      <template v-if="game.world">
        <p>
          Paired with <strong>{{ game.world.name || "a world with no name" }}</strong
          >:
          <span :class="game.world.online ? 'on' : 'off'">{{
            game.world.online ? "its game is running" : "its game is not running"
          }}</span>
        </p>
        <p class="note">
          Last heard from {{ new Date(game.world.last_heard_at).toLocaleString() }}. The game runs only while
          this app is running and paired with it.
        </p>
      </template>
      <p v-else>Not paired with a world. No game can run until one is.</p>

      <div v-if="made" class="made">
        <p>
          Pairing key: <code class="key">{{ made }}</code>
          <button @click="copy">{{ copied ? "Copied" : "Copy" }}</button>
        </p>
        <p>
          <strong>Copy it now: it is not shown again.</strong> Type it on the Network page when you host a
          game, or run <code>/hivecraft pair {{ made }}</code> in a world that already exists. Keep it to
          yourself: anyone with it can pair a world with this app.
        </p>
      </div>
      <p v-else-if="game.has_key" class="note">
        This app has a pairing key. It was shown once, when it was made, and cannot be shown again: if it is
        lost, or to pair another world, make a new one.
      </p>
      <p v-else class="note">This app has no pairing key yet. Make one to pair a world.</p>
      <button @click="makeKey">{{ game.has_key ? "Make a new key" : "Make a pairing key" }}</button>
      <p>
        <RouterLink to="/setup">Set up game</RouterLink>: the teams, rules and limits a new world starts with.
      </p>
    </section>
  </main>
</template>

<style scoped>
.key {
  font-size: 1.25rem;
  letter-spacing: 0.05em;
  margin-right: 0.5rem;
}
.made {
  border: 1px solid #c9a227;
  border-radius: 6px;
  padding: 0 1rem;
  margin-bottom: 1rem;
}
.note {
  color: #666;
  font-size: 0.9rem;
}
.on {
  color: #1a7f37;
}
.off {
  color: #b35900;
}
</style>
