<script setup lang="ts">
// The Set up game page: the only place a game is set up. A form built from GET /api/game/setup/form, and,
// once it is saved, the pairing key that pairs the world made from it with this app (POST /api/game/key).
// The key comes last because only creating the world needs it: the first save makes it without being asked.
import { computed, nextTick, onMounted, ref } from "vue";
import { look, status } from "../status";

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
const saving = ref(false);
const justSaved = ref(false);
const changed = ref(false);
const made = ref(""); // a key just made: shown until the page is left, and never again
const copied = ref(false);
const keyProblem = ref("");
const formBox = ref<HTMLFormElement | null>(null);
const keyBox = ref<HTMLElement | null>(null);

const game = computed(() => status.game);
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

/** Makes a pairing key. A key there already is replaced, which the host is asked about first. */
async function makeKey() {
  keyProblem.value = "";
  await look(); // the world may have been paired since this page was opened
  const world = game.value?.world;
  const warning = world
    ? `Make a new key? "${world.name}" is unpaired, and its game freezes until you type the new key into it.`
    : "Make a new key? The one you have stops working.";
  if (game.value?.has_key && !confirm(warning)) return;
  try {
    const response = await fetch("/api/game/key", { method: "POST" });
    if (!response.ok) throw new Error();
    made.value = (await response.json()).pairing_key;
  } catch {
    keyProblem.value = "The key could not be made: the app is not answering. Try again.";
  }
  await look();
}

async function copy() {
  try {
    await navigator.clipboard.writeText(made.value);
    copied.value = true;
    setTimeout(() => (copied.value = false), 2000);
  } catch {
    // no clipboard on a page that is not https or this machine's own
    keyProblem.value = "It could not be copied from here: select the key and copy it yourself.";
  }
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

/** Whether a setting has a value it cannot have. The browser can only point at one that is on screen, so
 *  the page it is on is opened first: a wrong value on another page used to stop Save without a word. */
async function pointAtInvalid(): Promise<boolean> {
  const wrong = formBox.value!.querySelector<HTMLInputElement>(":invalid");
  if (!wrong) return false;
  const section = wrong.closest<HTMLElement>("[data-section]")?.dataset.section;
  if (section) page.value = section;
  await nextTick();
  wrong.reportValidity();
  const name = wrong.closest(".field")?.querySelector(".name")?.firstChild?.textContent?.trim() || wrong.closest("label")?.firstChild?.textContent?.trim();
  problems.value = [`${name ? name + ": " : ""}${wrong.validationMessage}`];
  return true;
}

async function save() {
  problems.value = [];
  if (saving.value || (await pointAtInvalid())) return;
  justSaved.value = false;
  saving.value = true;
  try {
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
  } catch {
    problems.value = ["It was not saved: the app is not answering. Try again."];
    return;
  } finally {
    saving.value = false;
  }
  // what is left is creating the world, which needs the key: an app that has none gets its first here
  await look();
  if (game.value && !game.value.has_key) await makeKey();
  await nextTick();
  keyBox.value?.scrollIntoView({ behavior: "smooth", block: "nearest" });
}

function reset() {
  if (!confirm("Put every setting back to its starting value? Nothing is saved until you choose Save.")) return;
  choices.value = forForm(form.value!.defaults);
  changed.value = true;
}

onMounted(() => {
  load();
  look();
});
</script>

<template>
  <main class="page">
    <header class="page-head">
      <h1>Set up game</h1>
      <p v-if="failed" class="err">{{ failed }}</p>
      <p v-else-if="form && choices">
        Choose everything about the game and press <strong>Save</strong>. The pairing key to create its world with comes
        after that. Settings marked <span class="badge warn">before the world</span> only have an effect when the world is
        created: a world that already exists keeps the setup it was created with.
      </p>
      <p v-else>Loading…</p>
    </header>

    <template v-if="form && choices">
      <form ref="formBox" class="card" novalidate @submit.prevent="save" @input="changed = true" @change="changed = true">
        <nav class="tabs" aria-label="Pages of settings">
          <button
            v-for="section in form.sections"
            :key="section.id"
            type="button"
            :class="{ active: page === section.id }"
            :aria-current="page === section.id ? 'page' : undefined"
            @click="page = section.id"
          >
            {{ section.label }}
          </button>
        </nav>

        <template v-for="section in form.sections" :key="section.id">
          <div v-show="page === section.id" :data-section="section.id">
            <template v-if="section.id === 'teams'">
              <h3>Teams in the game</h3>
              <div v-for="(team, index) in choices.teams" :key="index" class="panel team">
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
                <label v-if="choices.alliances"
                  >Starts in
                  <select v-model.number="team.alliance">
                    <option :value="0">no alliance</option>
                    <option v-for="n in form.max_alliances" :key="n" :value="n">{{ choices.alliance_names[n - 1] || "Alliance " + n }}</option>
                  </select>
                </label>
                <label class="tick"><input v-model="team.hive" type="checkbox" /> May have a hive</label>
                <button v-if="choices.teams.length > 1" type="button" class="secondary" @click="choices.teams.splice(index, 1); changed = true">Remove</button>
              </div>
              <button v-if="choices.teams.length < form.max_teams" type="button" class="secondary" @click="addTeam(); changed = true">Add a team</button>
              <div v-if="choices.alliances" class="panel team alliances">
                <strong>Alliance names</strong>
                <label v-for="n in form.max_alliances" :key="n">Alliance {{ n }} <input v-model="choices.alliance_names[n - 1]" maxlength="40" /></label>
              </div>
              <h3>Rules for teams</h3>
            </template>

            <template v-for="field in section.fields" :key="field.id">
              <div v-if="applies(field)" class="field" :class="{ under: field.when }">
                <component :is="field.kind === 'many' ? 'span' : 'label'" class="name" :for="field.kind === 'many' ? undefined : 'f-' + field.id">
                  {{ field.label }}
                  <span v-if="field.before_world" class="badge warn">before the world</span>
                </component>
                <div class="control">
                  <input v-if="field.kind === 'flag'" :id="'f-' + field.id" v-model="choices[field.id]" type="checkbox" />
                  <template v-else-if="field.kind === 'many'">
                    <label v-for="(words, option) in field.options" :key="option" class="option">
                      <input v-model="choices[field.id]" type="checkbox" :value="option" /> {{ words }}
                    </label>
                  </template>
                  <input
                    v-else-if="field.kind === 'number'"
                    :id="'f-' + field.id"
                    v-model.number="choices[field.id]"
                    type="number"
                    :min="field.low!"
                    :max="field.high!"
                    :step="field.step!"
                    required
                  />
                  <select v-else-if="field.kind === 'choice'" :id="'f-' + field.id" v-model="choices[field.id]">
                    <option v-for="(words, option) in field.options" :key="option" :value="option">{{ words }}</option>
                  </select>
                  <input
                    v-else
                    :id="'f-' + field.id"
                    v-model="choices[field.id]"
                    class="text"
                    maxlength="100"
                    :placeholder="field.kind === 'names' ? 'player names, separated by commas' : ''"
                  />
                </div>
                <p v-if="field.help" class="hint">{{ field.help }}</p>
              </div>
            </template>
          </div>
        </template>

        <div class="actions">
          <ul v-if="problems.length" class="problems">
            <li v-for="problem in problems" :key="problem">{{ problem }}</li>
          </ul>
          <div class="btns">
            <button type="submit" class="primary" :disabled="saving">{{ saving ? "Saving…" : "Save" }}</button>
            <button type="button" class="secondary" @click="reset">Starting values</button>
            <span v-if="changed" class="warn">Not saved yet</span>
            <span v-else-if="justSaved" class="ok">Saved</span>
            <span v-else-if="savedAt" class="hint">Saved {{ new Date(savedAt).toLocaleString() }}</span>
            <span v-else class="hint">Nothing saved yet: these are the starting values.</span>
          </div>
        </div>
      </form>

      <section v-if="game" ref="keyBox" class="card">
        <h2>Create the world</h2>
        <p v-if="!savedAt" class="muted">Save the setup first. The pairing key to create its world with is shown here after that.</p>
        <template v-else>
          <div v-if="made" class="made">
            <p>
              <code class="key">{{ made }}</code>
              <button type="button" class="secondary" @click="copy">{{ copied ? "Copied" : "Copy" }}</button>
            </p>
            <p>
              <strong>This is the pairing key. Copy it now: it is not shown again.</strong> Keep it to yourself: anyone with it
              can pair a world with this app.
            </p>
          </div>
          <p v-else-if="game.world">
            This app is paired with <strong>{{ game.world.name || "a world with no name" }}</strong
            >. Another world needs a new key, and a new key lets go of that one: its game freezes until the new key is typed
            into it.
          </p>
          <p v-else-if="game.has_key">
            This app has a pairing key, not used by a world yet. It was shown once, when it was made, and cannot be shown
            again: if it is lost, make a new one.
          </p>
          <p v-else>This app has no pairing key yet.</p>
          <p v-if="keyProblem" class="err">{{ keyProblem }}</p>
          <ul class="ways">
            <li><strong>From your own game:</strong> <em>Host Game</em>, then <em>New Game from App</em>, typing the key there.</li>
            <li><strong>On a Minecraft server:</strong> <em>Start the server</em> in the HiveCraft menu asks for the key.</li>
            <li>
              <strong>A world that already exists:</strong> run <code>/hivecraft pair {{ made || "&lt;key&gt;" }}</code> in it. It keeps
              the setup it was created with.
            </li>
          </ul>
          <button type="button" class="secondary" @click="makeKey">{{ game.has_key ? "Make a new key" : "Make a pairing key" }}</button>
        </template>
      </section>
    </template>
  </main>
</template>

<style scoped>
.page-head p {
  max-width: 760px;
}
form.card {
  padding-bottom: 0;
}
/* the pages of settings: one strip of buttons, the open one filled */
.tabs {
  display: flex;
  flex-wrap: wrap;
  width: max-content;
  max-width: 100%;
  margin-bottom: 8px;
  border: 1px solid var(--border);
  border-radius: 6px;
  overflow: hidden;
}
.tabs button {
  font: inherit;
  padding: 6px 14px;
  background: transparent;
  color: var(--muted);
  border: 0;
  cursor: pointer;
}
.tabs button:hover {
  color: var(--text);
  background: var(--hover);
}
.tabs button.active {
  background: var(--accent);
  color: var(--on-accent);
  font-weight: 600;
}
h3 {
  margin: 18px 0 10px;
  font-size: 12px;
  color: var(--muted);
  text-transform: uppercase;
  letter-spacing: 0.06em;
}
/* a setting: its name, what it is set to, and a line more about it under that */
.field {
  display: grid;
  grid-template-columns: minmax(0, 340px) minmax(0, 1fr);
  gap: 4px 16px;
  align-items: center;
  padding: 8px 0;
  border-bottom: 1px solid var(--border);
}
/* a setting that only shows while another has a certain value sits in from the edge, under it */
.field.under {
  padding-left: 12px;
  border-left: 3px solid var(--accent-line);
}
.field .name .badge {
  margin-left: 6px;
}
.field .hint {
  grid-column: 2;
}
.field input[type="number"] {
  width: 110px;
}
.field input.text {
  width: 320px;
  max-width: 100%;
}
.field select {
  max-width: 100%;
}
.field .option {
  display: block;
  padding: 2px 0;
}
@media (max-width: 700px) {
  .field {
    grid-template-columns: minmax(0, 1fr);
  }
  .field .hint {
    grid-column: 1;
  }
}
.team {
  display: flex;
  flex-wrap: wrap;
  gap: 10px 14px;
  align-items: end;
  margin-bottom: 10px;
}
.team strong {
  flex: 0 0 100%;
}
.team label {
  display: grid;
  gap: 4px;
  min-width: 0;
  font-size: 12px;
  color: var(--muted);
}
.team label.tick {
  display: flex;
  align-items: center;
  gap: 6px;
  padding-bottom: 8px;
  font-size: inherit;
  color: var(--text);
}
.team .wide {
  flex: 1 1 260px;
  max-width: 420px;
}
.team .wide input {
  width: 100%;
}
.team.alliances {
  margin-top: 14px;
}
/* Save stays in reach however long the page is */
.actions {
  position: sticky;
  bottom: -20px; /* the page's own padding: the bar sits on the very edge, nothing showing under it */
  margin: 12px -16px 0;
  padding: 12px 16px;
  border-top: 1px solid var(--border);
  border-radius: 0 0 10px 10px;
  background: var(--panel);
}
.problems {
  margin: 0 0 10px;
  padding-left: 18px;
  color: var(--danger);
}
.made {
  margin-bottom: 12px;
  padding: 2px 14px;
  border: 1px solid var(--accent);
  border-radius: 8px;
  background: color-mix(in srgb, var(--accent) 6%, transparent);
}
.key {
  margin-right: 10px;
  padding: 4px 10px;
  font-size: 18px;
  letter-spacing: 0.05em;
  user-select: all;
}
.ways {
  margin: 0 0 14px;
  padding-left: 18px;
}
.ways li + li {
  margin-top: 4px;
}
</style>
