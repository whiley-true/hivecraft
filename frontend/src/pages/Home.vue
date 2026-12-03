<script setup lang="ts">
// The home page: whether the app is well, and the worlds it knows, with the way to set a new one up.
// The app is paired with one world at a time (backend/app/game.py), so the list is that world, and the
// setup submitted since it was paired, which no world has been created from yet.
import { computed } from "vue";
import { auth } from "../auth";
import Players from "../components/Players.vue";
import { status } from "../status";

type Row = { key: string; name: string; badge: string; state: string; paired: string | null; heard: string | null; note: string };

function when(moment: string | null) {
  return moment ? new Date(moment).toLocaleString() : "";
}

const worlds = computed<Row[]>(() => {
  const rows: Row[] = [];
  const world = status.game?.world;
  const setup = status.setup;
  if (world)
    rows.push({
      key: world.id,
      name: world.name || "a world with no name",
      badge: world.online ? "ok" : "",
      state: world.online ? "running" : "not running",
      paired: world.paired_at,
      heard: world.last_heard_at,
      note: "",
    });
  if (setup?.submitted_at && (!world || new Date(setup.submitted_at) > new Date(world.paired_at)))
    rows.push({
      key: "setup",
      name: setup.world_name,
      badge: "warn",
      state: "set up, not created yet",
      paired: null,
      heard: null,
      note: `Submitted ${when(setup.submitted_at)}. Create its world in the game with the pairing key.`,
    });
  return rows;
});

const game = computed(() => {
  const world = status.game?.world;
  if (!world) return { led: "dim", words: "No world is paired" };
  return world.online ? { led: "on", words: "Running" } : { led: "dim", words: "Not running" };
});
</script>

<template>
  <main class="page">
    <section class="card">
      <h2>Status</h2>
      <p v-if="status.failed" class="err">The app is not answering.</p>
      <p v-else-if="!status.health" class="muted">Checking the app…</p>
      <dl v-else class="facts">
        <div>
          <dt>App</dt>
          <dd><span class="led on" /> Answering</dd>
        </div>
        <div>
          <dt>Database</dt>
          <dd>
            <span class="led" :class="{ on: status.health.database === 'ok' }" />
            {{ status.health.database === "ok" ? "Answering" : "Not answering" }}
          </dd>
        </div>
        <div v-if="status.game">
          <dt>Game</dt>
          <dd><span class="led" :class="game.led" /> {{ game.words }}</dd>
        </div>
      </dl>
    </section>

    <Players v-if="auth.me?.role === 'host'" />

    <section class="card">
      <div class="card-head row-between">
        <h2>Worlds</h2>
        <RouterLink v-if="auth.me?.role === 'host'" to="/setup" class="primary">Set up new</RouterLink>
      </div>
      <div v-if="worlds.length" class="table-wrap">
        <table class="list">
          <thead>
            <tr>
              <th>World</th>
              <th>State</th>
              <th>Paired</th>
              <th>Last heard from</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in worlds" :key="row.key">
              <td class="name">{{ row.name }}</td>
              <td>
                <span class="badge" :class="row.badge">{{ row.state }}</span>
              </td>
              <td v-if="row.note" colspan="2" class="muted">{{ row.note }}</td>
              <template v-else>
                <td>{{ when(row.paired) }}</td>
                <td>{{ when(row.heard) }}</td>
              </template>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else-if="status.game && auth.me?.role === 'host'" class="empty">No worlds yet. <strong>Set up new</strong> is where the first one starts.</p>
      <p v-else-if="status.game" class="empty">No world yet. The host sets one up and pairs it with this app.</p>
      <p class="hint">A game runs only while this app is running and paired with its world.</p>
    </section>
  </main>
</template>
