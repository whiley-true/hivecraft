<script setup lang="ts">
// A team's own page, in two halves. On the left its name, flag, anthem and war cry, and under them what is
// in its team chest, slot by slot as the chest shows it in the game (GET /api/game/teams/{team}/chest):
// that only shows, nothing is moved from here. On the right what it has of everything a team may have only
// so many of (GET /api/game/teams/{team}/limits). Both are sent by the game with its heartbeat. The team's
// leader (and the host) has an Edit button that opens a window to rename the team (an order to the game:
// PUT /api/game/teams/{team}/name) and to change the three files: a flag is made in BannerEditor, from a
// picture cut and sized to a banner or painted by hand, in the colours of wool; a sound is played and
// stopped by one button (looks.ts). A player sees their own team's; the host picks a team.
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import BannerEditor from "../components/BannerEditor.vue";
import TeamPick from "../components/TeamPick.vue";
import { type Kind, type Look, fileOf, sounding, stopSound, toggleSound, useLooks } from "../looks";
import { HEX, get, useMyTeam } from "../myteam";

type Slot = { slot: number; item: string; name: string; count: number };
type Chest = { rows: number; slots: Slot[] };

const { teams, team, number, picked, isHost, loaded, down, load } = useMyTeam();
const chest = ref<Chest | null>(null);
const asked = ref<number | null>(null); // the team the chest shown is of

// every slot the chest shows, in order, empty ones too
const cells = computed(() => {
  if (!chest.value) return [];
  const held = new Map(chest.value.slots.map((slot) => [slot.slot, slot]));
  return Array.from({ length: chest.value.rows * 9 }, (_, index) => held.get(index) ?? null);
});
const used = computed(() => cells.value.filter(Boolean).length);

// --- what the team has of what is limited ---
type Limit = { kind: string; name: string; count: number; limit: number | null };
const limits = ref<Limit[] | null>(null);
const counted = ref(false); // whether the game has said how many of each placed thing the team has

// --- its flag, anthem and war cry ---
const FILES: { kind: Kind; label: string; accept: string; what: string }[] = [
  { kind: "flag", label: "Flag", accept: "image/*", what: "Choose a picture: you cut it to a banner's shape next, and it is turned to the colours of wool." },
  { kind: "anthem", label: "Anthem", accept: "audio/ogg,.ogg", what: "Choose an OGG sound, 4 MB at most." },
  { kind: "war_cry", label: "War cry", accept: "audio/ogg,.ogg", what: "Choose an OGG sound, 1 MB at most." },
];
const { load: loadLooks, of: lookOf, looks } = useLooks();
const their = computed<Look | null>(() => (team.value ? lookOf(team.value.team) : null));
// the flag being made: from a picture that was picked, on the flag the team has (its address), or from nothing
const making = ref<{ file: File | null; start: string | null } | null>(null);
const busy = ref("");
const said = ref(""); // why a file was not changed
const editing = ref<HTMLDialogElement | null>(null); // the window that changes the three
const SOUNDS = FILES.filter((file) => file.kind !== "flag");

async function send(kind: Kind, body: Blob | null, name = "") {
  if (!team.value || busy.value) return;
  busy.value = kind;
  said.value = "";
  try {
    const path = `/api/game/teams/${team.value.team}/files/${kind}`;
    const response = body ? await fetch(`${path}?name=${encodeURIComponent(name)}`, { method: "PUT", body }) : await fetch(path, { method: "DELETE" });
    if (response.ok) {
      const now: Look = await response.json();
      looks.value = looks.value.map((each) => (each.team === now.team ? now : each));
      stopSound();
    } else {
      const detail = (await response.json().catch(() => null))?.detail;
      said.value = typeof detail === "string" ? detail : "It was not changed: the app would not take that file.";
    }
  } catch {
    said.value = "It was not changed: the app is not answering. Try again.";
  }
  busy.value = "";
}
function chosen(kind: Kind, event: Event) {
  const input = event.target as HTMLInputElement;
  const file = input.files?.[0];
  input.value = ""; // the same file can be chosen again
  if (!file) return;
  if (kind === "flag") making.value = { file, start: null };
  else send(kind, file, file.name);
}
function paint() {
  if (!team.value) return;
  making.value = { file: null, start: their.value?.flag ? fileOf(team.value.team, "flag", their.value.flag) : null };
}
function made(flag: Blob) {
  const from = making.value?.file?.name;
  making.value = null;
  send("flag", flag, from ? from.replace(/\.[^.]*$/, "") + ".png" : "painted.png"); // whatever the picture was, the flag is a PNG
}

// --- its name ---
type Order = { id: number; status: string; message: string | null };
const name = ref(""); // as it is typed in the window
const renaming = ref(false);

function edit() {
  name.value = team.value?.name ?? "";
  said.value = "";
  editing.value?.showModal();
}

/** Asks the game to rename the team, and waits for it to say how that went: within two heartbeats. */
async function rename() {
  const of = team.value;
  const to = name.value.trim();
  if (!of || renaming.value || !to || to === of.name) return;
  renaming.value = true;
  said.value = "";
  try {
    const response = await fetch(`/api/game/teams/${of.team}/name`, { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ name: to }) });
    const answer = await response.json().catch(() => null);
    if (!response.ok) said.value = typeof answer?.detail === "string" ? answer.detail : "A team needs a name of 40 letters at most.";
    else {
      let order: Order = answer;
      for (let asked = 0; order.status === "waiting" && asked < 70; asked++) {
        await new Promise((resolve) => window.setTimeout(resolve, 1000));
        order = (await get<Order>(`/api/game/teams/orders/${order.id}`)) ?? order;
      }
      if (order.status === "done") await look();
      else said.value = `It was not renamed: ${order.status === "refused" && order.message ? order.message : "the game did not answer."}`;
    }
  } catch {
    said.value = "It was not renamed: the app is not answering. Try again.";
  }
  renaming.value = false;
}
async function play(address: string) {
  if (!(await toggleSound(address))) said.value = "The sound could not be played here.";
}

async function look() {
  await load();
  const of = number.value;
  const [answer, limited] = of === null ? [null, null] : await Promise.all([get<{ chest: Chest | null }>(`/api/game/teams/${of}/chest`), get<{ limits: Limit[] | null; counted: boolean }>(`/api/game/teams/${of}/limits`), loadLooks()]);
  if (of !== number.value) return; // another team was picked meanwhile
  if (answer || of === null) chest.value = answer?.chest ?? null;
  if (limited || of === null) {
    limits.value = limited?.limits ?? null;
    counted.value = limited?.counted ?? false;
  }
  asked.value = of;
}

let timer = 0;
onMounted(() => {
  look();
  timer = window.setInterval(look, 5000); // the game sends its heartbeat as often
});
onUnmounted(() => {
  window.clearInterval(timer);
  stopSound();
});
watch(picked, look);
</script>

<template>
  <main class="page">
    <header class="page-head">
      <h1>Team</h1>
      <!-- a player's own team is named in its card below: only the host's choice, and what there is to say with no team, go here -->
      <TeamPick v-if="isHost || !team || !loaded" v-model="picked" :teams="teams" :team="team" :is-host="isHost" :loaded="loaded" :down="down" />
    </header>

    <div v-if="team" class="top">
      <section class="card look" :style="{ '--team': HEX[team.colour] ?? 'var(--muted)' }">
        <div class="ident">
          <img v-if="their?.flag" class="flag" :src="fileOf(team.team, 'flag', their.flag)" :alt="`The flag of ${team.name}`" />
          <span v-else class="flag blank" title="This team has no flag" />
          <div class="names">
            <h2 :title="team.name">{{ team.name }}</h2>
            <ul class="sounds">
              <li v-for="file in SOUNDS" :key="file.kind">
                <span class="what">{{ file.label }}</span>
                <button
                  v-if="their?.[file.kind]"
                  type="button"
                  class="secondary play"
                  :class="{ sounding: sounding === fileOf(team.team, file.kind, their[file.kind]!) }"
                  :title="sounding === fileOf(team.team, file.kind, their[file.kind]!) ? 'Stop' : `Play the ${file.label.toLowerCase()}: ${their[file.kind]!.name}`"
                  @click="play(fileOf(team.team, file.kind, their[file.kind]!))"
                >
                  {{ sounding === fileOf(team.team, file.kind, their[file.kind]!) ? "■ Stop" : "▶ Play" }}
                </button>
                <span v-else class="muted">None</span>
              </li>
            </ul>
          </div>
          <button v-if="their?.may_change" type="button" class="secondary edit" title="Change the name, the flag, the anthem or the war cry" @click="edit">Edit</button>
        </div>
        <p v-if="said && !editing?.open" class="err" role="alert">{{ said }}</p>
        <p v-if="their && !their.may_change" class="hint">Your team's leader can change the name, flag, anthem and war cry.</p>

        <div class="chest">
          <div class="card-head row-between">
            <h2>Team chest</h2>
            <span v-if="chest" class="muted">{{ used }} of {{ cells.length }} slots used</span>
          </div>
          <p v-if="asked !== team.team" class="muted">Loading…</p>
          <p v-else-if="!chest" class="empty">The game has not said what is in the chest yet. It shows here once its world is running.</p>
          <ol v-else class="slots" :aria-label="`The ${cells.length} slots of the team chest`">
            <li v-for="(cell, index) in cells" :key="index" :class="{ held: cell }" :title="cell ? `${cell.name} × ${cell.count} (${cell.item})` : 'Empty'">
              <template v-if="cell">
                <span class="name">{{ cell.name }}</span>
                <strong>{{ cell.count }}</strong>
              </template>
            </li>
          </ol>
        </div>
      </section>

      <section class="card">
        <h2>Limits</h2>
        <p v-if="asked !== team.team" class="muted">Loading…</p>
        <p v-else-if="!limits" class="empty">The game has not said yet. They show here once its world is running.</p>
        <ul v-else class="limits">
          <li v-for="each in limits" :key="each.kind" :class="{ full: each.limit !== null && each.count >= each.limit }">
            <!-- a name too long for its place is cut short, and runs along under the mouse so all of it can be read -->
            <span class="what"><span class="run">{{ each.name }}</span></span>
            <strong>{{ each.count }}<span class="muted"> / {{ each.limit ?? "no limit" }}</span></strong>
            <span class="track"><span v-if="each.limit" :style="{ width: Math.min(100, (each.count / each.limit) * 100) + '%' }" /></span>
          </li>
        </ul>
        <p v-if="limits && !counted" class="hint">
          Computers, turtles, team chests and the other things your team places are not counted here yet: the game running this world is older than the mod that reports them. They show once the
          game is restarted with the current mod.
        </p>
      </section>
    </div>

    <dialog ref="editing" class="change" aria-labelledby="change-title" @close="stopSound()">
      <template v-if="team">
        <div class="row-between">
          <h2 id="change-title">Edit {{ team.name }}</h2>
          <button type="button" class="secondary" @click="editing?.close()">Done</button>
        </div>
        <p v-if="said" class="err" role="alert">{{ said }}</p>
        <form class="rename" @submit.prevent="rename">
          <label for="team-name">Name</label>
          <input id="team-name" v-model="name" maxlength="40" required :disabled="renaming" />
          <button type="submit" class="secondary" :disabled="renaming || !name.trim() || name.trim() === team.name" title="The game renames the team, within a few seconds">
            {{ renaming ? "Renaming…" : "Rename" }}
          </button>
        </form>
        <ul class="files">
          <li v-for="file in FILES" :key="file.kind">
            <div class="show">
              <img v-if="file.kind === 'flag' && their?.flag" :src="fileOf(team.team, 'flag', their.flag)" :alt="`The flag of ${team.name}`" />
              <button
                v-else-if="file.kind !== 'flag' && their?.[file.kind]"
                type="button"
                class="secondary play"
                :class="{ sounding: sounding === fileOf(team.team, file.kind, their[file.kind]!) }"
                :title="sounding === fileOf(team.team, file.kind, their[file.kind]!) ? 'Stop' : `Play the ${file.label.toLowerCase()}`"
                @click="play(fileOf(team.team, file.kind, their[file.kind]!))"
              >
                {{ sounding === fileOf(team.team, file.kind, their[file.kind]!) ? "■ Stop" : "▶ Play" }}
              </button>
              <span v-else class="none">None</span>
            </div>
            <div class="about">
              <strong>{{ file.label }}</strong>
              <span v-if="their?.[file.kind]" class="name" :title="their[file.kind]!.name">{{ their[file.kind]!.name }}</span>
              <span v-if="their?.[file.kind]?.changed_by" class="muted by">Set by {{ their[file.kind]!.changed_by }}</span>
              <span v-else-if="!their?.[file.kind]" class="muted by">This team has none.</span>
            </div>
            <div class="btns">
              <button v-if="file.kind === 'flag'" type="button" class="secondary" :disabled="!!busy" :title="their?.flag ? 'Paint on the flag by hand' : 'Paint a flag by hand'" @click="paint">
                {{ their?.flag ? "Paint" : "Paint one" }}
              </button>
              <label class="choose" :class="{ off: busy }" :title="file.what" :aria-busy="busy === file.kind">
                <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
                  <path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z" />
                </svg>
                <input type="file" :accept="file.accept" :disabled="!!busy" :title="file.what" :aria-label="`Choose a file: a new ${file.label.toLowerCase()} for ${team.name}`" @change="chosen(file.kind, $event)" />
              </label>
              <button v-if="their?.[file.kind]?.changed_by" type="button" class="secondary" :disabled="!!busy" title="Go back to the one the host set up, or to none" @click="send(file.kind, null)">Undo</button>
            </div>
          </li>
        </ul>
      </template>
    </dialog>
    <BannerEditor v-if="making && team" :file="making.file" :start="making.start" :owner="team.name" label="Save" @done="made" @cancel="making = null" />
  </main>
</template>

<style scoped>
/* the team's card and its limits side by side, half the page each; one under the other where the page is narrow */
.top {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 20px;
  align-items: stretch;
}
@media (max-width: 1000px) {
  .top {
    grid-template-columns: minmax(0, 1fr);
  }
}
.look {
  border-top: 3px solid var(--team);
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.look .hint {
  margin: 0;
}
.look .err {
  margin: 0;
}
/* the flag, then the name over the two sounds, then the button that changes them */
.ident {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  gap: 16px;
  align-items: start;
}
.ident .flag {
  width: 48px;
  height: 96px;
  image-rendering: pixelated;
  border-radius: 3px;
  box-shadow: 0 0 0 1px color-mix(in srgb, var(--text) 25%, transparent);
}
.ident .flag.blank {
  background: repeating-linear-gradient(135deg, var(--panel-2) 0 6px, transparent 6px 12px);
}
.names {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
}
.names h2 {
  margin: 0;
  font-size: 18px;
  color: var(--text);
  text-transform: none;
  letter-spacing: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sounds {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 6px;
}
.sounds li {
  display: grid;
  grid-template-columns: 64px auto;
  justify-content: start;
  align-items: center;
  gap: 8px;
  min-height: 30px;
}
.sounds .what {
  color: var(--muted);
}
.sounds .play {
  padding: 3px 10px;
  white-space: nowrap;
}
/* the window that changes them */
.change {
  width: min(560px, calc(100vw - 32px));
  padding: 18px 20px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.35);
}
.change::backdrop {
  background: rgba(0, 0, 0, 0.5);
}
.change h2 {
  margin: 0;
  font-size: 16px;
  color: var(--text);
  text-transform: none;
  letter-spacing: 0;
}
.change .row-between {
  margin-bottom: 12px;
}
/* the name, the box it is typed in and the button that asks the game for it, in one line */
.rename {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  gap: 10px;
  align-items: center;
  margin-bottom: 10px;
  padding: 10px 12px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
}
.rename label {
  font-weight: 600;
}
.rename input {
  background: var(--panel);
}
/* the three files one under another: what it is now, its name, and the buttons to change it */
.files {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 10px;
}
.files li {
  display: grid;
  grid-template-columns: 76px minmax(0, 1fr) auto;
  gap: 10px 12px;
  align-items: center;
  padding: 10px 12px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
}
.files .show {
  display: flex;
  align-items: center;
  justify-content: center;
  min-height: 60px;
}
.files .show img {
  width: 30px;
  height: 60px;
  image-rendering: pixelated;
  border-radius: 3px;
  box-shadow: 0 0 0 1px color-mix(in srgb, var(--text) 25%, transparent);
}
.files .none {
  color: var(--muted);
  font-size: 12px;
}
.files .play {
  width: 100%;
  white-space: nowrap;
}
.sounding {
  border-color: var(--accent);
  color: var(--accent);
}
.files .about {
  display: flex;
  flex-direction: column;
  min-width: 0;
}
.files .name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.files .by {
  font-size: 12px;
}
.files .btns {
  flex-wrap: nowrap;
}
/* the button that opens the file picker: a folder */
.choose {
  position: relative;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  padding: 7px 9px;
  border: 1px solid var(--border);
  border-radius: 6px;
  background: var(--panel-2);
  color: var(--text);
  cursor: pointer;
}
.choose:hover,
.choose:focus-within {
  border-color: var(--accent);
}
.choose svg {
  display: block;
}
.choose.off {
  opacity: 0.6;
  cursor: default;
}
.choose input {
  position: absolute;
  inset: 0;
  width: 100%;
  opacity: 0;
  cursor: inherit;
}
/* each limited thing: how many of how many, and a bar where there is a limit */
.limits {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
  gap: 10px 24px;
}
.limits li {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 4px 10px;
  align-items: baseline;
}
.limits .what {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  container-type: inline-size; /* so the name inside can tell how wide its place is */
}
/* under the mouse a name that was cut short runs to its end and back; one that fits stays still */
.limits li:hover .what {
  text-overflow: clip;
}
.limits li:hover .run {
  display: inline-block;
  animation: along 4s ease-in-out infinite alternate;
}
@keyframes along {
  0%,
  15% {
    transform: translateX(0);
  }
  85%,
  100% {
    transform: translateX(min(0px, 100cqw - 100%));
  }
}
.limits strong {
  font-variant-numeric: tabular-nums;
}
.limits strong .muted {
  font-weight: 400;
}
.limits .track {
  grid-column: 1 / -1;
  height: 4px;
  border-radius: 2px;
  background: var(--panel-2);
  overflow: hidden;
}
.limits .track span {
  display: block;
  height: 100%;
  background: var(--ok);
}
.limits li.full .track span {
  background: var(--accent);
}
.limits li.full strong {
  color: var(--accent);
}
.limits + .hint {
  margin: 12px 0 0;
}
/* the chest, in the team's card under its name and files */
.chest {
  padding-top: 14px;
  border-top: 1px solid var(--border);
}
/* the chest as it is in the game: rows of nine */
.slots {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(9, minmax(0, 1fr));
  gap: 6px;
}
.slots li {
  position: relative;
  min-height: 64px;
  padding: 6px 8px 20px;
  border: 1px solid var(--border);
  border-radius: 6px;
  background: var(--panel-2);
  opacity: 0.55;
}
.slots li.held {
  opacity: 1;
  background: var(--panel);
  border-color: color-mix(in srgb, var(--text) 25%, var(--border));
}
.slots .name {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  font-size: 12px;
  line-height: 1.3;
  overflow-wrap: anywhere;
}
.slots strong {
  position: absolute;
  right: 8px;
  bottom: 4px;
  font-variant-numeric: tabular-nums;
}
@media (max-width: 900px) {
  .slots .name {
    font-size: 10px;
  }
}
</style>
