<script setup lang="ts">
// The top of the Set up game page's Teams page: the players added to the app (so the host sees which names
// there are to place), whether teams may be allied and the alliances the game starts with, and the teams
// themselves: name, colour, leader, the players a place is kept for, alliance, flag, anthem and war cry.
// It changes the page's own draft in place and says so ("touched"); how many teams there are is the
// page's, above its pages.
import { computed, onMounted, ref } from "vue";
import NameInput from "./NameInput.vue";

type TeamFile = { id: number; name: string } | null;
type Team = { name: string; colour: string; leader: string; reserved_for: string; hive: boolean; alliance: number; flag: TeamFile; anthem: TeamFile; war_cry: TeamFile };
type Draft = { teams: Team[]; alliances: boolean; alliance_names: string[]; max_hives: number };

const props = defineProps<{ choices: Draft; colours: string[]; maxAlliances: number; allianceNames: string[] }>();
const emit = defineEmits<{ touched: [] }>();

// Minecraft's own team colours, as the game shows them
const HEX: Record<string, string> = { red: "#ff5555", blue: "#5555ff", green: "#55ff55", yellow: "#ffff55", light_purple: "#ff55ff", aqua: "#55ffff", gold: "#ffaa00", white: "#ffffff" };
const FILES = [
  { kind: "flag", label: "Flag", accept: "image/png", choose: "Choose PNG…" },
  { kind: "anthem", label: "Anthem", accept: "audio/ogg,.ogg", choose: "Choose OGG…" },
  { kind: "war_cry", label: "War cry", accept: "audio/ogg,.ogg", choose: "Choose OGG…" },
] as const;

const players = ref<string[]>([]);
const problem = ref("");
const playing = ref<HTMLAudioElement | null>(null);

function colourName(colour: string) {
  return colour.replace("_", " ");
}

/** Which team each named player is placed in, by the name in small letters. */
const placed = computed(() => {
  const where: Record<string, Team> = {};
  for (const team of props.choices.teams)
    for (const name of [team.leader, ...team.reserved_for.split(",")]) if (name.trim()) where[name.trim().toLowerCase()] = team;
  return where;
});

function addAlliance() {
  const names = props.choices.alliance_names;
  names.push(props.allianceNames.find((name) => !names.includes(name)) ?? `Alliance ${names.length + 1}`);
  emit("touched");
}

/** Takes a starting alliance away: its teams are in none, and the alliances after it move up one. */
function removeAlliance(index: number) {
  props.choices.alliance_names.splice(index, 1);
  for (const team of props.choices.teams) {
    if (team.alliance === index + 1) team.alliance = 0;
    else if (team.alliance > index + 1) team.alliance -= 1;
  }
  emit("touched");
}

function toggleAlliances() {
  props.choices.alliances = !props.choices.alliances;
  emit("touched");
}

async function upload(team: Team, kind: "flag" | "anthem" | "war_cry", event: Event) {
  problem.value = "";
  const box = event.target as HTMLInputElement;
  const file = box.files?.[0];
  box.value = ""; // the same file can be chosen again
  if (!file) return;
  try {
    const response = await fetch(`/api/game/setup/files?kind=${kind}&name=${encodeURIComponent(file.name)}`, { method: "PUT", body: file });
    const answer = await response.json().catch(() => null);
    if (!response.ok) {
      problem.value = `${team.name}: ${typeof answer?.detail === "string" ? answer.detail : "the file was not taken."}`;
      return;
    }
    team[kind] = { id: answer.id, name: answer.name };
    emit("touched");
  } catch {
    problem.value = "The file was not uploaded: the app is not answering. Try again.";
  }
}

function play(file: { id: number }) {
  playing.value?.pause();
  playing.value = new Audio(`/api/game/setup/files/${file.id}`);
  playing.value.play().catch(() => (problem.value = "The sound could not be played here."));
}

onMounted(async () => {
  try {
    const response = await fetch("/api/players");
    if (response.ok) players.value = (await response.json()).map((player: { username: string }) => player.username);
  } catch {
    /* the page works without the list */
  }
});
</script>

<template>
  <div class="panel">
    <h3>Players added to the app</h3>
    <ul v-if="players.length" class="names">
      <li v-for="name in players" :key="name">
        <span class="dot" :style="{ background: placed[name.toLowerCase()] ? HEX[placed[name.toLowerCase()].colour] : 'transparent' }" />
        <span class="player">{{ name }}</span>
        <span class="hint">{{ placed[name.toLowerCase()]?.name ?? "not placed" }}</span>
      </li>
    </ul>
    <p v-else class="muted">No players have been added yet.</p>
    <p class="hint">
      These names are offered as you type a leader or a kept place below. Players are added on the <RouterLink to="/">home page</RouterLink>; any
      other Minecraft name can still be typed.
    </p>
  </div>

  <div class="row-between head">
    <h3>Teams in the game</h3>
    <button type="button" class="secondary toggle" :class="{ on: choices.alliances }" :aria-pressed="choices.alliances" @click="toggleAlliances">
      <span class="box">{{ choices.alliances ? "✓" : "" }}</span> Alliances Enabled
    </button>
  </div>
  <p v-if="problem" class="err" role="alert">{{ problem }}</p>

  <div v-if="choices.alliances" class="panel alliances">
    <strong>Starting alliances</strong>
    <span v-for="(_, index) in choices.alliance_names" :key="index" class="alliance">
      <input v-model="choices.alliance_names[index]" maxlength="40" required :aria-label="`Name of alliance ${index + 1}`" />
      <button type="button" class="secondary small danger" :title="`Remove this alliance: its teams start in none`" @click="removeAlliance(index)">Remove</button>
    </span>
    <button v-if="choices.alliance_names.length < maxAlliances" type="button" class="secondary small" @click="addAlliance">Add alliance</button>
    <p class="hint">
      {{ choices.alliance_names.length ? "Put a team in one with its Alliance list below." : "None yet: teams start unallied, and may ally during the game." }}
    </p>
  </div>

  <div class="teams">
    <div v-for="(team, index) in choices.teams" :key="index" class="panel team" :style="{ borderLeftColor: HEX[team.colour] }">
      <strong>Team {{ index + 1 }}</strong>
      <label>Name <input v-model="team.name" maxlength="40" required /></label>
      <label
        >Colour
        <span class="colour">
          <span class="swatch" :style="{ background: HEX[team.colour] }" />
          <select v-model="team.colour">
            <option v-for="colour in colours" :key="colour" :value="colour">{{ colourName(colour) }}</option>
          </select>
        </span>
      </label>
      <label class="wide">Leader <NameInput v-model="team.leader" :names="players" :maxlength="16" placeholder="chosen at random" /></label>
      <label class="wide places">Places kept for <NameInput v-model="team.reserved_for" :names="players" many placeholder="player names, separated by commas" /></label>
      <label
        >Alliance
        <select v-model.number="team.alliance" :disabled="!choices.alliances" :title="choices.alliances ? undefined : 'Turn on Alliances Enabled first'">
          <option :value="0">no alliance</option>
          <option v-for="(name, n) in choices.alliance_names" :key="n" :value="n + 1">{{ name || "Alliance " + (n + 1) }}</option>
        </select>
      </label>
      <label class="tick"><input v-model="team.hive" type="checkbox" /> May have a hive</label>
      <div class="files">
        <div v-for="file in FILES" :key="file.kind" class="file">
          <span class="what">{{ file.label }}</span>
          <template v-if="team[file.kind]">
            <img v-if="file.kind === 'flag'" :src="`/api/game/setup/files/${team.flag!.id}`" alt="" />
            <button v-else type="button" class="secondary small" :title="`Play ${team[file.kind]!.name}`" @click="play(team[file.kind]!)">▶</button>
            <span class="file-name" :title="team[file.kind]!.name">{{ team[file.kind]!.name }}</span>
            <button type="button" class="secondary small danger" :aria-label="`Remove the ${file.label.toLowerCase()} of ${team.name}`" @click="team[file.kind] = null; emit('touched')">Remove</button>
          </template>
          <label v-else class="secondary small choose">
            {{ file.choose }}
            <input type="file" :accept="file.accept" :aria-label="`${file.label} of ${team.name}`" @change="upload(team, file.kind, $event)" />
          </label>
        </div>
      </div>
    </div>
  </div>
  <p class="hint">How many teams there are is set above the pages, with the size of the game. A flag is a PNG picture; an anthem and a war cry are OGG sounds.</p>
</template>

<style scoped>
h3 {
  margin: 0 0 10px;
  font-size: 12px;
  color: var(--muted);
  text-transform: uppercase;
  letter-spacing: 0.06em;
}
.head {
  margin: 4px 0 10px;
}
.head h3 {
  margin: 0;
}
.small {
  padding: 3px 9px;
  font-size: 12px;
}
.danger:hover {
  border-color: var(--danger);
  color: var(--danger);
}

/* the players: their names in as many columns as fit, each with the colour and name of the team it is in */
.names {
  list-style: none;
  margin: 0 0 10px;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(230px, 1fr));
  gap: 4px 20px;
}
.names li {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.names .player {
  font-weight: 600;
}
.dot {
  flex: 0 0 auto;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  border: 1px solid var(--border);
}

.toggle {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}
.toggle .box {
  display: inline-grid;
  place-items: center;
  width: 16px;
  height: 16px;
  border: 1px solid var(--muted);
  border-radius: 4px;
  font-size: 12px;
  line-height: 1;
}
.toggle.on {
  border-color: var(--accent);
  color: var(--accent);
}
.toggle.on .box {
  border-color: var(--accent);
  background: var(--accent);
  color: var(--on-accent);
}

.alliances {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px 14px;
}
.alliance {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.alliance input {
  width: 160px;
}
.alliances .hint {
  flex: 0 0 100%;
}

.teams {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(560px, 1fr));
  gap: 12px;
  margin-bottom: 10px;
}
.team {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px 14px;
  align-items: end;
  margin: 0;
  border-left-width: 4px;
}
.team > strong,
.team .files {
  grid-column: 1 / -1;
}
.team label {
  display: grid;
  gap: 4px;
  min-width: 0;
  font-size: 12px;
  color: var(--muted);
}
.team label > input,
.team label > select,
.colour select {
  width: 100%;
  min-width: 0;
}
.team .wide {
  grid-column: span 2;
}
.team label.tick {
  display: flex;
  align-items: center;
  gap: 6px;
  padding-bottom: 8px;
  font-size: inherit;
  color: var(--text);
  white-space: nowrap;
}
.colour {
  display: flex;
  align-items: center;
  gap: 6px;
}
.swatch {
  flex: 0 0 auto;
  width: 22px;
  height: 22px;
  border-radius: 5px;
  border: 1px solid var(--border);
}
.files {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px 14px;
  padding-top: 10px;
  border-top: 1px solid var(--border);
}
.file {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  min-height: 28px;
}
.file .what {
  flex: 0 0 auto;
  font-size: 12px;
  color: var(--muted);
}
.file img {
  flex: 0 0 auto;
  width: 28px;
  height: 28px;
  object-fit: contain;
  border: 1px solid var(--border);
  border-radius: 4px;
  background: var(--panel);
}
.file-name {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 13px;
}
.team label.choose {
  position: relative;
  overflow: hidden;
  display: inline-block;
  font-size: 12px;
  color: var(--text);
  background: var(--panel);
  border: 1px solid var(--border);
  border-radius: 6px;
  cursor: pointer;
}
.choose:hover {
  border-color: var(--accent);
}
.choose input {
  position: absolute;
  left: 0;
  top: 0;
  width: 1px;
  height: 1px;
  opacity: 0;
  pointer-events: none;
}
.choose:focus-within {
  outline: 2px solid var(--accent-2);
  outline-offset: 1px;
}
@media (max-width: 700px) {
  .teams {
    grid-template-columns: minmax(0, 1fr);
  }
  .team,
  .files {
    grid-template-columns: minmax(0, 1fr);
  }
  .team .wide {
    grid-column: auto;
  }
}
</style>
