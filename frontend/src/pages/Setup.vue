<script setup lang="ts">
// The Set up game page: the only place a game is set up. Its pages come from GET /api/game/setup/form and
// are filled in order: each opens once the one before it is approved, what costs the server first (with
// the machine it is weighed against, and the settings recommended for it), and a review last.
//
// Save keeps the draft; Save As Preset keeps the setup under a name, to load again from the top of the
// page; Submit makes the draft the setup a game is given, and shows the pairing key the world is created
// with (POST /api/game/key: the first submit makes it without being asked).
import { computed, nextTick, onMounted, ref, watch } from "vue";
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
  fixed: boolean; // cannot be changed once the world is created
};
type Section = { id: string; label: string; fields: Field[] };
type Form = { sections: Section[]; colours: string[]; max_teams: number; max_alliances: number; defaults: Choices };
type Team = { name: string; colour: string; leader: string; reserved_for: string[] | string; hive: boolean; alliance: number };
type Choices = Record<string, any> & { teams: Team[]; alliance_names: string[] };
type Saved = { saved_at: string | null; choices: Choices; approved: string[]; submitted_at: string | null; submitted_is_draft: boolean };
type Preset = { id: number; name: string; saved_at: string };
type Machine = { threads: number; memory_gb: number | null; game_gb: number; game_gb_known: boolean; read_by: string };
type Impact = { ticking_chunks: number; tick_percent: number; ticks_per_second: number; memory_gb: number; game_gb: number; level: number; level_name: string; settings: Record<string, number> };
type Recommended = { values: Record<string, number>; guessed: string[]; impact: Impact };

const REVIEW = "review";
const LEVELS = ["Low", "Moderate", "High", "Ultra-High"];
const LEVEL_CLASS = ["ok", "", "warn", "err"];
// the size of the game: what the performance settings are weighed against, so changing one un-approves that page
const SIZE = ["max_players", "spectators", "max_starting_spectators"];

const form = ref<Form | null>(null);
const choices = ref<Choices | null>(null);
const approved = ref<string[]>([]);
const savedAt = ref<string | null>(null);
const submittedAt = ref<string | null>(null);
const submittedIsDraft = ref(false);
const page = ref("");
const problems = ref<string[]>([]);
const failed = ref("");
const busy = ref("");
const said = ref(""); // what was just done, in a word, until something changes
const changed = ref(false);
const made = ref(""); // a key just made: shown until the page is left, and never again
const copied = ref(false);
const keyProblem = ref("");
const formBox = ref<HTMLFormElement | null>(null);
const keyBox = ref<HTMLElement | null>(null);

const presets = ref<Preset[]>([]);
const presetProblem = ref("");
const naming = ref(false); // Save As Preset is asking for the name
const presetName = ref("");
const renaming = ref(0);
const newName = ref("");

const machine = ref<Machine | null>(null);
const gameGb = ref(8);
const load = ref(1);
const impact = ref<Impact | null>(null);
const recommended = ref<Recommended | null>(null);

const game = computed(() => status.game);
const fields = computed(() => Object.fromEntries((form.value?.sections ?? []).flatMap((s) => s.fields).map((f) => [f.id, f])));
const steps = computed(() => [...(form.value?.sections ?? []).map((s) => ({ id: s.id, label: s.label })), { id: REVIEW, label: "Review and submit" }]);
const allApproved = computed(() => !!form.value && form.value.sections.every((s) => approved.value.includes(s.id)));

/** The Performance impact column of the first page, for a setting with no sum of its own: why there is
 *  no level to show. */
function impactNote(id: string): string {
  if (SIZE.includes(id) || id === "team-count") return "Multiplies the rest";
  if (id === "pregeneration_radius") return "None once play starts";
  if (id === "chunk_loading_turtles") return "";
  return "Not measured yet";
}

/** A page opens once every page before it is approved; one approved already stays open. */
function open(id: string): boolean {
  if (id === REVIEW) return allApproved.value;
  const ids = form.value!.sections.map((s) => s.id);
  return approved.value.includes(id) || ids.slice(0, ids.indexOf(id)).every((before) => approved.value.includes(before));
}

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

function newTeam(): Team {
  const colour = form.value!.colours.find((c) => !choices.value!.teams.some((t) => t.colour === c)) ?? form.value!.colours[choices.value!.teams.length];
  const name = "Team " + colourName(colour).replace(/\b\w/g, (letter) => letter.toUpperCase());
  return { name, colour, leader: "", reserved_for: "", hive: true, alliance: 0 };
}

/** The number of teams: the first page asks for it, the Teams page says who they are. */
const teamCount = computed({
  get: () => choices.value?.teams.length ?? 1,
  set: (wanted: number) => {
    if (!choices.value || !Number.isInteger(wanted) || wanted < 1 || wanted > form.value!.max_teams) return;
    while (choices.value.teams.length < wanted) choices.value.teams.push(newTeam());
    choices.value.teams.splice(wanted);
    touched(true);
  },
});

function forForm(from: Choices): Choices {
  // lists of names are edited as text, separated by commas; the app takes either
  const copy: Choices = JSON.parse(JSON.stringify(from));
  for (const team of copy.teams) team.reserved_for = (team.reserved_for as string[]).join(", ");
  for (const field of Object.values(fields.value)) if (field.kind === "names") copy[field.id] = copy[field.id].join(", ");
  return copy;
}

/** Something on the page changed. A change to the size of the game un-approves the first page: what was
 *  approved there was weighed against another game. */
function touched(size = false) {
  changed.value = true;
  said.value = "";
  if (size) approved.value = approved.value.filter((id) => id !== form.value!.sections[0].id);
}

function onInput(event: Event) {
  // only the settings are the draft: the preset's name, the machine's memory and the load aimed for are not
  const target = event.target as HTMLElement;
  if (!target.closest("[data-section]") || ["game-gb", "load"].includes(target.id)) return;
  touched(SIZE.includes(target.id.replace(/^f-/, "")));
}

async function send(path: string, method: string, body?: unknown): Promise<{ ok: boolean; status: number; answer: any }> {
  const response = await fetch(path, { method, headers: body ? { "Content-Type": "application/json" } : undefined, body: body ? JSON.stringify(body) : undefined });
  return { ok: response.ok, status: response.status, answer: await response.json().catch(() => null) };
}

function reasons(answer: any, fallback: string): string[] {
  const detail = answer?.detail;
  if (Array.isArray(detail)) return detail.map((d: any) => (typeof d === "string" ? d : d.msg));
  return [typeof detail === "string" ? detail : fallback];
}

function took(saved: Saved) {
  choices.value = forForm(saved.choices);
  approved.value = saved.approved;
  savedAt.value = saved.saved_at;
  submittedAt.value = saved.submitted_at;
  submittedIsDraft.value = saved.submitted_is_draft;
}

async function loadPage() {
  try {
    const [formAnswer, savedAnswer, machineAnswer] = await Promise.all([fetch("/api/game/setup/form"), fetch("/api/game/setup"), fetch("/api/game/setup/machine")]);
    if (!formAnswer.ok || !savedAnswer.ok) throw new Error();
    form.value = await formAnswer.json();
    took(await savedAnswer.json());
    if (machineAnswer.ok) {
      machine.value = await machineAnswer.json();
      gameGb.value = machine.value!.game_gb;
    }
    page.value = steps.value.find((step) => step.id !== REVIEW && !approved.value.includes(step.id))?.id ?? REVIEW;
    weigh();
    loadPresets();
  } catch {
    failed.value = "The app is not answering.";
  }
}

// ---------------------------------------------------------------- the machine, and what the settings cost it

const size = computed(() => ({
  players: choices.value?.max_players,
  spectators: choices.value?.spectators ? choices.value.max_starting_spectators : 0,
  game_gb: gameGb.value,
}));

// the settings POST /api/game/setup/impact weighs, by id
const WEIGHED = [
  "view_distance",
  "simulation_distance",
  "max_hives",
  "active_chunks_per_team",
  "computer_ms_per_tick",
  "computers_per_team",
  "turtles_per_team",
  "chunk_loading_turtles",
  "chunk_loading_turtles_per_team",
  "geo_scanners_per_team",
  "geo_scans_per_minute_per_team",
  "block_scan_cooldown",
  "environment_detectors_per_team",
  "environment_scans_per_minute_per_team",
  "entity_scan_cooldown",
  "scan_max_radius",
];

let weighing = 0;
async function weigh() {
  const now = choices.value;
  if (!now) return;
  const mine = ++weighing;
  try {
    const { ok, answer } = await send("/api/game/setup/impact", "POST", {
      ...size.value,
      teams: teamCount.value,
      ...Object.fromEntries(WEIGHED.map((id) => [id, now[id]])),
    });
    if (mine === weighing) impact.value = ok ? answer : null; // a value out of its range has no cost to show
  } catch {
    if (mine === weighing) impact.value = null;
  }
}
watch(
  () => [size.value, teamCount.value, ...WEIGHED.map((id) => choices.value?.[id])],
  () => weigh(),
  { deep: true },
);

async function recommend() {
  problems.value = [];
  const { ok, answer } = await send("/api/game/setup/recommend", "POST", { ...size.value, teams: teamCount.value, load: load.value }).catch(() => ({ ok: false, answer: null }));
  if (ok) recommended.value = answer;
  else problems.value = reasons(answer, "No recommendation could be made: check the players and spectators above.");
}

function useRecommended() {
  Object.assign(choices.value!, recommended.value!.values);
  recommended.value = null;
  touched();
  said.value = "Recommended settings filled in below";
}

// ---------------------------------------------------------------- saving, approving, submitting

/** Whether a setting has a value it cannot have. The browser can only point at one that is on screen, so
 *  the page it is on is opened first. `within` keeps the check to one page. */
async function pointAtInvalid(within?: string): Promise<boolean> {
  const wrong = formBox.value!.querySelector<HTMLInputElement>(within ? `[data-section="${within}"] :invalid` : ":invalid");
  if (!wrong) return false;
  const section = wrong.closest<HTMLElement>("[data-section]")?.dataset.section;
  if (section) page.value = section;
  await nextTick();
  wrong.reportValidity();
  const name = wrong.closest(".row")?.querySelector(".config")?.firstChild?.textContent?.trim() || wrong.closest("label")?.firstChild?.textContent?.trim();
  problems.value = [`${name ? name + ": " : ""}${wrong.validationMessage}`];
  return true;
}

async function save(): Promise<boolean> {
  problems.value = [];
  if (busy.value || (await pointAtInvalid())) return false;
  busy.value = "save";
  try {
    const { ok, answer } = await send("/api/game/setup", "PUT", { ...choices.value, approved: approved.value });
    if (!ok) {
      problems.value = reasons(answer, "It was not saved.");
      return false;
    }
    took(answer);
    changed.value = false;
    said.value = "Saved";
    return true;
  } catch {
    problems.value = ["It was not saved: the app is not answering. Try again."];
    return false;
  } finally {
    busy.value = "";
  }
}

async function approve(id: string) {
  problems.value = [];
  if (await pointAtInvalid(id)) return;
  const before = approved.value;
  if (!before.includes(id)) approved.value = [...before, id];
  if (!(await save())) {
    approved.value = before;
    return;
  }
  const ids = steps.value.map((step) => step.id);
  page.value = ids[ids.indexOf(id) + 1];
  formBox.value?.scrollIntoView({ block: "start" });
}

async function submit() {
  if (!allApproved.value) {
    problems.value = ["Approve every page first: " + form.value!.sections.filter((s) => !approved.value.includes(s.id)).map((s) => s.label).join(", ") + "."];
    return;
  }
  if (!(await save())) return;
  busy.value = "submit";
  try {
    const { ok, answer } = await send("/api/game/setup/submit", "POST");
    if (!ok) {
      problems.value = reasons(answer, "It was not submitted.");
      return;
    }
    took(answer);
    said.value = "Submitted";
  } catch {
    problems.value = ["It was not submitted: the app is not answering. Try again."];
    return;
  } finally {
    busy.value = "";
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
  touched(true);
}

// ---------------------------------------------------------------- presets

async function loadPresets() {
  try {
    const { ok, answer } = await send("/api/game/presets", "GET");
    if (ok) presets.value = answer;
  } catch {
    /* the page works without them */
  }
}

async function saveAsPreset() {
  presetProblem.value = "";
  problems.value = [];
  if (!presetName.value.trim()) {
    problems.value = ["A preset needs a name."];
    return;
  }
  if (await pointAtInvalid()) return;
  const { ok, answer } = await send("/api/game/presets", "POST", { name: presetName.value, choices: choices.value }).catch(() => ({ ok: false, answer: null }));
  if (!ok) {
    problems.value = reasons(answer, "The preset was not saved: the app is not answering.");
    return;
  }
  naming.value = false;
  presetName.value = "";
  said.value = `Saved as the preset "${answer.name}"`;
  await loadPresets();
}

async function usePreset(preset: Preset) {
  presetProblem.value = "";
  if (changed.value && !confirm(`Load "${preset.name}"? The changes you have not saved are replaced.`)) return;
  const { ok, answer } = await send(`/api/game/presets/${preset.id}`, "GET").catch(() => ({ ok: false, answer: null }));
  if (!ok) {
    presetProblem.value = reasons(answer, "The preset could not be loaded.")[0];
    return loadPresets();
  }
  const seed = choices.value!.seed; // a preset has none: the one typed here stays
  choices.value = forForm({ ...answer.choices, seed });
  approved.value = form.value!.sections.map((s) => s.id); // a preset is a setup that was approved once
  page.value = REVIEW;
  changed.value = true;
  said.value = `"${preset.name}" loaded: look it over, then Save or Submit`;
}

async function updatePreset(preset: Preset) {
  presetProblem.value = "";
  if (!confirm(`Replace the settings of "${preset.name}" with the ones on this page?`)) return;
  if (await pointAtInvalid()) return;
  const { ok, answer } = await send(`/api/game/presets/${preset.id}`, "PUT", { choices: choices.value }).catch(() => ({ ok: false, answer: null }));
  if (!ok) presetProblem.value = reasons(answer, "The preset was not updated.").join(" ");
  else said.value = `"${preset.name}" updated`;
  await loadPresets();
}

async function renamePreset(preset: Preset) {
  presetProblem.value = "";
  const { ok, answer } = await send(`/api/game/presets/${preset.id}`, "PUT", { name: newName.value }).catch(() => ({ ok: false, answer: null }));
  if (!ok) {
    presetProblem.value = reasons(answer, "The preset was not renamed.")[0];
    return;
  }
  renaming.value = 0;
  await loadPresets();
}

async function deletePreset(preset: Preset) {
  presetProblem.value = "";
  if (!confirm(`Delete the preset "${preset.name}"? The setup on this page is not touched.`)) return;
  await send(`/api/game/presets/${preset.id}`, "DELETE").catch(() => null);
  await loadPresets();
}

// ---------------------------------------------------------------- the review, and the key

function shown(field: Field): string {
  const value = choices.value![field.id];
  if (field.kind === "flag") return value ? "Yes" : "No";
  if (field.kind === "choice") return field.options[value] ?? String(value);
  if (field.kind === "many") return value.length ? value.map((v: string) => field.options[v]).join(", ") : "None";
  if (field.id === "seed") return value || "Random";
  return value === "" ? "None" : String(value);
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

onMounted(() => {
  loadPage();
  look();
});
</script>

<template>
  <main class="page">
    <header class="page-head">
      <h1>Set up game</h1>
      <p v-if="failed" class="err">{{ failed }}</p>
      <p v-else-if="form && choices">
        Fill the pages in order and approve each to open the next. <strong>Save</strong> keeps your work as a draft;
        <strong>Submit</strong> makes it the setup the game is created from. A setting marked
        <span class="lock" role="img" aria-label="Fixed once the world is created">🔒</span> cannot be changed once the world is created; the rest
        can still be changed from the game while it runs.
      </p>
      <p v-else>Loading…</p>
    </header>

    <template v-if="form && choices">
      <section v-if="presets.length" class="card">
        <h2>Presets</h2>
        <p v-if="presetProblem" class="err" role="alert">{{ presetProblem }}</p>
        <ul class="presets">
          <li v-for="preset in presets" :key="preset.id">
            <form v-if="renaming === preset.id" class="btns" @submit.prevent="renamePreset(preset)">
              <input v-model="newName" maxlength="60" required :aria-label="`New name for ${preset.name}`" />
              <button type="submit" class="secondary small">Save name</button>
              <button type="button" class="secondary small" @click="renaming = 0">Cancel</button>
            </form>
            <template v-else>
              <span class="preset-name">
                <strong>{{ preset.name }}</strong>
                <span class="hint">saved {{ new Date(preset.saved_at).toLocaleDateString() }}</span>
              </span>
              <span class="btns">
                <button type="button" class="primary small" @click="usePreset(preset)">Load</button>
                <button type="button" class="secondary small" title="Replace its settings with the ones on this page" @click="updatePreset(preset)">Update</button>
                <button type="button" class="secondary small" @click="renaming = preset.id; newName = preset.name">Rename</button>
                <button type="button" class="secondary small danger" @click="deletePreset(preset)">Delete</button>
              </span>
            </template>
          </li>
        </ul>
        <p class="hint">Loading a preset fills every page in with its settings, keeping the seed typed here. Nothing is saved until you choose Save or Submit.</p>
      </section>

      <form ref="formBox" class="card" novalidate @submit.prevent="submit" @input="onInput" @change="onInput">
        <nav class="steps" aria-label="Pages of settings">
          <button
            v-for="(step, index) in steps"
            :key="step.id"
            type="button"
            :class="{ active: page === step.id, done: approved.includes(step.id) }"
            :aria-current="page === step.id ? 'step' : undefined"
            :disabled="!open(step.id)"
            :title="open(step.id) ? undefined : 'Approve the pages before it first'"
            @click="page = step.id"
          >
            <span class="n">{{ approved.includes(step.id) ? "✓" : open(step.id) ? index + 1 : "🔒" }}</span>
            {{ step.label }}
          </button>
        </nav>

        <template v-for="section in form.sections" :key="section.id">
          <div v-show="page === section.id" :data-section="section.id">
            <template v-if="section.id === 'performance'">
              <div class="machine">
                <div class="panel">
                  <h3>This machine</h3>
                  <dl v-if="machine" class="facts">
                    <div>
                      <dt>Processor</dt>
                      <dd>{{ machine.threads }} threads</dd>
                    </div>
                    <div>
                      <dt>Memory</dt>
                      <dd>{{ machine.memory_gb ? machine.memory_gb + " GB" : "not known" }}</dd>
                    </div>
                    <div>
                      <dt><label for="game-gb">Memory for the game (GB)</label></dt>
                      <dd><input id="game-gb" v-model.number="gameGb" type="number" min="1" max="1024" required /></dd>
                    </div>
                  </dl>
                  <p class="hint">
                    <template v-if="machine?.read_by === 'menu'">Read by the HiveCraft menu when it started the app. </template>
                    <template v-else>The HiveCraft menu did not read this machine: these are what the app itself can see. </template>
                    <template v-if="machine && !machine.game_gb_known">The memory for the game is a guess: set it to what the game is given. </template>
                    A reading of the machine, not a measurement of the game.
                  </p>
                </div>

                <div class="panel">
                  <h3>Predicted load</h3>
                  <template v-if="impact">
                    <p class="load">
                      <span class="badge big" :class="LEVEL_CLASS[impact.level]">{{ impact.level_name }}</span>
                      <span>{{ impact.tick_percent }}% of each tick · {{ impact.ticks_per_second }} ticks a second · {{ impact.memory_gb }} of {{ impact.game_gb }} GB</span>
                    </p>
                    <div class="bar" role="img" :aria-label="`Predicted load: ${impact.level_name}`">
                      <span v-for="(name, index) in LEVELS" :key="name" :class="[LEVEL_CLASS[index] || 'mid', { on: index <= impact.level }]" />
                    </div>
                  </template>
                  <p v-else class="muted">Shown once every value on this page is one it can have.</p>
                  <p class="hint">A full game at its worst: everyone online and far apart, every turtle and scanner busy. Rough sums from one machine's measurements.</p>
                </div>

                <div class="panel">
                  <h3>Recommended settings</h3>
                  <div class="btns">
                    <label for="load">Server load to aim for</label>
                    <select id="load" v-model.number="load">
                      <option v-for="(name, index) in LEVELS" :key="name" :value="index">{{ name }}</option>
                    </select>
                    <button type="button" class="primary" @click="recommend">Determine recommended settings</button>
                  </div>
                  <p class="hint">For the teams, players and spectators below, on this machine. An aim, not a limit.</p>
                </div>
              </div>

              <div v-if="recommended" class="recommended">
                <div class="row-between">
                  <strong>
                    Recommended for {{ teamCount }} {{ teamCount === 1 ? "team" : "teams" }}, {{ size.players }} players<template v-if="size.spectators">, {{ size.spectators }} spectators</template>:
                    <span class="badge" :class="LEVEL_CLASS[recommended.impact.level]">{{ recommended.impact.level_name }}</span>
                  </strong>
                  <span class="btns">
                    <button type="button" class="primary" @click="useRecommended">Use these</button>
                    <button type="button" class="secondary" @click="recommended = null">Dismiss</button>
                  </span>
                </div>
                <ul>
                  <li v-for="(value, id) in recommended.values" :key="id">
                    {{ fields[id].label }}: <strong>{{ value }}</strong>
                    <span v-if="choices[id] !== value" class="muted">(now {{ choices[id] }})</span>
                    <span v-if="recommended.guessed.includes(String(id))" class="hint">first guess</span>
                  </li>
                </ul>
                <p class="hint">Settings marked first guess go by the load alone: what they cost has not been measured yet.</p>
              </div>
            </template>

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
              </div>
              <p class="hint">How many teams there are is on the first page, with the size of the game.</p>
              <div v-if="choices.alliances" class="panel team alliances">
                <strong>Alliance names</strong>
                <label v-for="n in form.max_alliances" :key="n">Alliance {{ n }} <input v-model="choices.alliance_names[n - 1]" maxlength="40" /></label>
              </div>
              <h3>Rules for teams</h3>
            </template>

            <div class="table" :class="{ weighed: section.id === 'performance' }" role="table">
              <div class="row head" role="row">
                <span class="fixed" role="columnheader" aria-label="Fixed once the world is created"></span>
                <span role="columnheader">Config</span>
                <span role="columnheader">Value</span>
                <span v-if="section.id === 'performance'" role="columnheader" title="What the setting alone is predicted to cost this machine">Performance impact</span>
                <span role="columnheader">Description</span>
              </div>
              <div v-if="section.id === 'performance'" class="row" role="row">
                <span class="fixed" role="cell"><span class="lock" role="img" aria-label="Fixed once the world is created" title="Cannot be changed once the world is created">🔒</span></span>
                <label class="config" for="team-count" role="cell">Teams in the game</label>
                <div class="value" role="cell"><input id="team-count" v-model.number="teamCount" type="number" min="1" :max="form.max_teams" required /></div>
                <div class="impact muted" role="cell">{{ impactNote("team-count") }}</div>
                <p class="description" role="cell">How many teams play. Who they are is on the Teams page.</p>
              </div>
              <template v-for="field in section.fields" :key="field.id">
                <div v-if="applies(field)" class="row" :class="{ under: field.when }" role="row">
                  <span class="fixed" role="cell"><span v-if="field.fixed" class="lock" role="img" aria-label="Fixed once the world is created" title="Cannot be changed once the world is created">🔒</span></span>
                  <component :is="field.kind === 'many' ? 'span' : 'label'" class="config" :for="field.kind === 'many' ? undefined : 'f-' + field.id" role="cell">
                    {{ field.label }}
                  </component>
                  <div class="value" role="cell">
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
                  <div v-if="section.id === 'performance'" class="impact" role="cell">
                    <span
                      v-if="impact && field.id in impact.settings"
                      class="badge"
                      :class="LEVEL_CLASS[impact.settings[field.id]]"
                      :title="`What this setting alone is predicted to cost: ${LEVELS[impact.settings[field.id]]}`"
                      >{{ LEVELS[impact.settings[field.id]] }}</span
                    >
                    <span v-else class="muted">{{ impactNote(field.id) }}</span>
                  </div>
                  <p class="description" role="cell">{{ field.help }}</p>
                </div>
              </template>
            </div>

            <div class="approve">
              <span v-if="approved.includes(section.id)" class="ok">✓ Approved</span>
              <span v-else class="muted">Not approved yet</span>
              <button type="button" class="primary" :disabled="!!busy" @click="approve(section.id)">
                {{ approved.includes(section.id) ? "Continue" : "Approve and continue" }}
              </button>
            </div>
          </div>
        </template>

        <div v-show="page === REVIEW" class="review">
          <p>Everything the game will be created with. Go back to a page to change it, then <strong>Submit</strong>.</p>
          <section v-for="section in form.sections" :key="section.id">
            <h3>
              {{ section.label }}
              <button type="button" class="secondary small" @click="page = section.id">Change</button>
            </h3>
            <dl class="facts">
              <div v-if="section.id === 'performance'">
                <dt>Teams in the game</dt>
                <dd>{{ teamCount }}</dd>
              </div>
              <div v-if="section.id === 'teams'">
                <dt>Teams</dt>
                <dd>{{ choices.teams.map((team) => team.name).join(", ") }}</dd>
              </div>
              <template v-for="field in section.fields" :key="field.id">
                <div v-if="applies(field)">
                  <dt>{{ field.label }}</dt>
                  <dd>{{ shown(field) }}</dd>
                </div>
              </template>
            </dl>
          </section>
        </div>

        <div class="actions">
          <ul v-if="problems.length" class="problems" role="alert">
            <li v-for="problem in problems" :key="problem">{{ problem }}</li>
          </ul>
          <div v-if="naming" class="btns naming">
            <label for="preset-name">Name the preset</label>
            <input id="preset-name" v-model="presetName" maxlength="60" placeholder="for example: 4 teams, weekend game" @keydown.enter.prevent="saveAsPreset" />
            <button type="button" class="primary" @click="saveAsPreset">Save preset</button>
            <button type="button" class="secondary" @click="naming = false">Cancel</button>
          </div>
          <div class="btns">
            <button type="submit" class="primary" :disabled="!!busy || !allApproved" :title="allApproved ? undefined : 'Approve every page first'">
              {{ busy === "submit" ? "Submitting…" : "Submit" }}
            </button>
            <button type="button" class="secondary" :disabled="!!busy" @click="save">{{ busy === "save" ? "Saving…" : "Save" }}</button>
            <button type="button" class="secondary" :disabled="!!busy" @click="naming = true">Save As Preset</button>
            <button type="button" class="secondary" @click="reset">Starting values</button>
            <span v-if="changed" class="warn">Not saved yet</span>
            <span v-else-if="said" class="ok">{{ said }}</span>
            <span v-else-if="savedAt" class="hint">Draft saved {{ new Date(savedAt).toLocaleString() }}</span>
            <span v-else class="hint">Nothing saved yet: these are the starting values.</span>
            <span v-if="submittedAt && (!submittedIsDraft || changed)" class="hint">· differs from the setup submitted {{ new Date(submittedAt).toLocaleString() }}</span>
            <span v-else-if="submittedAt && said !== 'Submitted'" class="hint">· submitted {{ new Date(submittedAt).toLocaleString() }}</span>
          </div>
        </div>
      </form>

      <section v-if="game" ref="keyBox" class="card">
        <h2>Create the world</h2>
        <p v-if="!submittedAt" class="muted">Submit the setup first. The pairing key to create its world with is shown here after that.</p>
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
form.card {
  padding-bottom: 0;
}
h3 {
  margin: 18px 0 10px;
  font-size: 12px;
  color: var(--muted);
  text-transform: uppercase;
  letter-spacing: 0.06em;
}
.small {
  padding: 3px 9px;
  font-size: 12px;
}
.danger:hover {
  border-color: var(--danger);
  color: var(--danger);
}

/* presets: one line each, its name on the left and what can be done with it on the right */
.presets {
  list-style: none;
  margin: 0 0 10px;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(420px, 1fr));
  gap: 8px;
}
.presets li {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
  padding: 8px 12px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
}
.presets li input {
  background: var(--panel);
}
.preset-name {
  display: flex;
  align-items: baseline;
  gap: 10px;
  min-width: 0;
}

/* the pages, in order: a numbered strip, the open one filled, the approved ones ticked, the rest locked */
.steps {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 14px;
}
.steps button {
  display: flex;
  align-items: center;
  gap: 8px;
  font: inherit;
  padding: 6px 12px 6px 6px;
  background: var(--panel-2);
  color: var(--muted);
  border: 1px solid var(--border);
  border-radius: 999px;
  cursor: pointer;
}
.steps button:hover:not(:disabled) {
  color: var(--text);
  border-color: var(--accent);
}
.steps .n {
  display: inline-grid;
  place-items: center;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--panel);
  border: 1px solid var(--border);
  font-size: 12px;
  font-weight: 600;
}
.steps button.done .n {
  color: var(--ok);
  border-color: var(--ok-line);
}
.steps button.active {
  background: var(--accent);
  border-color: var(--accent);
  color: var(--on-accent);
  font-weight: 600;
}
.steps button.active .n {
  color: var(--text);
  border-color: transparent;
}

/* the first page's three panels: the machine, what the settings cost it, and the recommendation */
.machine {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(320px, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}
.machine .panel {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.machine h3 {
  margin: 0;
}
.machine .hint {
  margin-top: auto;
}
.machine input[type="number"] {
  width: 90px;
}
.load {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin: 0;
}
.badge.big {
  padding: 4px 12px;
  font-size: 13px;
  font-weight: 600;
}
.bar {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 4px;
}
.bar span {
  height: 8px;
  border-radius: 4px;
  background: var(--border);
}
.bar span.on.ok {
  background: var(--ok);
}
.bar span.on.mid {
  background: var(--accent-2);
}
.bar span.on.warn {
  background: var(--accent);
}
.bar span.on.err {
  background: var(--danger);
}
.recommended {
  margin-bottom: 14px;
  padding: 12px 14px;
  border: 1px solid var(--accent);
  border-radius: 8px;
  background: color-mix(in srgb, var(--accent) 6%, transparent);
}
.recommended ul {
  list-style: none;
  margin: 10px 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(330px, 1fr));
  gap: 4px 24px;
}
.recommended li .hint {
  margin-left: 6px;
  font-style: italic;
}

/* the settings: three columns, the same on every page, after a narrow one for the padlock of a setting
   fixed once the world is created */
.row {
  display: grid;
  grid-template-columns: 16px minmax(0, 300px) minmax(0, 380px) minmax(0, 1fr);
  gap: 4px 20px;
  align-items: center;
  padding: 8px 10px;
  border-bottom: 1px solid var(--border);
}
.row.head {
  padding-top: 6px;
  padding-bottom: 6px;
  color: var(--muted);
  font-size: 12px;
  font-weight: 600;
  text-transform: uppercase;
  letter-spacing: 0.06em;
  background: var(--panel-2);
  border: 1px solid var(--border);
  border-radius: 6px;
}
/* a setting that only shows while another has a certain value has its name set in, under that one's; the
   columns stay in line */
.row.under {
  box-shadow: inset 3px 0 0 var(--accent-line);
}
.row.under .config {
  padding-left: 14px;
}
/* the first page has a fourth column: what each setting alone is predicted to cost */
.weighed .row {
  grid-template-columns: 16px minmax(0, 300px) minmax(0, 260px) minmax(0, 170px) minmax(0, 1fr);
}
.impact {
  font-size: 13px;
}
.fixed {
  display: flex;
  justify-content: center;
}
.lock {
  font-size: 12px;
  cursor: help;
}
.page-head .lock {
  margin: 0;
  cursor: default;
}
.value {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  min-width: 0;
}
.value input[type="number"] {
  width: 110px;
}
.value input.text {
  width: 100%;
}
.value select {
  max-width: 100%;
}
.value .option {
  flex: 0 0 100%;
}
.description {
  margin: 0;
  color: var(--muted);
  font-size: 13px;
}
@media (max-width: 900px) {
  .row,
  .weighed .row {
    grid-template-columns: 16px minmax(0, 1fr);
  }
  .row > :not(.fixed) {
    grid-column: 2;
  }
  .row.head {
    display: none;
  }
}
.approve {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 14px;
  padding: 14px 0 4px;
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

.review h3 {
  display: flex;
  align-items: center;
  gap: 10px;
  padding-bottom: 6px;
  border-bottom: 1px solid var(--border);
}
.review section {
  margin-bottom: 8px;
}
.review dl.facts {
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
}

/* Submit, Save and Save As Preset stay in reach however long the page is */
.actions {
  position: sticky;
  bottom: -20px; /* the page's own padding: the bar sits on the very edge, nothing showing under it */
  margin: 12px -16px 0;
  padding: 12px 16px;
  border-top: 1px solid var(--border);
  border-radius: 0 0 10px 10px;
  background: var(--panel);
}
.actions .naming {
  margin-bottom: 10px;
}
.actions .naming input {
  width: 320px;
  max-width: 100%;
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
