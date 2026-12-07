<script setup lang="ts">
// The game, for whoever is logged in. Three sections:
//  - World: the day and time of the world, how long the game has run, and its counters (the time left to
//    found a hive, the time left of the game's length, the mobs' difficulty), as the game last sent them
//    (GET /api/game/clock). They are counted on here, second by second, while the game runs.
//  - Progress: a graph of every team's score over the game, or of one of the things behind it
//    (components/ScoreGraph.vue).
//  - Teams: every team down the page, the highest score first. On the left of each its score, with a bar
//    against the highest and the points of each of its parts (experience, hive, combat) and, opened, what
//    was counted for each (GET /api/game/scores: everyone sees every team's). On the right the team itself:
//    its flag and colour, its alliance, and its players with what each has brought it, its leader marked
//    (GET /api/game/teams); and the changes whoever is logged in may ask for (GET /api/game/teams/mine
//    says which, so only those buttons are shown): a player joins a team while on none, and switches where
//    the setup has it on; a team's leader hands the lead on, and offers, withdraws, takes up and leaves
//    alliances; the host does all of it, for any team and any player.
// A change is an order (backend/app/teams.py): the game carries it out within two heartbeats and says how
// it went. The last one asked for here is shown in a line over the teams until the next.
import { computed, onMounted, onUnmounted, ref } from "vue";
import { auth } from "../auth";
import GameConfig from "../components/GameConfig.vue";
import ScoreGraph from "../components/ScoreGraph.vue";
import { useLooks } from "../looks";
import { status } from "../status";

type Player = { id: string; name: string };
type Team = { team: number; id: string; name: string; colour: string; hive: boolean; players: Player[]; leader: string | null; alliance: string | null; defeated: boolean; offers: number[] };
type Mine = { role: string; team: number | null; leader: boolean; may_join: boolean; may_switch: boolean; may_ally: boolean; may_hand_over: boolean; manages: boolean; alliances: boolean };
type Clock = { day: number; time: number; played_ticks: number | null; forfeit_ticks: number | null; difficulty: number | null; game_ticks_left: number | null };
type ScoreLine = { name: string; count: number; points: number };
type ScorePart = { id: string; name: string; points: number; lines: ScoreLine[] };
type TeamScore = { team: number; name: string; colour: string; defeated: boolean; total: number; parts: ScorePart[]; players?: { id: string; name: string; points: number }[] };
type Order = { id: number; kind: string; status: string; message: string | null; asked_by: string; asked_at: string; settled_at: string | null };

// Minecraft's own team colours, as the game shows them
const HEX: Record<string, string> = { red: "#ff5555", blue: "#5555ff", green: "#55ff55", yellow: "#ffff55", light_purple: "#ff55ff", aqua: "#55ffff", gold: "#ffaa00", white: "#ffffff" };
const TICKS_A_SECOND = 20;
const TICKS_A_DAY = 24000;
const NEW = "\u0000new"; // the alliance select's "New alliance…"

const teams = ref<Team[] | null>(null);
const { load: loadLooks, flag } = useLooks(); // each team's flag, beside its colour in the Teams section
const loaded = ref(false);
const config = ref<InstanceType<typeof GameConfig> | null>(null); // the window View Game Config opens
const scores = ref<TeamScore[] | null>(null); // each team's score and what it is made of
const counted = ref(true); // whether the game has said what its players have done
const highest = computed(() => Math.max(1, ...(scores.value ?? []).map((team) => team.total)));
const mine = ref<Mine | null>(null);
const asked = ref<Order | null>(null); // the last change asked for on this page, and how it went
const clock = ref<Clock | null>(null);
const clockAt = ref(0); // when the clock was heard, by this browser's time
const nowAt = ref(Date.now());
const problem = ref("");
const busy = ref(false);
const down = ref(false); // the app did not answer the last time it was asked
const known = ref<string[]>([]); // the host's list of players, to pick a name from
const placing = ref({ player: "", to: "" }); // the host's form: a name, and a team's number or "spectators"

const me = computed(() => auth.me?.username.toLowerCase() ?? "");
const myTeam = computed(() => teams.value?.find((team) => team.team === mine.value?.team) ?? null);
const playing = computed(() => (teams.value ?? []).filter((team) => team.team > 0));
// the team of the defeated is shown once someone is on it
const fallen = computed(() => (teams.value ?? []).find((team) => team.team === 0 && team.players.length) ?? null);
const alliances = computed(() => [...new Set(playing.value.map((team) => team.alliance).filter((name): name is string => !!name))].sort());
const waiting = computed(() => asked.value?.status === "waiting");
const halted = computed(() => !!status.game && !status.game.world?.online); // the game is known not to be running

// time passes in the game while it runs and nothing holds it
const passing = computed(() => {
  const world = status.game?.world;
  return !!world && world.online && !world.frozen && world.setup_current;
});
/** Ticks gone by in the game since the clock was heard. */
const since = computed(() => (passing.value ? Math.max(0, Math.floor(((nowAt.value - clockAt.value) / 1000) * TICKS_A_SECOND)) : 0));

/** Ticks as hours, minutes and seconds of the game running, as the counters in the game show them. */
function span(ticks: number) {
  const seconds = Math.ceil(ticks / TICKS_A_SECOND);
  const two = (n: number) => String(n).padStart(2, "0");
  return `${Math.floor(seconds / 3600)}:${two(Math.floor(seconds / 60) % 60)}:${two(seconds % 60)}`;
}
/** The same in days of the world, of twenty minutes each. */
function days(ticks: number) {
  const count = ticks / TICKS_A_DAY;
  return `${count >= 10 ? Math.round(count) : count.toFixed(1)} ${count === 1 ? "day" : "days"}`;
}
// the facts of the World section, each with what it means for its tip
const facts = computed(() => {
  const said = clock.value;
  if (!said) return [];
  const total = (said.day - 1) * TICKS_A_DAY + said.time + since.value;
  const hour = (Math.floor((total % TICKS_A_DAY) / 1000) + 6) % 24; // a day of the world begins at six in the morning
  const minute = Math.floor((((total % TICKS_A_DAY) % 1000) * 60) / 1000);
  const rows = [{ label: "World time", value: `Day ${Math.floor(total / TICKS_A_DAY) + 1}, ${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`, note: "", tip: "The day of the world and the time of it. A day lasts twenty minutes.", warn: false }];
  if (said.played_ticks !== null) {
    const played = said.played_ticks + since.value;
    rows.push({ label: "Time played", value: span(played), note: days(played), tip: "How long the game has run since its players were first let go.", warn: false });
  }
  if (said.forfeit_ticks !== null) {
    const left = Math.max(0, said.forfeit_ticks - (said.played_ticks === null ? 0 : since.value)); // it stands still until the players are let go
    rows.push({ label: "Time to found a hive", value: left ? span(left) : "Run out", note: left ? days(left) : "", tip: "The time a team has left to found its hive: the forfeit.", warn: left < TICKS_A_DAY });
  }
  if (said.game_ticks_left !== null) {
    const left = Math.max(0, said.game_ticks_left - (said.played_ticks === null ? 0 : since.value));
    rows.push({ label: "Game ends in", value: left ? span(left) : "Time is up", note: left ? days(left) : "", tip: "What is left of the game's length: this game has a time limit.", warn: left < TICKS_A_DAY });
  }
  if (said.difficulty !== null) rows.push({ label: "Mob difficulty", value: said.difficulty.toFixed(1), note: "", tip: "How hard the mobs are, as the colonies have raised it.", warn: false });
  return rows;
});

// every team with its score, the highest first (the winning team at the top); the team of the defeated,
// which has no score, last
const ranked = computed(() => {
  const of = new Map((scores.value ?? []).map((score) => [score.team, score]));
  const rows = playing.value.map((team) => ({ team, score: of.get(team.team) ?? null })).sort((a, b) => (b.score?.total ?? 0) - (a.score?.total ?? 0) || a.team.team - b.team.team);
  return [...rows.map((row, index) => ({ ...row, place: index + 1 })), ...(fallen.value ? [{ team: fallen.value, score: null, place: 0 }] : [])];
});
/** What an opened score lists: the lines worth some points (more or less than none), and the parts that have one. */
function scored(score: TeamScore) {
  return score.parts.map((part) => ({ ...part, lines: part.lines.filter((line) => line.points !== 0) })).filter((part) => part.lines.length);
}
/** A team's players with what each has brought it, the most first; null where there is no score to say. */
function listed(team: Team, score: TeamScore | null) {
  const points = new Map((score?.players ?? []).map((player) => [player.id, player.points]));
  const rows = team.players.map((player) => ({ ...player, points: score?.players ? (points.get(player.id) ?? 0) : null }));
  return rows.sort((a, b) => (b.points ?? 0) - (a.points ?? 0));
}

function named(number: number) {
  return teams.value?.find((team) => team.team === number)?.name ?? `team ${number}`;
}
function leaderOf(team: Team) {
  return team.players.find((player) => player.id === team.leader)?.name ?? null;
}
function allied(team: Team) {
  return !!myTeam.value && team.team !== myTeam.value.team && !!team.alliance && team.alliance === myTeam.value.alliance;
}
/** What my team's leader may do about another team: "accept" its offer, "offer" one, or "offered" already. */
function diplomacy(team: Team) {
  const own = myTeam.value;
  if (!mine.value?.may_ally || !own || team.team === own.team || team.team === 0 || team.defeated || allied(team)) return "";
  if (own.offers.includes(team.team)) return "accept";
  return team.offers.includes(own.team) ? "offered" : "offer";
}

async function get<T>(path: string): Promise<T | null> {
  try {
    const response = await fetch(path);
    return response.ok ? await response.json() : null;
  } catch {
    return null;
  }
}

async function load() {
  const [roster, allowed, time, order, scored] = await Promise.all([
    get<{ teams: Team[] | null }>("/api/game/teams"),
    get<Mine>("/api/game/teams/mine"),
    get<{ clock: Clock | null }>("/api/game/clock"),
    waiting.value ? get<Order>(`/api/game/teams/orders/${asked.value!.id}`) : null,
    get<{ counted: boolean; teams: TeamScore[] | null }>("/api/game/scores"),
  ]);
  if (scored) {
    scores.value = scored.teams;
    counted.value = scored.counted;
  }
  if (roster) teams.value = roster.teams;
  if (allowed) mine.value = allowed;
  loadLooks();
  if (time) {
    clock.value = time.clock;
    clockAt.value = nowAt.value = Date.now();
  }
  if (order) asked.value = order;
  if (roster && allowed) loaded.value = true;
  down.value = !roster || !allowed; // said until the app answers again
}

/** Asks for a change. The game answers within ten seconds: the order shows under the teams until then. */
async function ask(path: string, method: string, body?: object, sure?: string) {
  if (busy.value || (sure && !confirm(sure))) return;
  busy.value = true;
  problem.value = "";
  try {
    const response = await fetch(`/api/game/teams${path}`, { method, headers: body ? { "Content-Type": "application/json" } : undefined, body: body && JSON.stringify(body) });
    const answer = await response.json().catch(() => null);
    if (response.ok) asked.value = answer;
    else {
      asked.value = null;
      problem.value = typeof answer?.detail === "string" ? answer.detail : "That could not be asked of the game.";
    }
  } catch {
    problem.value = "The app is not answering. Try again.";
  }
  busy.value = false;
  await load();
}

const join = (team: Team) =>
  ask(`/${team.team}/players`, "POST", { player: auth.me!.username }, myTeam.value ? `Leave ${myTeam.value.name} and join ${team.name}?` : undefined);
const makeLeader = (team: Team, player: Player) =>
  ask(`/${team.team}/leader`, "PUT", { player: player.name }, `Make ${player.name} the leader of ${team.name}?` + (mine.value?.manages ? "" : " You will no longer lead it."));
const offer = (team: Team) => ask(`/${myTeam.value!.team}/alliance/offers`, "POST", { team: team.team });
const withdraw = (team: Team) => ask(`/${myTeam.value!.team}/alliance/offers/${team.team}`, "DELETE");
const leaveAlliance = (team: Team) => ask(`/${team.team}/alliance`, "DELETE", undefined, `Take ${team.name} out of the alliance ${team.alliance}?`);
const defeat = (team: Team) => ask(`/${team.team}/defeat`, "POST", undefined, `Put ${team.name} out of the game? Its players go where the setup sends the defeated.`);
const restore = (team: Team) => ask(`/${team.team}/restore`, "POST");

/** The host moves a player: to a team by its number, or to the spectators. */
function move(player: string, to: string) {
  if (!player.trim() || to === "") return;
  return to === "spectators" ? ask("/spectators", "POST", { player: player.trim() }) : ask(`/${to}/players`, "POST", { player: player.trim() });
}
async function place() {
  await move(placing.value.player, placing.value.to);
  if (!problem.value) placing.value.player = "";
}
function moved(player: Player, event: Event) {
  const select = event.target as HTMLSelectElement;
  move(player.name, select.value);
  select.value = "";
}
/** The host sets a team's alliance: one there is, a new one by name, or none. */
function allianceChosen(team: Team, event: Event) {
  const select = event.target as HTMLSelectElement;
  const chosen = select.value;
  select.value = team.alliance ?? "";
  if (chosen === (team.alliance ?? "")) return;
  if (chosen === "") return ask(`/${team.team}/alliance`, "DELETE");
  const name = chosen === NEW ? window.prompt(`A name for ${team.name}'s new alliance:`)?.trim() : chosen;
  if (name) ask(`/${team.team}/alliance`, "PUT", { alliance: name.slice(0, 40) });
}

function when(moment: string) {
  return new Date(moment).toLocaleTimeString();
}

// asked again as often as the game's heartbeat; faster while an order waits for the game
let timer = 0;
let second = 0;
let stopped = false;
async function tick() {
  await load();
  if (!stopped) timer = window.setTimeout(tick, waiting.value ? 1500 : 5000);
}
onMounted(async () => {
  tick();
  second = window.setInterval(() => (nowAt.value = Date.now()), 1000);
  if (auth.me?.role === "host") known.value = ((await get<{ username: string }[]>("/api/players")) ?? []).map((player) => player.username);
});
onUnmounted(() => {
  stopped = true;
  window.clearTimeout(timer);
  window.clearInterval(second);
});
</script>

<template>
  <main class="page">
    <header class="page-head with-action">
      <div>
        <h1>Score</h1>
        <p v-if="myTeam">
          You are on <strong>{{ myTeam.name }}</strong
          ><template v-if="mine?.leader">, and lead it</template>.
        </p>
        <p v-else-if="mine?.manages">The world's time and its teams. A change is asked of the game, which carries it out within a few seconds.</p>
        <p v-else-if="loaded && teams">You are on no team{{ mine?.may_join ? ": pick one below." : "." }}</p>
        <p v-else>The world's time and its teams.</p>
      </div>
      <button type="button" class="secondary" title="How the host has set this game up: every setting, in words" @click="config?.open()">View Game Config</button>
    </header>
    <GameConfig ref="config" />

    <p v-if="problem || down" class="card err" role="alert">{{ problem || "The app is not answering." }}</p>
    <p v-if="loaded && teams && halted" class="card warn" role="status">The game is not running: the teams are as it last sent them, and nothing can be changed until it runs again.</p>

    <p v-if="!loaded && !down" class="card muted">Loading…</p>
    <p v-else-if="loaded && !teams" class="card empty">The game has sent no teams yet. They show here once its world is running.</p>

    <section v-if="facts.length" class="card">
      <h2>World</h2>
      <dl class="facts world">
        <div v-for="fact in facts" :key="fact.label" :title="fact.tip">
          <dt>{{ fact.label }}</dt>
          <dd :class="{ warn: fact.warn }">
            <strong>{{ fact.value }}</strong>
            <span v-if="fact.note" class="muted">{{ fact.note }}</span>
          </dd>
        </div>
      </dl>
    </section>

    <ScoreGraph v-if="teams && scores" :teams="scores" />

    <section v-if="teams" class="card">
      <div class="card-head row-between">
        <h2>Teams</h2>
        <p v-if="asked" class="asked" :class="{ ok: asked.status === 'done', err: asked.status === 'refused', muted: asked.status === 'waiting' }" role="status">
          {{ asked.message ?? "Asked: waiting for the game…" }}
        </p>
        <form v-if="mine?.manages && teams" class="btns place" @submit.prevent="place">
          <input v-model="placing.player" list="team-players" maxlength="16" pattern="[A-Za-z0-9_]{1,16}" title="Letters, numbers and _, 16 at most" placeholder="Minecraft name" aria-label="Minecraft name of the player to move" />
          <datalist id="team-players"><option v-for="name in known" :key="name" :value="name" /></datalist>
          <select v-model="placing.to" aria-label="Where to put the player">
            <option value="" disabled>Put on…</option>
            <option v-for="team in teams" :key="team.team" :value="String(team.team)" :disabled="team.defeated">{{ team.name }}</option>
            <option value="spectators">Spectators</option>
          </select>
          <button type="submit" class="primary" :disabled="busy || !placing.player.trim() || placing.to === ''">Move player</button>
        </form>
      </div>

      <ol class="ranked" aria-label="Every team, the highest score first">
        <li v-for="{ team, score, place: rank } in ranked" :key="team.team" class="team" :class="{ own: team.team === mine?.team, out: team.defeated || team.team === 0 }" :style="{ '--team': HEX[team.colour] ?? 'var(--muted)' }">
          <!-- on the left, the team's score -->
          <div class="score">
            <template v-if="score">
              <details>
                <summary title="Open for what was counted">
                  <span class="rank" :aria-label="`Place ${rank}`">{{ rank }}</span>
                  <strong>{{ score.total.toLocaleString() }}</strong>
                  <span class="track"><span :style="{ width: Math.max(0, Math.min(100, (score.total / highest) * 100)) + '%' }" /></span>
                  <span class="parts">
                    <span v-for="part in score.parts" :key="part.id"
                      >{{ part.name }} <b>{{ part.points.toLocaleString() }}</b></span
                    >
                  </span>
                </summary>
                <table class="list breakdown">
                  <thead>
                    <tr>
                      <th>Counted</th>
                      <th class="num">How many</th>
                      <th class="num">Points</th>
                    </tr>
                  </thead>
                  <tbody v-for="part in scored(score)" :key="part.id">
                    <tr v-for="line in part.lines" :key="line.name">
                      <td>{{ line.name }}</td>
                      <td class="num">{{ line.count.toLocaleString() }}</td>
                      <td class="num" :class="{ err: line.points < 0 }">{{ line.points.toLocaleString() }}</td>
                    </tr>
                    <tr class="sum">
                      <td>{{ part.name }}</td>
                      <td />
                      <td class="num">{{ part.points.toLocaleString() }}</td>
                    </tr>
                  </tbody>
                  <tbody v-if="!scored(score).length">
                    <tr>
                      <td class="muted" colspan="3">Nothing has scored yet.</td>
                    </tr>
                  </tbody>
                  <tfoot>
                    <tr>
                      <td>Score</td>
                      <td />
                      <td class="num">{{ score.total.toLocaleString() }}</td>
                    </tr>
                  </tfoot>
                </table>
              </details>
            </template>
            <span v-else class="muted">No score</span>
          </div>

          <!-- on the right, the team itself: its flag, and beside it its colour, its alliance, its players -->
          <div class="about">
            <img v-if="flag(team.team)" class="flag" :src="flag(team.team)" :alt="`The flag of ${team.name}`" />
            <div class="info">
            <div class="team-head">
              <span class="swatch" :title="`Colour: ${team.colour.replace('_', ' ')}`" />
              <h3>{{ team.name }}</h3>
              <span v-if="team.team === mine?.team" class="badge warn">your team</span>
              <span v-if="team.defeated" class="badge err">defeated</span>
              <span v-if="allied(team)" class="badge ok">your ally</span>
              <span v-if="team.team > 0 && mine?.alliances" class="alliance">
                <span class="muted">Alliance</span>
                <select v-if="mine.manages" :value="team.alliance ?? ''" :disabled="busy || team.defeated" :aria-label="`Alliance of ${team.name}`" @change="allianceChosen(team, $event)">
                  <option value="">None</option>
                  <option v-for="name in alliances" :key="name" :value="name">{{ name }}</option>
                  <option :value="NEW">New alliance…</option>
                </select>
                <strong v-else>{{ team.alliance ?? "None" }}</strong>
              </span>
            </div>

            <p v-if="mine?.alliances && team.offers.length && (mine.manages || team.team === mine.team)" class="hint offers">
              Offered an alliance by {{ team.offers.map(named).join(", ") }}.
            </p>

            <ul v-if="team.players.length" class="players">
              <li v-for="player in listed(team, score)" :key="player.id">
                <span class="who">
                  {{ player.name }}
                  <span v-if="player.id === team.leader" class="badge" title="Leads the team: makes and leaves its alliances">leader</span>
                  <span v-if="player.name.toLowerCase() === me" class="badge warn">you</span>
                </span>
                <span class="btns">
                  <button
                    v-if="team.team > 0 && player.id !== team.leader && (mine?.manages || (mine?.may_hand_over && team.team === mine.team))"
                    type="button"
                    class="secondary small"
                    :disabled="busy"
                    @click="makeLeader(team, player)"
                  >
                    Make leader
                  </button>
                  <select v-if="mine?.manages" class="small" :disabled="busy" :aria-label="`Move ${player.name}`" @change="moved(player, $event)">
                    <option value="">Move to…</option>
                    <option v-for="other in teams.filter((one) => one.team !== team.team)" :key="other.team" :value="String(other.team)" :disabled="other.defeated">{{ other.name }}</option>
                    <option value="spectators">Spectators</option>
                  </select>
                </span>
                <span v-if="player.points !== null" class="points" title="What this player has brought the team: their experience and their combat">{{ player.points.toLocaleString() }}</span>
              </li>
            </ul>
            <p v-else class="muted none">No players.</p>

            <div v-if="team.team > 0" class="btns foot">
              <button v-if="mine?.may_join && !team.defeated" type="button" class="primary" :disabled="busy" @click="join(team)">Join</button>
              <button v-if="mine?.may_switch && team.team !== mine.team && !team.defeated" type="button" class="secondary" :disabled="busy" @click="join(team)">Switch to this team</button>
              <button v-if="diplomacy(team) === 'accept'" type="button" class="primary" :disabled="busy" title="They have offered your team an alliance" @click="offer(team)">Accept alliance</button>
              <button v-if="diplomacy(team) === 'offer'" type="button" class="secondary" :disabled="busy" @click="offer(team)">Offer alliance</button>
              <template v-if="diplomacy(team) === 'offered'">
                <button type="button" class="secondary" :disabled="busy" title="Take back the alliance your team offered them" @click="withdraw(team)">Withdraw offer</button>
                <span class="hint">Alliance offered: waiting for their leader.</span>
              </template>
              <button v-if="mine?.may_ally && team.team === mine.team && team.alliance" type="button" class="secondary danger" :disabled="busy" @click="leaveAlliance(team)">Leave alliance</button>
              <template v-if="mine?.manages">
                <button v-if="team.defeated" type="button" class="secondary" :disabled="busy" @click="restore(team)">Restore</button>
                <button v-else type="button" class="secondary danger" :disabled="busy" @click="defeat(team)">Defeat</button>
              </template>
            </div>
            </div>
          </div>
        </li>
      </ol>
      <p v-if="scores && !counted" class="hint later">Experience and combat are not counted yet: the game running this world is older than the mod that reports them. They show once the game is restarted with the current mod.</p>
    </section>
  </main>
</template>

<style scoped>
p.card {
  margin: 0;
}
.card-head .place {
  margin-left: auto;
}
.card-head .place input {
  width: 170px;
}
/* how the last change asked for went: one line, beside the heading */
.asked {
  margin: 0;
  min-width: 0;
}
dl.world dd {
  align-items: baseline;
  font-variant-numeric: tabular-nums;
}
dl.world dd strong {
  font-size: 18px;
}
/* the teams, one under another: its score on the left, the team itself on the right */
.ranked {
  list-style: none;
  margin: 0;
  padding: 0;
}
.ranked > li {
  display: grid;
  grid-template-columns: minmax(260px, 2fr) minmax(0, 3fr);
  gap: 14px 28px;
  align-items: start;
  padding: 16px 0 16px 14px;
  border-top: 1px solid var(--border);
  border-left: 3px solid var(--team);
}
.ranked > li:first-child {
  border-top: 0;
  padding-top: 4px;
}
.ranked > li.own {
  background: color-mix(in srgb, var(--accent) 5%, transparent);
}
.ranked > li.out {
  opacity: 0.7;
}
@media (max-width: 900px) {
  .ranked > li {
    grid-template-columns: minmax(0, 1fr);
  }
}
.score {
  min-width: 0;
}
.score summary {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  align-items: center;
  gap: 8px 12px;
  cursor: pointer;
  list-style: none;
}
.score summary::-webkit-details-marker {
  display: none;
}
.score summary:hover strong {
  color: var(--accent);
}
/* the team's place: 1 for the highest score */
.rank {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  border: 1px solid var(--border);
  background: var(--panel-2);
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}
.ranked > li:first-child .rank {
  border-color: var(--accent);
  color: var(--accent);
}
.score strong {
  font-size: 26px;
  line-height: 1;
  font-variant-numeric: tabular-nums;
}
/* the bar: the team's score against the highest there is */
.score .track {
  grid-column: 1 / -1;
  height: 6px;
  border-radius: 999px;
  background: var(--panel-2);
  border: 1px solid var(--border);
  overflow: hidden;
}
.score .track span {
  display: block;
  height: 100%;
  background: var(--team);
}
/* the points of each part, under the bar */
.score .parts {
  grid-column: 1 / -1;
  display: flex;
  flex-wrap: wrap;
  gap: 2px 14px;
  font-size: 12px;
  color: var(--muted);
}
.score .parts b {
  color: var(--text);
  font-variant-numeric: tabular-nums;
}
/* the team: its flag on the left, the rest of it beside the flag */
.about {
  min-width: 0;
  display: flex;
  align-items: flex-start;
  gap: 16px;
}
.info {
  flex: 1 1 auto;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.breakdown {
  margin-top: 8px;
}
.breakdown th,
.breakdown td {
  padding: 4px 8px;
}
.breakdown .num {
  text-align: right;
  font-variant-numeric: tabular-nums;
}
.breakdown .sum td,
.breakdown tfoot td {
  font-weight: 600;
}
.breakdown tfoot td {
  border-top: 2px solid var(--border);
  border-bottom: 0;
}
.later {
  margin-top: 12px;
}
.team-head {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.team-head h3 {
  margin: 0;
  min-width: 0;
  font-size: 15px;
  color: var(--text);
  text-transform: none;
  letter-spacing: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
/* a team's flag: a banner's face, twenty pixels by forty, drawn small beside its colour */
.flag {
  flex: 0 0 auto;
  width: 49px;
  height: 98px;
  border-radius: 3px;
  image-rendering: pixelated;
  box-shadow: 0 0 0 1px color-mix(in srgb, var(--text) 25%, transparent);
}
.swatch {
  flex: 0 0 auto;
  width: 12px;
  height: 12px;
  border-radius: 3px;
  background: var(--team);
  box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--text) 25%, transparent);
}
/* the team's alliance, at the right of its name */
.alliance {
  margin-left: auto;
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  white-space: nowrap;
}
.alliance select {
  padding: 3px 6px;
}
.offers {
  margin: 0;
  color: var(--accent);
}
.players {
  list-style: none;
  margin: 0;
  padding: 0;
  border-top: 1px solid var(--border);
}
.players li {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 36px;
  padding: 4px 0;
  border-bottom: 1px solid var(--border);
}
.players .who {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-weight: 600;
}
.players .btns {
  flex-wrap: nowrap;
  gap: 6px;
  margin-left: auto;
}
/* what the player has brought the team, at the right of their line */
.players .points {
  flex: 0 0 auto;
  min-width: 56px;
  text-align: right;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}
.none {
  margin: 0;
  padding: 8px 0;
  border-top: 1px solid var(--border);
  border-bottom: 1px solid var(--border);
}
.small {
  padding: 3px 9px;
  font-size: 12px;
}
.foot:empty {
  display: none;
}
.danger:hover {
  border-color: var(--danger);
  color: var(--danger);
}
</style>
