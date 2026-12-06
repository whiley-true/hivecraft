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
import HostLogin from "../components/HostLogin.vue";
import LiveSettings from "../components/LiveSettings.vue";
import Players from "../components/Players.vue";
import { look, status } from "../status";
import { type Aside, askNew, askSwitch, deleteAside, loadWorlds, worlds as listed } from "../worlds";

type Row = { key: string; name: string; badge: string; state: string; paired: string | null; heard: string | null; note: string; edit: boolean };

const router = useRouter();
const problem = ref("");
const players = ref<InstanceType<typeof Players> | null>(null); // asked again when App config changes what links are written with

// what deleting a setup or a draft does: asked of the host first, in these words
const DELETES: Record<string, { path: string; ask: (name: string) => string }> = {
  setup: { path: "/api/game/setup/submitted", ask: (name) => `Delete the setup "${name}"? A game asking for its setup is given none until you submit another.` },
  draft: { path: "/api/game/setup/draft", ask: (name) => `Delete the draft "${name}"? Its unsubmitted changes are lost.` },
};

// Deleting the world is asked in a window of its own: the app forgets the world and its key, and, where
// the world is not running and its folder is on this machine (GET /api/game/world/files), the host may
// have the Minecraft world itself deleted with it.
type Files = { found: boolean; where: string | null; folder: string | null; running: boolean };
const asking = ref<HTMLDialogElement | null>(null);
const going = ref<{ name: string; files: Files | null } | null>(null); // the world being deleted, and what is known of its files
const withFiles = ref(false);
const deleting = ref(false);
const refused = ref(""); // why it was not deleted, said in the window

async function remove(row: Row) {
  const how = DELETES[row.key];
  if (!how) {
    going.value = { name: row.name, files: null };
    withFiles.value = false;
    refused.value = "";
    asking.value?.showModal();
    try {
      const response = await fetch("/api/game/world/files");
      if (response.ok && going.value) going.value.files = await response.json();
    } catch {
      /* nothing is known of its files: the world can still be deleted from the app */
    }
    return;
  }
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

async function removeWorld() {
  if (deleting.value) return;
  deleting.value = true;
  refused.value = "";
  try {
    const response = await fetch(`/api/game/world${withFiles.value ? "?files=true" : ""}`, { method: "DELETE" });
    if (response.ok) asking.value?.close();
    else {
      const detail = (await response.json().catch(() => null))?.detail;
      refused.value = typeof detail === "string" ? detail : "It was not deleted: the app would not do it. Try again.";
    }
  } catch {
    refused.value = "It was not deleted: the app is not answering. Try again.";
  }
  deleting.value = false;
  await look();
  await loadWorlds();
}
const isHost = computed(() => auth.me?.role === "host");

// the worlds put aside: listed under the active one, to make active again or delete
if (auth.me?.role === "host") loadWorlds();
async function removeAside(aside: Aside) {
  if (!confirm(`Delete "${aside.name}" from this app? Its setup and its pairing key are forgotten, and it can never be made active again. The Minecraft world's own files are not touched.`)) return;
  if (!(await deleteAside(aside))) problem.value = "It was not deleted: the app would not do it. Try again.";
}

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
    <dialog ref="asking" class="ask" aria-labelledby="ask-title" @close="going = null">
      <template v-if="going">
        <h2 id="ask-title">Delete "{{ going.name }}"?</h2>
        <p>The app forgets this world and its pairing key. If its game is running it freezes. The world can be paired again with a new key.</p>
        <template v-if="going.files">
          <label v-if="going.files.found && !going.files.running" class="also">
            <input v-model="withFiles" type="checkbox" />
            <span
              >Also delete the Minecraft world itself: the folder <strong>{{ going.files.folder }}</strong> in
              {{ going.files.where === "server" ? "the dedicated server's folder" : "the game's saves" }}.
              <template v-if="going.files.where !== 'server'">Its JourneyMap map and waypoints and its JEI bookmarks in this game go with it, so a new world of the same name starts clean. </template>
              <em>This cannot be undone.</em></span
            >
          </label>
          <p v-else-if="going.files.found" class="hint">The world is running, so its Minecraft files stay. To delete them too, stop the world first, then delete it here.</p>
          <p v-else class="hint">The Minecraft world's files stay where they are: the app cannot find them on this machine.</p>
        </template>
        <p v-else class="muted">Looking for the world's files…</p>
        <p v-if="refused" class="err" role="alert">{{ refused }}</p>
        <div class="btns">
          <button type="button" class="primary danger" :disabled="deleting" @click="removeWorld">{{ deleting ? "Deleting…" : withFiles ? "Delete the world and its files" : "Delete from the app" }}</button>
          <button type="button" class="secondary" :disabled="deleting" @click="asking?.close()">Cancel</button>
        </div>
      </template>
    </dialog>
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
    <HostLogin v-if="isHost" />

    <Players v-if="isHost" ref="players" />

    <section v-if="isHost" class="card">
      <div class="card-head row-between">
        <h2>Worlds</h2>
        <button v-if="isHost" type="button" class="primary" title="Keeps the world you have, put aside, and starts another" @click="askNew(() => router.push({ path: '/setup', query: { new: '1' } }))">Set up new</button>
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
      <p v-else-if="status.game && !listed?.aside.length" class="empty">No worlds yet. <strong>Set up new</strong> is where the first one starts.</p>
      <template v-if="listed?.aside.length">
        <h3 class="aside-head">Put aside</h3>
        <div class="table-wrap">
          <table class="list">
            <tbody>
              <tr v-for="aside in listed.aside" :key="aside.id">
                <td class="name">{{ aside.name }}</td>
                <td>
                  <span class="badge">{{ aside.paired ? "world created" : aside.submitted ? "set up, not created yet" : "draft" }}</span>
                </td>
                <td class="muted">Put aside {{ when(aside.put_aside_at) }}</td>
                <td class="actions">
                  <button type="button" class="secondary small" @click="askSwitch(aside)">Make active</button>
                  <button type="button" class="secondary small danger" @click="removeAside(aside)">Delete</button>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </template>
      <p class="hint">
        One world is active at a time: the one every page shows, and the only one whose game runs. Set up new puts the active world aside and keeps it; a world put aside is made active again
        here, or from the world's name at the top right.
      </p>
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
/* the window deleting a world is asked in */
.ask {
  width: min(480px, calc(100vw - 32px));
  padding: 18px 20px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.35);
}
.ask::backdrop {
  background: rgba(0, 0, 0, 0.5);
}
.ask h2 {
  margin: 0 0 8px;
  font-size: 16px;
}
.ask p {
  margin: 0 0 10px;
}
.ask .also {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  margin: 0 0 12px;
  padding: 10px 12px;
  border: 1px solid var(--danger-line);
  border-radius: 8px;
  cursor: pointer;
}
.ask .also input {
  width: auto;
  margin: 3px 0 0;
}
.ask .also em {
  font-style: normal;
  color: var(--danger);
}
.ask .primary.danger {
  background: var(--danger);
  border-color: var(--danger);
  color: #fff;
}
.aside-head {
  margin: 16px 0 6px;
  font-size: 11px;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.08em;
  color: var(--muted);
}
</style>
