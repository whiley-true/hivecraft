<script setup lang="ts">
// The shell every page sits in. There are three:
//  - nobody logged in: the login page alone (and an invite link's page, alone, whoever is logged in; and the
//    box a player chooses their world in, straight after logging in);
//  - a player: a sidebar on the left that folds to a strip of icons (the HiveCraft name, the way home, and
//    under it their world with a light that is green while its game runs; at its foot the wiki with its
//    pages, Settings and Log out), the page on the right;
//  - the host: a bar across the top (the name, the wiki, then the world with whether its game is running,
//    the switch that freezes and unfreezes it, and Log out) in colours of its own, so the host's pages are
//    never taken for a player's.
import { computed, onMounted, onUnmounted, ref, watch, watchEffect } from "vue";
import { useRoute, useRouter } from "vue-router";
import { auth, logOut, loginTab } from "./auth";
import { look, status, watchStatus } from "./status";
import { theme } from "./theme";

type PageInfo = { slug: string; title: string; category: string; order: number };

const route = useRoute();
const router = useRouter();
const collapsed = ref(false);
try {
  collapsed.value = localStorage.getItem("hc.sidebar") === "collapsed";
} catch {
  /* a browser that keeps nothing: the sidebar starts open */
}
watch(collapsed, (now) => {
  try {
    localStorage.setItem("hc.sidebar", now ? "collapsed" : "open");
  } catch {
    /* ignore */
  }
});

const isHost = computed(() => auth.me?.role === "host");
// the host's colours for the host's pages, and for the login page while its Host tab is open
watchEffect(() => {
  const hosting = auth.me ? isHost.value : loginTab.value === "host";
  document.documentElement.dataset.theme = hosting ? "host" : theme.value;
});

const pages = ref<PageInfo[]>([]);
// the wiki's pages under their categories, uncategorised first, in the order the API gave them; the front
// page is the Wiki link itself
const groups = computed(() => {
  const found = new Map<string, PageInfo[]>();
  for (const info of pages.value) {
    if (info.slug === "index") continue;
    if (!found.has(info.category)) found.set(info.category, []);
    found.get(info.category)!.push(info);
  }
  return [...found].sort(([a], [b]) => (a === "" ? -1 : b === "" ? 1 : 0));
});
const inWiki = computed(() => route.path === "/wiki" || route.path.startsWith("/wiki/"));

async function loadWiki() {
  try {
    const response = await fetch("/api/wiki");
    if (response.ok) pages.value = await response.json();
  } catch {
    /* the sidebar keeps the Wiki link alone */
  }
}

// the player's world, under the name: asked again every few seconds (status.ts), so the light follows the game
const world = computed(() => {
  if (status.failed) return { led: "", name: "The app is not answering", title: "The app is not answering" };
  if (!status.game) return null; // not asked yet
  const paired = status.game.world;
  if (!paired) return { led: "world-off", name: "No world yet", title: "No world is paired with this app yet" };
  const name = paired.name || "A world with no name";
  return { led: paired.online ? "world-on" : "world-off", name, title: `${name}: ${paired.online ? "its game is running" : "its game is not running"}` };
});

// the host's bar says, at the top of every page, whether the world's game is running
const hosted = computed(() => {
  if (status.failed) return { led: "", name: "", state: "The app is not answering", kind: "err" };
  if (!status.game) return null; // not asked yet
  const paired = status.game.world;
  if (!paired) return { led: "world-off", name: "", state: "No world paired", kind: "" };
  const name = paired.name || "A world with no name";
  if (!paired.online) return { led: "world-off", name, state: paired.frozen ? "Not running · frozen when it starts" : "Not running", kind: "" };
  if (paired.frozen) return { led: "frozen", name, state: "Frozen by you", kind: "frozen" };
  if (!paired.setup_current) return { led: "held", name, state: "Held: setup changed", kind: "warn" };
  return { led: "world-on", name, state: "Running", kind: "ok" };
});

// Freeze game / Unfreeze game: the game is told with its next heartbeat, within five seconds
const freezing = ref(false);
const freezeTitle = computed(() =>
  status.game?.world?.frozen ? "The game is frozen: nobody can move and no time passes. Let it run again" : "Hold every player still and stop the time of the world, until you unfreeze it",
);
const freezeProblem = ref("");
async function freeze(frozen: boolean) {
  if (freezing.value) return;
  freezing.value = true;
  freezeProblem.value = "";
  try {
    const response = await fetch("/api/game/frozen", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ frozen }) });
    if (response.ok) status.game = await response.json();
    else freezeProblem.value = "The game could not be " + (frozen ? "frozen" : "unfrozen") + ". Try again.";
  } catch {
    freezeProblem.value = "The app is not answering. Try again.";
  }
  freezing.value = false;
  look();
}

async function leave() {
  await logOut();
  if (!auth.me) router.push("/login");
}

// the app is only asked about its world while someone is logged in
let stop = () => {};
watch(
  () => auth.me,
  (me) => {
    stop();
    stop = me ? watchStatus() : () => {};
  },
  { immediate: true },
);
onMounted(loadWiki);
onUnmounted(() => stop());
</script>

<template>
  <RouterView v-if="!auth.me || route.path.startsWith('/invite/') || route.path === '/worlds'" />

  <div v-else-if="isHost" class="host-shell">
    <header class="topbar">
      <RouterLink to="/" class="brand" title="Home">
        <h1><span>HIVE</span>CRAFT</h1>
        <span class="badge">Host</span>
      </RouterLink>
      <nav aria-label="Pages">
        <RouterLink to="/wiki" :class="{ active: inWiki }">Wiki</RouterLink>
      </nav>
      <div v-if="hosted" class="game" :class="hosted.kind" role="status" :title="freezeProblem || undefined">
        <span class="led" :class="hosted.led" />
        <strong v-if="hosted.name" class="world-name">{{ hosted.name }}</strong>
        <span class="state">{{ freezeProblem || hosted.state }}</span>
        <button
          v-if="status.game?.world"
          type="button"
          class="secondary"
          :class="{ on: status.game.world.frozen }"
          :aria-pressed="status.game.world.frozen"
          :disabled="freezing"
          :title="freezeTitle"
          @click="freeze(!status.game.world.frozen)"
        >
          {{ status.game.world.frozen ? "Unfreeze game" : "Freeze game" }}
        </button>
      </div>
      <div class="who">
        <span class="muted" title="Logged in as the host">{{ auth.me.username }}</span>
        <button type="button" class="secondary" @click="leave">Log out</button>
      </div>
    </header>
    <div class="content">
      <RouterView />
    </div>
  </div>

  <div v-else class="shell" :class="{ collapsed }">
    <aside class="sidebar">
      <div class="brand">
        <button class="collapse" :title="collapsed ? 'Expand sidebar' : 'Collapse sidebar'" :aria-expanded="!collapsed" @click="collapsed = !collapsed">
          {{ collapsed ? "»" : "«" }}
        </button>
        <RouterLink to="/" title="Home">
          <h1><span>H<i>IVE</i></span><em>C<i>RAFT</i></em></h1>
        </RouterLink>
      </div>
      <div v-if="world" class="world" :title="world.title">
        <span class="led" :class="world.led" role="img" :aria-label="world.title" />
        <span class="label">{{ world.name }}</span>
      </div>
      <nav class="nav pages" aria-label="Pages">
        <RouterLink to="/wiki" class="first" :class="{ active: inWiki }" title="Wiki">
          <span class="icon">?</span>
          <span class="label">Wiki</span>
        </RouterLink>
        <div v-if="groups.length" class="sub">
          <template v-for="[category, entries] in groups" :key="category">
            <h2 v-if="category" :title="category">{{ category }}</h2>
            <RouterLink v-for="entry in entries" :key="entry.slug" :to="`/wiki/${entry.slug}`" active-class="active" :title="entry.title">
              <span class="label">{{ entry.title }}</span>
            </RouterLink>
          </template>
        </div>
        <RouterLink to="/settings" active-class="active" title="Settings">
          <span class="icon">⚙</span>
          <span class="label">Settings</span>
        </RouterLink>
        <button type="button" :title="`Log out (${auth.me.username})`" @click="leave">
          <span class="icon">⏻</span>
          <span class="label">Log out</span>
        </button>
      </nav>
    </aside>
    <div class="content">
      <RouterView />
    </div>
  </div>
</template>
