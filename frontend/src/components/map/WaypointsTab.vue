<script setup lang="ts">
// The Waypoints tab of the Map page: a waypoint is added (the map is clicked where it goes, then it is
// named here), and those there are listed under their categories. Each has an eye, which hides it from this
// map and from the player's own JourneyMap in the game, and a pencil, which opens it to be changed or
// deleted; a category has both too, and its eye hides everything in it. A player keeps 8 categories of
// their own; a team has its leader's, and two built in that are only ever hidden: Waystones, which lists
// the waystones the team has found, and Deaths, which the Deaths tab is about.
import { computed, nextTick, ref } from "vue";
import GlobalWarning from "./GlobalWarning.vue";
import { COLOURS, LEVELS, WAYSTONE_COLOUR, hidden, send, type Category, type Fields, type Marks, type Point, type View, type Waypoint, type Waystone } from "./shared";
import WaypointFields from "./WaypointFields.vue";
import WaypointIcon from "./WaypointIcon.vue";

export type Draft = Fields & { x: number; z: number };

const props = defineProps<{
  marks: Marks;
  dimension: string;
  coords: boolean;
  team: { team: number; name: string } | null;
  isHost: boolean;
  canAdd: boolean; // there is a map to click, and the one looking is a player
  placing: boolean;
  draft: Draft | null;
}>();
const emit = defineEmits<{
  begin: [];
  cancel: [];
  "update:draft": [draft: Draft];
  added: [mark: Waypoint];
  go: [point: Point];
  edit: [mark: Waypoint];
  view: [view: View];
  changed: []; // a category was made, renamed or deleted: the page asks again
  tab: [name: string];
}>();

const warning = ref<InstanceType<typeof GlobalWarning> | null>(null);
const saving = ref(false);
const said = ref(""); // why a waypoint could not be set
const view = computed(() => props.marks.view);

// the waypoints of the dimension shown; for the host, the picked team's and everyone's
const here = computed(() => props.marks.waypoints.filter((mark) => mark.dimension === props.dimension && (!props.isHost || mark.scope !== "team" || mark.team === props.team?.team)));
const stones = computed(() => props.marks.waystones.filter((stone) => stone.dimension === props.dimension));
const own = computed(() => props.marks.categories.filter((each) => !each.built_in && (!props.isHost || each.team === props.team?.team)));
const builtIn = computed(() => props.marks.categories.filter((each) => each.built_in && (!props.isHost || each.team === props.team?.team)));
const loose = computed(() => here.value.filter((mark) => mark.category === null || !own.value.some((each) => each.id === mark.category)));
const within = (category: Category) => here.value.filter((mark) => mark.category === category.id);
const deaths = computed(() => props.marks.deaths.filter((death) => death.dimension === props.dimension).length);

const fields = computed<Fields>({
  get: () => props.draft ?? { name: "", scope: "personal", colour: "red", icon: "pin", category: null },
  set: (next) => props.draft && emit("update:draft", { ...props.draft, ...next }),
});

async function save() {
  const draft = props.draft;
  if (!draft || saving.value) return;
  if (draft.scope === "global" && !(await warning.value?.ask())) return;
  saving.value = true;
  said.value = "";
  const sent = await send<Waypoint>("POST", "/api/game/waypoints", { ...draft, dimension: props.dimension });
  saving.value = false;
  if (sent.ok) emit("added", sent.answer);
  else said.value = sent.status === 422 ? "A waypoint needs a name, of 40 letters at most." : sent.why;
}
function cancel() {
  said.value = "";
  emit("cancel");
}

// --- what is hidden ---

const flip = <T,>(list: T[], one: T) => (list.includes(one) ? list.filter((each) => each !== one) : [...list, one]);
const hideCategory = (key: string) => emit("view", { ...view.value, hidden_categories: flip(view.value.hidden_categories, key) });
const hideMark = (mark: Waypoint) => emit("view", { ...view.value, hidden_waypoints: flip(view.value.hidden_waypoints, mark.id) });
const hideStone = (stone: Waystone) => emit("view", { ...view.value, hidden_waystones: flip(view.value.hidden_waystones, stone.id) });
const off = (key: string) => view.value.hidden_categories.includes(key);
const alone = (mark: Waypoint) => view.value.hidden_waypoints.includes(mark.id); // hidden by itself, whatever its category is

function go(mark: Waypoint) {
  emit("go", { key: `p${mark.id}`, sort: "waypoint", name: mark.name, hex: COLOURS[mark.colour] ?? COLOURS.red, icon: mark.icon, shape: mark.scope, x: mark.x, z: mark.z, group: "", waypoint: mark });
}
function goStone(stone: Waystone) {
  emit("go", { key: `w${stone.id}`, sort: "waystone", name: stone.name, hex: WAYSTONE_COLOUR, icon: "portal", shape: stone.everyones ? "global" : "team", x: stone.x, z: stone.z, group: "waystones" });
}
const sub = (mark: Waypoint) => (mark.scope === "personal" ? LEVELS.personal : `${mark.scope === "team" ? "Team" : "Everyone"} · ${mark.made_by}`);

// --- categories: made, renamed, deleted ---

const adding = ref(false); // the form for a new category is open
const fresh = ref<{ name: string; scope: "personal" | "team" }>({ name: "", scope: "personal" });
const renaming = ref<{ id: number; name: string; sure: boolean } | null>(null);
const working = ref(false);
const told = ref(""); // why a category could not be made or changed
const ownCount = computed(() => own.value.filter((each) => each.scope === "personal").length);
const teamCount = computed(() => own.value.filter((each) => each.scope === "team").length + builtIn.value.length);
const mayAdd = computed(() => !props.isHost && (ownCount.value < 8 || (props.marks.may_set_team_categories && teamCount.value < 6)));

function openNew() {
  adding.value = !adding.value;
  told.value = "";
  renaming.value = null;
  fresh.value = { name: "", scope: ownCount.value < 8 ? "personal" : "team" };
  if (adding.value) nextTick(() => document.getElementById("category-name")?.focus());
}
async function addCategory() {
  if (working.value) return;
  working.value = true;
  const sent = await send("POST", "/api/game/waypoints/categories", fresh.value);
  working.value = false;
  told.value = sent.ok ? "" : sent.why;
  if (sent.ok) {
    adding.value = false;
    emit("changed");
  }
}
function rename(category: Category) {
  told.value = "";
  adding.value = false;
  renaming.value = renaming.value?.id === category.id || category.id === null ? null : { id: category.id, name: category.name, sure: false };
}
async function saveCategory() {
  const now = renaming.value;
  if (!now || working.value) return;
  working.value = true;
  const sent = await send("PATCH", `/api/game/waypoints/categories/${now.id}`, { name: now.name });
  working.value = false;
  told.value = sent.ok ? "" : sent.why;
  if (sent.ok) {
    renaming.value = null;
    emit("changed");
  }
}
async function deleteCategory() {
  const now = renaming.value;
  if (!now || working.value) return;
  if (!now.sure) {
    now.sure = true; // pressed once more, it goes
    return;
  }
  working.value = true;
  const sent = await send("DELETE", `/api/game/waypoints/categories/${now.id}`);
  working.value = false;
  told.value = sent.ok || sent.status === 404 ? "" : sent.why;
  if (sent.ok || sent.status === 404) {
    renaming.value = null;
    emit("changed");
  }
}
</script>

<template>
  <div class="tab">
    <form v-if="draft" class="new" @submit.prevent="save">
      <h3>New waypoint</h3>
      <WaypointFields v-model="fields" :categories="marks.categories" :team="team?.name ?? null" :may-move="true" name-id="waypoint-name" />
      <p v-if="coords" class="where">X {{ draft.x }} &nbsp; Z {{ draft.z }}</p>
      <p v-if="said" class="err" role="alert">{{ said }}</p>
      <div class="btns">
        <button type="submit" class="primary" :disabled="saving">Save</button>
        <button type="button" class="secondary" @click="cancel">Cancel</button>
      </div>
    </form>
    <button v-else-if="canAdd" type="button" class="secondary wide" :class="{ on: placing }" :aria-pressed="placing" @click="emit('begin')">{{ placing ? "Cancel waypoint" : "Add waypoint" }}</button>

    <p v-if="!here.length && !own.length && !stones.length" class="muted none">{{ isHost ? "This team has set none." : "None yet. Add waypoint marks a place for you, your team or everyone." }}</p>

    <!-- the waypoints in no category -->
    <ul v-if="loose.length" class="list">
      <li v-for="mark in loose" :key="mark.id" :class="{ off: hidden(view, mark) }">
        <button type="button" class="go" :title="`Go to ${mark.name}`" @click="go(mark)">
          <WaypointIcon :icon="mark.icon" :hex="COLOURS[mark.colour] ?? COLOURS.red" :shape="mark.scope" :size="18" />
          <span class="name">{{ mark.name }}</span>
          <span class="sub">{{ sub(mark) }}<template v-if="coords"> · {{ mark.x }}, {{ mark.z }}</template></span>
        </button>
        <button v-if="!isHost" type="button" class="tool" :aria-pressed="!alone(mark)" :title="alone(mark) ? `Show ${mark.name}` : `Hide ${mark.name}`" @click="hideMark(mark)">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M1.5 12S5.5 4.5 12 4.5 22.5 12 22.5 12 18.5 19.5 12 19.5 1.5 12 1.5 12Z" /><circle cx="12" cy="12" r="3.2" /><path v-if="alone(mark)" d="M4 3.5l16 17" /></svg>
        </button>
        <button v-if="mark.may_edit || mark.may_delete" type="button" class="tool" :title="`Edit ${mark.name}`" :aria-label="`Edit ${mark.name}`" @click="emit('edit', mark)">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 20l1-4.5L16.5 4a2.1 2.1 0 0 1 3 3L8 18.5z" /><path d="M14.5 6l3 3" /></svg>
        </button>
      </li>
    </ul>

    <!-- each category, with what is in it -->
    <section v-for="category in own" :key="category.key" class="group" :class="{ off: off(category.key) }">
      <form v-if="renaming?.id === category.id" class="rename" @submit.prevent="saveCategory">
        <input v-model="renaming.name" type="text" maxlength="24" required aria-label="The category's name" />
        <button type="submit" class="primary" :disabled="working">Save</button>
        <button type="button" class="secondary danger" :disabled="working" @click="deleteCategory">{{ renaming.sure ? "Sure?" : "Delete" }}</button>
      </form>
      <header v-else>
        <h4>{{ category.name }} <span class="muted">{{ within(category).length }}</span></h4>
        <span class="tag">{{ category.scope === "team" ? "Team" : "Mine" }}</span>
        <button v-if="!isHost" type="button" class="tool" :aria-pressed="!off(category.key)" :title="off(category.key) ? `Show ${category.name}` : `Hide everything in ${category.name}`" @click="hideCategory(category.key)">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M1.5 12S5.5 4.5 12 4.5 22.5 12 22.5 12 18.5 19.5 12 19.5 1.5 12 1.5 12Z" /><circle cx="12" cy="12" r="3.2" /><path v-if="off(category.key)" d="M4 3.5l16 17" /></svg>
        </button>
        <button v-if="category.may_edit" type="button" class="tool" :title="`Rename or delete ${category.name}`" :aria-label="`Rename or delete ${category.name}`" @click="rename(category)">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 20l1-4.5L16.5 4a2.1 2.1 0 0 1 3 3L8 18.5z" /><path d="M14.5 6l3 3" /></svg>
        </button>
      </header>
      <ul v-if="within(category).length" class="list">
        <li v-for="mark in within(category)" :key="mark.id" :class="{ off: hidden(view, mark) }">
          <button type="button" class="go" :title="`Go to ${mark.name}`" @click="go(mark)">
            <WaypointIcon :icon="mark.icon" :hex="COLOURS[mark.colour] ?? COLOURS.red" :shape="mark.scope" :size="18" />
            <span class="name">{{ mark.name }}</span>
            <span class="sub">{{ sub(mark) }}<template v-if="coords"> · {{ mark.x }}, {{ mark.z }}</template></span>
          </button>
          <button v-if="!isHost" type="button" class="tool" :aria-pressed="!alone(mark)" :title="alone(mark) ? `Show ${mark.name}` : `Hide ${mark.name}`" @click="hideMark(mark)">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M1.5 12S5.5 4.5 12 4.5 22.5 12 22.5 12 18.5 19.5 12 19.5 1.5 12 1.5 12Z" /><circle cx="12" cy="12" r="3.2" /><path v-if="alone(mark)" d="M4 3.5l16 17" /></svg>
          </button>
          <button v-if="mark.may_edit || mark.may_delete" type="button" class="tool" :title="`Edit ${mark.name}`" :aria-label="`Edit ${mark.name}`" @click="emit('edit', mark)">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 20l1-4.5L16.5 4a2.1 2.1 0 0 1 3 3L8 18.5z" /><path d="M14.5 6l3 3" /></svg>
          </button>
        </li>
      </ul>
    </section>

    <!-- the team's two built in: hidden, never renamed or deleted -->
    <section v-for="category in builtIn" :key="category.key" class="group" :class="{ off: off(category.key) }">
      <header>
        <h4>{{ category.name }} <span class="muted">{{ category.key === "deaths" ? deaths : stones.length }}</span></h4>
        <button v-if="category.key === 'deaths' && !isHost" type="button" class="link" @click="emit('tab', 'deaths')">Choose</button>
        <span v-else class="tag">Team</span>
        <button v-if="!isHost" type="button" class="tool" :aria-pressed="!off(category.key)" :title="off(category.key) ? `Show ${category.name}` : `Hide ${category.name}`" @click="hideCategory(category.key)">
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M1.5 12S5.5 4.5 12 4.5 22.5 12 22.5 12 18.5 19.5 12 19.5 1.5 12 1.5 12Z" /><circle cx="12" cy="12" r="3.2" /><path v-if="off(category.key)" d="M4 3.5l16 17" /></svg>
        </button>
      </header>
      <ul v-if="category.key === 'waystones' && stones.length" class="list">
        <li v-for="stone in stones" :key="stone.id" :class="{ off: view.hidden_waystones.includes(stone.id) }">
          <button type="button" class="go" :title="`Go to ${stone.name}`" @click="goStone(stone)">
            <WaypointIcon icon="portal" :hex="WAYSTONE_COLOUR" :shape="stone.everyones ? 'global' : 'team'" :size="18" />
            <span class="name">{{ stone.name }}</span>
            <span class="sub">{{ stone.everyones ? "Global waystone" : "Waystone" }}<template v-if="coords"> · {{ stone.x }}, {{ stone.z }}</template></span>
          </button>
          <button v-if="!isHost" type="button" class="tool" :aria-pressed="!view.hidden_waystones.includes(stone.id)" :title="view.hidden_waystones.includes(stone.id) ? `Show ${stone.name}` : `Hide ${stone.name}`" @click="hideStone(stone)">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M1.5 12S5.5 4.5 12 4.5 22.5 12 22.5 12 18.5 19.5 12 19.5 1.5 12 1.5 12Z" /><circle cx="12" cy="12" r="3.2" /><path v-if="view.hidden_waystones.includes(stone.id)" d="M4 3.5l16 17" /></svg>
          </button>
        </li>
      </ul>
    </section>

    <form v-if="adding" class="rename" @submit.prevent="addCategory">
      <input id="category-name" v-model="fresh.name" type="text" maxlength="24" required placeholder="New category" aria-label="The new category's name" />
      <select v-if="marks.may_set_team_categories" v-model="fresh.scope" aria-label="Whose category">
        <option value="personal" :disabled="ownCount >= 8">Mine</option>
        <option value="team" :disabled="teamCount >= 6">Team</option>
      </select>
      <button type="submit" class="primary" :disabled="working">Add</button>
    </form>
    <p v-if="told" class="err" role="alert">{{ told }}</p>
    <button v-if="mayAdd" type="button" class="secondary wide" :title="`You keep 8 categories of your own (${ownCount} so far)${team ? `; a team has 6, set by its leader (${teamCount} so far)` : ''}`" @click="openNew">
      {{ adding ? "Cancel category" : "Add category" }}
    </button>
    <GlobalWarning ref="warning" />
  </div>
</template>

<style scoped>
.tab {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
h3,
h4 {
  margin: 0;
  font-size: 11px;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.08em;
  color: var(--muted);
}
.none,
.err,
.where {
  margin: 0;
  font-size: 12px;
}
.where {
  font-family: ui-monospace, "Cascadia Mono", Consolas, monospace;
}
.wide {
  width: 100%;
}
.on {
  border-color: var(--accent);
  color: var(--accent);
}
.new {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding-bottom: 10px;
  border-bottom: 1px solid var(--border);
}
.group {
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding-top: 6px;
  border-top: 1px solid var(--border);
}
.group header {
  display: flex;
  align-items: center;
  gap: 6px;
  min-height: 28px;
}
.group h4 {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.group.off h4,
li.off .go {
  opacity: 0.45;
}
.tag {
  flex: 0 0 auto;
  font-size: 10px;
  color: var(--muted);
  padding: 1px 6px;
  border: 1px solid var(--border);
  border-radius: 999px;
}
.link {
  flex: 0 0 auto;
  padding: 0 2px;
  border: 0;
  background: none;
  font: inherit;
  font-size: 11px;
  color: var(--accent);
  cursor: pointer;
}
.link:hover {
  text-decoration: underline;
}
.rename {
  display: flex;
  gap: 6px;
}
.rename input {
  flex: 1 1 auto;
  min-width: 0;
}
.rename select {
  flex: 0 0 auto;
  width: auto;
}
.rename button {
  flex: 0 0 auto;
}
.list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.list li {
  display: flex;
  align-items: center;
  border-radius: 6px;
}
.list li:hover {
  background: var(--panel);
}
.go {
  flex: 1 1 auto;
  min-width: 0;
  display: grid;
  grid-template-columns: 18px minmax(0, 1fr);
  column-gap: 8px;
  align-items: center;
  padding: 5px 6px;
  border: 0;
  background: none;
  font: inherit;
  color: var(--text);
  text-align: left;
  cursor: pointer;
}
.go .pip {
  grid-row: span 2;
}
.name,
.sub {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sub {
  grid-column: 2;
  font-size: 11px;
  color: var(--muted);
}
/* the eye and the pencil of a row */
.tool {
  flex: 0 0 auto;
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  padding: 0;
  border: 0;
  border-radius: 6px;
  background: none;
  color: var(--muted);
  cursor: pointer;
}
.tool:hover {
  color: var(--accent);
}
.tool svg {
  width: 15px;
  height: 15px;
  fill: none;
  stroke: currentColor;
  stroke-width: 2;
  stroke-linecap: round;
  stroke-linejoin: round;
}
.danger:hover {
  border-color: var(--danger);
  color: var(--danger);
}
</style>
