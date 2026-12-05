<script setup lang="ts">
// The graph on the Score page: every team's progress through the game, one line a team in the team's own
// colour, as the app has written it down every five minutes (GET /api/game/scores/history). The select
// chooses what is drawn: the score, one of its parts, or one of the counts behind them. One measure at a
// time, on one axis. A team is told by its colour and by its name: in the legend, at the end of its line
// where there is room, and in the box that follows the pointer, which lists every team at that moment.
// A moment is named by the game's own time, the day of the world and the time of that day.
import { computed, onMounted, onUnmounted, ref } from "vue";
import { HEX, timeOfDay } from "../myteam";

type Series = { id: string; name: string };
type Point = { at: string; team: number; day: number | null; time: number | null } & Record<string, number | string | null>;
type TeamShown = { team: number; name: string; colour: string; defeated: boolean };

const props = defineProps<{ teams: TeamShown[] }>();

const series = ref<Series[]>([]);
const points = ref<Point[]>([]);
const loaded = ref(false);
const chosen = ref("score");
const box = ref<HTMLElement | null>(null);
const width = ref(800);
const at = ref<number | null>(null); // the moment under the pointer, as an index into moments

const HEIGHT = 260;
const PAD = { top: 12, right: 96, bottom: 26, left: 48 };

const moments = computed(() => [...new Set(points.value.map((point) => point.at))].sort());
const lines = computed(() =>
  props.teams.map((team) => {
    const own = new Map(points.value.filter((point) => point.team === team.team).map((point) => [point.at, Number(point[chosen.value] ?? 0)]));
    return { ...team, colour: HEX[team.colour] ?? "var(--muted)", values: moments.value.map((moment) => own.get(moment) ?? null) };
  }),
);
const range = computed(() => {
  const all = lines.value.flatMap((line) => line.values.filter((value): value is number => value !== null));
  const low = Math.min(0, ...all);
  const high = Math.max(1, ...all);
  return { low, high: high === low ? low + 1 : high };
});
const inner = computed(() => ({ w: Math.max(40, width.value - PAD.left - PAD.right), h: HEIGHT - PAD.top - PAD.bottom }));
function x(index: number) {
  return PAD.left + (moments.value.length < 2 ? inner.value.w / 2 : (index / (moments.value.length - 1)) * inner.value.w);
}
function y(value: number) {
  return PAD.top + inner.value.h - ((value - range.value.low) / (range.value.high - range.value.low)) * inner.value.h;
}
const paths = computed(() =>
  lines.value.map((line) => {
    let path = "";
    let last: { index: number; value: number } | null = null;
    line.values.forEach((value, index) => {
      if (value === null) return;
      path += `${path ? "L" : "M"}${x(index).toFixed(1)} ${y(value).toFixed(1)}`;
      last = { index, value };
    });
    return { ...line, path, last: last as { index: number; value: number } | null };
  }),
);
// four lines across, at round numbers
const ticks = computed(() => {
  const span = range.value.high - range.value.low;
  const rough = span / 4;
  const power = Math.pow(10, Math.floor(Math.log10(rough)));
  const step = Math.max(1, [1, 2, 2.5, 5, 10].map((times) => times * power).find((size) => size >= rough) ?? rough);
  const found = [];
  for (let value = Math.ceil(range.value.low / step) * step; value <= range.value.high; value += step) found.push(value);
  return found;
});
// the names at the ends of the lines, where they do not run into each other (the legend has them all)
const ends = computed(() => {
  const placed: { team: number; name: string; y: number }[] = [];
  for (const line of [...paths.value].filter((one) => one.last).sort((a, b) => y(a.last!.value) - y(b.last!.value))) {
    const here = y(line.last!.value);
    if (placed.length && here - placed[placed.length - 1].y < 13) continue;
    placed.push({ team: line.team, name: line.name, y: here });
  }
  return paths.value.length <= 4 ? placed : [];
});
const hover = computed(() => {
  if (at.value === null || !moments.value.length) return null;
  const index = Math.min(moments.value.length - 1, at.value);
  const rows = lines.value.map((line) => ({ team: line.team, name: line.name, colour: line.colour, value: line.values[index] })).sort((a, b) => (b.value ?? -Infinity) - (a.value ?? -Infinity));
  const left = x(index);
  return { index, x: left, when: span(index), rows, flip: left > width.value / 2 };
});
const named = computed(() => series.value.find((one) => one.id === chosen.value)?.name ?? "Score");

// the game's own time at each moment; the clock on the wall where the game had sent none
const clocks = computed(() => new Map(points.value.map((point) => [point.at, point.day === null || point.time === null ? null : `Day ${point.day}, ${timeOfDay(point.time)}`])));
function span(index: number) {
  return clocks.value.get(moments.value[index]) ?? new Date(moments.value[index]).toLocaleString([], { weekday: "short", hour: "2-digit", minute: "2-digit" });
}
function moved(event: PointerEvent) {
  const left = event.clientX - (box.value?.getBoundingClientRect().left ?? 0);
  const share = (left - PAD.left) / inner.value.w;
  at.value = moments.value.length < 2 ? 0 : Math.max(0, Math.min(moments.value.length - 1, Math.round(share * (moments.value.length - 1))));
}
function keyed(event: KeyboardEvent) {
  if (!moments.value.length || (event.key !== "ArrowLeft" && event.key !== "ArrowRight")) return;
  event.preventDefault();
  const now = at.value ?? moments.value.length - 1;
  at.value = Math.max(0, Math.min(moments.value.length - 1, now + (event.key === "ArrowLeft" ? -1 : 1)));
}

async function load() {
  try {
    const response = await fetch("/api/game/scores/history");
    if (!response.ok) return;
    const answer: { series: Series[]; points: Point[] } = await response.json();
    series.value = answer.series;
    points.value = answer.points;
    loaded.value = true;
  } catch {
    /* asked again in a minute */
  }
}

let timer = 0;
let watcher: ResizeObserver | null = null;
onMounted(() => {
  load();
  timer = window.setInterval(load, 60000); // a point is written every five minutes
  if (box.value) {
    watcher = new ResizeObserver(([entry]) => (width.value = Math.max(280, entry.contentRect.width)));
    watcher.observe(box.value);
  }
});
onUnmounted(() => {
  window.clearInterval(timer);
  watcher?.disconnect();
});
</script>

<template>
  <section class="card graph">
    <div class="card-head row-between">
      <h2>Progress</h2>
      <label class="pick">
        <span class="muted">Show</span>
        <select v-model="chosen" aria-label="What the graph shows">
          <option v-for="one in series" :key="one.id" :value="one.id">{{ one.name }}</option>
          <option v-if="!series.length" value="score">Score</option>
        </select>
      </label>
    </div>
    <ul class="legend" aria-label="The teams">
      <li v-for="line in lines" :key="line.team" :class="{ out: line.defeated }"><span class="key" :style="{ background: line.colour }" />{{ line.name }}</li>
    </ul>
    <div ref="box" class="plot" tabindex="0" role="img" :aria-label="`${named} of each team over time. The scores under this graph have the numbers now.`" @pointermove="moved" @pointerleave="at = null" @keydown="keyed" @blur="at = null">
      <svg :width="width" :height="HEIGHT" :viewBox="`0 0 ${width} ${HEIGHT}`" aria-hidden="true">
        <g class="grid">
          <template v-for="tick in ticks" :key="tick">
            <line :x1="PAD.left" :x2="PAD.left + inner.w" :y1="y(tick)" :y2="y(tick)" :class="{ zero: tick === 0 }" />
            <text :x="PAD.left - 8" :y="y(tick)" dy="0.32em" text-anchor="end">{{ tick.toLocaleString() }}</text>
          </template>
          <template v-if="moments.length">
            <text :x="PAD.left" :y="HEIGHT - 6">{{ span(0) }}</text>
            <text v-if="moments.length > 1" :x="PAD.left + inner.w" :y="HEIGHT - 6" text-anchor="end">{{ span(moments.length - 1) }}</text>
          </template>
        </g>
        <line v-if="hover" class="cross" :x1="hover.x" :x2="hover.x" :y1="PAD.top" :y2="PAD.top + inner.h" />
        <g v-for="line in paths" :key="line.team" :class="{ out: line.defeated }">
          <path v-if="line.path" class="under" :d="line.path" />
          <path v-if="line.path" class="line" :d="line.path" :style="{ stroke: line.colour }" />
          <circle v-if="line.last && moments.length === 1" class="dot" :cx="x(line.last.index)" :cy="y(line.last.value)" r="4" :style="{ fill: line.colour }" />
          <circle v-if="hover && line.values[hover.index] !== null" class="dot" :cx="hover.x" :cy="y(line.values[hover.index]!)" r="4" :style="{ fill: line.colour }" />
        </g>
        <text v-for="end in ends" :key="end.team" class="end" :x="PAD.left + inner.w + 8" :y="end.y" dy="0.32em">{{ end.name }}</text>
      </svg>
      <div v-if="hover" class="tip" :class="{ flip: hover.flip }" :style="{ left: hover.x + 'px' }">
        <strong>{{ hover.when }}</strong>
        <ul>
          <li v-for="row in hover.rows" :key="row.team"><span class="key" :style="{ background: row.colour }" /><span class="who">{{ row.name }}</span><b>{{ row.value === null ? "–" : row.value.toLocaleString() }}</b></li>
        </ul>
      </div>
      <p v-if="loaded && !moments.length" class="none muted">The graph begins once the game has run for a few minutes: every team's score is written down every five.</p>
    </div>
  </section>
</template>

<style scoped>
.pick {
  display: flex;
  align-items: center;
  gap: 8px;
}
.pick select {
  padding: 3px 6px;
}
.legend {
  list-style: none;
  margin: 0 0 6px;
  padding: 0;
  display: flex;
  flex-wrap: wrap;
  gap: 4px 16px;
  font-size: 13px;
}
.legend li {
  display: flex;
  align-items: center;
  gap: 6px;
}
.legend li.out {
  opacity: 0.6;
  text-decoration: line-through;
}
.key {
  flex: 0 0 auto;
  width: 10px;
  height: 10px;
  border-radius: 2px;
  box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--text) 30%, transparent);
}
.plot {
  position: relative;
  outline: none;
  touch-action: pan-y;
}
.plot:focus-visible {
  box-shadow: 0 0 0 2px var(--accent-line);
  border-radius: 6px;
}
svg {
  display: block;
}
.grid line {
  stroke: var(--border);
  stroke-width: 1;
  stroke-dasharray: 2 4;
}
.grid line.zero {
  stroke-dasharray: none;
}
.grid text,
.end {
  fill: var(--muted);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}
.end {
  fill: var(--text);
  font-size: 12px;
}
.cross {
  stroke: var(--muted);
  stroke-width: 1;
}
/* each line over a wider one of the card's own colour, so two that cross stay apart, and a pale team colour keeps an edge */
.under {
  fill: none;
  stroke: var(--panel);
  stroke-width: 5;
  stroke-linejoin: round;
  stroke-linecap: round;
}
.line {
  fill: none;
  stroke-width: 2;
  stroke-linejoin: round;
  stroke-linecap: round;
  filter: drop-shadow(0 0 0.5px color-mix(in srgb, var(--text) 70%, transparent));
}
.dot {
  stroke: var(--panel);
  stroke-width: 2;
}
g.out {
  opacity: 0.45;
}
.tip {
  position: absolute;
  top: 8px;
  transform: translateX(12px);
  min-width: 150px;
  padding: 8px 10px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel);
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.18);
  font-size: 12px;
  pointer-events: none;
  z-index: 1;
}
.tip.flip {
  transform: translateX(calc(-100% - 12px));
}
.tip ul {
  list-style: none;
  margin: 6px 0 0;
  padding: 0;
  display: grid;
  gap: 3px;
}
.tip li {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 6px;
}
.tip .who {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.tip b {
  font-variant-numeric: tabular-nums;
}
.none {
  position: absolute;
  inset: 0 96px 26px 48px;
  margin: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  text-align: center;
  font-size: 13px;
}
</style>
