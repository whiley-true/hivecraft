<script setup lang="ts">
// Paints a flag by hand, pixel by pixel: the banner's face as a grid, the sixteen wools to paint with, and
// a few tools (pencil, eraser, fill, pick a colour from the flag), with undo and clear. The flag is the
// list of its pixels, row by row, each the number of a wool or CLEAR (wool.ts); nothing is saved here.
import { onMounted, ref, watch } from "vue";
import { CLEAR, WOOL, pixelsOf } from "../wool";

const props = defineProps<{ across: number; down: number }>();
const cells = defineModel<number[]>({ required: true });

type Tool = "pencil" | "eraser" | "fill" | "pick";
const TOOLS: { id: Tool; label: string; what: string }[] = [
  { id: "pencil", label: "Pencil", what: "Paint pixels in the chosen wool: click, or drag" },
  { id: "eraser", label: "Eraser", what: "Make pixels clear: click, or drag" },
  { id: "fill", label: "Fill", what: "Fill an area of one colour with the chosen wool" },
  { id: "pick", label: "Pick", what: "Take the wool of a pixel of the flag to paint with" },
];
const ZOOM = 12; // screen pixels to one of the flag's, as the grid is drawn
const KEPT = 50; // how many steps back undo goes

const tool = ref<Tool>("pencil");
const wool = ref(14); // red
const grid = ref<HTMLCanvasElement | null>(null);
const small = ref<HTMLCanvasElement | null>(null);
const before = ref<number[][]>([]); // the flag as it was before each stroke, the oldest first

function draw() {
  if (!grid.value || !small.value) return;
  const pen = grid.value.getContext("2d")!;
  cells.value.forEach((cell, index) => {
    const x = (index % props.across) * ZOOM, y = Math.floor(index / props.across) * ZOOM;
    if (cell === CLEAR) {
      // clear shows as a chequer, four squares to a pixel
      for (let part = 0; part < 4; part++) {
        pen.fillStyle = (part === 0 || part === 3) ? "#b4b9c6" : "#8a8f9c";
        pen.fillRect(x + (part % 2) * (ZOOM / 2), y + Math.floor(part / 2) * (ZOOM / 2), ZOOM / 2, ZOOM / 2);
      }
    } else {
      pen.fillStyle = WOOL[cell].hex;
      pen.fillRect(x, y, ZOOM, ZOOM);
    }
  });
  pen.fillStyle = "rgba(0, 0, 0, 0.18)"; // the lines between pixels
  for (let column = 1; column < props.across; column++) pen.fillRect(column * ZOOM, 0, 1, props.down * ZOOM);
  for (let row = 1; row < props.down; row++) pen.fillRect(0, row * ZOOM, props.across * ZOOM, 1);
  const shown = small.value.getContext("2d")!;
  const picture = shown.createImageData(props.across, props.down);
  picture.data.set(pixelsOf(cells.value));
  shown.putImageData(picture, 0, 0);
}

watch(cells, draw, { flush: "post" });
onMounted(draw);

function remember() {
  before.value = [...before.value.slice(-(KEPT - 1)), cells.value];
}

function undo() {
  const last = before.value[before.value.length - 1];
  if (!last) return;
  before.value = before.value.slice(0, -1);
  cells.value = last;
}

function clear() {
  if (cells.value.every((cell) => cell === CLEAR)) return;
  remember();
  cells.value = cells.value.map(() => CLEAR);
}

/** Every pixel joined to this one that has its colour, in the wool given. */
function fill(from: number, to: number) {
  const was = cells.value[from];
  if (was === to) return;
  const next = [...cells.value];
  const todo = [from];
  while (todo.length) {
    const at = todo.pop()!;
    if (next[at] !== was) continue;
    next[at] = to;
    const x = at % props.across;
    if (x > 0) todo.push(at - 1);
    if (x < props.across - 1) todo.push(at + 1);
    if (at >= props.across) todo.push(at - props.across);
    if (at < next.length - props.across) todo.push(at + props.across);
  }
  cells.value = next;
}

// a stroke: from the button going down to its coming up, one step for undo
let last: { x: number; y: number } | null = null;

function where(event: PointerEvent): { x: number; y: number } {
  const box = grid.value!.getBoundingClientRect(); // the grid can be shown smaller than it is drawn
  const x = Math.floor(((event.clientX - box.left) / box.width) * props.across);
  const y = Math.floor(((event.clientY - box.top) / box.height) * props.down);
  return { x: Math.min(props.across - 1, Math.max(0, x)), y: Math.min(props.down - 1, Math.max(0, y)) };
}

/** Paints every pixel on the line between two, so a quick drag leaves no gaps. */
function line(from: { x: number; y: number }, to: { x: number; y: number }, colour: number) {
  const next = [...cells.value];
  const steps = Math.max(Math.abs(to.x - from.x), Math.abs(to.y - from.y));
  for (let step = 0; step <= steps; step++) {
    const x = Math.round(from.x + ((to.x - from.x) * step) / (steps || 1));
    const y = Math.round(from.y + ((to.y - from.y) * step) / (steps || 1));
    next[y * props.across + x] = colour;
  }
  cells.value = next;
}

function press(event: PointerEvent) {
  if (event.button !== 0) return;
  const at = where(event);
  const index = at.y * props.across + at.x;
  if (tool.value === "pick") {
    if (cells.value[index] === CLEAR) tool.value = "eraser";
    else {
      wool.value = cells.value[index];
      tool.value = "pencil";
    }
    return;
  }
  remember();
  if (tool.value === "fill") return fill(index, wool.value);
  (event.target as HTMLElement).setPointerCapture(event.pointerId);
  last = at;
  line(at, at, tool.value === "eraser" ? CLEAR : wool.value);
}

function move(event: PointerEvent) {
  if (!last) return;
  const at = where(event);
  if (at.x === last.x && at.y === last.y) return;
  line(last, at, tool.value === "eraser" ? CLEAR : wool.value);
  last = at;
}

function choose(index: number) {
  wool.value = index;
  if (tool.value === "eraser" || tool.value === "pick") tool.value = "pencil";
}
</script>

<template>
  <div class="paint">
    <canvas
      ref="grid"
      class="grid"
      :class="tool"
      :width="across * ZOOM"
      :height="down * ZOOM"
      :aria-label="`The flag, ${across} pixels across and ${down} down: paint on it with the mouse`"
      @pointerdown="press"
      @pointermove="move"
      @pointerup="last = null"
      @pointercancel="last = null"
    />
    <div class="side">
      <div class="tools" role="group" aria-label="Tools">
        <button v-for="each in TOOLS" :key="each.id" type="button" class="secondary" :class="{ on: tool === each.id }" :aria-pressed="tool === each.id" :title="each.what" @click="tool = each.id">
          {{ each.label }}
        </button>
      </div>
      <div class="wools" role="group" aria-label="The wool to paint with">
        <button
          v-for="(each, index) in WOOL"
          :key="each.name"
          type="button"
          :class="{ on: wool === index && tool !== 'eraser' }"
          :style="{ background: each.hex }"
          :title="each.name"
          :aria-label="`${each.name} wool`"
          :aria-pressed="wool === index && tool !== 'eraser'"
          @click="choose(index)"
        />
      </div>
      <div class="tools">
        <button type="button" class="secondary" :disabled="!before.length" title="Take back the last stroke" @click="undo">Undo</button>
        <button type="button" class="secondary" title="Make the whole flag clear" @click="clear">Clear</button>
      </div>
      <div class="shown">
        <canvas ref="small" class="preview" :width="across" :height="down" aria-label="The flag at its own size" />
        <span class="hint">As the game shows it</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.paint {
  display: flex;
  gap: 20px;
  align-items: flex-start;
}
/* the grid at twelve to one, smaller where the window is not that tall: always its own shape */
.grid {
  flex: 0 0 auto;
  height: min(480px, calc(100vh - 230px));
  min-height: 240px;
  aspect-ratio: 1 / 2;
  border: 1px solid var(--border);
  border-radius: 4px;
  cursor: crosshair;
  touch-action: none;
  image-rendering: pixelated;
}
.grid.fill,
.grid.pick {
  cursor: cell;
}
.side {
  flex: 1 1 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.tools {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}
.tools .on {
  border-color: var(--accent);
  color: var(--accent);
}
/* the sixteen wools, eight to a row */
.wools {
  display: grid;
  grid-template-columns: repeat(8, minmax(0, 1fr));
  gap: 6px;
}
.wools button {
  aspect-ratio: 1;
  min-width: 0;
  padding: 0;
  border: 1px solid color-mix(in srgb, var(--text) 30%, transparent);
  border-radius: 4px;
  cursor: pointer;
}
.wools button.on {
  outline: 2px solid var(--accent);
  outline-offset: 2px;
}
.shown {
  display: flex;
  align-items: end;
  gap: 12px;
}
.preview {
  width: 40px;
  height: 80px;
  image-rendering: pixelated;
  border: 1px solid var(--border);
  border-radius: 3px;
  background: repeating-conic-gradient(#8a8f9c 0% 25%, #b4b9c6 0% 50%) 0 0 / 8px 8px;
}
@media (max-width: 560px) {
  .paint {
    flex-direction: column;
  }
}
</style>
