<script setup lang="ts">
// The Set up game page: the only place a game is set up. Above everything is the size of the game (hives,
// teams, players, spectators), which every page below is read against. The pages come from GET
// /api/game/setup/form and are filled in order: Continue approves a page and opens the next, what costs
// the server first (with the machine it is weighed against, and the settings recommended for it), and a
// review last.
//
// Save keeps the draft; Save As Preset keeps the setup under a name, to load again from the top of the
// page; Submit makes the draft the setup a game is given, once every page is approved, and shows the
// pairing key the world is created with (POST /api/game/key: the first submit makes it without being asked).
// Opened as /setup?new=1 (Set up new, on the home page) it starts from the starting values with nothing
// approved.
//
// Opened as /setup?world=1 (Change settings, on a created world's row of the home page) it is the setup that
// world runs, to change what can still be changed: every setting without a tick under Changeable is greyed
// out, and Save changes sends the rest (PUT /api/game/settings). A running game is handed some at once; the
// others it takes when it restarts, and is held until then.
import { computed, nextTick, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import FieldInput from "../components/FieldInput.vue";
import TeamsEditor from "../components/TeamsEditor.vue";
import { look, status } from "../status";

type Field = {
  id: string;
  kind: "number" | "choice" | "many" | "picks" | "flag" | "text" | "list";
  label: string;
  help: string;
  says: Record<string, string>; // what a value of it means, by the value as text
  start: unknown;
  low: number | null;
  high: number | null;
  step: number | null;
  options: Record<string, string>;
  when: Record<string, unknown[]> | null;
  before_world: boolean;
  changeable: boolean; // can still be changed once the world is created
  live: boolean;
  heading: string | null; // starts a group of settings: its box's name, or "" for only a line above it
};
type Section = { id: string; label: string; intro: string; fields: Field[] };
type Form = { size: Field[]; sections: Section[]; colours: string[]; max_teams: number; max_alliances: number; alliance_names: string[]; defaults: Choices };
type TeamFile = { id: number; name: string } | null;
type Team = { name: string; colour: string; leader: string; reserved_for: string[] | string; hive: boolean; alliance: number; flag: TeamFile; anthem: TeamFile; war_cry: TeamFile };
type Choices = Record<string, any> & { teams: Team[]; alliance_names: string[]; starting_players: string[]; defeated_team: { flag: TeamFile; war_cry: TeamFile } };
type Saved = { saved: boolean; saved_at: string | null; choices: Choices; approved: string[]; submitted_at: string | null; submitted_is_draft: boolean };
type Preset = { id: number; name: string; saved_at: string };
type Machine = { threads: number; memory_gb: number | null; game_gb: number; game_gb_known: boolean; read_by: string; pregeneration_chunks_per_second: number };
type Impact = { ticking_chunks: number; tick_percent: number; ticks_per_second: number; memory_gb: number; game_gb: number; level: number; level_name: string; settings: Record<string, number> };
type Recommended = { values: Record<string, number>; guessed: string[]; impact: Impact };

const REVIEW = "review";
const LEVELS = ["Low", "Moderate", "High", "Ultra-High"];
const LEVEL_CLASS = ["ok", "", "warn", "err"];

const route = useRoute();
const router = useRouter();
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
const fresh = ref(""); // a new setup was started over a saved draft: the draft's world name, until Save
const made = ref(""); // a key just made: shown until the page is left, and never again
const copied = ref(false);
const keyProblem = ref("");
const formBox = ref<HTMLFormElement | null>(null);
const keyBox = ref<HTMLElement | null>(null);

const players = ref<string[]>([]); // the players added to the app: the ones allowed to log in to it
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
// a created world's settings: what is fixed is greyed out, and only the rest is sent
const worldMode = route.query.world !== undefined;
const sentAs = ref<Record<string, string>>({}); // each changeable setting as the app has it, to send only what differs

/** Whether a setting cannot be changed here: it is fixed once its world is created. */
function fixed(field: Field): boolean {
  return worldMode && !field.changeable;
}
const fields = computed(() => Object.fromEntries([...(form.value?.size ?? []), ...(form.value?.sections ?? []).flatMap((s) => s.fields)].map((f) => [f.id, f])));
const steps = computed(() => [...(form.value?.sections ?? []).map((s) => ({ id: s.id, label: s.label })), { id: REVIEW, label: worldMode ? "Review" : "Review and submit" }]);
const allApproved = computed(() => !!form.value && form.value.sections.every((s) => approved.value.includes(s.id)));
const hiveTeams = computed(() => choices.value?.teams.filter((team) => team.hive).length ?? 0);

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

/** A setting that belongs to one way to win is set beside that way, in its row, and has no row of its own;
 *  so is a setting that hangs on one of those. */
function beside(field: Field): boolean {
  return !!field.when && Object.keys(field.when).some((other) => fields.value[other].kind === "many" || beside(fields.value[other]));
}

/** Whether a setting belongs to this way to win: straight, or through a setting that does. */
function belongs(field: Field, many: Field, option: string): boolean {
  if (!field.when) return false;
  if (field.when[many.id]) return field.when[many.id].includes(option);
  return Object.keys(field.when).some((other) => belongs(fields.value[other], many, option));
}

function besideOf(many: Field, option: string): Field[] {
  return Object.values(fields.value).filter((f) => belongs(f, many, option) && applies(f));
}

/** A page's settings in their groups: a setting with a heading starts one. A named group is drawn as a box. */
function groups(section: Section): { heading: string | null; fields: Field[] }[] {
  const found: { heading: string | null; fields: Field[] }[] = [];
  for (const field of section.fields) {
    if (field.heading !== null || !found.length) found.push({ heading: field.heading, fields: [] });
    found[found.length - 1].fields.push(field);
  }
  return found;
}

function count(n: number, one: string, many = one + "s") {
  return `${n.toLocaleString()} ${n === 1 ? one : many}`;
}

function about(seconds: number): string {
  if (seconds < 90) return `about ${Math.max(5, Math.round(seconds / 5) * 5)} seconds`;
  if (seconds < 5400) return `about ${count(Math.round(seconds / 60), "minute")}`;
  return `about ${(seconds / 3600).toFixed(1)} hours`;
}

/** What spawn zone generation comes to with the spawning, teams and players chosen: how much world is made
 *  before play starts, and how long that takes at the speed measured. */
const zoneWords = computed(() => {
  const now = choices.value!;
  const radius = Number(now.pregeneration_radius);
  if (!radius) return "Now 0: nothing is made ahead. The world is made as players explore it, which slows the game while they do.";
  const side = radius * 2;
  const chunks = Math.round(side / 16) ** 2;
  const rate = machine.value?.pregeneration_chunks_per_second ?? 44;
  const each = `${side.toLocaleString()} × ${side.toLocaleString()} blocks (${count(chunks, "chunk")}, ${about(chunks / rate)})`;
  const all = (zones: number) => `${count(zones * chunks, "chunk")}, ${about((zones * chunks) / rate)} in all`;
  let words: string;
  if (now.spawning === "teams") words = teamCount.value === 1 ? `Now: one team zone of ${each}.` : `Now: ${teamCount.value} team zones of ${each} each: ${all(teamCount.value)}.`;
  else if (now.spawning === "shared") words = `Now: one zone for everyone, of ${each}.`;
  else words = `Now: a zone of ${each} for each starting player: ${all(now.max_players)} if all ${now.max_players} start.`;
  return words + " Times are estimates from one machine's measurement.";
});

/** What the setting's present value means: the words that change as the value does. */
function says(field: Field): string {
  if (field.id === "pregeneration_radius") return zoneWords.value;
  return field.kind === "many" ? "" : (field.says[String(choices.value![field.id])] ?? "");
}

/** Under each number of the size of the game: what it comes to with the others. */
function sizeNote(id: string): string {
  const now = choices.value!;
  const teams = teamCount.value;
  if (id === "max_hives") return hiveTeams.value === teams ? `Every team may have a hive.` : `${hiveTeams.value} of ${count(teams, "team")} may have a hive: which, on the Teams page.`;
  if (id === "teams") return "Who they are is on the Teams page.";
  if (id === "max_players") {
    const room = teams * now.max_players_per_team;
    return room < now.max_players
      ? `Only ${room} fit: ${count(teams, "team")} of ${now.max_players_per_team} at most. Raise Max Players on one team (Teams page).`
      : `Across ${count(teams, "team")}, ${now.max_players_per_team} at most on one.`;
  }
  return now.max_starting_spectators ? `${count(now.max_starting_spectators, "spectator")} may watch, on top of the players.` : "0: spectators are not allowed.";
}

function colourName(colour: string) {
  return colour.replace("_", " ");
}

function newTeam(): Team {
  const colour = form.value!.colours.find((c) => !choices.value!.teams.some((t) => t.colour === c)) ?? form.value!.colours[choices.value!.teams.length];
  const name = "Team " + colourName(colour).replace(/\b\w/g, (letter) => letter.toUpperCase());
  return { name, colour, leader: "", reserved_for: "", hive: hiveTeams.value < choices.value!.max_hives, alliance: 0, flag: null, anthem: null, war_cry: null };
}

/** The number of teams: set above the pages; the Teams page says who they are. */
const teamCount = computed({
  get: () => choices.value?.teams.length ?? 1,
  set: (wanted: number) => {
    if (!choices.value || !Number.isInteger(wanted) || wanted < 1 || wanted > form.value!.max_teams) return;
    while (choices.value.teams.length < wanted) choices.value.teams.push(newTeam());
    choices.value.teams.splice(wanted);
  },
});

/** The hives at most were changed above the pages: the teams below follow. Fewer than the teams that may
 *  have one, and the last of those lose theirs; more, and the first teams without one are given theirs. */
function fitHives() {
  const now = choices.value!;
  const most = Number(now.max_hives);
  if (!Number.isInteger(most) || most < 1) return;
  for (let index = now.teams.length - 1; index >= 0 && hiveTeams.value > most; index--) now.teams[index].hive = false;
  for (const team of now.teams) if (hiveTeams.value < most && !team.hive) team.hive = true;
}

function forForm(from: Choices): Choices {
  // a team's kept places are edited as text, separated by commas; the app takes either
  const copy: Choices = JSON.parse(JSON.stringify(from));
  for (const team of copy.teams) team.reserved_for = (team.reserved_for as string[]).join(", ");
  for (const field of Object.values(fields.value)) if (field.kind === "list") copy[field.id] = copy[field.id].join(", ");
  return copy;
}

/** Something on the page changed. A change to the size of the game un-approves the first page: what was
 *  approved there was weighed against another game. */
function touched(size = false) {
  changed.value = true;
  said.value = "";
  // a team ticked to have a hive beyond the most there may be raises the most: the two are never apart
  if (choices.value && hiveTeams.value > choices.value.max_hives) choices.value.max_hives = hiveTeams.value;
  if (size && !worldMode) approved.value = approved.value.filter((id) => id !== form.value!.sections[0].id);
}

function onInput(event: Event) {
  // only the settings are the draft: the preset's name, the machine's memory and the load aimed for are not
  const target = event.target as HTMLElement;
  const section = target.closest<HTMLElement>("[data-section]")?.dataset.section;
  if (!section || ["game-gb", "load"].includes(target.id)) return;
  if (target.id === "f-max_hives") fitHives();
  touched(section === "size");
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

/** The world's setup as the app has it: every page counts as approved, and nothing is changed yet. */
function tookWorld(setup: Choices) {
  choices.value = forForm(setup);
  approved.value = form.value!.sections.map((section) => section.id);
  sentAs.value = Object.fromEntries(Object.values(fields.value).filter((field) => field.changeable).map((field) => [field.id, JSON.stringify(choices.value![field.id])]));
  changed.value = false;
}

/** Save changes, for a created world: sends what was changed of what can be, and says how the world takes it. */
async function saveWorld() {
  problems.value = [];
  if (busy.value || (await pointAtInvalid())) return;
  const values = Object.fromEntries(Object.keys(sentAs.value).filter((id) => JSON.stringify(choices.value![id]) !== sentAs.value[id]).map((id) => [id, choices.value![id]]));
  if (!Object.keys(values).length) {
    changed.value = false;
    said.value = "Nothing was changed";
    return;
  }
  busy.value = "save";
  try {
    const { ok, answer } = await send("/api/game/settings", "PUT", { values });
    if (!ok) {
      problems.value = reasons(answer, "It was not saved.");
      return;
    }
    tookWorld(answer.choices);
    said.value = answer.restart
      ? "Saved. The world takes it when it restarts" + (answer.running ? ": its game is held until then" : "")
      : answer.sent
        ? "Saved, and sent to the game"
        : "Saved. The world takes it when it next starts";
    look();
  } catch {
    problems.value = ["It was not saved: the app is not answering. Try again."];
  } finally {
    busy.value = "";
  }
}

async function loadPage() {
  try {
    const [formAnswer, savedAnswer, machineAnswer] = await Promise.all([fetch("/api/game/setup/form"), fetch("/api/game/setup"), fetch("/api/game/setup/machine")]);
    if (!formAnswer.ok || !savedAnswer.ok) throw new Error();
    form.value = await formAnswer.json();
    const saved: Saved = await savedAnswer.json();
    took(saved);
    if (worldMode) {
      // the setup the world runs, which is the submitted one and not a draft changed since
      const response = await fetch("/api/game/settings");
      const world = response.ok ? await response.json() : null;
      if (!world?.submitted) {
        failed.value = "No setup has been submitted yet: there is no world's setup to change.";
        choices.value = null;
        return;
      }
      tookWorld(world.choices);
    }
    if (machineAnswer.ok) {
      machine.value = await machineAnswer.json();
      gameGb.value = machine.value!.game_gb;
    }
    if (route.query.new !== undefined) {
      // Set up new: the starting values, nothing approved. The saved draft stays until this one is saved
      choices.value = forForm(form.value!.defaults);
      approved.value = [];
      changed.value = true;
      fresh.value = saved.saved ? saved.choices.world_name : "";
      router.replace("/setup");
    }
    page.value = form.value!.sections[0].id; // always the first page: the review is where the pages lead, not where they start
    weigh();
    loadPresets();
    fetch("/api/players")
      .then(async (response) => {
        if (response.ok) players.value = (await response.json()).map((player: { username: string }) => player.username);
      })
      .catch(() => null); // the page works without the list
  } catch {
    failed.value = "The app is not answering.";
  }
}

// ---------------------------------------------------------------- the machine, and what the settings cost it

const size = computed(() => ({
  players: choices.value?.max_players,
  spectators: choices.value?.max_starting_spectators,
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

/** The size of the game a recommendation was made for, in words. */
const sizeWords = computed(
  () =>
    `${count(choices.value!.max_hives, "hive")}, ${count(teamCount.value, "team")}, ${count(choices.value!.max_players, "player")}` +
    (choices.value!.max_starting_spectators ? `, ${count(choices.value!.max_starting_spectators, "spectator")}` : ""),
);

async function recommend() {
  problems.value = [];
  const { ok, answer } = await send("/api/game/setup/recommend", "POST", { ...size.value, teams: teamCount.value, max_hives: choices.value!.max_hives, load: load.value }).catch(() => ({ ok: false, answer: null }));
  if (ok) recommended.value = answer;
  else problems.value = reasons(answer, "No recommendation could be made: check the size of the game above.");
}

function useRecommended() {
  // for a created world, only what can still be changed
  Object.assign(choices.value!, Object.fromEntries(Object.entries(recommended.value!.values).filter(([id]) => !fields.value[id] || !fixed(fields.value[id]))));
  recommended.value = null;
  touched();
  said.value = "Recommended settings filled in below";
}

// ---------------------------------------------------------------- saving, approving, submitting

/** Whether a setting has a value it cannot have. The browser can only point at one that is on screen, so
 *  the page it is on is opened first. `within` keeps the check to one page (and the size of the game). */
async function pointAtInvalid(within?: string): Promise<boolean> {
  const wrong = formBox.value!.querySelector<HTMLInputElement>(within ? `[data-section="size"] :invalid, [data-section="${within}"] :invalid` : ":invalid");
  if (!wrong) return false;
  const section = wrong.closest<HTMLElement>("[data-section]")?.dataset.section;
  if (section && section !== "size") page.value = section;
  await nextTick();
  wrong.reportValidity();
  const name = wrong.closest(".row, .size-cell")?.querySelector(".config")?.textContent?.trim() || wrong.closest("label")?.firstChild?.textContent?.trim();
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
    fresh.value = "";
    said.value = "Saved";
    return true;
  } catch {
    problems.value = ["It was not saved: the app is not answering. Try again."];
    return false;
  } finally {
    busy.value = "";
  }
}

/** Continue: approves the page, saves, and opens the next. */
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
    problems.value = ["Continue through every page first: " + form.value!.sections.filter((s) => !approved.value.includes(s.id)).map((s) => s.label).join(", ") + "."];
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
  // a world that exists keeps its key: it takes the new setup when it restarts, and is held until then
  const world = game.value?.world;
  if (world) said.value = `Submitted. ${world.name || "The world"} takes what changed when it restarts${world.online ? " (its game is held until then, unless only live settings changed)" : ""}. Its pairing key stays the same.`;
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
  page.value = form.value!.sections[0].id;
  changed.value = true;
  fitHives();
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

/** A team in the review: who leads it, who it keeps a place for, and what it has. */
function teamWords(team: Team): string {
  const now = choices.value!;
  const parts = [team.leader ? `led by ${team.leader}` : "leader chosen at random"];
  if (String(team.reserved_for).trim()) parts.push(`places kept for ${team.reserved_for}`);
  if (now.alliances && team.alliance) parts.push(`in ${now.alliance_names[team.alliance - 1]}`);
  parts.push(team.hive ? "may have a hive" : "no hive");
  const files = [team.flag && "flag", team.anthem && "anthem", team.war_cry && "war cry"].filter(Boolean);
  if (files.length) parts.push(files.join(", "));
  return parts.join(" · ");
}

function shown(field: Field): string {
  const value = choices.value![field.id];
  if (field.kind === "flag") return value ? "Yes" : "No";
  if (field.kind === "choice") return field.options[value] ?? String(value);
  if (field.kind === "many" || field.kind === "picks") return value.length ? value.map((v: string) => field.options[v]).join(", ") : "None";
  if (field.id === "seed") return value || "Random";
  return value === "" ? "None" : String(value);
}

/** Makes a pairing key. A key there already is replaced. The host is asked first where that costs something:
 *  a world is paired with the old key, or the old key is on this page to be copied. A key made on an earlier
 *  visit that no world has used cannot be shown again, so there is nothing on the page to lose by replacing it. */
async function makeKey() {
  keyProblem.value = "";
  await look(); // the world may have been paired since this page was opened
  const world = game.value?.world;
  const warning = world
    ? `Make a new key? "${world.name}" is unpaired, and its game freezes until you type the new key into it.`
    : made.value
      ? "Make a new key? The one shown now stops working."
      : "";
  if (warning && !confirm(warning)) return;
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
      <h1>{{ worldMode ? `Settings of ${choices?.world_name || "the world"}` : "Set up game" }}</h1>
      <p v-if="failed" class="err">{{ failed }}</p>
      <p v-else-if="form && choices && worldMode">
        This world is created, so most of its setup is fixed: what teams and players build and plan against. A
        <span class="tick">✓</span> under Changeable marks what can still be changed; everything else is greyed out.
        <strong>Save changes</strong> sends what you changed. The distances and the limits on computers, turtles and scanners reach a running
        game within seconds, and the daily limits on declarations and posts count at once; anything else is taken when the world restarts, and its game
        is held until then.
        <RouterLink to="/">Back to the home page</RouterLink>
      </p>
      <p v-else-if="form && choices">
        Set the size of the game, then fill the pages in order: <strong>Continue</strong> approves a page and opens the next.
        <strong>Save</strong> keeps your work as a draft; <strong>Submit</strong> makes it the setup the game is created from, once every page
        is approved. Under Changeable, a <span class="tick">✓</span> marks a setting that can still be changed once the world is created and a
        <span class="cross">✕</span> one that is fixed from then on.
      </p>
      <p v-else>Loading…</p>
    </header>

    <template v-if="form && choices">
      <section v-if="presets.length && !worldMode" class="card">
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

      <form ref="formBox" class="card" novalidate @submit.prevent="worldMode ? saveWorld() : submit()" @input="onInput" @change="onInput">
        <p v-if="fresh" class="fresh" role="status">
          A new setup, from the starting values. Your saved draft <strong>{{ fresh }}</strong> is replaced when you Save or Continue;
          <a href="/setup">go back to it</a> instead.
        </p>

        <div class="size" data-section="size">
          <div v-for="field in [form.size[0]]" :key="field.id" class="size-cell">
            <label class="config" :for="'f-' + field.id">{{ field.label }}</label>
            <input :id="'f-' + field.id" v-model.number="choices[field.id]" type="number" :min="field.low!" :max="field.high!" :disabled="fixed(field)" required />
            <p class="hint">{{ sizeNote(field.id) }}</p>
          </div>
          <div class="size-cell">
            <label class="config" for="team-count">Max Teams in the Game</label>
            <input id="team-count" v-model.number="teamCount" type="number" min="1" :max="form.max_teams" :disabled="worldMode" required />
            <p class="hint">{{ sizeNote("teams") }}</p>
          </div>
          <div v-for="field in form.size.slice(1)" :key="field.id" class="size-cell">
            <label class="config" :for="'f-' + field.id">{{ field.label }}</label>
            <input :id="'f-' + field.id" v-model.number="choices[field.id]" type="number" :min="field.low!" :max="field.high!" :disabled="fixed(field)" required />
            <p class="hint">{{ sizeNote(field.id) }}</p>
          </div>
        </div>

        <nav class="steps" aria-label="Pages of settings">
          <button
            v-for="(step, index) in steps"
            :key="step.id"
            type="button"
            :class="{ active: page === step.id, done: approved.includes(step.id) }"
            :aria-current="page === step.id ? 'step' : undefined"
            :disabled="!open(step.id)"
            :title="open(step.id) ? undefined : 'Continue through the pages before it first'"
            @click="page = step.id"
          >
            <span class="n">{{ approved.includes(step.id) ? "✓" : index + 1 }}</span>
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
                  <p class="hint">Based on the present settings above: <strong>{{ sizeWords }}</strong>, on this machine. Change those first. An aim, not a limit.</p>
                </div>
              </div>

              <div v-if="recommended" class="recommended">
                <div class="row-between">
                  <strong>
                    Recommended for {{ sizeWords }}:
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
                <p class="hint">Made for the size of the game set above the pages as it was when you asked. Settings marked first guess go by the load alone: what they cost has not been measured yet.</p>
              </div>
            </template>

            <template v-if="section.id === 'teams'">
              <!-- the teams are fixed once the world is created: greyed out, as a whole -->
              <fieldset class="plain" :disabled="worldMode">
                <TeamsEditor :choices="(choices as any)" :players="players" :colours="form.colours" :max-alliances="form.max_alliances" :alliance-names="form.alliance_names" @touched="touched()" />
              </fieldset>
              <h3>Rules for teams</h3>
            </template>

            <p v-if="section.intro" class="intro">{{ section.intro }}</p>
            <div class="table" :class="{ weighed: section.id === 'performance', roomy: section.id === 'victory' || section.id === 'mod' }" role="table">
              <div class="row head" role="row">
                <span role="columnheader">Config</span>
                <span role="columnheader">Value</span>
                <span v-if="section.id === 'performance'" role="columnheader" title="What the setting alone is predicted to cost this machine">Performance impact</span>
                <span role="columnheader">Description</span>
                <span class="changeable" role="columnheader" title="Whether the setting can still be changed once the world is created">Changeable</span>
              </div>
              <div v-for="group in groups(section)" :key="group.fields[0].id" class="group" :class="{ boxed: group.heading, ruled: group.heading === '' }">
              <h4 v-if="group.heading">{{ group.heading }}</h4>
              <template v-for="field in group.fields" :key="field.id">
                <template v-if="field.kind === 'many' && applies(field)">
                  <div class="row" role="row">
                    <span class="config" role="cell">{{ field.label }}</span>
                    <div class="value muted" role="cell">{{ choices[field.id].length ? choices[field.id].length + " chosen" : "None chosen" }}</div>
                    <p class="description" role="cell">{{ field.help }}</p>
                    <span class="changeable" role="cell">
                      <span v-if="field.changeable" class="tick" role="img" aria-label="Changeable" title="Can still be changed once the world is created">✓</span>
                      <span v-else class="cross" role="img" aria-label="Fixed" title="Fixed once the world is created">✕</span>
                    </span>
                  </div>
                  <div v-for="(words, option) in field.options" :key="option" class="row under" role="row">
                    <label class="config option" role="cell"><input v-model="choices[field.id]" type="checkbox" :value="option" :disabled="fixed(field)" /> {{ words }}</label>
                    <div class="value beside" role="cell">
                      <template v-if="choices[field.id].includes(option)">
                        <!-- a row of tick boxes has labels of its own: it cannot sit inside one -->
                        <component :is="sub.kind === 'picks' ? 'div' : 'label'" v-for="sub in besideOf(field, String(option))" :key="sub.id" class="sub" :title="`${sub.help} ${says(sub)}`">
                          {{ sub.label }}
                          <FieldInput v-model="choices[sub.id]" :field="sub" :title="`${sub.help} ${says(sub)}`" :disabled="fixed(sub)" />
                        </component>
                      </template>
                    </div>
                    <p class="description" role="cell">{{ field.says[option] }}</p>
                    <span class="changeable" role="cell"></span>
                  </div>
                </template>
                <div v-else-if="!['alliances', 'alliance_changing', 'name'].includes(field.id) && applies(field) && !beside(field)" class="row" :class="{ under: field.when }" role="row">
                  <label class="config" :for="'f-' + field.id" role="cell">{{ field.label }}</label>
                  <div class="value" role="cell">
                    <FieldInput v-model="choices[field.id]" :field="field" :disabled="fixed(field)" />
                    <button v-if="field.id === 'seed'" type="button" class="secondary" disabled title="Coming later: bias the seed, for example so teams start near lonely mountains">Use Bias</button>
                  </div>
                  <div v-if="section.id === 'performance'" class="impact" role="cell">
                    <span
                      v-if="impact && field.id in impact.settings"
                      class="badge"
                      :class="LEVEL_CLASS[impact.settings[field.id]]"
                      :title="`What this setting alone is predicted to cost: ${LEVELS[impact.settings[field.id]]}`"
                      >{{ LEVELS[impact.settings[field.id]] }}</span
                    >
                    <span v-else class="muted">Not measured yet</span>
                  </div>
                  <p class="description" role="cell">
                    {{ field.help }} <span v-if="says(field)" class="says">{{ says(field) }}</span>
                  </p>
                  <span class="changeable" role="cell">
                    <span v-if="field.changeable" class="tick" role="img" aria-label="Changeable" title="Can still be changed once the world is created">✓</span>
                    <span v-else class="cross" role="img" aria-label="Fixed" title="Fixed once the world is created">✕</span>
                  </span>
                </div>
              </template>
              </div>
            </div>

            <div v-if="!worldMode" class="approve">
              <span v-if="approved.includes(section.id)" class="ok">✓ Approved</span>
              <span v-else class="muted">Continue approves this page and opens the next</span>
              <button type="button" class="primary" :disabled="!!busy" @click="approve(section.id)">Continue</button>
            </div>
          </div>
        </template>

        <div v-show="page === REVIEW" class="review">
          <p v-if="worldMode">Everything the world runs with. Go back to a page to change what can be changed, then <strong>Save changes</strong>.</p>
          <p v-else>Everything the game will be created with. Go back to a page to change it, then <strong>Submit</strong>.</p>
          <section>
            <h3>
              Players
              <button type="button" class="secondary small" @click="page = 'teams'">Change</button>
            </h3>
            <dl class="facts people">
              <div>
                <dt>Starting players ({{ choices.starting_players.length }})</dt>
                <dd>{{ choices.starting_players.length ? choices.starting_players.join(", ") : "None ticked: the game waits for nobody at its start." }}</dd>
              </div>
              <div>
                <dt>Allowed players ({{ players.length }})</dt>
                <dd>{{ players.length ? players.join(", ") : "None added to the app yet." }}</dd>
              </div>
            </dl>
            <p class="hint">Allowed players are the ones added to this app on the home page. Starting players are ticked on the Teams page.</p>
          </section>
          <section>
            <h3>Size of the game</h3>
            <dl class="facts">
              <div>
                <dt>Max Teams in the Game</dt>
                <dd>{{ teamCount }}</dd>
              </div>
              <div v-for="field in form.size" :key="field.id">
                <dt>{{ field.label }}</dt>
                <dd>{{ shown(field) }}</dd>
              </div>
            </dl>
          </section>
          <section v-for="section in form.sections" :key="section.id">
            <h3>
              {{ section.label }}
              <button type="button" class="secondary small" @click="page = section.id">Change</button>
            </h3>
            <dl class="facts">
              <template v-if="section.id === 'teams'">
                <div v-for="team in choices.teams" :key="team.name">
                  <dt>{{ team.name }} ({{ colourName(team.colour) }})</dt>
                  <dd>{{ teamWords(team) }}</dd>
                </div>
                <div v-if="choices.defeated_players === 'defeated_team'">
                  <dt>{{ choices.name }} (black)</dt>
                  <dd>
                    the team of the defeated · led by the first to join · no hive{{ choices.defeated_team.flag ? " · flag" : "" }}{{ choices.defeated_team.war_cry ? " · war cry" : "" }}
                  </dd>
                </div>
              </template>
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
          <div v-if="worldMode" class="btns">
            <button type="submit" class="primary" :disabled="!!busy">{{ busy === "save" ? "Saving…" : "Save changes" }}</button>
            <RouterLink to="/" class="secondary">Back</RouterLink>
            <span v-if="changed" class="warn">Not saved yet</span>
            <span v-else-if="said" class="ok">{{ said }}</span>
            <span v-else class="hint">Only what has a ✓ under Changeable can be changed: the rest was fixed when the world was created.</span>
          </div>
          <div v-if="naming && !worldMode" class="btns naming">
            <label for="preset-name">Name the preset</label>
            <input id="preset-name" v-model="presetName" maxlength="60" placeholder="for example: 4 teams, weekend game" @keydown.enter.prevent="saveAsPreset" />
            <button type="button" class="primary" @click="saveAsPreset">Save preset</button>
            <button type="button" class="secondary" @click="naming = false">Cancel</button>
          </div>
          <div v-if="!worldMode" class="btns">
            <button type="submit" class="primary" :disabled="!!busy || !allApproved" :title="allApproved ? undefined : 'Continue through every page first'">
              {{ busy === "submit" ? "Submitting…" : "Submit" }}
            </button>
            <button type="button" class="secondary" :disabled="!!busy" @click="save">{{ busy === "save" ? "Saving…" : "Save" }}</button>
            <button type="button" class="secondary" :disabled="!!busy" @click="naming = true">Save As Preset</button>
            <button type="button" class="secondary" @click="reset">Starting values</button>
            <span v-if="!allApproved" class="hint">Submit opens once every page has been continued through.</span>
            <span v-if="changed" class="warn">Not saved yet</span>
            <span v-else-if="said" class="ok">{{ said }}</span>
            <span v-else-if="savedAt" class="hint">Draft saved {{ new Date(savedAt).toLocaleString() }}</span>
            <span v-else class="hint">Nothing saved yet: these are the starting values.</span>
            <span v-if="submittedAt && (!submittedIsDraft || changed)" class="hint">· differs from the setup submitted {{ new Date(submittedAt).toLocaleString() }}</span>
            <span v-else-if="submittedAt && !said.startsWith('Submitted')" class="hint">· submitted {{ new Date(submittedAt).toLocaleString() }}</span>
          </div>
        </div>
      </form>

      <section v-if="game && !worldMode" ref="keyBox" class="card">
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
          <div v-else-if="game.has_key" class="made lost">
            <p>
              <strong>The key is not shown here because it was made on an earlier visit.</strong> This app keeps a pairing key that
              no world has used yet, but a key can only be shown at the moment it is made: the app does not keep the key itself.
            </p>
            <p>
              If you copied it then, use it. If not, make a new one now and it is shown here; the earlier key stops working,
              which matters only if you already gave it to a server that has not started yet.
            </p>
            <button type="button" class="primary" @click="makeKey">Make a new key and show it</button>
          </div>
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
          <button v-if="made || game.world || !game.has_key" type="button" class="secondary" @click="makeKey">
            {{ game.has_key ? "Make a new key" : "Make a pairing key" }}
          </button>
        </template>
      </section>
    </template>
  </main>
</template>

<style scoped>
/* what is fixed once a world is created is greyed out as a whole, with no box of its own */
fieldset.plain {
  border: 0;
  margin: 0;
  padding: 0;
  min-width: 0;
}
fieldset.plain:disabled {
  opacity: 0.6;
}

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


.intro {
  margin: 0 0 12px;
  max-width: 1100px;
}
.fresh {
  margin: 0 0 14px;
  padding: 8px 12px;
  border: 1px solid var(--accent-line);
  border-radius: 8px;
  background: color-mix(in srgb, var(--accent) 6%, transparent);
}

/* the size of the game: four numbers above the pages, whichever page is open */
.size {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 14px;
}
.size-cell {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 6px 12px;
  padding: 10px 14px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
}
.size-cell .config {
  font-weight: 600;
}
.size-cell input {
  width: 84px;
  background: var(--panel);
}
.size-cell .hint {
  grid-column: 1 / -1;
}
@media (max-width: 1100px) {
  .size {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

/* the settings: the same columns on every page, the last a narrow one for the tick of a setting that can
   still be changed once the world is created */
.row {
  display: grid;
  grid-template-columns: minmax(0, 300px) minmax(0, 380px) minmax(0, 1fr) 96px;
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
/* a group of settings that is another kind of thing: a little air and a line above it, or, where it has a
   name, a box of its own with the name over it */
.group.ruled {
  margin-top: 14px;
  border-top: 1px solid var(--border);
}
.group.boxed {
  margin-top: 14px;
  border: 1px solid var(--border);
  border-radius: 8px;
  overflow: hidden;
}
.group.boxed .row {
  padding-left: 9px; /* the box's own line is one of the ten: the columns stay under the heads */
  padding-right: 9px;
}
.group.boxed .row:last-child {
  border-bottom: 0;
}
.group h4 {
  margin: 0;
  padding: 7px 9px;
  font-size: 12px;
  color: var(--muted);
  text-transform: uppercase;
  letter-spacing: 0.06em;
  background: var(--panel-2);
  border-bottom: 1px solid var(--border);
}
/* the first page has one more column: what each setting alone is predicted to cost */
.weighed .row {
  grid-template-columns: minmax(0, 300px) minmax(0, 200px) minmax(0, 170px) minmax(0, 1fr) 96px;
}
/* the Victory page's ways to win, and the Mod page's raids, have their own settings beside them: the values
   get more room */
.roomy .row {
  grid-template-columns: minmax(0, 260px) minmax(0, 720px) minmax(0, 1fr) 96px;
}
.impact {
  font-size: 13px;
}
.changeable {
  text-align: center;
}
.tick {
  color: var(--ok);
  font-weight: 700;
  cursor: help;
}
.cross {
  color: var(--muted);
  opacity: 0.45;
  cursor: help;
}
.value {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  min-width: 0;
}
/* text takes the room there is, and leaves a button beside it (the seed's Use Bias) on its line */
.value :deep(input.text) {
  flex: 1 1 0;
  width: auto;
  min-width: 0;
}
.value button {
  flex: 0 0 auto;
}
/* a way to win: its tick box and name in the first column, its own settings beside it */
.config.option {
  display: flex;
  align-items: center;
  gap: 8px;
}
.value.beside {
  gap: 8px 16px;
}
.sub {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--muted);
}
/* a row of tick boxes (a raid's mobs) has a line to itself, so the settings after it line up down the page */
div.sub {
  flex: 1 1 100%;
}
.sub :deep(input[type="number"]) {
  width: 84px;
}
.description {
  margin: 0;
  color: var(--muted);
  font-size: 13px;
}
/* what the present value means: it changes as the value does, so it is set apart from what stays */
.says {
  color: var(--text);
}
/* a window too narrow for four or five columns side by side (a monitor turned on its side, half a wide one):
   the name, the value and the ticks stay on one line, in columns that are the same for every row, and what
   the setting is goes under them at the full width, where it reads in a line or two */
@media (min-width: 901px) and (max-width: 1400px) {
  .row {
    grid-template-columns: minmax(0, 1fr) minmax(0, 300px) 96px;
  }
  .weighed .row {
    grid-template-columns: minmax(0, 1fr) minmax(0, 150px) minmax(0, 140px) 96px;
  }
  .roomy .row {
    grid-template-columns: minmax(0, 260px) minmax(0, 1fr) 96px;
  }
  .row > .description {
    grid-row: 2;
    grid-column: 1 / -1;
  }
  .row.under > .description {
    padding-left: 14px;
  }
  .row > .changeable {
    grid-row: 1;
    grid-column: -2 / -1;
  }
  /* the heads: Description has no column of its own here */
  .row.head > :nth-last-child(2) {
    display: none;
  }
}
@media (max-width: 900px) {
  .row,
  .weighed .row,
  .roomy .row {
    grid-template-columns: minmax(0, 1fr);
  }
  .row.head {
    display: none;
  }
  .changeable {
    text-align: left;
  }
}
.approve {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 14px;
  padding: 14px 0 4px;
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
.review dl.facts.people {
  grid-template-columns: repeat(2, minmax(0, 1fr));
  margin-bottom: 6px;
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
/* a key made on an earlier visit: why it is not here, and the button that makes one that is */
.made.lost {
  padding-bottom: 14px;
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
