<script setup lang="ts">
// A team's own page. Its name, flag, anthem and war cry in one card; the team's leader (and the host) has
// an Edit button there that opens a window to change any of the three: a new flag is cut and sized to a
// banner as on the Set up game page, a sound is played and stopped by one button (looks.ts). Beside that
// card, what it has of everything a team may have only so many of (GET
// /api/game/teams/{team}/limits). And what is in its team chest, slot by slot as the chest shows it in the
// game (GET /api/game/teams/{team}/chest): that only shows, nothing is moved from here. The last two are
// sent by the game with its heartbeat. A player sees their own team's; the host picks a team.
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
  { kind: "flag", label: "Flag", accept: "image/png", what: "A PNG picture: you cut it to a banner's shape next." },
  { kind: "anthem", label: "Anthem", accept: "audio/ogg,.ogg", what: "An OGG sound, 4 MB at most." },
  { kind: "war_cry", label: "War cry", accept: "audio/ogg,.ogg", what: "An OGG sound, 1 MB at most." },
];
const { load: loadLooks, of: lookOf, looks } = useLooks();
const their = computed<Look | null>(() => (team.value ? lookOf(team.value.team) : null));
const cutting = ref<File | null>(null); // the picture being made into a flag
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
  if (kind === "flag") cutting.value = file;
  else send(kind, file, file.name);
}
function cut(flag: Blob) {
  const name = cutting.value?.name ?? "flag.png";
  cutting.value = null;
  send("flag", flag, name);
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
      <TeamPick v-model="picked" :teams="teams" :team="team" :is-host="isHost" :loaded="loaded" :down="down" />
    </header>

    <div v-if="team" class="top">
      <section class="card look" :style="{ '--team': HEX[team.colour] ?? 'var(--muted)' }">
        <div class="ident">
          <img v-if="their?.flag" class="flag" :src="fileOf(team.team, 'flag', their.flag)" :alt="`The flag of ${team.name}`" />
          <span v-else class="flag blank" title="This team has no flag" />
          <div class="names">
            <h2>{{ team.name }}</h2>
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
          <button v-if="their?.may_change" type="button" class="secondary edit" title="Change the flag, the anthem or the war cry" @click="editing?.showModal()">Edit…</button>
        </div>
        <p v-if="said && !editing?.open" class="err" role="alert">{{ said }}</p>
        <p class="hint">{{ their?.may_change ? "Shown and played in this app." : "Your team's leader can change the flag, anthem and war cry." }}</p>
      </section>

      <section class="card">
        <div class="card-head row-between">
          <h2>Limits</h2>
          <span class="muted">What your team may have only so many of.</span>
        </div>
        <p v-if="asked !== team.team" class="muted">Loading…</p>
        <p v-else-if="!limits" class="empty">The game has not said yet. They show here once its world is running.</p>
        <ul v-else class="limits">
          <li v-for="each in limits" :key="each.kind" :class="{ full: each.limit !== null && each.count >= each.limit }">
            <span class="what">{{ each.name }}</span>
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
          <h2 id="change-title">Flag, anthem and war cry of {{ team.name }}</h2>
          <button type="button" class="secondary" @click="editing?.close()">Done</button>
        </div>
        <p v-if="said" class="err" role="alert">{{ said }}</p>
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
              <span v-if="their?.[file.kind]" class="muted by">{{ their[file.kind]!.changed_by ? `Set by ${their[file.kind]!.changed_by}` : "As the host set it up" }}</span>
              <span v-else class="muted by">This team has none.</span>
            </div>
            <div class="btns">
              <label class="secondary choose" :class="{ off: busy }" :title="file.what">
                {{ busy === file.kind ? "Sending…" : their?.[file.kind] ? "Change…" : "Choose…" }}
                <input type="file" :accept="file.accept" :disabled="!!busy" :aria-label="`A new ${file.label.toLowerCase()} for ${team.name}`" @change="chosen(file.kind, $event)" />
              </label>
              <button v-if="their?.[file.kind]?.changed_by" type="button" class="secondary" :disabled="!!busy" title="Go back to the one the host set up, or to none" @click="send(file.kind, null)">Undo</button>
            </div>
          </li>
        </ul>
        <p class="hint">Shown and played in this app. The game still has the ones it was created with.</p>
      </template>
    </dialog>
    <BannerEditor v-if="cutting && team" :file="cutting" :owner="team.name" @done="cut" @cancel="cutting = null" />

    <section v-if="team" class="card chest" :style="{ '--team': HEX[team.colour] ?? 'var(--muted)' }">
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
      <p v-if="chest" class="hint">One store for the whole team, whichever of its team chests is opened. It is shown here as the game last sent it, within a few seconds.</p>
    </section>
  </main>
</template>

<style scoped>
/* the team's card and its limits side by side; one under the other where the page is narrow */
.top {
  display: grid;
  grid-template-columns: minmax(300px, 2fr) minmax(0, 5fr);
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
  margin: auto 0 0;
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
.change .hint {
  margin: 0;
}
/* the three files one under another: what it is now, its name, and the buttons to change it */
.files {
  list-style: none;
  margin: 0 0 10px;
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
.choose {
  position: relative;
  cursor: pointer;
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
  grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
  gap: 10px 20px;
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
.chest {
  border-top: 3px solid var(--team);
}
/* the chest as it is in the game: rows of nine */
.slots {
  list-style: none;
  margin: 0 0 10px;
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
