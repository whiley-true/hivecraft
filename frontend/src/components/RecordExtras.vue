<script setup lang="ts">
// The rest of the game's record, under the plan, the graph and the maps of pages/Record.vue: the firsts
// (who earned what, and who was first), the deaths in detail, each player's records and habits, who spent
// time with whom, the alliances and declarations, and who photographed and posted the most. All of it is
// fetched once, when the record is opened.
import { computed, onMounted, ref } from "vue";
import { HEX, get } from "../myteam";

type Team = { team: number; name: string; colour: string };
type Snapshot = { player: string; team: number | null; more: Record<string, number | Record<string, number>> };
type Moment = { kind: string; text: string; player: string; team: number | null; dimension: string | null; x: number | null; y: number | null; z: number | null; tick: number | null; day: number | null; at: string; data: Record<string, string | number | null> };
type Habit = { player: string; team: number | null; seconds: number; dimensions: Record<string, number>; biomes: Record<string, number>; depth: Record<string, number> };
type Pair = { a: string; b: string; same_team: boolean; seconds: number };
type Stance = { tick: number | null; day: number | null; team: number | null; kind: string; text: string };
type Vote = { id: number; team: number; text: string; proposed_by: string; status: string; day: number | null; yes: string[]; no: string[] };
type Snapper = { player: string; team: number | null; photos: number; clips: number; selfies: number; filter: string | null; posts: number; reactions_given: number; reactions_received: number; comments: number; appearances: number };
type Liked = { post: number; photo: number | null; player: string; caption: string; reactions: number; comments: number; day: number | null };

const props = defineProps<{ teams: Team[]; latest: Snapshot[] }>();

const moments = ref<Moment[]>([]);
const habits = ref<{ players: Habit[]; together: Pair[] } | null>(null);
const politics = ref<{ timeline: Stance[]; declarations: Vote[] } | null>(null);
const social = ref<{ players: Snapper[]; liked: Liked[] } | null>(null);

const colourOf = (team: number | null) => HEX[props.teams.find((one) => one.team === team)?.colour ?? ""] ?? "#9aa3b8";
const teamName = (team: number | null) => props.teams.find((one) => one.team === team)?.name ?? "No team";
const short = (id: string | null | undefined) => (id ?? "").split(":").pop()!.replace(/[_/]/g, " ");
const span = (ticks: number) => (ticks >= 72000 ? `${(ticks / 72000).toFixed(1)} h` : ticks >= 1200 ? `${Math.round(ticks / 1200)} min` : `${Math.round(ticks / 20)} s`);
const clock = (seconds: number) => (seconds >= 3600 ? `${(seconds / 3600).toFixed(1)} h` : seconds >= 60 ? `${Math.round(seconds / 60)} min` : `${seconds} s`);
const most = (parts: { label: string; share: number }[]) => parts.reduce<{ label: string; share: number } | null>((best, part) => (!best || part.share > best.share ? part : best), null);
const when = (moment: Moment) => (moment.day !== null ? `Day ${moment.day}` : moment.data.earned_at ? new Date(String(moment.data.earned_at)).toLocaleDateString() : "");

// ---------------------------------------------------------------- firsts

const stamp = (moment: Moment) => (moment.data.earned_at ? Date.parse(String(moment.data.earned_at)) : Date.parse(moment.at));
const firsts = computed(() => moments.value.filter((moment) => moment.kind === "first").sort((a, b) => stamp(a) - stamp(b)));
// what is worth a race: the steps every team takes sooner or later, in the order a game goes
const RACE: { what: string; label: string }[] = [
  { what: "minecraft:story/mine_stone", label: "Stone tools" },
  { what: "minecraft:story/smelt_iron", label: "Iron" },
  { what: "minecraft:story/mine_diamond", label: "Diamonds" },
  { what: "minecraft:story/enchant_item", label: "First enchant" },
  { what: "minecraft:story/enter_the_nether", label: "The Nether" },
  { what: "jetpack", label: "Jetpack flight" },
  { what: "minecraft:nether/obtain_blaze_rod", label: "Blaze rod" },
  { what: "minecraft:story/enter_the_end", label: "The End" },
  { what: "minecraft:end/elytra", label: "Elytra" },
  { what: "minecraft:nether/create_beacon", label: "Beacon" },
];
const race = computed(() =>
  RACE.map((step) => {
    const earned = firsts.value.filter((moment) => moment.data.what === step.what);
    const byTeam = props.teams.map((team) => earned.find((moment) => moment.team === team.team) ?? null);
    return { ...step, first: earned[0] ?? null, byTeam };
  }).filter((step) => step.first),
);
const counted = computed(() => {
  const byPlayer = new Map<string, { player: string; team: number | null; total: number; challenges: number; last: Moment }>();
  for (const moment of firsts.value) {
    const one = byPlayer.get(moment.player) ?? { player: moment.player, team: moment.team, total: 0, challenges: 0, last: moment };
    one.total++;
    if (moment.data.rank === "challenge") one.challenges++;
    one.last = moment;
    byPlayer.set(moment.player, one);
  }
  return [...byPlayer.values()].sort((a, b) => b.total - a.total);
});
const everyFirst = ref(false);

// ---------------------------------------------------------------- deaths

const deaths = computed(() => moments.value.filter((moment) => moment.kind === "death"));
const nearMisses = computed(() => moments.value.filter((moment) => moment.kind === "near_miss"));
const costliest = computed(() => [...deaths.value].sort((a, b) => Number(b.data.items ?? 0) + Number(b.data.levels ?? 0) * 20 - (Number(a.data.items ?? 0) + Number(a.data.levels ?? 0) * 20))[0] ?? null);
const longestWalk = computed(() => [...deaths.value].filter((death) => death.data.return_ticks != null).sort((a, b) => Number(b.data.return_ticks) - Number(a.data.return_ticks))[0] ?? null);

// ---------------------------------------------------------------- records, from each player's last snapshot

const num = (one: Snapshot, what: string) => Number(one.more[what] ?? 0);
const top = (one: Snapshot, what: string) => {
  const entries = Object.entries((one.more[what] as Record<string, number>) ?? {}).sort((a, b) => b[1] - a[1]);
  return entries.length ? `${short(entries[0][0])} (${entries[0][1].toLocaleString()})` : "–";
};
const records = computed(() =>
  [...props.latest]
    .sort((a, b) => (a.team ?? 99) - (b.team ?? 99) || a.player.localeCompare(b.player))
    .map((one) => {
      const distance = (one.more.distance as Record<string, number>) ?? {};
      return {
        player: one.player, team: one.team,
        underground: num(one, "best_underground_ticks"), awake: num(one, "best_awake_ticks"), session: num(one, "best_session_ticks"), afk: num(one, "afk_ticks"),
        furthest: num(one, "furthest_from_home"), portals: num(one, "portal_uses"), jetpack: Math.round(num(one, "jetpack_cm") / 100), elytra: Math.round((distance.elytra ?? 0) / 100),
        nearMisses: num(one, "near_misses"), placed: num(one, "placed_total"), topPlaced: top(one, "placed"), eaten: num(one, "eaten_total"), topEaten: top(one, "eaten"),
        broken: num(one, "broken_total"), topBroken: top(one, "broken"), potions: num(one, "potions"),
      };
    }),
);
const tracked = computed(() => props.latest.some((one) => "best_session_ticks" in one.more));

// ---------------------------------------------------------------- kills by mob: the game's own counts, as each player's last snapshot has them

const players = computed(() => [...props.latest].sort((a, b) => (a.team ?? 99) - (b.team ?? 99) || a.player.localeCompare(b.player)));
function byMob(what: "killed" | "killed_by") {
  const rows = new Map<string, { mob: string; counts: number[]; total: number }>();
  players.value.forEach((one, index) => {
    for (const [mob, count] of Object.entries((one.more[what] as Record<string, number>) ?? {})) {
      const row = rows.get(mob) ?? { mob, counts: players.value.map(() => 0), total: 0 };
      row.counts[index] = count;
      row.total += count;
      rows.set(mob, row);
    }
  });
  return [...rows.values()].sort((a, b) => b.total - a.total || a.mob.localeCompare(b.mob));
}
const killed = computed(() => byMob("killed"));
const killedBy = computed(() => byMob("killed_by"));
const everyMob = ref(false);
const MOBS = 15; // rows shown until the rest are asked for
const topCount = (row: { counts: number[] }) => Math.max(...row.counts);

// ---------------------------------------------------------------- habits

const DIM: Record<string, string> = { "minecraft:overworld": "#5ed38a", "minecraft:the_nether": "#ff6b6b", "minecraft:the_end": "#d6c9ff" };
const PALETTE = ["#5ed38a", "#5cc8ff", "#f2c94c", "#ff9f1a", "#c58cff", "#ff6b9d", "#7fe0d0", "#b6c35a"];
function shares(of: Record<string, number>, total: number, colours?: Record<string, string>) {
  const entries = Object.entries(of).sort((a, b) => b[1] - a[1]);
  const shown = entries.slice(0, 6);
  const rest = entries.slice(6).reduce((sum, [, seconds]) => sum + seconds, 0);
  const parts = shown.map(([id, seconds], index) => ({ id, label: short(id), seconds, share: (seconds / total) * 100, colour: colours?.[id] ?? PALETTE[index % PALETTE.length] }));
  if (rest > 0) parts.push({ id: "rest", label: "everywhere else", seconds: rest, share: (rest / total) * 100, colour: "#6b7389" });
  return parts;
}
const habitRows = computed(() =>
  (habits.value?.players ?? [])
    .slice()
    .sort((a, b) => (a.team ?? 99) - (b.team ?? 99) || a.player.localeCompare(b.player))
    .map((one) => {
      const biomeSeconds = Object.values(one.biomes).reduce((sum, seconds) => sum + seconds, 0);
      const overworld = Object.values(one.depth).reduce((sum, seconds) => sum + seconds, 0);
      const deep = Object.entries(one.depth).filter(([y]) => Number(y) < 0).reduce((sum, [, seconds]) => sum + seconds, 0);
      const caves = Object.entries(one.depth).filter(([y]) => Number(y) >= 0 && Number(y) < 48).reduce((sum, [, seconds]) => sum + seconds, 0);
      const high = Object.entries(one.depth).filter(([y]) => Number(y) >= 96).reduce((sum, [, seconds]) => sum + seconds, 0);
      const depth = overworld
        ? [
            { id: "high", label: "Above y 96", seconds: high, share: (high / overworld) * 100, colour: "#cfe8ff" },
            { id: "surface", label: "Surface, y 48 to 95", seconds: overworld - high - caves - deep, share: ((overworld - high - caves - deep) / overworld) * 100, colour: "#5ed38a" },
            { id: "caves", label: "Caves, y 0 to 47", seconds: caves, share: (caves / overworld) * 100, colour: "#a08a6a" },
            { id: "deep", label: "Deepslate, below y 0", seconds: deep, share: (deep / overworld) * 100, colour: "#5a5f72" },
          ].filter((part) => part.seconds > 0)
        : [];
      return { ...one, dims: shares(one.dimensions, one.seconds, DIM), biomeParts: biomeSeconds ? shares(one.biomes, biomeSeconds) : [], depthParts: depth };
    }),
);

// ---------------------------------------------------------------- politics and social

const voteWords = (vote: Vote) => `${vote.yes.length} for${vote.no.length ? `, ${vote.no.length} against` : ""}`;
const snappers = computed(() => (social.value?.players ?? []).filter((one) => one.photos + one.clips + one.posts + one.reactions_given + one.comments + one.appearances > 0));

onMounted(async () => {
  const [happened, lived, decided, snapped] = await Promise.all([
    get<{ moments: Moment[] }>("/api/game/record/moments"),
    get<{ players: Habit[]; together: Pair[] }>("/api/game/record/habits"),
    get<{ timeline: Stance[]; declarations: Vote[] }>("/api/game/record/politics"),
    get<{ players: Snapper[]; liked: Liked[] }>("/api/game/record/social"),
  ]);
  moments.value = happened?.moments ?? [];
  habits.value = lived;
  politics.value = decided;
  social.value = snapped;
});
</script>

<template>
  <section class="card">
    <div class="row-between card-head">
      <h2>Firsts</h2>
      <button v-if="firsts.length" type="button" class="secondary" @click="everyFirst = !everyFirst">{{ everyFirst ? "Hide the full list" : `Every advancement (${firsts.length})` }}</button>
    </div>
    <p v-if="!firsts.length" class="muted none">No advancement has been told to the app yet. Each player's are sent the next time they join with mod 2.71.0.</p>
    <template v-else>
      <div v-if="race.length" class="table-wrap">
        <table class="list">
          <thead>
            <tr><th>Milestone</th><th>First of all</th><th v-for="team in teams" :key="team.team"><span class="dot" :style="{ background: HEX[team.colour] }" />{{ team.name }}</th></tr>
          </thead>
          <tbody>
            <tr v-for="step in race" :key="step.what">
              <td class="name">{{ step.label }}</td>
              <td><span class="dot" :style="{ background: colourOf(step.first!.team) }" />{{ step.first!.player }} <span class="muted">{{ when(step.first!) }}</span></td>
              <td v-for="(moment, index) in step.byTeam" :key="index">
                <template v-if="moment">{{ moment.player }} <span class="muted">{{ when(moment) }}</span></template>
                <span v-else class="muted">not yet</span>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
      <ul class="chips">
        <li v-for="one in counted" :key="one.player" :title="`Latest: ${one.last.data.title}`">
          <span class="dot" :style="{ background: colourOf(one.team) }" /><strong>{{ one.player }}</strong> {{ one.total }} advancements<template v-if="one.challenges">, {{ one.challenges }} of them challenges</template>
        </li>
      </ul>
      <div v-if="everyFirst" class="table-wrap scroll">
        <table class="list">
          <thead><tr><th>When</th><th>Player</th><th>Advancement</th><th>From</th></tr></thead>
          <tbody>
            <tr v-for="moment in firsts" :key="moment.player + moment.data.what">
              <td class="muted">{{ when(moment) }}</td>
              <td><span class="dot" :style="{ background: colourOf(moment.team) }" />{{ moment.player }}</td>
              <td class="name">{{ moment.data.title }} <span v-if="moment.data.rank === 'challenge'" class="badge warn">challenge</span></td>
              <td class="muted">{{ String(moment.data.what).split(":")[0] }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>
  </section>

  <section class="card">
    <h2>Deaths and near misses</h2>
    <p v-if="!deaths.length && !nearMisses.length" class="muted none">Nobody has died or come close since the record began keeping the details (mod 2.71.0).</p>
    <template v-else>
      <dl class="facts">
        <div><dt>Deaths in detail</dt><dd><strong>{{ deaths.length }}</strong></dd></div>
        <div><dt>Near misses</dt><dd><strong>{{ nearMisses.length }}</strong><span class="muted">a heart or less, and alive</span></dd></div>
        <div v-if="costliest"><dt>Most expensive death</dt><dd><strong>{{ costliest.player }}</strong><span class="muted">{{ costliest.data.items }} items, {{ costliest.data.levels }} levels · day {{ costliest.day }}</span></dd></div>
        <div v-if="longestWalk"><dt>Longest walk of shame</dt><dd><strong>{{ longestWalk.player }}</strong><span class="muted">{{ span(Number(longestWalk.data.return_ticks)) }} to get back · day {{ longestWalk.day }}</span></dd></div>
      </dl>
      <div v-if="deaths.length" class="table-wrap scroll">
        <table class="list">
          <thead><tr><th>Day</th><th>Player</th><th>What happened</th><th>Cause</th><th>Killer</th><th class="num">Items carried</th><th class="num">Levels</th><th class="num">Back at the spot in</th></tr></thead>
          <tbody>
            <tr v-for="(death, index) in deaths" :key="index">
              <td class="muted">{{ death.day }}</td>
              <td><span class="dot" :style="{ background: colourOf(death.team) }" />{{ death.player }}</td>
              <td>{{ death.text }}</td>
              <td>{{ short(String(death.data.cause ?? "")) }}</td>
              <td>{{ death.data.killer ? short(String(death.data.killer)) : "–" }}</td>
              <td class="num">{{ death.data.items }}</td>
              <td class="num">{{ death.data.levels }}</td>
              <td class="num">{{ death.data.return_ticks != null ? span(Number(death.data.return_ticks)) : "never" }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </template>
  </section>

  <section class="card">
    <div class="row-between card-head">
      <h2>Kills by mob</h2>
      <button v-if="killed.length > MOBS" type="button" class="secondary" @click="everyMob = !everyMob">{{ everyMob ? "Show the top " + MOBS : `Every mob (${killed.length})` }}</button>
    </div>
    <p v-if="!killed.length && !killedBy.length" class="muted none">No snapshot has the game's own kill counts yet: the first comes five minutes after the game next runs.</p>
    <div v-else class="two mobs">
      <div class="table-wrap">
        <h3 class="sub">Killed <span class="muted">the whole game, spawner mobs included</span></h3>
        <table class="list">
          <thead>
            <tr><th>Mob</th><th v-for="one in players" :key="one.player" class="num"><span class="dot" :style="{ background: colourOf(one.team) }" />{{ one.player }}</th><th class="num">All</th></tr>
          </thead>
          <tbody>
            <tr v-for="row in everyMob ? killed : killed.slice(0, MOBS)" :key="row.mob">
              <td class="name" :title="row.mob">{{ short(row.mob) }}</td>
              <td v-for="(count, index) in row.counts" :key="index" class="num" :class="{ top: count > 0 && count === topCount(row) }">{{ count ? count.toLocaleString() : "–" }}</td>
              <td class="num"><strong>{{ row.total.toLocaleString() }}</strong></td>
            </tr>
          </tbody>
        </table>
      </div>
      <div class="table-wrap">
        <h3 class="sub">Killed by</h3>
        <table v-if="killedBy.length" class="list">
          <thead>
            <tr><th>Mob</th><th v-for="one in players" :key="one.player" class="num"><span class="dot" :style="{ background: colourOf(one.team) }" />{{ one.player }}</th><th class="num">All</th></tr>
          </thead>
          <tbody>
            <tr v-for="row in everyMob ? killedBy : killedBy.slice(0, MOBS)" :key="row.mob">
              <td class="name" :title="row.mob">{{ short(row.mob) }}</td>
              <td v-for="(count, index) in row.counts" :key="index" class="num" :class="{ top: count > 0 && count === topCount(row) }">{{ count ? count.toLocaleString() : "–" }}</td>
              <td class="num"><strong>{{ row.total.toLocaleString() }}</strong></td>
            </tr>
          </tbody>
        </table>
        <p v-else class="muted">No mob has killed anyone.</p>
      </div>
    </div>
  </section>

  <section class="card">
    <h2>Records</h2>
    <p v-if="!tracked" class="muted none">These are counted from mod 2.71.0 on: the first shows five minutes after the game next runs.</p>
    <div v-else class="table-wrap">
      <table class="list wide">
        <thead>
          <tr>
            <th>Player</th><th class="num">Longest underground</th><th class="num">Longest awake</th><th class="num">Longest session</th><th class="num">Away from keys</th><th class="num">Furthest from home</th>
            <th class="num">Nether trips</th><th class="num">Jetpack</th><th class="num">Elytra</th><th class="num">Near misses</th><th class="num">Blocks placed</th><th>Most placed</th><th class="num">Food eaten</th><th>Favourite food</th><th class="num">Tools broken</th><th>Most broken</th><th class="num">Potions</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="row in records" :key="row.player">
            <td class="name"><span class="dot" :style="{ background: colourOf(row.team) }" />{{ row.player }}</td>
            <td class="num">{{ span(row.underground) }}</td><td class="num">{{ span(row.awake) }}</td><td class="num">{{ span(row.session) }}</td><td class="num">{{ span(row.afk) }}</td>
            <td class="num">{{ row.furthest.toLocaleString() }}</td><td class="num">{{ row.portals }}</td><td class="num">{{ row.jetpack.toLocaleString() }}</td><td class="num">{{ row.elytra.toLocaleString() }}</td>
            <td class="num">{{ row.nearMisses }}</td><td class="num">{{ row.placed.toLocaleString() }}</td><td>{{ row.topPlaced }}</td><td class="num">{{ row.eaten.toLocaleString() }}</td><td>{{ row.topEaten }}</td>
            <td class="num">{{ row.broken }}</td><td>{{ row.topBroken }}</td><td class="num">{{ row.potions }}</td>
          </tr>
        </tbody>
      </table>
      <p class="hint">Distances are in blocks. A streak is the longest so far; away from keys is time stood still without looking about, after the first minute.</p>
    </div>
  </section>

  <section class="card">
    <h2>Habits</h2>
    <p v-if="!habitRows.length" class="muted none">Worked out from the positions, once there are some.</p>
    <div v-else class="habits">
      <article v-for="one in habitRows" :key="one.player" class="panel">
        <h3><span class="dot" :style="{ background: colourOf(one.team) }" />{{ one.player }} <span class="muted">{{ teamName(one.team) }} · {{ clock(one.seconds) }} on record</span></h3>
        <div v-for="row in [{ label: 'Dimension', parts: one.dims }, { label: 'Depth', parts: one.depthParts }, { label: 'Biome', parts: one.biomeParts }]" :key="row.label" class="bar-row">
          <span class="label">{{ row.label }}</span>
          <div v-if="row.parts.length" class="bar">
            <span v-for="part in row.parts" :key="part.id" :style="{ width: part.share + '%', background: part.colour }" :title="`${part.label}: ${clock(part.seconds)} (${Math.round(part.share)}%)`" />
          </div>
          <span v-else class="muted small">nothing yet</span>
          <span class="most">{{ most(row.parts) ? `${most(row.parts)!.label} ${Math.round(most(row.parts)!.share)}%` : "" }}</span>
        </div>
      </article>
    </div>
    <template v-if="habits?.together.length">
      <h3 class="sub">Time together <span class="muted">within 50 blocks of each other</span></h3>
      <ul class="chips">
        <li v-for="pair in habits.together.slice(0, 12)" :key="pair.a + pair.b" :class="{ rival: !pair.same_team }">
          <strong>{{ pair.a }}</strong> and <strong>{{ pair.b }}</strong> {{ clock(pair.seconds) }} <span class="badge" :class="pair.same_team ? 'ok' : 'warn'">{{ pair.same_team ? "teammates" : "rivals" }}</span>
        </li>
      </ul>
    </template>
  </section>

  <section class="card">
    <h2>Alliances and declarations</h2>
    <p v-if="!politics?.timeline.length && !politics?.declarations.length" class="muted none">No alliance has been made or left, and no declaration put to a vote.</p>
    <div v-else class="two">
      <div>
        <h3 class="sub">Timeline</h3>
        <ul class="lines">
          <li v-for="(stance, index) in politics!.timeline" :key="index"><span class="muted">Day {{ stance.day ?? "?" }}</span><span class="dot" :style="{ background: colourOf(stance.team) }" />{{ stance.text }}</li>
          <li v-if="!politics!.timeline.length" class="muted">Nothing yet.</li>
        </ul>
      </div>
      <div>
        <h3 class="sub">Every declaration put to a vote</h3>
        <ul class="lines">
          <li v-for="vote in politics!.declarations" :key="vote.id" :title="`For: ${vote.yes.join(', ') || 'nobody'}. Against: ${vote.no.join(', ') || 'nobody'}.`">
            <span class="muted">Day {{ vote.day ?? "?" }}</span><span class="dot" :style="{ background: colourOf(vote.team) }" />
            <span class="grow">“{{ vote.text }}” <span class="muted">by {{ vote.proposed_by }} · {{ voteWords(vote) }}</span></span>
            <span class="badge" :class="vote.status === 'made' ? 'ok' : vote.status === 'failed' ? 'err' : 'warn'">{{ vote.status }}</span>
          </li>
          <li v-if="!politics!.declarations.length" class="muted">Nothing yet.</li>
        </ul>
      </div>
    </div>
  </section>

  <section class="card">
    <h2>Social</h2>
    <p v-if="!snappers.length" class="muted none">Nobody has taken a photo or posted yet.</p>
    <div v-else class="two">
      <div class="table-wrap">
        <table class="list">
          <thead><tr><th>Player</th><th class="num">Photos</th><th class="num">Clips</th><th class="num">Selfies</th><th>Filter</th><th class="num">Posts</th><th class="num">Reactions got</th><th class="num">given</th><th class="num">Comments</th><th class="num" title="How often they are in someone else's photo">In others' photos</th></tr></thead>
          <tbody>
            <tr v-for="one in snappers" :key="one.player">
              <td class="name"><span class="dot" :style="{ background: colourOf(one.team) }" />{{ one.player }}</td>
              <td class="num">{{ one.photos }}</td><td class="num">{{ one.clips }}</td><td class="num">{{ one.selfies }}</td><td>{{ one.filter ?? "–" }}</td><td class="num">{{ one.posts }}</td>
              <td class="num">{{ one.reactions_received }}</td><td class="num">{{ one.reactions_given }}</td><td class="num">{{ one.comments }}</td><td class="num">{{ one.appearances }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <div>
        <h3 class="sub">Most liked</h3>
        <ul v-if="social!.liked.length" class="liked">
          <li v-for="post in social!.liked.slice(0, 6)" :key="post.post">
            <img v-if="post.photo" :src="`/api/game/record/photos/${post.photo}`" :alt="post.caption || `A photo by ${post.player}`" loading="lazy" />
            <span v-else class="words">Aa</span>
            <span class="grow"><strong>{{ post.caption || "No caption" }}</strong><span class="muted">{{ post.player }} · day {{ post.day ?? "?" }}</span></span>
            <span class="badge ok">{{ post.reactions }} {{ post.reactions === 1 ? "reaction" : "reactions" }}</span>
          </li>
        </ul>
        <p v-else class="muted">No post has a reaction yet.</p>
      </div>
    </div>
  </section>
</template>

<style scoped>
.none {
  margin: 0;
  padding: 22px;
  text-align: center;
}
.dot {
  display: inline-block;
  width: 10px;
  height: 10px;
  margin-right: 6px;
  border-radius: 50%;
  border: 1px solid var(--border);
}
.num {
  text-align: right;
  font-variant-numeric: tabular-nums;
}
table.list th.num {
  text-align: right;
}
table.list {
  white-space: nowrap;
}
td.top {
  color: var(--accent);
  font-weight: 700;
}
.mobs .table-wrap {
  min-width: 0;
}
.scroll {
  max-height: 340px;
  overflow: auto;
  margin-top: 12px;
}
.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin: 12px 0 0;
  padding: 0;
  list-style: none;
}
.chips li {
  padding: 5px 10px;
  border: 1px solid var(--border);
  border-radius: 999px;
  background: var(--panel-2);
  font-size: 13px;
}
.facts {
  margin-bottom: 4px;
}
.facts dd {
  flex-wrap: wrap;
}
.hint {
  margin-top: 10px;
}
.habits {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(420px, 1fr));
  gap: 14px;
}
.habits .panel {
  margin: 0;
}
.habits h3,
.sub {
  margin: 0 0 10px;
  font-size: 14px;
}
.sub {
  margin-top: 16px;
}
.two .sub {
  margin-top: 0;
}
.sub .muted,
.habits h3 .muted {
  font-weight: 400;
  font-size: 12px;
}
.bar-row {
  display: grid;
  grid-template-columns: 76px minmax(0, 1fr) 170px;
  align-items: center;
  gap: 10px;
  margin-top: 7px;
  font-size: 12px;
}
.bar-row .label {
  color: var(--muted);
}
.bar-row .most {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.bar {
  display: flex;
  height: 14px;
  border-radius: 4px;
  overflow: hidden;
  background: var(--panel);
}
.bar span {
  min-width: 2px;
}
.small {
  font-size: 12px;
}
.two {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(420px, 1fr));
  gap: 20px;
  align-items: start;
}
.lines,
.liked {
  display: grid;
  gap: 6px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.lines li,
.liked li {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 0;
  border-bottom: 1px solid var(--border);
}
.lines li > .muted:first-child {
  flex: 0 0 56px;
  font-size: 12px;
}
.lines .dot {
  margin-right: 0;
  flex: 0 0 auto;
}
.grow {
  flex: 1;
  min-width: 0;
}
.liked .grow {
  display: grid;
}
.liked img,
.liked .words {
  flex: 0 0 auto;
  width: 64px;
  height: 40px;
  object-fit: cover;
  border-radius: 4px;
  border: 1px solid var(--border);
  background: var(--panel-2);
}
.liked .words {
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--muted);
  font-weight: 700;
}
</style>
