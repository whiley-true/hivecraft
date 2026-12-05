<script setup lang="ts">
// The settings of a world that is already created (backend/app/livesettings.py), on the host's home page
// under Status: the few that only tune how the game runs. This is the one place they are changed: the game
// has no screen for it. A running game takes a change within a few seconds; a world that is not running
// takes it when it next starts. Not shown until a setup has been submitted.
import { computed, onMounted, ref } from "vue";
import { status } from "../status";

type Setting = { id: string; label: string; help: string; low: number; high: number; step: number; off: string | null; value: number };

const settings = ref<Setting[]>([]);
const submitted = ref(false);
const values = ref<Record<string, number | "">>({});
const kept = ref<Record<string, number>>({}); // as they were last read or saved
const problem = ref("");
const said = ref("");
const busy = ref(false);

const changes = computed(() => Object.fromEntries(Object.entries(values.value).filter(([id, value]) => value !== kept.value[id])));
const changed = computed(() => Object.keys(changes.value).length > 0);
const running = computed(() => !!status.game?.world?.online);

function take(answer: { submitted: boolean; settings: Setting[] }) {
  submitted.value = answer.submitted;
  settings.value = answer.settings;
  kept.value = Object.fromEntries(answer.settings.map((each) => [each.id, each.value]));
  values.value = { ...kept.value };
}

async function load() {
  try {
    const response = await fetch("/api/game/settings");
    if (response.ok) take(await response.json());
    else problem.value = "The game's settings could not be read.";
  } catch {
    problem.value = "The app is not answering. Try again.";
  }
}

async function save() {
  if (busy.value || !changed.value) return;
  busy.value = true;
  problem.value = said.value = "";
  try {
    const response = await fetch("/api/game/settings", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ values: changes.value }) });
    const answer = await response.json().catch(() => null);
    if (response.ok) {
      take(answer);
      said.value = answer.sent ? "Saved: sent to the game" : "Saved: the world takes it when it next starts";
    } else {
      const detail = answer?.detail;
      problem.value = typeof detail === "string" ? detail : Array.isArray(detail) && typeof detail[0] === "string" ? detail[0] : "Every setting needs a number in its range.";
    }
  } catch {
    problem.value = "The app is not answering. Try again.";
  }
  busy.value = false;
}

onMounted(load);
</script>

<template>
  <section v-if="submitted" class="card">
    <div class="card-head row-between">
      <h2>Game settings</h2>
      <div class="btns">
        <span v-if="problem" class="err" role="alert">{{ problem }}</span>
        <span v-else-if="said && !changed" class="ok">{{ said }}</span>
        <button type="button" class="primary" :disabled="busy || !changed" @click="save">Save</button>
      </div>
    </div>
    <form class="settings" @submit.prevent="save">
      <label v-for="each in settings" :key="each.id">
        <span>{{ each.label }}</span>
        <input v-model.number="values[each.id]" type="number" :min="each.low" :max="each.high" :step="each.step" required />
        <small>{{ each.help }} From {{ each.low }} to {{ each.high }}.</small>
      </label>
    </form>
    <p class="hint">
      What can still be changed once the world is created. It is changed here and nowhere else: the game has no settings screen.
      {{ running ? "The game is running: it takes a change within a few seconds." : "No game is running: the world takes a change when it next starts." }}
    </p>
  </section>
</template>

<style scoped>
/* as App config beside it: the settings fill the card's width, as many to a line as fit */
.settings {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 14px 24px;
  margin-bottom: 12px;
}
label {
  display: grid;
  grid-template-rows: auto 34px auto;
  gap: 5px;
  align-content: start;
  min-width: 0;
}
label > span:first-child {
  font-size: 12px;
  color: var(--muted);
}
label input {
  width: 110px;
  height: 34px;
  font-size: 14px;
}
small {
  font-size: 12px;
  color: var(--muted);
}
</style>
