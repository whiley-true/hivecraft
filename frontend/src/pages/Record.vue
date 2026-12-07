<script setup lang="ts">
// The game's record (the routes under /api/game/record): what the app kept of the whole game, for the
// wrap-up when it is over. One moment of the world is chosen with the slider, or played through, and every
// part of the page shows the game as it stood then:
//
//  - Where everyone was: each player's trail on a plan of the world, with the deaths, kills and photos
//    that have a place, up to the moment.
//  - What everyone did: one count at a time, a line a player, over the whole game; and each player's totals.
//  - How the maps grew: each team's map as its players had brought it by that day, and how much of the
//    world each of them had seen.
//
// Until the host ends the game it is locked. A host whose world's setup lets them may open it early, to
// debug: they are warned every time this page is opened, and every player is told in chat.
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from "vue";
import { useRouter } from "vue-router";
import { auth } from "../auth";
import RecordExtras from "../components/RecordExtras.vue";
import { HEX, get, timeOfDay } from "../myteam";

type Status = {
  world: boolean; ended: boolean; ended_at: string | null; host_access: boolean; may_read: boolean; warn: boolean; open: boolean; views: number; since: string | null;
  counts: { positions: number; moments: number; snapshots: number; kills: number; events: number; photos: number; map_tiles: number };
};
type Trail = { player: string; team: number | null; points: number[][] }; // [tick, dimension, x, y, z, seconds]
type Positions = { dimensions: string[]; began_at: string | null; players: Trail[] };
type Snapshot = { player: string; team: number | null; tick: number | null; day: number | null; at: string; xp: number; xp_earned: number; mob_kills: number; player_kills: number; deaths: number; life_ticks: number; more: Record<string, number | Record<string, number>> };
type Mark = { kind: string; text: string; player: string | null; team: number | null; dimension: string; x: number; y: number; z: number; tick: number | null; day: number | null; at: string; photo: number | null };
type MapTeam = { team: number; name: string; colour: string };
type HistoryTile = { id: number; team: number; player: string; dimension: string; x: number; z: number; day: number | null };
type Maps = { tile_blocks: number; teams: MapTeam[]; tiles: HistoryTile[] };
type Team = { team: number; name: string; colour: string };

const DAY = 24000;
const router = useRouter();
const isHost = computed(() => auth.me?.role === "host");

const status = ref<Status | null>(null);
const failed = ref(false);
const busy = ref(false);
const warning = ref<HTMLDialogElement | null>(null);
const ending = ref<HTMLDialogElement | null>(null);

const teams = ref<Team[]>([]);
const positions = ref<Positions | null>(null);
const snapshots = ref<Snapshot[]>([]);
const marks = ref<Mark[]>([]);
const maps = ref<Maps | null>(null);
const loaded = ref(false);

const colourOf = (team: number | null) => HEX[teams.value.find((one) => one.team === team)?.colour ?? ""] ?? "#9aa3b8";
const teamName = (team: number | null) => teams.value.find((one) => one.team === team)?.name ?? "No team";
const short = (id: string) => id.split(":").pop()!.replace(/_/g, " ");

async function send(path: string, method: string, body?: object): Promise<Status | null> {
  try {
    const response = await fetch(path, { method, headers: body ? { "Content-Type": "application/json" } : undefined, body: body && JSON.stringify(body) });
    return response.ok ? await response.json() : null;
  } catch {
    return null;
  }
}

async function look() {
  const answer = await get<Status>("/api/game/record");
  failed.value = !answer;
  if (answer) status.value = answer;
}

async function load() {
  const [roster, where, did, happened, grew] = await Promise.all([
    get<{ teams: Team[] | null }>("/api/game/teams"),
    get<Positions>("/api/game/record/positions"),
    get<{ snapshots: Snapshot[] }>("/api/game/record/stats"),
    get<{ marks: Mark[] }>("/api/game/record/marks"),
    get<Maps>("/api/game/record/maps"),
  ]);
  teams.value = (roster?.teams ?? []).filter((team) => team.team > 0);
  positions.value = where;
  snapshots.value = did?.snapshots ?? [];
  marks.value = happened?.marks ?? [];
  maps.value = grew;
  failed.value = !where || !did || !happened || !grew;
  loaded.value = true;
  moment.value = span.value.high;
  if (!dimension.value || !dimensions.value.includes(dimension.value)) dimension.value = dimensions.value[0] ?? "";
  if (!mapDimension.value || !mapDimensions.value.includes(mapDimension.value)) mapDimension.value = mapDimensions.value.includes("overworld") ? "overworld" : (mapDimensions.value[0] ?? "");
  await nextTick();
  measure();
  draw();
  drawMaps();
}

// the host, before the game has ended: warned first, every time, and the opening is counted
async function openEarly() {
  busy.value = true;
  const answer = await send("/api/game/record/open", "POST");
  busy.value = false;
  warning.value?.close();
  if (!answer) {
    failed.value = true;
    return;
  }
  status.value = answer;
  load();
}
function leave() {
  warning.value?.close();
  router.push("/");
}

async function end(ended: boolean) {
  busy.value = true;
  const answer = await send("/api/game/record/ended", "PUT", { ended });
  busy.value = false;
  ending.value?.close();
  if (!answer) return;
  status.value = answer;
  loaded.value = false;
  if (answer.open) load();
  else if (answer.warn) warning.value?.showModal();
}

// ---------------------------------------------------------------- the moment

const span = computed(() => {
  const ticks = [
    ...(positions.value?.players ?? []).flatMap((trail) => trail.points.map((point) => point[0])),
    ...marks.value.map((mark) => mark.tick ?? -1),
    ...snapshots.value.map((one) => one.tick ?? -1),
  ].filter((tick) => tick >= 0);
  if (!ticks.length) return { low: 0, high: 0 };
  let low = ticks[0], high = ticks[0];
  for (const tick of ticks) {
    if (tick < low) low = tick;
    if (tick > high) high = tick;
  }
  return { low, high };
});
const moment = ref(0);
const day = computed(() => Math.floor(moment.value / DAY) + 1);
const said = (tick: number) => `Day ${Math.floor(tick / DAY) + 1}, ${timeOfDay(tick % DAY)}`;
const playing = ref(false);
const speed = ref(600); // ticks of the world a frame
let timer = 0;
function play() {
  playing.value = !playing.value;
  window.clearInterval(timer);
  if (!playing.value) return;
  if (moment.value >= span.value.high) moment.value = span.value.low;
  timer = window.setInterval(() => {
    moment.value = Math.min(span.value.high, moment.value + speed.value);
    if (moment.value >= span.value.high) play();
  }, 50);
}

// ---------------------------------------------------------------- where everyone was

const SHOWN: { id: string; label: string; kinds: string[]; colour: string }[] = [
  { id: "deaths", label: "Deaths", kinds: ["death"], colour: "#ff5b5b" },
  { id: "pvp", label: "Player kills", kinds: ["player_kill"], colour: "#ff9f1a" },
  { id: "kills", label: "Mob kills", kinds: ["kill"], colour: "#9aa3b8" },
  { id: "close", label: "Near misses", kinds: ["near_miss"], colour: "#ff7ad9" },
  { id: "bosses", label: "Bosses, journeys and firsts", kinds: ["boss", "travel", "first"], colour: "#f2c94c" },
  { id: "photos", label: "Photos and clips", kinds: ["photo", "clip"], colour: "#5cc8ff" },
];
const show = ref<Record<string, boolean>>({ deaths: true, pvp: true, kills: true, close: true, bosses: true, photos: true });
const dimension = ref("");
const dimensions = computed(() => [...new Set([...(positions.value?.dimensions ?? []), ...marks.value.map((mark) => mark.dimension)])]);
const canvas = ref<HTMLCanvasElement | null>(null);
const plan = ref<HTMLElement | null>(null);
const size = ref({ w: 900, h: 520 });
const pointed = ref<{ x: number; y: number; lines: string[] } | null>(null);

const here = computed(() => {
  const index = positions.value?.dimensions.indexOf(dimension.value) ?? -1;
  return (positions.value?.players ?? []).map((trail) => ({ ...trail, points: trail.points.filter((point) => point[1] === index && point[0] >= 0) })).filter((trail) => trail.points.length);
});
const marksHere = computed(() => marks.value.filter((mark) => mark.dimension === dimension.value));
// the plan covers everywhere anyone was in this dimension, with a margin, and is never squashed
const view = computed(() => {
  const xs: number[] = [], zs: number[] = [];
  for (const trail of here.value) for (const point of trail.points) (xs.push(point[2]), zs.push(point[4]));
  for (const mark of marksHere.value) (xs.push(mark.x), zs.push(mark.z));
  if (!xs.length) return null;
  let x0 = Math.min(...xs), x1 = Math.max(...xs), z0 = Math.min(...zs), z1 = Math.max(...zs);
  const margin = Math.max(24, (x1 - x0) * 0.06, (z1 - z0) * 0.06);
  (x0 -= margin), (x1 += margin), (z0 -= margin), (z1 += margin);
  const scale = Math.min(size.value.w / (x1 - x0), size.value.h / (z1 - z0));
  const left = (size.value.w - (x1 - x0) * scale) / 2, top = (size.value.h - (z1 - z0) * scale) / 2;
  return { scale, px: (x: number) => left + (x - x0) * scale, pz: (z: number) => top + (z - z0) * scale, x0, x1, z0, z1 };
});

function measure() {
  if (!plan.value) return;
  size.value = { w: Math.max(320, plan.value.clientWidth), h: Math.max(360, Math.min(640, Math.round(window.innerHeight * 0.58))) };
}

function draw() {
  const element = canvas.value;
  if (!element) return;
  const ratio = window.devicePixelRatio || 1;
  element.width = size.value.w * ratio;
  element.height = size.value.h * ratio;
  const ctx = element.getContext("2d")!;
  ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
  const css = getComputedStyle(element);
  const text = css.getPropertyValue("--text").trim() || "#fff", line = css.getPropertyValue("--border").trim() || "#444", muted = css.getPropertyValue("--muted").trim() || "#999";
  ctx.clearRect(0, 0, size.value.w, size.value.h);
  const at = view.value;
  if (!at) return;
  // a grid, at a round number of blocks
  const step = [16, 32, 64, 128, 256, 512, 1024, 2048, 4096, 8192].find((blocks) => blocks * at.scale >= 70) ?? 16384;
  ctx.strokeStyle = line;
  ctx.fillStyle = muted;
  ctx.lineWidth = 1;
  ctx.font = "11px ui-sans-serif, system-ui, sans-serif";
  ctx.globalAlpha = 0.55;
  for (let x = Math.ceil(at.x0 / step) * step; x <= at.x1; x += step) {
    ctx.beginPath(), ctx.moveTo(at.px(x), 0), ctx.lineTo(at.px(x), size.value.h), ctx.stroke();
    ctx.fillText(String(x), at.px(x) + 3, size.value.h - 5);
  }
  for (let z = Math.ceil(at.z0 / step) * step; z <= at.z1; z += step) {
    ctx.beginPath(), ctx.moveTo(0, at.pz(z)), ctx.lineTo(size.value.w, at.pz(z)), ctx.stroke();
    ctx.fillText(String(z), 4, at.pz(z) - 3);
  }
  ctx.globalAlpha = 1;
  // what happened, up to the moment
  for (const kind of SHOWN) {
    if (!show.value[kind.id]) continue;
    ctx.fillStyle = ctx.strokeStyle = kind.colour;
    for (const mark of marksHere.value) {
      if (!kind.kinds.includes(mark.kind) || (mark.tick ?? 0) > moment.value) continue;
      const x = at.px(mark.x), y = at.pz(mark.z);
      if (kind.id === "deaths") {
        ctx.lineWidth = 2;
        ctx.beginPath(), ctx.moveTo(x - 5, y - 5), ctx.lineTo(x + 5, y + 5), ctx.moveTo(x + 5, y - 5), ctx.lineTo(x - 5, y + 5), ctx.stroke();
      } else if (kind.id === "kills") {
        ctx.globalAlpha = 0.6;
        ctx.beginPath(), ctx.arc(x, y, 2, 0, Math.PI * 2), ctx.fill();
        ctx.globalAlpha = 1;
      } else if (kind.id === "photos") {
        ctx.fillRect(x - 4, y - 3, 8, 6);
      } else {
        ctx.beginPath(), ctx.moveTo(x, y - 6), ctx.lineTo(x + 6, y), ctx.lineTo(x, y + 6), ctx.lineTo(x - 6, y), ctx.closePath(), ctx.fill();
      }
    }
  }
  // each player's trail, and where they stood at the moment
  for (const trail of here.value) {
    const colour = colourOf(trail.team);
    ctx.strokeStyle = colour;
    ctx.lineWidth = 1.5;
    ctx.globalAlpha = 0.75;
    ctx.beginPath();
    let last: number[] | null = null;
    for (const point of trail.points) {
      if (point[0] > moment.value) break;
      const x = at.px(point[2]), y = at.pz(point[4]);
      if (!last || point[5] - last[5] > 90) ctx.moveTo(x, y); // they were away in between: no line across
      else ctx.lineTo(x, y);
      last = point;
    }
    ctx.stroke();
    ctx.globalAlpha = 1;
    if (!last) continue;
    const x = at.px(last[2]), y = at.pz(last[4]);
    const fresh = moment.value - last[0] < 1200; // seen within a minute of the moment: they are there now
    ctx.fillStyle = colour;
    ctx.globalAlpha = fresh ? 1 : 0.45;
    ctx.beginPath(), ctx.arc(x, y, 5, 0, Math.PI * 2), ctx.fill();
    ctx.strokeStyle = text;
    ctx.lineWidth = 1;
    ctx.stroke();
    ctx.fillStyle = text;
    ctx.font = "600 12px ui-sans-serif, system-ui, sans-serif";
    ctx.fillText(trail.player, x + 8, y + 4);
    ctx.globalAlpha = 1;
  }
}

function point(event: MouseEvent) {
  const at = view.value;
  if (!at || !canvas.value) return;
  const box = canvas.value.getBoundingClientRect();
  const x = event.clientX - box.left, y = event.clientY - box.top;
  const wanted = new Set(SHOWN.filter((kind) => show.value[kind.id]).flatMap((kind) => kind.kinds));
  const near = marksHere.value.filter((mark) => wanted.has(mark.kind) && (mark.tick ?? 0) <= moment.value && Math.hypot(at.px(mark.x) - x, at.pz(mark.z) - y) < 8).slice(-6);
  pointed.value = near.length ? { x, y, lines: near.map((mark) => `${mark.tick === null ? "" : said(mark.tick) + ": "}${mark.text} (${mark.x}, ${mark.y}, ${mark.z})`) } : null;
}

// ---------------------------------------------------------------- what everyone did

const COUNTS: { id: string; label: string; of: (one: Snapshot) => number; unit?: string }[] = [
  { id: "xp_earned", label: "Experience earned", of: (one) => one.xp_earned },
  { id: "xp", label: "Experience held", of: (one) => one.xp },
  { id: "mob_kills", label: "Mob kills", of: (one) => one.mob_kills },
  { id: "player_kills", label: "Player kills", of: (one) => one.player_kills },
  { id: "deaths", label: "Deaths", of: (one) => one.deaths },
  { id: "mined", label: "Blocks mined", of: (one) => Number(one.more.mined_total ?? 0) },
  { id: "crafted", label: "Items crafted", of: (one) => Number(one.more.crafted ?? 0) },
  { id: "distance", label: "Distance travelled (blocks)", of: (one) => Math.round(Object.values((one.more.distance as Record<string, number>) ?? {}).reduce((sum, cm) => sum + cm, 0) / 100) },
  { id: "damage_dealt", label: "Damage dealt (hearts)", of: (one) => Math.round(Number(one.more.damage_dealt ?? 0) / 20) },
  { id: "damage_taken", label: "Damage taken (hearts)", of: (one) => Math.round(Number(one.more.damage_taken ?? 0) / 20) },
  { id: "played", label: "Time played (hours)", of: (one) => Math.round(Number(one.more.play_ticks ?? 0) / 720) / 100 },
];
const count = ref("xp_earned");
const graph = ref<HTMLElement | null>(null);
const graphWidth = ref(900);
const GRAPH = { h: 280, top: 12, right: 110, bottom: 26, left: 56 };
const lines = computed(() => {
  const of = COUNTS.find((one) => one.id === count.value)!.of;
  const byPlayer = new Map<string, { player: string; team: number | null; values: { tick: number; value: number }[] }>();
  for (const one of snapshots.value) {
    if (one.tick === null) continue;
    const line = byPlayer.get(one.player) ?? { player: one.player, team: one.team, values: [] };
    line.team = one.team;
    line.values.push({ tick: one.tick, value: of(one) });
    byPlayer.set(one.player, line);
  }
  return [...byPlayer.values()];
});
const scale = computed(() => {
  const all = lines.value.flatMap((line) => line.values);
  const high = Math.max(1, ...all.map((one) => one.value));
  const low = Math.min(...all.map((one) => one.tick), span.value.low), far = Math.max(...all.map((one) => one.tick), span.value.high, low + 1);
  const w = Math.max(60, graphWidth.value - GRAPH.left - GRAPH.right), h = GRAPH.h - GRAPH.top - GRAPH.bottom;
  return { high, low, far, x: (tick: number) => GRAPH.left + ((tick - low) / (far - low)) * w, y: (value: number) => GRAPH.top + h - (value / high) * h, w, h };
});
const drawn = computed(() => {
  const all = lines.value.map((line) => {
    const last = line.values[line.values.length - 1];
    return { ...line, colour: colourOf(line.team), path: line.values.map((one, index) => `${index ? "L" : "M"}${scale.value.x(one.tick).toFixed(1)} ${scale.value.y(one.value).toFixed(1)}`).join(""), endX: scale.value.x(last.tick), endY: scale.value.y(last.value), labelY: 0 };
  });
  // the names at the ends of the lines keep clear of one another: each at least a line below the one above
  let floor = -Infinity;
  for (const line of [...all].sort((a, b) => a.endY - b.endY)) {
    line.labelY = Math.max(line.endY + 4, floor + 13);
    floor = line.labelY;
  }
  return all;
});
const rungs = computed(() => [0, 0.25, 0.5, 0.75, 1].map((part) => ({ value: Math.round(scale.value.high * part * 100) / 100, y: scale.value.y(scale.value.high * part) })));
const days = computed(() => {
  const first = Math.floor(scale.value.low / DAY) + 1, last = Math.floor(scale.value.far / DAY) + 1;
  const every = Math.max(1, Math.ceil((last - first + 1) / 12));
  const found = [];
  for (let each = first; each <= last; each += every) if ((each - 1) * DAY >= scale.value.low) found.push({ day: each, x: scale.value.x((each - 1) * DAY) });
  return found;
});
// each player as the record last had them
const latest = computed(() => {
  const found = new Map<string, Snapshot>();
  for (const one of snapshots.value) found.set(one.player, one);
  return [...found.values()];
});
const totals = computed(() => {
  return latest.value
    .map((one) => {
      const top = (what: string) => {
        const entries = Object.entries((one.more[what] as Record<string, number>) ?? {}).sort((a, b) => b[1] - a[1]);
        return entries.length ? `${short(entries[0][0])} (${entries[0][1].toLocaleString()})` : "";
      };
      const value = (id: string) => COUNTS.find((each) => each.id === id)!.of(one);
      return { player: one.player, team: one.team, played: value("played"), distance: value("distance"), mined: value("mined"), crafted: value("crafted"), xp: one.xp_earned, mobs: one.mob_kills, pvp: one.player_kills,
               deaths: one.deaths, dealt: value("damage_dealt"), taken: value("damage_taken"), topMined: top("mined"), topKilled: top("killed"), nemesis: top("killed_by") };
    })
    .sort((a, b) => (a.team ?? 99) - (b.team ?? 99) || a.player.localeCompare(b.player));
});

// ---------------------------------------------------------------- how the maps grew

const mapDimension = ref("");
const mapDimensions = computed(() => [...new Set((maps.value?.tiles ?? []).map((tile) => tile.dimension))]);
const mapCanvases = new Map<number, HTMLCanvasElement>();
const pictures = new Map<number, HTMLImageElement>();
const seen = ref<Record<number, number>>({}); // a copy's id -> how many of its blocks are drawn
const MAP = 420; // a team's map is drawn this many pixels square

// for each team, the copy of each player's tile at each place that is the last of the chosen day or before
const grown = computed(() =>
  (maps.value?.teams ?? []).map((team) => {
    const latest = new Map<string, HistoryTile>();
    for (const tile of maps.value!.tiles) {
      if (tile.team !== team.team || tile.dimension !== mapDimension.value || (tile.day !== null && tile.day > day.value)) continue;
      latest.set(`${tile.player.toLowerCase()}/${tile.x}/${tile.z}`, tile);
    }
    const tiles = [...latest.values()];
    const players = [...new Set(tiles.map((tile) => tile.player))].sort().map((player) => {
      const theirs = tiles.filter((tile) => tile.player === player);
      return { player, tiles: theirs.length, blocks: theirs.reduce((sum, tile) => sum + (seen.value[tile.id] ?? 0), 0) };
    });
    return { ...team, tiles, players };
  }),
);

function picture(tile: HistoryTile): HTMLImageElement {
  let image = pictures.get(tile.id);
  if (!image) {
    image = new Image();
    image.onload = () => {
      // how much of the tile its player had seen: the pixels that are drawn at all
      const probe = document.createElement("canvas");
      probe.width = probe.height = 128;
      const ctx = probe.getContext("2d", { willReadFrequently: true })!;
      ctx.drawImage(image!, 0, 0, 128, 128);
      const data = ctx.getImageData(0, 0, 128, 128).data;
      let drawnPixels = 0;
      for (let index = 3; index < data.length; index += 4) if (data[index] > 0) drawnPixels++;
      seen.value = { ...seen.value, [tile.id]: drawnPixels * 16 };
      drawMaps();
    };
    image.src = `/api/game/record/maps/${tile.id}`;
    pictures.set(tile.id, image);
  }
  return image;
}

function drawMaps() {
  for (const team of grown.value) {
    const element = mapCanvases.get(team.team);
    if (!element) continue;
    const ctx = element.getContext("2d")!;
    ctx.clearRect(0, 0, MAP, MAP);
    if (!team.tiles.length) continue;
    const xs = team.tiles.map((tile) => tile.x), zs = team.tiles.map((tile) => tile.z);
    const x0 = Math.min(...xs), z0 = Math.min(...zs);
    const across = Math.max(Math.max(...xs) - x0, Math.max(...zs) - z0) + 1;
    const each = MAP / across;
    ctx.imageSmoothingEnabled = each < 512;
    for (const tile of team.tiles) {
      const image = picture(tile);
      if (image.complete && image.naturalWidth) ctx.drawImage(image, (tile.x - x0) * each, (tile.z - z0) * each, each, each);
    }
  }
}
function keepCanvas(team: number, element: unknown) {
  if (element) mapCanvases.set(team, element as HTMLCanvasElement);
  else mapCanvases.delete(team);
}

watch([moment, dimension, show, size], draw, { deep: true });
watch([day, mapDimension], () => nextTick(drawMaps));

let watcher: ResizeObserver | null = null;
onMounted(async () => {
  await look();
  if (!status.value?.may_read) return;
  if (status.value.warn) warning.value?.showModal(); // every time the page is opened, whether or not it was opened a minute ago
  else load();
  watcher = new ResizeObserver(() => {
    measure();
    if (graph.value) graphWidth.value = graph.value.clientWidth;
  });
  await nextTick();
  if (plan.value) watcher.observe(plan.value);
  if (graph.value) watcher.observe(graph.value);
});
watch([plan, graph], () => {
  if (plan.value) watcher?.observe(plan.value);
  if (graph.value) (watcher?.observe(graph.value), (graphWidth.value = graph.value.clientWidth));
});
onUnmounted(() => {
  window.clearInterval(timer);
  watcher?.disconnect();
});
</script>

<template>
  <main class="page">
    <header class="page-head with-action">
      <div>
        <h1>{{ status?.ended ? "Wrap-up" : "Game record" }}</h1>
        <p v-if="status?.ended">The game is over. This is what the app kept of it: where everyone went, what everyone did, and how each team's map grew.</p>
        <p v-else>What the app keeps of the game for its wrap-up. It is locked until {{ isHost ? "you end the game" : "the game is over" }}.</p>
      </div>
      <div v-if="isHost && status?.world" class="btns">
        <span v-if="!status.ended && status.views" class="badge warn" title="Every player is told in chat each time">Opened early {{ status.views }} {{ status.views === 1 ? "time" : "times" }}</span>
        <button v-if="!status.ended" type="button" class="primary" @click="ending?.showModal()">End the game</button>
        <button v-else type="button" class="secondary" :disabled="busy" title="The game is on again, and the record is locked" @click="end(false)">Reopen the game</button>
      </div>
    </header>

    <dialog ref="warning" class="ask" aria-labelledby="warn-title" @cancel.prevent>
      <h2 id="warn-title">This can break the game</h2>
      <p>The record shows where every player is and has been, what each has mined and killed, and every team's map. Looking at it while the game is still on gives you what no player is meant to have.</p>
      <p>It is here for debugging. <strong>Every player is told in chat that you opened it</strong>, and those who are offline are told when they next join.</p>
      <div class="btns">
        <button type="button" class="primary danger" :disabled="busy" @click="openEarly">{{ busy ? "Opening…" : "Open the record" }}</button>
        <button type="button" class="secondary" :disabled="busy" @click="leave">Go back</button>
      </div>
    </dialog>
    <dialog ref="ending" class="ask" aria-labelledby="end-title">
      <h2 id="end-title">End the game?</h2>
      <p>The record opens to every player, as the wrap-up. The world itself is not touched and goes on running, and the record goes on being written. You can reopen the game afterwards, which locks the record again.</p>
      <div class="btns">
        <button type="button" class="primary" :disabled="busy" @click="end(true)">End the game</button>
        <button type="button" class="secondary" :disabled="busy" @click="ending?.close()">Cancel</button>
      </div>
    </dialog>

    <p v-if="failed" class="card err" role="alert">The record could not be fetched.</p>
    <p v-if="!status && !failed" class="card muted">Loading…</p>
    <p v-else-if="status && !status.world" class="card empty">No world is paired with the app yet, so there is no record.</p>

    <section v-if="status?.world" class="card">
      <h2>Kept so far</h2>
      <dl class="facts">
        <div><dt>Positions</dt><dd><strong>{{ status.counts.positions.toLocaleString() }}</strong><span class="muted">every 15 s</span></dd></div>
        <div><dt>Stat snapshots</dt><dd><strong>{{ status.counts.snapshots.toLocaleString() }}</strong><span class="muted">every 5 min</span></dd></div>
        <div><dt>Kills with a place</dt><dd><strong>{{ status.counts.kills.toLocaleString() }}</strong></dd></div>
        <div><dt>Deaths in detail, near misses, firsts</dt><dd><strong>{{ status.counts.moments.toLocaleString() }}</strong></dd></div>
        <div><dt>Events with a place</dt><dd><strong>{{ status.counts.events.toLocaleString() }}</strong></dd></div>
        <div><dt>Photos and clips with a place</dt><dd><strong>{{ status.counts.photos.toLocaleString() }}</strong></dd></div>
        <div><dt>Map tiles, by day</dt><dd><strong>{{ status.counts.map_tiles.toLocaleString() }}</strong></dd></div>
        <div><dt>Kept since</dt><dd><strong>{{ status.since ? new Date(status.since).toLocaleString() : "Nothing yet" }}</strong></dd></div>
      </dl>
    </section>

    <section v-if="status?.world && !status.may_read" class="card empty">
      <template v-if="isHost">The record is locked until you end the game. This world's setup does not let the host open it before then, and that cannot be changed now the world is created.</template>
      <template v-else>The record is locked until the game is over. Your host opens it then, for everyone.</template>
    </section>

    <template v-if="loaded">
      <section class="card moment">
        <button type="button" class="primary" :disabled="span.high <= span.low" @click="play">{{ playing ? "Pause" : "Play" }}</button>
        <input v-model.number="moment" type="range" :min="span.low" :max="Math.max(span.high, span.low + 1)" step="100" aria-label="The moment of the game shown" />
        <strong class="when">{{ said(moment) }}</strong>
        <label>Speed
          <select v-model.number="speed">
            <option :value="200">Slow</option>
            <option :value="600">Normal</option>
            <option :value="2400">Fast</option>
            <option :value="12000">A day a second</option>
          </select>
        </label>
      </section>

      <section class="card">
        <div class="row-between card-head">
          <h2>Where everyone was</h2>
          <div class="btns">
            <label v-for="kind in SHOWN" :key="kind.id" class="toggle"><input v-model="show[kind.id]" type="checkbox" /><span class="dot" :style="{ background: kind.colour }" />{{ kind.label }}</label>
            <select v-model="dimension" aria-label="Dimension">
              <option v-for="each in dimensions" :key="each" :value="each">{{ short(each) }}</option>
            </select>
          </div>
        </div>
        <div ref="plan" class="plan" @mousemove="point" @mouseleave="pointed = null">
          <canvas ref="canvas" :style="{ width: size.w + 'px', height: size.h + 'px' }" />
          <p v-if="!view" class="muted none">Nobody's position has been kept in this dimension yet. Positions are kept from mod 2.70.0 on.</p>
          <div v-if="pointed" class="tip" :style="{ left: Math.min(pointed.x + 12, size.w - 320) + 'px', top: pointed.y + 12 + 'px' }">
            <p v-for="line in pointed.lines" :key="line">{{ line }}</p>
          </div>
        </div>
        <ul class="legend">
          <li v-for="trail in here" :key="trail.player"><span class="dot" :style="{ background: colourOf(trail.team) }" />{{ trail.player }} <span class="muted">{{ teamName(trail.team) }}</span></li>
        </ul>
      </section>

      <section class="card">
        <div class="row-between card-head">
          <h2>What everyone did</h2>
          <select v-model="count" aria-label="What is drawn">
            <option v-for="each in COUNTS" :key="each.id" :value="each.id">{{ each.label }}</option>
          </select>
        </div>
        <div ref="graph" class="graph">
          <svg v-if="drawn.length" :width="graphWidth" :height="GRAPH.h" role="img" :aria-label="COUNTS.find((each) => each.id === count)?.label">
            <g class="rungs">
              <template v-for="rung in rungs" :key="rung.y">
                <line :x1="GRAPH.left" :x2="GRAPH.left + scale.w" :y1="rung.y" :y2="rung.y" />
                <text :x="GRAPH.left - 8" :y="rung.y + 4" text-anchor="end">{{ rung.value.toLocaleString() }}</text>
              </template>
              <text v-for="each in days" :key="each.day" :x="each.x" :y="GRAPH.h - 8" text-anchor="middle">Day {{ each.day }}</text>
            </g>
            <line class="now" :x1="scale.x(moment)" :x2="scale.x(moment)" :y1="GRAPH.top" :y2="GRAPH.top + scale.h" />
            <g v-for="line in drawn" :key="line.player">
              <path :d="line.path" :stroke="line.colour" />
              <text class="end" :x="line.endX + 6" :y="line.labelY" :fill="line.colour">{{ line.player }}</text>
            </g>
          </svg>
          <p v-else class="muted none">No snapshot has been written down yet: the first comes five minutes after the game next runs.</p>
        </div>
        <div v-if="totals.length" class="table-wrap">
          <table class="list totals">
            <thead>
              <tr><th>Player</th><th>Team</th><th>Played (h)</th><th>Travelled</th><th>Mined</th><th>Crafted</th><th>XP earned</th><th>Mob kills</th><th>Player kills</th><th>Deaths</th><th>Dealt</th><th>Taken</th><th>Most mined</th><th>Most killed</th><th>Killed most by</th></tr>
            </thead>
            <tbody>
              <tr v-for="row in totals" :key="row.player">
                <td class="name"><span class="dot" :style="{ background: colourOf(row.team) }" />{{ row.player }}</td>
                <td>{{ teamName(row.team) }}</td>
                <td class="num">{{ row.played }}</td><td class="num">{{ row.distance.toLocaleString() }}</td><td class="num">{{ row.mined.toLocaleString() }}</td><td class="num">{{ row.crafted.toLocaleString() }}</td>
                <td class="num">{{ row.xp.toLocaleString() }}</td><td class="num">{{ row.mobs.toLocaleString() }}</td><td class="num">{{ row.pvp }}</td><td class="num">{{ row.deaths }}</td>
                <td class="num">{{ row.dealt.toLocaleString() }}</td><td class="num">{{ row.taken.toLocaleString() }}</td>
                <td>{{ row.topMined || "–" }}</td><td>{{ row.topKilled || "–" }}</td><td>{{ row.nemesis || "–" }}</td>
              </tr>
            </tbody>
          </table>
        </div>
      </section>

      <section class="card">
        <div class="row-between card-head">
          <h2>How the maps grew · day {{ day }}</h2>
          <select v-if="mapDimensions.length > 1" v-model="mapDimension" aria-label="Dimension of the maps">
            <option v-for="each in mapDimensions" :key="each" :value="each">{{ short(each) }}</option>
          </select>
        </div>
        <p v-if="!grown.length" class="muted none">The game has sent no teams yet.</p>
        <div class="maps">
          <article v-for="team in grown" :key="team.team" class="panel" :style="{ '--team': HEX[team.colour] ?? 'var(--border)' }">
            <h3><span class="dot" :style="{ background: HEX[team.colour] ?? 'var(--muted)' }" />{{ team.name }}</h3>
            <canvas :ref="(element) => keepCanvas(team.team, element)" :width="MAP" :height="MAP" />
            <ul v-if="team.players.length" class="seen">
              <li v-for="each in team.players" :key="each.player"><strong>{{ each.player }}</strong><span>{{ each.blocks.toLocaleString() }} blocks seen</span><span class="muted">{{ each.tiles }} {{ each.tiles === 1 ? "tile" : "tiles" }}</span></li>
            </ul>
            <p v-else class="muted">Nothing of this team's map by day {{ day }}.</p>
          </article>
        </div>
      </section>

      <RecordExtras :teams="teams" :latest="latest" />
    </template>
  </main>
</template>

<style scoped>
.ask {
  width: min(520px, calc(100vw - 32px));
  padding: 18px 20px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.35);
}
.ask::backdrop {
  background: rgba(0, 0, 0, 0.6);
}
.ask h2 {
  margin: 0 0 8px;
  font-size: 16px;
}
.ask p {
  margin: 0 0 10px;
}
.ask .primary.danger {
  background: var(--danger);
  border-color: var(--danger);
  color: #fff;
}
.moment {
  display: flex;
  align-items: center;
  gap: 14px;
  position: sticky;
  top: -20px;
  z-index: 5;
}
.moment input[type="range"] {
  flex: 1;
  min-width: 0;
  padding: 0;
  accent-color: var(--accent);
}
.moment .when {
  flex: 0 0 auto;
  width: 120px;
  font-variant-numeric: tabular-nums;
}
.moment label {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--muted);
  font-size: 12px;
}
.moment button {
  width: 76px;
}
.toggle {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--muted);
  cursor: pointer;
}
.dot {
  display: inline-block;
  flex: 0 0 auto;
  width: 10px;
  height: 10px;
  margin-right: 6px;
  border-radius: 50%;
  border: 1px solid var(--border);
  vertical-align: baseline;
}
.toggle .dot {
  margin-right: 0;
}
.plan {
  position: relative;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
  overflow: hidden;
}
.plan canvas {
  display: block;
}
.none {
  margin: 0;
  padding: 28px;
  text-align: center;
}
.plan .none {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
}
.tip {
  position: absolute;
  z-index: 2;
  width: 300px;
  padding: 8px 10px;
  font-size: 12px;
  background: var(--panel);
  border: 1px solid var(--border);
  border-radius: 8px;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.35);
  pointer-events: none;
}
.tip p {
  margin: 0 0 4px;
}
.tip p:last-child {
  margin: 0;
}
.legend {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  margin: 10px 0 0;
  padding: 0;
  list-style: none;
  font-size: 13px;
}
.graph svg {
  display: block;
}
.graph path {
  fill: none;
  stroke-width: 2;
  stroke-linejoin: round;
}
.graph .rungs line {
  stroke: var(--border);
}
.graph .rungs text {
  fill: var(--muted);
  font-size: 11px;
}
.graph .end {
  font-size: 11px;
  font-weight: 600;
}
.graph .now {
  stroke: var(--accent);
  stroke-dasharray: 3 3;
}
.totals {
  margin-top: 14px;
  white-space: nowrap;
}
.totals .num {
  text-align: right;
  font-variant-numeric: tabular-nums;
}
.totals th:nth-child(n + 3):nth-child(-n + 12) {
  text-align: right;
}
.maps {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(360px, 1fr));
  gap: 16px;
}
.maps .panel {
  margin: 0;
  border-top: 3px solid var(--team);
}
.maps h3 {
  margin: 0 0 10px;
  font-size: 14px;
}
.maps canvas {
  display: block;
  width: 100%;
  aspect-ratio: 1;
  border: 1px solid var(--border);
  border-radius: 6px;
  background: var(--panel);
  image-rendering: pixelated;
}
.seen {
  display: grid;
  gap: 4px;
  margin: 10px 0 0;
  padding: 0;
  list-style: none;
  font-size: 13px;
}
.seen li {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto 70px;
  gap: 12px;
}
.seen li span:last-child {
  text-align: right;
}
</style>
