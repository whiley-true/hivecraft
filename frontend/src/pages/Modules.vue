<script setup lang="ts">
// The Modules page: whether a team has founded its hive (woken its HiveMind), and every module there is with
// whether the team has fitted it and what it is for (GET /api/game/teams/{team}/hive, sent by the game with
// its heartbeat). What a module unlocks in this app is not built: the page says what each will be for.
// A player sees their own team's; the host picks a team.
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import TeamPick from "../components/TeamPick.vue";
import { HEX, get, useMyTeam } from "../myteam";

type Module = { id: string; name: string; advanced: boolean; requires: string[]; what: string; fitted: boolean };
type Card = { team: number; known: boolean; founded: boolean; modules: Module[] };

const { teams, team, number, picked, isHost, loaded, down, load } = useMyTeam();
const card = ref<Card | null>(null);

const shown = computed(() => (card.value && card.value.team === team.value?.team ? card.value : null));
const fitted = computed(() => shown.value?.modules.filter((module) => module.fitted).length ?? 0);
const groups = computed(() => [
  { title: "Basic modules", note: "Work inside the hive's boundary.", modules: shown.value?.modules.filter((module) => !module.advanced) ?? [] },
  { title: "Advanced modules", note: "Reach beyond the boundary, or build on another module.", modules: shown.value?.modules.filter((module) => module.advanced) ?? [] },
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
    <header class="page-head">
      <h1>Modules</h1>
      <TeamPick v-model="picked" :teams="teams" :team="team" :is-host="isHost" :loaded="loaded" :down="down" />
    </header>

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
            </li>
          </ul>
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
.modules li {
  display: flex;
  flex-direction: column;
  gap: 6px;
  padding: 12px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
}
/* a module not fitted is there to be read, and stands back */
.modules li:not(.fitted) strong,
.modules li:not(.fitted) p {
  color: var(--muted);
}
.modules li.fitted {
  background: var(--panel);
  border-color: var(--ok-line);
}
.modules p {
  margin: 0;
}
.modules .row-between {
  flex-wrap: nowrap;
}
</style>
