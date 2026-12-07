<script setup lang="ts">
// The Deaths tab of the Map page: where the team's players died, as the game told it. The player chooses
// whose are shown, the whole team's or those of the players ticked, and whether each is labelled with when
// it was. The Deaths category overrules all of it: hidden, none are shown. What is chosen here is followed
// in the player's own JourneyMap in the game too.
import { computed } from "vue";
import { DEATH_COLOUR, deathWhen, showsDeath, type Death, type Marks, type Point, type View } from "./shared";
import WaypointIcon from "./WaypointIcon.vue";

const props = defineProps<{ marks: Marks; dimension: string; names: string[]; coords: boolean }>();
const emit = defineEmits<{ view: [view: View]; go: [point: Point] }>();

const view = computed(() => props.marks.view);
const off = computed(() => view.value.hidden_categories.includes("deaths"));
const everyone = computed(() => view.value.deaths_players === null);
// everyone on the team, and anyone else who died on it
const players = computed(() => {
  const all = new Map<string, string>();
  for (const name of [...props.names, ...props.marks.deaths.map((death) => death.player)]) if (!all.has(name.toLowerCase())) all.set(name.toLowerCase(), name);
  return [...all.values()].sort((a, b) => a.localeCompare(b));
});
const died = (name: string) => props.marks.deaths.filter((death) => death.player.toLowerCase() === name.toLowerCase()).length;
const listed = computed(() => props.marks.deaths.filter((death) => death.dimension === props.dimension && showsDeath(view.value, death)).reverse());

function show(on: boolean) {
  const others = view.value.hidden_categories.filter((key) => key !== "deaths");
  emit("view", { ...view.value, hidden_categories: on ? others : [...others, "deaths"] });
}
function whose(all: boolean) {
  emit("view", { ...view.value, deaths_players: all ? null : players.value.map((name) => name.toLowerCase()) });
}
function tick(name: string) {
  const now = view.value.deaths_players ?? [];
  const key = name.toLowerCase();
  emit("view", { ...view.value, deaths_players: now.includes(key) ? now.filter((each) => each !== key) : [...now, key] });
}
function go(death: Death) {
  emit("go", { key: `d${death.id}`, sort: "death", name: death.player, hex: DEATH_COLOUR, icon: "skull", shape: "team", x: death.x, z: death.z, group: "deaths" });
}
</script>

<template>
  <div class="tab">
    <label class="check"><input type="checkbox" :checked="!off" @change="show(($event.target as HTMLInputElement).checked)" /> Show deaths on the map</label>
    <fieldset :disabled="off">
      <legend>Whose</legend>
      <label class="check"><input type="radio" name="deaths-whose" :checked="everyone" @change="whose(true)" /> The whole team</label>
      <label class="check"><input type="radio" name="deaths-whose" :checked="!everyone" @change="whose(false)" /> Chosen players</label>
      <ul v-if="!everyone" class="players">
        <li v-for="name in players" :key="name">
          <label class="check"><input type="checkbox" :checked="view.deaths_players?.includes(name.toLowerCase())" @change="tick(name)" /> <span class="name">{{ name }}</span> <span class="muted">{{ died(name) }}</span></label>
        </li>
      </ul>
    </fieldset>
    <fieldset :disabled="off">
      <legend>Label</legend>
      <label class="check"><input type="checkbox" :checked="view.deaths_stamps" @change="emit('view', { ...view, deaths_stamps: ($event.target as HTMLInputElement).checked })" /> Include when it happened</label>
    </fieldset>

    <h3>Shown <span class="muted">{{ off ? 0 : listed.length }}</span></h3>
    <p v-if="off" class="muted none">The Deaths category is hidden: none are shown here or in your game.</p>
    <p v-else-if="!marks.deaths.length" class="muted none">Nobody has died where the game could say. A death shows here within a few seconds.</p>
    <p v-else-if="!listed.length" class="muted none">None to show here with what is chosen.</p>
    <ul v-else class="list">
      <li v-for="death in listed" :key="death.id">
        <button type="button" class="go" :title="`Go to where ${death.player} died`" @click="go(death)">
          <WaypointIcon icon="skull" :hex="DEATH_COLOUR" shape="team" :size="18" />
          <span class="name">{{ death.player }}</span>
          <span class="sub">{{ deathWhen(death) }}<template v-if="coords"> · {{ death.x }}, {{ death.z }}</template></span>
        </button>
      </li>
    </ul>
  </div>
</template>

<style scoped>
.tab {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
h3,
legend {
  margin: 0;
  padding: 0;
  font-size: 11px;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.08em;
  color: var(--muted);
}
fieldset {
  display: flex;
  flex-direction: column;
  gap: 6px;
  min-width: 0;
  margin: 0;
  padding: 8px 0 0;
  border: 0;
  border-top: 1px solid var(--border);
}
fieldset:disabled {
  opacity: 0.5;
}
legend {
  float: left; /* inside the fieldset's own box, so the line above it is whole */
  width: 100%;
  margin-bottom: 6px;
}
.check {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  cursor: pointer;
}
.check input {
  flex: 0 0 auto;
  width: auto;
  margin: 0;
}
.check .name {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.players {
  list-style: none;
  margin: 0;
  padding: 0 0 0 22px;
  display: flex;
  flex-direction: column;
  gap: 5px;
}
.none {
  margin: 0;
  font-size: 12px;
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
.go .name,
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
</style>
