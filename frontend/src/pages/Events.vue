<script setup lang="ts">
// The Events page: what has happened in the game, for everyone. Three parts:
//  - Timeline: deaths, players killed by players, bosses, first journeys, lunar events, hives and modules,
//    alliances, teams out of the game and the teams' own declarations, the newest first, by day of the
//    world and with the time of that day: the game's own time, not the clock on the wall
//    (GET /api/game/events). None says where anything is. Global is every team's; a team picked in its
//    corner shows what is about that team alone (?team=). A death names nobody but in the timeline of a
//    player's own team: the app sends each line as whoever asks may read it. View timelapse waits to be built.
//  - Declarations: a line a team says to everyone. Anyone on a team puts one to its vote, and two thirds of
//    the team make it (GET, POST /api/game/declarations, POST /api/game/declarations/{id}/vote). What is
//    being voted on, or failed, is the team's own to see.
//  - Stats: who has the most of what, and every player's counts (GET /api/game/events/stats).
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import { HEX, get, timeOfDay } from "../myteam";

type Event = { id: number; kind: string; text: string; team: number | null; player: string | null; day: number | null; time: number | null; at: string };
type Declaration = { id: number; team: number; team_name: string; text: string; proposed_by: string; status: string; yes: number; no: number; voters: number; needed: number; my_vote: boolean | null; ends_at: string };
type Record_ = { id: string; name: string; player: string | null; team: number | null; value: number };
type PlayerLine = { name: string; team: number | null; xp: number; mob_kills: number; player_kills: number; deaths: number; longest_life: number };
type TeamName = { team: number; name: string; colour: string };

const KINDS: Record<string, { mark: string; name: string }> = {
  start: { mark: "⚐", name: "The game" },
  death: { mark: "☠", name: "Death" },
  kill: { mark: "⚔", name: "Kill" },
  boss: { mark: "♛", name: "Boss" },
  travel: { mark: "➶", name: "Journey" },
  lunar: { mark: "☾", name: "Moon" },
  hive: { mark: "⬢", name: "Hive" },
  module: { mark: "⬡", name: "Module" },
  alliance: { mark: "⚭", name: "Alliance" },
  defeat: { mark: "⚑", name: "Team" },
  rename: { mark: "✎", name: "New name" },
  difficulty: { mark: "▲", name: "Difficulty" },
  declaration: { mark: "❝", name: "Declaration" },
};

const LONGEST = 200; // letters in a declaration: what the app takes (events.py)

const events = ref<Event[]>([]);
// whose timeline is shown: everyone's (Global), or one team's. A team's is what is already public about
// it; what a team shares of itself by diplomacy or intel is to join it here later.
const about = ref<number | "">("");
const more = ref(false);
const loaded = ref(false);
const down = ref(false);
const teams = ref<TeamName[]>([]);
const myTeam = ref<number | null>(null);
const declarations = ref<Declaration[]>([]);
const daily = ref(0); // how many declarations a team may make in a day of the world; 0 = any number
const leftToday = ref<number | null>(null); // how many more this player's team may put up today; null = not counted
const records = ref<Record_[]>([]);
const players = ref<PlayerLine[]>([]);
const text = ref("");
const busy = ref(false);
const problem = ref("");

const of = computed(() => (about.value === "" ? "" : `&team=${about.value}`));
const colourOf = (team: number | null) => HEX[teams.value.find((one) => one.team === team)?.colour ?? ""] ?? "var(--border)";
const nameOf = (team: number | null) => teams.value.find((one) => one.team === team)?.name ?? "";
const open = computed(() => declarations.value.find((one) => one.status === "voting") ?? null);
const settled = computed(() => declarations.value.filter((one) => one.status !== "voting"));
// the timeline in days of the world, each headed once
const days = computed(() => {
  const found: { day: number | null; events: Event[] }[] = [];
  for (const event of events.value) {
    if (!found.length || found[found.length - 1].day !== event.day) found.push({ day: event.day, events: [] });
    found[found.length - 1].events.push(event);
  }
  return found;
});

/** When the app heard of an event, by the clock on the wall: for the tip over its game time. */
function heard(moment: string) {
  return `Heard ${new Date(moment).toLocaleString([], { weekday: "short", day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" })} by your clock`;
}
function length(seconds: number) {
  const hours = Math.floor(seconds / 3600);
  const minutes = Math.floor(seconds / 60) % 60;
  return hours ? `${hours} h ${minutes} min` : `${minutes} min`;
}
function shown(record: Record_) {
  return record.id === "life" ? length(record.value) : record.value.toLocaleString();
}

async function load() {
  const asked = about.value; // an answer for a timeline that is no longer the one shown is dropped
  const [timeline, roster, said, bests] = await Promise.all([
    get<{ events: Event[]; more: boolean }>(`/api/game/events?limit=${Math.min(200, Math.max(50, events.value.length))}${of.value}`),
    get<{ teams: TeamName[] | null }>("/api/game/teams"),
    get<{ team: number | null; declarations: Declaration[]; daily: number; left_today: number | null }>("/api/game/declarations"),
    get<{ records: Record_[]; players: PlayerLine[] }>("/api/game/events/stats"),
  ]);
  down.value = !timeline;
  if (timeline && asked === about.value) {
    events.value = timeline.events;
    more.value = timeline.more;
    loaded.value = true;
  }
  if (roster) teams.value = roster.teams ?? [];
  if (said) {
    declarations.value = said.declarations;
    myTeam.value = said.team;
    daily.value = said.daily;
    leftToday.value = said.left_today;
  }
  if (bests) {
    records.value = bests.records;
    players.value = bests.players;
  }
}
watch(about, () => {
  events.value = [];
  loaded.value = false;
  load();
});
async function older() {
  const last = events.value[events.value.length - 1];
  const next = last && (await get<{ events: Event[]; more: boolean }>(`/api/game/events?limit=50&before=${last.id}${of.value}`));
  if (!next) return;
  events.value = [...events.value, ...next.events];
  more.value = next.more;
}

async function send(path: string, body: object) {
  if (busy.value) return false;
  busy.value = true;
  problem.value = "";
  let ok = false;
  try {
    const response = await fetch(path, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
    ok = response.ok;
    if (!ok) {
      const detail = (await response.json().catch(() => null))?.detail;
      problem.value = typeof detail === "string" ? detail : "That could not be done.";
    }
  } catch {
    problem.value = "The app is not answering. Try again.";
  }
  busy.value = false;
  await load();
  return ok;
}
async function propose() {
  if (await send("/api/game/declarations", { text: text.value })) text.value = "";
}
const vote = (declaration: Declaration, yes: boolean) => send(`/api/game/declarations/${declaration.id}/vote`, { yes });

let timer = 0;
onMounted(() => {
  load();
  timer = window.setInterval(load, 10000);
});
onUnmounted(() => window.clearInterval(timer));
</script>

<template>
  <main class="page">
    <header class="page-head">
      <h1>Events</h1>
    </header>

    <p v-if="down" class="card err" role="alert">The app is not answering.</p>

    <div class="cols">
      <section class="card timeline">
        <div class="card-head row-between">
          <h2>Timeline</h2>
          <div class="tools">
            <select v-model="about" aria-label="Whose timeline is shown">
              <option value="">Global</option>
              <option v-for="one in teams.filter((each) => each.team > 0)" :key="one.team" :value="one.team">{{ one.name }}</option>
            </select>
            <button type="button" class="secondary" disabled title="Coming later: the game played back over the map">View timelapse</button>
          </div>
        </div>
        <p v-if="!loaded && !down" class="muted">Loading…</p>
        <p v-else-if="loaded && !events.length && about !== ''" class="empty">Nothing about {{ nameOf(about) || "this team" }} yet.</p>
        <p v-else-if="loaded && !events.length" class="empty">Nothing has happened yet. Deaths, kills, lunar events, hives founded, alliances and declarations show here as they come.</p>
        <template v-for="group in days" :key="group.day ?? 'none'">
          <h3>{{ group.day === null ? "Before the first day" : `Day ${group.day}` }}</h3>
          <ol>
            <li v-for="event in group.events" :key="event.id" :class="event.kind" :style="{ '--team': colourOf(event.team) }">
              <span class="mark" :title="KINDS[event.kind]?.name ?? event.kind" aria-hidden="true">{{ KINDS[event.kind]?.mark ?? "•" }}</span>
              <span class="what">{{ event.text }}</span>
              <span v-if="event.team !== null && nameOf(event.team)" class="badge team"><span class="swatch" />{{ nameOf(event.team) }}</span>
              <span class="at muted" :title="heard(event.at)">{{ event.time === null ? "" : timeOfDay(event.time) }}</span>
            </li>
          </ol>
        </template>
        <button v-if="more" type="button" class="secondary older" @click="older">Show older</button>
      </section>

      <div class="side">
        <section class="card">
          <div class="card-head">
            <h2>Declarations</h2>
            <p class="hint">2/3 of a Team required to make a Declaration.<template v-if="daily">&nbsp;{{ daily }} {{ daily === 1 ? "Declaration" : "Declarations" }} per Team per day.</template></p>
          </div>
          <p v-if="problem" class="err" role="alert">{{ problem }}</p>
          <div v-if="open" class="open">
            <p class="said">“{{ open.text }}”</p>
            <p class="hint">
              Put up by {{ open.proposed_by }}<template v-if="!myTeam"> of {{ open.team_name }}</template>. {{ open.yes }} for, {{ open.no }} against, of {{ open.voters }}; it takes {{ open.needed }}.
            </p>
            <span class="track"><span :style="{ width: Math.min(100, (open.yes / open.needed) * 100) + '%' }" /></span>
            <div v-if="myTeam === open.team" class="btns">
              <button type="button" :class="open.my_vote === true ? 'primary' : 'secondary'" :disabled="busy" @click="vote(open, true)">{{ open.my_vote === true ? "✓ You are for" : "Vote for" }}</button>
              <button type="button" :class="open.my_vote === false ? 'primary' : 'secondary'" :disabled="busy" @click="vote(open, false)">{{ open.my_vote === false ? "✓ You are against" : "Vote against" }}</button>
            </div>
          </div>
          <p v-else-if="myTeam && leftToday === 0" class="hint">Your team has made {{ daily === 1 ? "its declaration" : `its ${daily} declarations` }} for today. It can make another on the next day of the world.</p>
          <form v-else-if="myTeam" class="put" @submit.prevent="propose">
            <div class="counted">
              <textarea v-model="text" rows="2" :maxlength="LONGEST" placeholder="Write your Declaration here" aria-label="What your team declares" />
              <span class="count" aria-hidden="true">{{ text.length }}/{{ LONGEST }}</span>
            </div>
            <div class="send">
              <button type="submit" class="primary" :disabled="busy || !text.trim()">Put to the vote</button>
            </div>
          </form>
          <p v-else-if="!declarations.length" class="hint">A team's players put declarations to their team's vote. The ones that are made show on the timeline.</p>
          <ul v-if="settled.length" class="settled">
            <li v-for="one in settled" :key="one.id">
              <span class="badge" :class="one.status === 'made' ? 'ok' : 'err'">{{ one.status }}</span>
              <span class="what">“{{ one.text }}”</span>
              <span class="muted">{{ one.yes }} of {{ one.voters }}</span>
            </li>
          </ul>
        </section>

        <section class="card">
          <h2>Stats</h2>
          <dl class="facts records">
            <div v-for="record in records" :key="record.id">
              <dt>{{ record.name }}</dt>
              <dd v-if="record.player">
                <strong>{{ record.player }}</strong>
                <span class="muted">{{ shown(record) }}</span>
              </dd>
              <dd v-else class="muted">Nobody yet</dd>
            </div>
          </dl>
          <table v-if="players.length" class="list players">
            <thead>
              <tr>
                <th>Player</th>
                <th class="num" title="Experience points earned: what counts for the score">XP</th>
                <th class="num" title="Mobs killed">Mobs</th>
                <th class="num" title="Players killed">Players</th>
                <th class="num">Deaths</th>
                <th class="num">Longest life</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="line in players" :key="line.name" :style="{ '--team': colourOf(line.team) }">
                <td class="name"><span class="swatch" :title="nameOf(line.team) || 'On no team'" />{{ line.name }}</td>
                <td class="num">{{ line.xp.toLocaleString() }}</td>
                <td class="num">{{ line.mob_kills.toLocaleString() }}</td>
                <td class="num">{{ line.player_kills.toLocaleString() }}</td>
                <td class="num">{{ line.deaths.toLocaleString() }}</td>
                <td class="num">{{ length(line.longest_life) }}</td>
              </tr>
            </tbody>
          </table>
          <p v-else class="hint">The game has told of no players yet. Their counts show once its world runs with the current mod.</p>
        </section>
      </div>
    </div>
  </main>
</template>

<style scoped>
p.card {
  margin: 0;
}
/* the timeline beside the declarations and the stats; one under the other where the page is narrow */
.cols {
  display: grid;
  grid-template-columns: minmax(0, 3fr) minmax(340px, 2fr);
  gap: 20px;
  align-items: start;
}
.side {
  display: grid;
  gap: 20px;
  min-width: 0;
}
@media (max-width: 1100px) {
  .cols {
    grid-template-columns: minmax(0, 1fr);
  }
}
.tools {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.card-head .hint {
  margin-top: 4px;
}
.timeline h3 {
  margin: 14px 0 4px;
  font-size: 12px;
  font-weight: 700;
  color: var(--muted);
}
.timeline h3:first-of-type {
  margin-top: 0;
}
.timeline ol {
  list-style: none;
  margin: 0;
  padding: 0;
}
.timeline li {
  display: grid;
  grid-template-columns: 26px minmax(0, 1fr) auto auto;
  align-items: center;
  gap: 10px;
  min-height: 36px;
  padding: 5px 0 5px 8px;
  border-left: 3px solid var(--team);
  border-bottom: 1px solid var(--border);
}
.timeline li:last-child {
  border-bottom: 0;
}
.timeline .mark {
  text-align: center;
  font-size: 15px;
  color: var(--muted);
}
.timeline li.declaration .what {
  font-style: italic;
}
.timeline li.start .mark {
  color: var(--ok);
}
.timeline li.death .mark,
.timeline li.kill .mark,
.timeline li.defeat .mark {
  color: var(--danger);
}
.timeline li.lunar .mark,
.timeline li.boss .mark {
  color: var(--accent);
}
.timeline .at {
  grid-column: 4;
  font-size: 12px;
  white-space: nowrap;
}
.badge.team {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.swatch {
  display: inline-block;
  flex: 0 0 auto;
  width: 10px;
  height: 10px;
  border-radius: 3px;
  background: var(--team);
  box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--text) 25%, transparent);
}
.older {
  margin-top: 12px;
}
.open .said,
.settled .what {
  font-style: italic;
}
.open .said {
  margin: 0 0 6px;
  font-size: 15px;
}
.open .track {
  display: block;
  height: 6px;
  margin: 8px 0 12px;
  border-radius: 999px;
  background: var(--panel-2);
  border: 1px solid var(--border);
  overflow: hidden;
}
.open .track span {
  display: block;
  height: 100%;
  background: var(--ok);
}
.put {
  display: grid;
  gap: 8px;
}
.put textarea {
  display: block;
  width: 100%;
  resize: vertical;
  font: inherit;
  padding-bottom: 22px;
}
/* the box with how many letters it holds, of how many it may, in its bottom right corner */
.counted {
  position: relative;
}
.count {
  position: absolute;
  right: 10px;
  bottom: 6px;
  font-size: 12px;
  line-height: 1;
  color: var(--muted);
  font-variant-numeric: tabular-nums;
  pointer-events: none;
}
.send {
  display: flex;
  justify-content: flex-end;
}
.settled {
  list-style: none;
  margin: 14px 0 0;
  padding: 10px 0 0;
  border-top: 1px solid var(--border);
  display: grid;
  gap: 6px;
}
.settled li {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: baseline;
  gap: 8px;
  font-size: 13px;
}
.records {
  grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  margin-bottom: 14px;
}
.records dd {
  align-items: baseline;
}
.players .num {
  text-align: right;
  font-variant-numeric: tabular-nums;
}
.players td.name {
  display: flex;
  align-items: center;
  gap: 8px;
}
</style>
