<script setup lang="ts">
// The home page. The host's: whether the app is well, the settings of a world that is already created, the
// app's own settings, the players, and the worlds the app knows, with the way to set a new one up. A
// player's has none of that, and is empty until their own pages are built.
// The app is paired with one world at a time (backend/app/game.py), so the list is that world, the setup
// submitted since it was paired, which no world has been created from yet, and the draft the host has
// saved and not submitted. The host opens a setup by choosing its row: it can be changed until its world
// is created. A created world's row opens its settings instead: what can still be changed of them, with
// the rest greyed out (/setup?world=1).
import { computed, ref } from "vue";
import { useRouter } from "vue-router";
import { auth } from "../auth";
import AppConfig from "../components/AppConfig.vue";
import LiveSettings from "../components/LiveSettings.vue";
import Players from "../components/Players.vue";
import { look, status } from "../status";

type Row = { key: string; name: string; badge: string; state: string; paired: string | null; heard: string | null; note: string; edit: boolean };

const router = useRouter();
const problem = ref("");
const players = ref<InstanceType<typeof Players> | null>(null); // asked again when App config changes what links are written with

// what deleting a row does, by the row: asked of the host first, in these words
const DELETES: Record<string, { path: string; ask: (name: string) => string }> = {
  setup: { path: "/api/game/setup/submitted", ask: (name) => `Delete the setup "${name}"? A game asking for its setup is given none until you submit another.` },
  draft: { path: "/api/game/setup/draft", ask: (name) => `Delete the draft "${name}"? Its unsubmitted changes are lost.` },
  world: {
    path: "/api/game/world",
    ask: (name) =>
      `Delete "${name}" from this app? The app forgets the world and its pairing key, and the world's game freezes. ` +
      `The world's own files are not touched: the app cannot reach them. It can be paired again with a new key.`,
  },
};

async function remove(row: Row) {
  const how = DELETES[row.key] ?? DELETES.world;
  if (!confirm(how.ask(row.name))) return;
  problem.value = "";
  try {
    const response = await fetch(how.path, { method: "DELETE" });
    if (!response.ok) problem.value = "It was not deleted: the app would not do it. Try again.";
  } catch {
    problem.value = "It was not deleted: the app is not answering. Try again.";
  }
  await look();
}
const isHost = computed(() => auth.me?.role === "host");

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
      badge: !world.online ? "" : world.frozen || !world.setup_current ? "warn" : "ok",
      state: !world.online ? "not running" : world.frozen ? "frozen by you" : world.setup_current ? "running" : "held: restart it",
      paired: world.paired_at,
      heard: world.last_heard_at,
      note: "",
      edit: false,
    });
  if (setup?.submitted_at && (!world || new Date(setup.submitted_at) > new Date(world.paired_at)))
    rows.push({
      key: "setup",
      name: setup.world_name,
      badge: "warn",
      state: "set up, not created yet",
      paired: null,
      heard: null,
      note: `Submitted ${when(setup.submitted_at)}. Create its world in the game with the pairing key.` + (setup.draft ? " Changed since, in the draft below." : ""),
      edit: isHost.value && !setup.draft, // what is opened is the draft: with one that differs, that is the row to open
    });
  if (setup?.draft)
    rows.push({
      key: "draft",
      name: setup.draft.world_name,
      badge: "",
      state: "draft, not submitted",
      paired: null,
      heard: null,
      note: `Saved ${when(setup.draft.saved_at)}. Open it to carry on, then Submit.`,
      edit: isHost.value,
    });
  return rows;
});

const game = computed(() => {
  const world = status.game?.world;
  if (!world) return { led: "dim", words: "No world is paired" };
  if (world.online && world.frozen) return { led: "frozen", words: "Frozen by you" };
  if (world.online && !world.setup_current) return { led: "", words: "Held: setup changed" };
  return world.online ? { led: "on", words: "Running" } : { led: "dim", words: "Not running" };
});
</script>

<template>
  <main class="page">
    <section v-if="isHost" class="card">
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
      <p v-if="status.game?.world?.online && !status.game.world.setup_current" class="err held" role="alert">
        The setup was changed in this app since the world last started. The game is holding every player still: restart the world
        and it takes the new setup.
      </p>
    </section>

    <LiveSettings v-if="isHost" />

    <AppConfig v-if="isHost" @saved="players?.load()" />

    <Players v-if="isHost" ref="players" />

    <section v-if="isHost" class="card">
      <div class="card-head row-between">
        <h2>Worlds</h2>
        <RouterLink v-if="isHost" :to="{ path: '/setup', query: { new: '1' } }" class="primary">Set up new</RouterLink>
      </div>
      <p v-if="problem" class="err" role="alert">{{ problem }}</p>
      <div v-if="worlds.length" class="table-wrap">
        <table class="list">
          <thead>
            <tr>
              <th>World</th>
              <th>State</th>
              <th>Paired</th>
              <th>Last heard from</th>
              <th v-if="isHost"></th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="row in worlds" :key="row.key" :class="{ pick: row.edit }" :title="row.edit ? 'Open this setup to change it' : undefined" @click="row.edit && router.push('/setup')">
              <td class="name">{{ row.name }}</td>
              <td>
                <span class="badge" :class="row.badge">{{ row.state }}</span>
              </td>
              <td v-if="row.note" colspan="2" class="muted">{{ row.note }}</td>
              <template v-else>
                <td>{{ when(row.paired) }}</td>
                <td>{{ when(row.heard) }}</td>
              </template>
              <td v-if="isHost" class="actions">
                <RouterLink v-if="row.edit" to="/setup" class="secondary small" @click.stop>Edit setup</RouterLink>
                <RouterLink
                  v-else-if="row.key !== 'setup' && status.setup?.submitted_at"
                  :to="{ path: '/setup', query: { world: '1' } }"
                  class="secondary small"
                  title="Change what can still be changed now the world is created: the rest of its setup is fixed"
                  >Change settings</RouterLink
                >
                <button type="button" class="secondary small danger" @click.stop="remove(row)">Delete</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else-if="status.game" class="empty">No worlds yet. <strong>Set up new</strong> is where the first one starts.</p>
      <p class="hint">A game runs only while this app is running and paired with its world.</p>
    </section>
  </main>
</template>

<style scoped>
.held {
  margin: 12px 0 0;
}
/* a setup that can still be changed is chosen by its row */
tr.pick {
  cursor: pointer;
}
tr.pick:hover td {
  background: var(--hover);
}
.actions {
  text-align: right;
  white-space: nowrap;
}
.small {
  padding: 3px 9px;
  font-size: 12px;
}
.actions > * + * {
  margin-left: 8px;
}
.danger:hover {
  border-color: var(--danger);
  color: var(--danger);
}
</style>
