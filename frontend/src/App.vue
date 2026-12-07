<script setup lang="ts">
// The shell every page sits in. There are three:
//  - nobody logged in: the login page alone (and an invite link's page, alone, whoever is logged in; and the
//    box a player chooses their world in, straight after logging in; and the View Location window);
//  - a player: a sidebar on the left that folds to a strip of icons (the HiveCraft name, the way home, with
//    beside it (folded, beneath it) the eye that opens View Location, the player's position in a small
//    window of its own (pages/Location.vue); under it the notification bar, an icon with a count for each
//    kind of thing that waits for the player (alliances offered, declarations to vote on); under that the
//    team's hive tier (T:) and modules fitted (M:), a bar that opens Modules; then the Game section, which
//    opens and shuts over its Score, Team and Map pages (folded to icons, the three pages alone); under it
//    the wiki with its pages, Settings and Log out; and at its foot their world, with a light that is green
//    while its game runs. A page's line has a star: starred, it moves up to a Favourites section, until it is
//    unstarred; and a line is dragged up or down within its section. Both are the player's own (prefs.ts)),
//    the page on the right;
//  - the host: a bar across the top (the name and the wiki: the game's own pages are the players'; then the active world with whether its game is running,
//    which a right click or a click opens the host's worlds from, to choose which is active,
//    the switch that freezes and unfreezes it, and Log out) in colours of its own, so the host's pages are
//    never taken for a player's.
import { computed, onMounted, onUnmounted, ref, watch, watchEffect } from "vue";
import { useRoute, useRouter } from "vue-router";
import { auth, logOut, loginTab } from "./auth";
import { type Kind, bringBack, counts } from "./notices";
import { prefs } from "./prefs";
import { TIERS, look, status, watchStatus } from "./status";
import { theme } from "./theme";
import Notices from "./components/Notices.vue";
import WorldSwitch from "./components/WorldSwitch.vue";
import { type Aside, askSwitch, loadWorlds, worlds } from "./worlds";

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

// the Game section of the sidebar (Score, Team, Map) opens and shuts, and is as it was left
const gameOpen = ref(true);
try {
  gameOpen.value = localStorage.getItem("hc.sidebar.game") !== "closed";
} catch {
  /* it starts open */
}
watch(gameOpen, (now) => {
  try {
    localStorage.setItem("hc.sidebar.game", now ? "open" : "closed");
  } catch {
    /* ignore */
  }
});
const inGame = computed(() => ["/game", "/team", "/maps", "/social", "/events", "/record"].includes(route.path));

const isHost = computed(() => auth.me?.role === "host");
// the host's colours for the host's pages, and for the login page while its Host tab is open
watchEffect(() => {
  const hosting = auth.me ? isHost.value : loginTab.value === "host";
  document.documentElement.dataset.theme = hosting ? "host" : theme.value;
});

const pages = ref<PageInfo[]>([]);

// Every page the sidebar leads to: the game's, the wiki and its pages, and Settings. A player stars the ones
// they want at the top, under Favourites (a starred page leaves its own section until it is unstarred), and
// drags a page up or down within its section; both are theirs alone, kept under their name (prefs.ts).
type Entry = { id: string; to: string; title: string; tip?: string; glyph?: string; shapes?: string; section: string };
const GAME: Entry[] = [
  { id: "game", to: "/game", title: "Score", shapes: '<path d="M7.5 3.5h9V9a4.5 4.5 0 0 1-9 0Z" /><path d="M7.5 5.5H4.5a3.2 3.2 0 0 0 3.4 4.4M16.5 5.5h3a3.2 3.2 0 0 1-3.4 4.4M12 13.5V17M8 20.5h8M9.5 17h5v3.5h-5Z" />', section: "game" },
  { id: "team", to: "/team", title: "Team", shapes: '<circle cx="8" cy="8" r="3.2" /><path d="M2 20c0-3.6 2.6-6 6-6s6 2.4 6 6" /><circle cx="17" cy="8.5" r="2.7" /><path d="M16 14.2c3.4-.6 6 1.8 6 5.8" />', section: "game" },
  { id: "maps", to: "/maps", title: "World Map", shapes: '<circle cx="12" cy="12" r="9.2" /><path d="M2.8 12h18.4M12 2.8c3 3.2 3 15.2 0 18.4M12 2.8c-3 3.2-3 15.2 0 18.4" />', section: "game" },
  { id: "social", to: "/social", title: "Social", shapes: '<path d="M4 5h16v11H10l-5 4v-4H4Z" /><path d="M8 9h8M8 12h5" />', section: "game" },
  { id: "events", to: "/events", title: "Events", shapes: '<circle cx="12" cy="12" r="9.2" /><path d="M12 6.5V12l3.6 2.4" />', section: "game" },
];
const WRAP_UP: Entry = { id: "record", to: "/record", title: "Wrap-up", tip: "Wrap-up: the game is over, and this is what the app kept of it", shapes: '<path d="M4 20V10M10 20V4M16 20v-7M21 20H3" />', section: "game" };
const OWN: Entry[] = [
  { id: "wiki", to: "/wiki", title: "Wiki", glyph: "?", section: "pages" },
  { id: "settings", to: "/settings", title: "Settings", glyph: "⚙", section: "pages" },
];
// the wiki's own pages, each under its category (the front page is the Wiki link itself)
const wikiPages = computed<Entry[]>(() => pages.value.filter((info) => info.slug !== "index").map((info) => ({ id: `wiki/${info.slug}`, to: `/wiki/${info.slug}`, title: info.title, glyph: "▤", section: `wiki:${info.category}` })));
const entries = computed(() => [...GAME, ...(wrapUp.value ? [WRAP_UP] : []), ...OWN, ...wikiPages.value]);

/** A section's pages in the order the player has put them: the ones never moved keep their place at the end. */
function ordered(section: string, list: Entry[]) {
  const order = prefs.order[section] ?? [];
  const place = (entry: Entry) => (order.includes(entry.id) ? order.indexOf(entry.id) : order.length + list.indexOf(entry));
  return [...list].sort((a, b) => place(a) - place(b));
}
// the star that makes a page a favourite: outlined, and filled once starred
const STAR = "M12 2.5l2.9 6.1 6.6.8-4.9 4.6 1.3 6.6L12 17.3l-5.9 3.3 1.3-6.6-4.9-4.6 6.6-.8Z";
const starred = (entry: Entry) => prefs.favourites.includes(entry.id);
const favourites = computed(() => ordered("favourites", prefs.favourites.map((id) => entries.value.find((entry) => entry.id === id)).filter((entry): entry is Entry => !!entry)));
const gamePages = computed(() => ordered("game", entries.value.filter((entry) => entry.section === "game" && !starred(entry))));
const ownPages = computed(() => ordered("pages", OWN.filter((entry) => !starred(entry))));
// the wiki's pages under their categories, uncategorised first, in the order the API gave them
const wikiGroups = computed(() => {
  const found = new Map<string, Entry[]>();
  for (const entry of wikiPages.value) {
    if (starred(entry)) continue;
    const category = entry.section.slice("wiki:".length);
    if (!found.has(category)) found.set(category, []);
    found.get(category)!.push(entry);
  }
  return [...found].sort(([a], [b]) => (a === "" ? -1 : b === "" ? 1 : 0)).map(([category, list]) => [category, ordered(`wiki:${category}`, list)] as const);
});
const isActive = (entry: Entry) => (entry.id === "wiki" ? inWiki.value : route.path === entry.to);

function star(id: string) {
  prefs.favourites = prefs.favourites.includes(id) ? prefs.favourites.filter((one) => one !== id) : [...prefs.favourites, id];
}

// a page is dragged onto another of its section to take its place
const dragging = ref<{ section: string; id: string } | null>(null);
const over = ref("");
function listOf(section: string) {
  if (section === "favourites") return favourites.value;
  if (section === "game") return gamePages.value;
  if (section === "pages") return ownPages.value;
  return wikiGroups.value.find(([category]) => `wiki:${category}` === section)?.[1] ?? [];
}
function drag(event: DragEvent, section: string, id: string) {
  dragging.value = { section, id };
  event.dataTransfer?.setData("text/plain", id);
  if (event.dataTransfer) event.dataTransfer.effectAllowed = "move";
}
function hover(event: DragEvent, section: string, id: string) {
  if (dragging.value?.section !== section || dragging.value.id === id) return;
  event.preventDefault();
  over.value = id;
}
function drop(event: DragEvent, section: string, id: string) {
  const moved = dragging.value;
  over.value = "";
  dragging.value = null;
  if (!moved || moved.section !== section || moved.id === id) return;
  event.preventDefault();
  const ids = listOf(section).map((entry) => entry.id);
  const from = ids.indexOf(moved.id);
  const to = ids.indexOf(id);
  if (from < 0 || to < 0) return;
  ids.splice(to, 0, ...ids.splice(from, 1));
  prefs.order = { ...prefs.order, [section]: ids };
}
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

// under the notification bar, the team's hive: its tier of the six there will be (0, and 1 once the hive is
// founded) and its modules fitted of all there are; a dash for a player whose team the game has not told
// of. The whole bar opens Modules.
const hive = computed(() => {
  const now = status.hive;
  if (!now) return { tier: "–", modules: "–", of: "–", title: "Nothing is known of your team's hive yet. Open Modules" };
  return {
    tier: now.tier,
    modules: now.modules,
    of: now.of,
    title: `Hive tier ${now.tier} of ${TIERS} (${now.tier ? "your team has founded its hive" : "your team has not founded its hive yet"}), ${now.modules} of the ${now.of} modules fitted. Open Modules`,
  };
});

// the notification bar, under the HiveCraft name: an icon for each kind of thing that waits for the
// player, with how many of it; a click brings back the ones put away for later (components/Notices.vue)
const plural = (count: number, one: string, many: string) => `${count} ${count === 1 ? one : many}`;
const ALERTS: { kind: Kind; icon: string; title: (count: number) => string }[] = [
  { kind: "alliance", icon: "M9 15a5 5 0 1 1 0-6M15 9a5 5 0 1 1 0 6M9 12h6", title: (count) => `${plural(count, "alliance is", "alliances are")} offered to your team: click to show` },
  { kind: "vote", icon: "M4 13h16v7H4ZM7 13V5h10v8M9.5 9l2 2 3.5-3.5", title: (count) => `${plural(count, "declaration waits", "declarations wait")} for your vote: click to show` },
];
const waiting = computed(() => ALERTS.some((alert) => counts.value[alert.kind]));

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

// a player's Wrap-up page shows once the host has ended the game (GET /api/game/record), asked as they go from page to page
const wrapUp = ref(false);
watch(
  () => [route.path, auth.me?.role],
  async () => {
    if (auth.me?.role !== "player") return;
    try {
      const response = await fetch("/api/game/record");
      if (response.ok) wrapUp.value = (await response.json()).ended;
    } catch {
      /* the link stays as it was */
    }
  },
  { immediate: true },
);

// View Location: a small window of its own (pages/Location.vue), which a stream or a recording of the game
// does not show; opened again, the one window comes to the front
function viewLocation() {
  window.open("/location", "hc-location", "popup,width=360,height=520")?.focus();
}

// the host chooses the active world from the bar: a right click (or a click) on the world opens the list,
// and choosing one asks first, always (components/WorldSwitch.vue)
const choosing = ref(false);
function openWorlds() {
  choosing.value = true;
  loadWorlds();
}
function pick(aside: Aside) {
  choosing.value = false;
  askSwitch(aside);
}
function shutWorlds() {
  choosing.value = false;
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
onMounted(() => {
  loadWiki();
  window.addEventListener("click", shutWorlds);
  window.addEventListener("keydown", (event) => event.key === "Escape" && shutWorlds());
});
onUnmounted(() => stop());
</script>

<template>
  <RouterView v-if="!auth.me || route.path.startsWith('/invite/') || route.path === '/worlds' || route.path === '/location' || route.path === '/map-preview'" />

  <div v-else-if="isHost" class="host-shell">
    <header class="topbar">
      <RouterLink to="/" class="brand" title="Home">
        <h1><span>HIVE</span>CRAFT</h1>
        <span class="badge">Host</span>
      </RouterLink>
      <nav aria-label="Pages">
        <RouterLink to="/moderation" active-class="active">Moderation</RouterLink>
        <RouterLink to="/record" active-class="active" title="What the app keeps of the game for its wrap-up">Record</RouterLink>
        <RouterLink to="/wiki" :class="{ active: inWiki }">Wiki</RouterLink>
      </nav>
      <div v-if="hosted" class="game" :class="hosted.kind" role="status" :title="freezeProblem || 'Right-click to choose the active world'" @contextmenu.prevent="openWorlds">
        <span class="led" :class="hosted.led" />
        <button type="button" class="pick" aria-haspopup="menu" :aria-expanded="choosing" title="Choose the active world" @click.stop="choosing ? (choosing = false) : openWorlds()">
          <strong v-if="hosted.name" class="world-name">{{ hosted.name }}</strong>
          <span class="state">{{ freezeProblem || hosted.state }}</span>
          <span class="chevron" aria-hidden="true">▾</span>
        </button>
        <div v-if="choosing" class="worlds-menu" role="menu" aria-label="The active world" @click.stop>
          <h3>Active world</h3>
          <div class="one now" role="menuitemradio" aria-checked="true">
            <span class="tick" aria-hidden="true">✓</span>
            <span class="name">{{ worlds?.active.name ?? "None yet" }}</span>
          </div>
          <template v-if="worlds?.aside.length">
            <h3>Put aside</h3>
            <button v-for="aside in worlds.aside" :key="aside.id" type="button" class="one" role="menuitemradio" aria-checked="false" :title="`Make ${aside.name} the active world`" @click="pick(aside)">
              <span class="tick" aria-hidden="true" />
              <span class="name">{{ aside.name }}</span>
              <span class="what">{{ aside.paired ? "world created" : aside.submitted ? "set up" : "draft" }}</span>
            </button>
          </template>
          <p v-else class="none">No other worlds. Set up new, on the home page, keeps this one and starts another.</p>
        </div>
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
    <WorldSwitch />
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
        <button type="button" class="eye" title="View Location: your position in the game, in a window of its own" aria-label="View Location" @click="viewLocation">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M1.5 12S5.5 4.5 12 4.5 22.5 12 22.5 12 18.5 19.5 12 19.5 1.5 12 1.5 12Z" /><circle cx="12" cy="12" r="3.2" /></svg>
        </button>
      </div>
      <div class="alerts" role="status" aria-label="Notifications">
        <template v-for="alert in ALERTS" :key="alert.kind">
          <button v-if="counts[alert.kind]" type="button" :title="alert.title(counts[alert.kind])" :aria-label="alert.title(counts[alert.kind])" @click="bringBack(alert.kind)">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path :d="alert.icon" /></svg>
            <span class="count">{{ counts[alert.kind] > 99 ? "99+" : counts[alert.kind] }}</span>
          </button>
        </template>
        <span v-if="!waiting" class="none" title="Nothing is waiting for you">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15ZM10 20.5h4" /></svg>
          <span class="label">No notifications</span>
        </span>
      </div>
      <RouterLink to="/modules" class="hive" active-class="active" :title="hive.title" aria-label="Modules: your hive and what is fitted to it">
        <span><i>T:</i> <b>{{ hive.tier }}</b>/{{ TIERS }}</span>
        <span><i>M:</i> <b>{{ hive.modules }}</b>/{{ hive.of }}</span>
      </RouterLink>
      <nav v-if="favourites.length" class="nav" aria-label="Favourites">
        <div class="section plain">
          <span class="icon">☆</span>
          <span class="label">Favourites</span>
        </div>
        <div class="group">
          <div v-for="entry in favourites" :key="entry.id" class="entry" :class="{ over: over === entry.id }" draggable="true" @dragstart="drag($event, 'favourites', entry.id)" @dragover="hover($event, 'favourites', entry.id)" @dragleave="over = ''" @drop="drop($event, 'favourites', entry.id)" @dragend="dragging = null">
            <RouterLink :to="entry.to" :class="{ active: isActive(entry) }" :title="entry.tip ?? entry.title" draggable="false">
              <svg v-if="entry.shapes" class="icon" viewBox="0 0 24 24" aria-hidden="true" v-html="entry.shapes" />
              <span v-else class="icon">{{ entry.glyph }}</span>
              <span class="label">{{ entry.title }}</span>
            </RouterLink>
            <button type="button" class="star on" :title="`Take ${entry.title} out of your favourites`" :aria-label="`Take ${entry.title} out of your favourites`" aria-pressed="true" @click="star(entry.id)"><svg viewBox="0 0 24 24" aria-hidden="true"><path :d="STAR" /></svg></button>
          </div>
        </div>
      </nav>
      <nav v-if="gamePages.length" class="nav" aria-label="The game">
        <button type="button" class="section" :class="{ within: !gameOpen && inGame }" :aria-expanded="gameOpen" aria-controls="nav-game" :title="gameOpen ? 'Hide the game\'s pages' : 'Show the game\'s pages'" @click="gameOpen = !gameOpen">
          <span class="icon">⚑</span>
          <span class="label">Game</span>
          <span class="chevron" aria-hidden="true">{{ gameOpen ? "▾" : "▸" }}</span>
        </button>
        <div id="nav-game" class="group" :class="{ closed: !gameOpen }">
          <div v-for="entry in gamePages" :key="entry.id" class="entry" :class="{ over: over === entry.id }" draggable="true" @dragstart="drag($event, 'game', entry.id)" @dragover="hover($event, 'game', entry.id)" @dragleave="over = ''" @drop="drop($event, 'game', entry.id)" @dragend="dragging = null">
            <RouterLink :to="entry.to" :class="{ active: isActive(entry) }" :title="entry.tip ?? entry.title" draggable="false">
              <svg v-if="entry.shapes" class="icon" viewBox="0 0 24 24" aria-hidden="true" v-html="entry.shapes" />
              <span v-else class="icon">{{ entry.glyph }}</span>
              <span class="label">{{ entry.title }}</span>
            </RouterLink>
            <button type="button" class="star" :title="`Add ${entry.title} to your favourites`" :aria-label="`Add ${entry.title} to your favourites`" aria-pressed="false" @click="star(entry.id)"><svg viewBox="0 0 24 24" aria-hidden="true"><path :d="STAR" /></svg></button>
          </div>
        </div>
      </nav>
      <nav class="nav pages" aria-label="Pages">
        <span class="push" aria-hidden="true" />
        <template v-for="entry in ownPages" :key="entry.id">
          <div class="entry" :class="{ over: over === entry.id }" draggable="true" @dragstart="drag($event, 'pages', entry.id)" @dragover="hover($event, 'pages', entry.id)" @dragleave="over = ''" @drop="drop($event, 'pages', entry.id)" @dragend="dragging = null">
            <RouterLink :to="entry.to" :class="{ active: isActive(entry) }" :title="entry.tip ?? entry.title" draggable="false">
              <span class="icon">{{ entry.glyph }}</span>
              <span class="label">{{ entry.title }}</span>
            </RouterLink>
            <button type="button" class="star" :title="`Add ${entry.title} to your favourites`" :aria-label="`Add ${entry.title} to your favourites`" aria-pressed="false" @click="star(entry.id)"><svg viewBox="0 0 24 24" aria-hidden="true"><path :d="STAR" /></svg></button>
          </div>
          <div v-if="entry.id === 'wiki' && wikiGroups.length" class="sub">
            <template v-for="[category, entries] in wikiGroups" :key="category">
              <h2 v-if="category" :title="category">{{ category }}</h2>
              <div v-for="page in entries" :key="page.id" class="entry" :class="{ over: over === page.id }" draggable="true" @dragstart="drag($event, `wiki:${category}`, page.id)" @dragover="hover($event, `wiki:${category}`, page.id)" @dragleave="over = ''" @drop="drop($event, `wiki:${category}`, page.id)" @dragend="dragging = null">
                <RouterLink :to="page.to" active-class="active" :title="page.title" draggable="false">
                  <span class="label">{{ page.title }}</span>
                </RouterLink>
                <button type="button" class="star" :title="`Add ${page.title} to your favourites`" :aria-label="`Add ${page.title} to your favourites`" aria-pressed="false" @click="star(page.id)"><svg viewBox="0 0 24 24" aria-hidden="true"><path :d="STAR" /></svg></button>
              </div>
            </template>
          </div>
        </template>
        <div v-if="!ownPages.some((entry) => entry.id === 'wiki') && wikiGroups.length" class="sub">
          <template v-for="[category, entries] in wikiGroups" :key="category">
            <h2 v-if="category" :title="category">{{ category }}</h2>
            <div v-for="page in entries" :key="page.id" class="entry" :class="{ over: over === page.id }" draggable="true" @dragstart="drag($event, `wiki:${category}`, page.id)" @dragover="hover($event, `wiki:${category}`, page.id)" @dragleave="over = ''" @drop="drop($event, `wiki:${category}`, page.id)" @dragend="dragging = null">
              <RouterLink :to="page.to" active-class="active" :title="page.title" draggable="false">
                <span class="label">{{ page.title }}</span>
              </RouterLink>
              <button type="button" class="star" :title="`Add ${page.title} to your favourites`" :aria-label="`Add ${page.title} to your favourites`" aria-pressed="false" @click="star(page.id)"><svg viewBox="0 0 24 24" aria-hidden="true"><path :d="STAR" /></svg></button>
            </div>
          </template>
        </div>
        <button type="button" :title="`Log out (${auth.me.username})`" @click="leave">
          <span class="icon">⏻</span>
          <span class="label">Log out</span>
        </button>
      </nav>
      <div class="world">
        <span v-if="world" class="led" :class="world.led" role="img" :aria-label="world.title" :title="world.title" />
        <span class="label" :title="world?.title">{{ world?.name }}</span>
      </div>
    </aside>
    <div class="content">
      <RouterView />
    </div>
    <Notices />
  </div>
</template>
