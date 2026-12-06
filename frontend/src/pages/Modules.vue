<script setup lang="ts">
// The Modules page: whether a team has founded its hive (woken its HiveMind), and every module there is with
// whether the team has fitted it and what it is for (GET /api/game/teams/{team}/hive, sent by the game with
// its heartbeat), the HiveMind's four components with which of them the team still has to craft, and what each module's recipe takes, with the two casings' own recipes. What a module unlocks in this app is not built: the page says what each will be for.
// A player sees their own team's; the host picks a team.
// "See latest worktree idea" in the page's head opens the tree of which module may come to need which
// (components/ModuleTree.vue): an idea being worked on, the same for every team, and asked of no API.
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import ModuleTree from "../components/ModuleTree.vue";
import TeamPick from "../components/TeamPick.vue";
import { HEX, get, useMyTeam } from "../myteam";

type Component = { count: number; item: string; name: string };
type Module = { id: string; name: string; advanced: boolean; requires: string[]; what: string; components: Component[]; fitted: boolean };
type Casing = { name: string; advanced: boolean; components: Component[] };
type Part = { id: string; name: string; what: string; made: boolean | null; components: Component[] };
type Card = { team: number; known: boolean; founded: boolean; modules: Module[]; casings: Casing[]; hivemind: Component[]; parts: Part[] };

const { teams, team, number, picked, isHost, loaded, down, load } = useMyTeam();
const card = ref<Card | null>(null);
const idea = ref(false); // whether the tree of the latest idea is open

const shown = computed(() => (card.value && card.value.team === team.value?.team ? card.value : null));
// the HiveMind's components the team still has to craft; null while the game has not said which it has made
const owed = computed(() => (shown.value && shown.value.parts.every((part) => part.made !== null) ? shown.value.parts.filter((part) => !part.made).length : null));
const fitted = computed(() => shown.value?.modules.filter((module) => module.fitted).length ?? 0);
const groups = computed(() => [
  { title: "Basic modules", note: "Work inside the hive's boundary.", advanced: false, modules: shown.value?.modules.filter((module) => !module.advanced) ?? [] },
  { title: "Advanced modules", note: "Reach beyond the boundary, or build on another module.", advanced: true, modules: shown.value?.modules.filter((module) => module.advanced) ?? [] },
]);
function needs(module: Module) {
  const names = module.requires.map((id) => shown.value?.modules.find((one) => one.id === id)?.name ?? id);
  return names.length ? `Needs ${names.join(" and ")} fitted first.` : "";
}

async function look() {
  await load();
  const of = number.value;
  const answer = of === null ? null : await get<Card>(`/api/game/teams/${of}/hive`);
  if (of !== number.value) return; // another team was picked meanwhile
  if (answer || of === null) card.value = answer;
}

let timer = 0;
onMounted(() => {
  look();
  timer = window.setInterval(look, 5000); // the game sends its heartbeat as often
});
onUnmounted(() => window.clearInterval(timer));
watch(picked, look);
</script>

<template>
  <main class="page">
    <header class="page-head row-between">
      <div>
        <h1>Modules</h1>
        <TeamPick v-model="picked" :teams="teams" :team="team" :is-host="isHost" :loaded="loaded" :down="down" />
      </div>
      <button type="button" class="secondary" :aria-expanded="idea" aria-controls="module-idea" @click="idea = !idea">See latest worktree idea</button>
    </header>

    <section v-if="idea" id="module-idea" class="card">
      <div class="card-head row-between">
        <h2>Latest worktree idea</h2>
        <button type="button" class="secondary" @click="idea = false">Close</button>
      </div>
      <ModuleTree />
    </section>

    <template v-if="team">
      <p v-if="!shown" class="card muted">Loading…</p>
      <template v-else>
        <section class="card hive" :style="{ '--team': HEX[team.colour] ?? 'var(--muted)' }">
          <h2>Hive</h2>
          <dl class="facts">
            <div>
              <dt>HiveMind</dt>
              <dd v-if="!shown.known" class="muted">Not known yet: the game has not said</dd>
              <dd v-else><span class="led" :class="shown.founded ? 'on' : 'dim'" /> {{ shown.founded ? "Founded" : "Not founded yet" }}</dd>
            </div>
            <div>
              <dt>Modules fitted</dt>
              <dd>
                <strong>{{ fitted }}</strong> <span class="muted">of {{ shown.modules.length }}</span>
              </dd>
            </div>
          </dl>
          <p v-if="shown.known && !shown.founded" class="hint">Place a HiveMind and right-click it to wake it: that founds the hive, and modules can then be fitted to it.</p>
        </section>

        <section class="card">
          <div class="card-head row-between">
            <h2>HiveMind components</h2>
            <span v-if="shown.founded" class="muted">All four went into your HiveMind.</span>
            <span v-else-if="owed === null" class="muted">The game has not said which your team has made.</span>
            <span v-else-if="owed" class="muted"><strong class="owed">{{ owed }}</strong> of 4 still to craft.</span>
            <span v-else class="muted">All four made: the HiveMind can be crafted.</span>
          </div>
          <ul class="modules four">
            <li v-for="part in shown.parts" :key="part.id" :class="{ fitted: part.made }">
              <div class="row-between">
                <strong>{{ part.name.replace("HiveMind ", "").replace(" Component", "") }}</strong>
                <span v-if="part.made !== null" class="badge" :class="part.made ? 'ok' : 'warn'">{{ part.made ? "made" : "to craft" }}</span>
              </div>
              <p>{{ part.what }}.</p>
              <ul class="parts" :aria-label="`What the ${part.name} is made of`">
                <li v-for="each in part.components" :key="each.item" :title="each.item"><b>{{ each.count }}×</b> {{ each.name }}</li>
              </ul>
            </li>
          </ul>
          <p class="casing">Each component is crafted by hand at a crafting table: no machine, turtle or autocrafter can make one.</p>
          <p class="casing">
            <strong>HiveMind</strong> is made of
            <span v-for="(each, at) in shown.hivemind" :key="each.item" :title="each.item">{{ at ? ", " : "" }}{{ each.count }}× {{ each.name.replace("HiveMind ", "") }}</span
            >.
          </p>
        </section>

        <section v-for="group in groups" :key="group.title" class="card">
          <div class="card-head row-between">
            <h2>{{ group.title }}</h2>
            <span class="muted">{{ group.note }}</span>
          </div>
          <ul class="modules">
            <li v-for="module in group.modules" :key="module.id" :class="{ fitted: module.fitted }">
              <div class="row-between">
                <strong>{{ module.name }}</strong>
                <span class="badge" :class="{ ok: module.fitted }">{{ module.fitted ? "fitted" : "not fitted" }}</span>
              </div>
              <p>{{ module.what }}.</p>
              <p v-if="module.requires.length && !module.fitted" class="hint">{{ needs(module) }}</p>
              <ul class="parts" :aria-label="`What ${module.name} is made of`">
                <li v-for="part in module.components" :key="part.item" :title="part.item"><b>{{ part.count }}×</b> {{ part.name }}</li>
              </ul>
            </li>
          </ul>
          <p v-for="casing in shown.casings.filter((each) => each.advanced === group.advanced)" :key="casing.name" class="casing">
            <strong>{{ casing.name }}</strong> is made of
            <span v-for="(part, at) in casing.components" :key="part.item" :title="part.item">{{ at ? ", " : "" }}{{ part.count }}× {{ part.name }}</span
            >.
          </p>
        </section>
      </template>
    </template>
  </main>
</template>

<style scoped>
p.card {
  margin: 0;
}
.hive {
  border-top: 3px solid var(--team);
}
.hive .hint {
  margin-top: 12px;
}
.hive dd strong {
  font-size: 18px;
}
.modules {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 12px;
}
.modules > li {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
}
/* a module not fitted is there to be read, and stands back */
.modules > li:not(.fitted) strong,
.modules > li:not(.fitted) p {
  color: var(--muted);
}
.modules > li.fitted {
  background: var(--panel);
  border-color: var(--ok-line);
}
.modules p {
  margin: 0;
}
/* what a module is made of: at the foot of its box, however long what it is for runs */
.parts {
  list-style: none;
  margin: auto 0 0;
  padding: 8px 0 0;
  border-top: 1px solid var(--border);
  display: flex;
  flex-direction: column;
  gap: 2px;
  font-size: 12px;
  color: var(--muted);
}
.parts b {
  display: inline-block;
  min-width: 22px;
  color: var(--text);
  font-weight: 600;
}
.casing {
  margin: 12px 0 0;
  font-size: 12px;
  color: var(--muted);
}
.casing strong {
  color: var(--text);
}
/* the four components sit in one row where there is room for it */
.modules.four {
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
}
.owed {
  color: var(--accent);
  font-size: 15px;
}
.modules .row-between {
  flex-wrap: nowrap;
}
</style>
