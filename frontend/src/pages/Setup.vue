<script setup lang="ts">
// The Set up game page: the Host Game screen's choices, as a form built from GET /api/game/setup/form.
import { computed, onMounted, ref } from "vue";

type Field = {
  id: string;
  kind: "number" | "choice" | "many" | "flag" | "text" | "names";
  label: string;
  help: string;
  start: unknown;
  low: number | null;
  high: number | null;
  step: number | null;
  options: Record<string, string>;
  when: Record<string, unknown[]> | null;
  before_world: boolean;
};
type Section = { id: string; label: string; fields: Field[] };
type Form = { sections: Section[]; colours: string[]; max_teams: number; max_alliances: number; defaults: Choices };
type Team = { name: string; colour: string; leader: string; reserved_for: string[] | string; hive: boolean; alliance: number };
type Choices = Record<string, any> & { teams: Team[]; alliance_names: string[] };

const form = ref<Form | null>(null);
const choices = ref<Choices | null>(null);
const savedAt = ref<string | null>(null);
const page = ref("");
const problems = ref<string[]>([]);
const failed = ref("");
const justSaved = ref(false);
const changed = ref(false);

const fields = computed(() => Object.fromEntries((form.value?.sections ?? []).flatMap((s) => s.fields).map((f) => [f.id, f])));

function applies(field: Field): boolean {
  if (!field.when || !choices.value) return true;
  return Object.entries(field.when).every(([other, wanted]) => {
    if (!applies(fields.value[other])) return false;
    const have = choices.value![other];
    return Array.isArray(have) ? wanted.some((w) => have.includes(w)) : wanted.includes(have);
  });
}

function colourName(colour: string) {
  return colour.replace("_", " ");
}

function addTeam() {
  const index = choices.value!.teams.length;
  const colour = form.value!.colours.find((c) => !choices.value!.teams.some((t) => t.colour === c)) ?? form.value!.colours[index];
  const name = "Team " + colourName(colour).replace(/\b\w/g, (letter) => letter.toUpperCase());
  choices.value!.teams.push({ name, colour, leader: "", reserved_for: "", hive: true, alliance: 0 });
}

function forForm(from: Choices): Choices {
  // lists of names are edited as text, separated by commas; the app takes either
  const copy: Choices = JSON.parse(JSON.stringify(from));
  for (const team of copy.teams) team.reserved_for = (team.reserved_for as string[]).join(", ");
  for (const field of Object.values(fields.value)) if (field.kind === "names") copy[field.id] = copy[field.id].join(", ");
  return copy;
}

async function load() {
  try {
    const [formAnswer, savedAnswer] = await Promise.all([fetch("/api/game/setup/form"), fetch("/api/game/setup")]);
    if (!formAnswer.ok || !savedAnswer.ok) throw new Error();
    form.value = await formAnswer.json();
    const saved = await savedAnswer.json();
    choices.value = forForm(saved.choices);
    savedAt.value = saved.saved_at;
    page.value = form.value!.sections[0].id;
  } catch {
    failed.value = "The app is not answering.";
  }
}

async function save() {
  problems.value = [];
  justSaved.value = false;
  const response = await fetch("/api/game/setup", {
    method: "PUT",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(choices.value),
  });
  const answer = await response.json();
  if (!response.ok) {
    problems.value = Array.isArray(answer.detail) ? answer.detail.map((d: any) => (typeof d === "string" ? d : d.msg)) : [String(answer.detail)];
    return;
  }
  choices.value = forForm(answer.choices);
  savedAt.value = answer.saved_at;
  justSaved.value = true;
  changed.value = false;
}

function reset() {
  if (!confirm("Put every setting back to its starting value? Nothing is saved until you choose Save.")) return;
  choices.value = forForm(form.value!.defaults);
  changed.value = true;
}

onMounted(load);
</script>

<template>
  <main>
    <h1>Set up game</h1>
    <p v-if="failed">{{ failed }}</p>
    <template v-else-if="form && choices">
      <p class="note">
        What the Host Game screen asks, kept in the app. A dedicated server takes it when
        <code>run_cli server-setup</code> is given the pairing key, before the server's first start. A world
        that already exists keeps the setup it has. Settings marked <span class="early">before the world</span>
        only have an effect then. Teams' flags and anthems are not set here.
      </p>

      <nav class="pages">
        <button v-for="section in form.sections" :key="section.id" :class="{ current: page === section.id }" @click="page = section.id">
          {{ section.label }}
        </button>
      </nav>

      <form @submit.prevent="save" @input="changed = true" @change="changed = true">
        <template v-for="section in form.sections" :key="section.id">
          <div v-show="page === section.id">
            <template v-if="section.id === 'teams'">
              <h2>Teams in the game</h2>
              <div v-for="(team, index) in choices.teams" :key="index" class="team">
                <strong>Team {{ index + 1 }}</strong>
                <label>Name <input v-model="team.name" maxlength="40" required /></label>
                <label
                  >Colour
                  <select v-model="team.colour">
                    <option v-for="colour in form.colours" :key="colour" :value="colour">{{ colourName(colour) }}</option>
                  </select>
                </label>
                <label>Leader <input v-model="team.leader" maxlength="16" placeholder="chosen at random" /></label>
                <label class="wide">Places kept for <input v-model="team.reserved_for" placeholder="player names, separated by commas" /></label>
                <label><input v-model="team.hive" type="checkbox" /> May have a hive</label>
                <label v-if="choices.alliances"
                  >Starts in
                  <select v-model.number="team.alliance">
                    <option :value="0">no alliance</option>
                    <option v-for="n in form.max_alliances" :key="n" :value="n">{{ choices.alliance_names[n - 1] || "Alliance " + n }}</option>
                  </select>
                </label>
                <button v-if="choices.teams.length > 1" type="button" @click="choices.teams.splice(index, 1); changed = true">Remove</button>
              </div>
              <button v-if="choices.teams.length < form.max_teams" type="button" @click="addTeam(); changed = true">Add a team</button>
              <div v-if="choices.alliances" class="team">
                <strong>Alliance names</strong>
                <label v-for="n in form.max_alliances" :key="n">{{ n }} <input v-model="choices.alliance_names[n - 1]" maxlength="40" /></label>
              </div>
              <h2>Rules for teams</h2>
            </template>

            <template v-for="field in section.fields" :key="field.id">
              <div v-if="applies(field)" class="field">
                <label v-if="field.kind === 'flag'"><input v-model="choices[field.id]" type="checkbox" /> {{ field.label }}</label>
                <template v-else-if="field.kind === 'many'">
                  <span class="label">{{ field.label }}</span>
                  <label v-for="(words, option) in field.options" :key="option" class="option">
                    <input v-model="choices[field.id]" type="checkbox" :value="option" /> {{ words }}
                  </label>
                </template>
                <label v-else>
                  <span class="label">{{ field.label }}</span>
                  <input
                    v-if="field.kind === 'number'"
                    v-model.number="choices[field.id]"
                    type="number"
                    :min="field.low!"
                    :max="field.high!"
                    :step="field.step!"
                    required
                  />
                  <select v-else-if="field.kind === 'choice'" v-model="choices[field.id]">
                    <option v-for="(words, option) in field.options" :key="option" :value="option">{{ words }}</option>
                  </select>
                  <input v-else v-model="choices[field.id]" maxlength="100" :placeholder="field.kind === 'names' ? 'player names, separated by commas' : ''" />
                </label>
                <span v-if="field.before_world" class="early">before the world</span>
                <p v-if="field.help" class="note">{{ field.help }}</p>
              </div>
            </template>
          </div>
        </template>

        <ul v-if="problems.length" class="problems">
          <li v-for="problem in problems" :key="problem">{{ problem }}</li>
        </ul>
        <p class="actions">
          <button type="submit">Save</button>
          <button type="button" @click="reset">Starting values</button>
          <span v-if="changed" class="off">Not saved yet</span>
          <span v-else-if="justSaved" class="on">Saved</span>
          <span v-else-if="savedAt" class="note">Saved {{ new Date(savedAt).toLocaleString() }}</span>
          <span v-else class="note">Nothing saved yet: these are the starting values.</span>
        </p>
      </form>
    </template>
    <p v-else>Loading…</p>
  </main>
</template>

<style scoped>
.pages {
  display: flex;
  gap: 0.25rem;
  border-bottom: 1px solid #ddd;
  margin-bottom: 1rem;
}
.pages button {
  border: 0;
  background: none;
  padding: 0.5rem 0.9rem;
  cursor: pointer;
  font: inherit;
  border-bottom: 2px solid transparent;
}
.pages button.current {
  border-bottom-color: #c9a227;
  font-weight: 600;
}
.field {
  margin: 0.6rem 0;
}
.field .label {
  display: inline-block;
  min-width: 22rem;
}
.field .option {
  display: block;
  margin-left: 1rem;
}
.field input[type="number"] {
  width: 7rem;
}
.field .note {
  margin: 0.1rem 0 0;
}
.team {
  display: flex;
  flex-wrap: wrap;
  gap: 0.5rem 1rem;
  align-items: center;
  border: 1px solid #ddd;
  border-radius: 6px;
  padding: 0.6rem 0.8rem;
  margin-bottom: 0.6rem;
}
.team .wide input {
  width: 20rem;
}
.early {
  font-size: 0.8rem;
  color: #7a5c00;
  background: #fbf3d0;
  border-radius: 4px;
  padding: 0 0.4rem;
  margin-left: 0.5rem;
}
.problems {
  color: #b3261e;
}
.actions {
  display: flex;
  gap: 0.75rem;
  align-items: center;
  border-top: 1px solid #ddd;
  padding-top: 1rem;
}
.note {
  color: #666;
  font-size: 0.9rem;
}
.on {
  color: #1a7f37;
}
.off {
  color: #b35900;
}
</style>
