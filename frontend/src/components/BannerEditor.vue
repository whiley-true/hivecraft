<script setup lang="ts">
// Makes a team's flag: a Minecraft banner's face is 20 pixels across and 40 down, and a flag is exactly
// that (backend/app/teamfiles.py refuses any other size), in the colours of wool (wool.ts). In two steps.
// First, where a picture was picked ("file"): it is seen under a frame the shape of a banner, dragged and
// sized (both ways together, or each alone), with the banner it makes beside it, pixel for pixel, already
// in wool colours. Then the flag itself, to approve: it can be touched up by hand, or painted from nothing
// (FlagPaint). With no picture the second step is all there is: on the flag the team has ("start", its
// address), or on a clear one. The last button hands back the flag as a PNG; nothing is uploaded here.
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { CLEAR, pixelsOf, woolsOf } from "../wool";
import FlagPaint from "./FlagPaint.vue";

const props = defineProps<{ file?: File | null; start?: string | null; owner: string; label?: string }>();
const emit = defineEmits<{ done: [flag: Blob]; cancel: [] }>();

const ACROSS = 20; // a banner's face, in pixels
const DOWN = 40;
const ZOOM = 8; // screen pixels to one of the banner's, on the stage
const EDGE = { x: 100, y: 60 }; // where the frame sits on the stage: room around it to see what is cut off
const STAGE = { width: ACROSS * ZOOM + 2 * EDGE.x, height: DOWN * ZOOM + 2 * EDGE.y };
const FINE = 8; // the picture is drawn this many times too big, then each banner pixel is the average of its square
const MOST = { width: ACROSS * 10, height: DOWN * 10 };

const dialog = ref<HTMLDialogElement | null>(null);
const step = ref<"cut" | "paint">(props.file ? "cut" : "paint");
const cells = ref<number[]>(Array(ACROSS * DOWN).fill(CLEAR)); // the flag being painted: a wool, or clear, for each pixel
const blank = computed(() => cells.value.every((cell) => cell === CLEAR));
const stage = ref<HTMLCanvasElement | null>(null);
const preview = ref<HTMLCanvasElement | null>(null);
const problem = ref("");
const ready = ref(false);
// the picture on the banner, in the banner's pixels: its size, and where its top left corner is
const width = ref(ACROSS);
const height = ref(DOWN);
const left = ref(0);
const top = ref(0);
const proportions = ref(true); // width and height change together
const smooth = ref(true); // off: each banner pixel is one of the picture's own, for pixel art

const picture = new Image();
const address = props.file ? URL.createObjectURL(props.file) : "";
let shape = 1; // the picture's own width over its height

function centre() {
  left.value = (ACROSS - width.value) / 2;
  top.value = (DOWN - height.value) / 2;
}

/** The whole picture inside the banner (fit), or the banner covered by it (fill): its own shape either way. */
function place(how: "fit" | "fill" | "stretch") {
  if (how === "stretch") {
    proportions.value = false;
    width.value = ACROSS;
    height.value = DOWN;
  } else {
    const wider = shape > ACROSS / DOWN;
    const byWidth = how === "fit" ? wider : !wider;
    width.value = byWidth ? ACROSS : DOWN * shape;
    height.value = byWidth ? ACROSS / shape : DOWN;
  }
  centre();
}

/** Sizes the picture about the middle of the banner, so what is in the middle stays there. */
function size(newWidth: number, newHeight: number) {
  newWidth = Math.min(MOST.width, Math.max(1, newWidth));
  newHeight = Math.min(MOST.height, Math.max(1, newHeight));
  left.value = ACROSS / 2 - ((ACROSS / 2 - left.value) * newWidth) / width.value;
  top.value = DOWN / 2 - ((DOWN / 2 - top.value) * newHeight) / height.value;
  width.value = newWidth;
  height.value = newHeight;
}

function setWidth(value: number) {
  size(value, proportions.value ? (value * height.value) / width.value : height.value);
}

function setHeight(value: number) {
  size(proportions.value ? (value * width.value) / height.value : width.value, value);
}

function scale(by: number) {
  // both ways together, and not past either's most, so the shape holds
  by = Math.min(by, MOST.width / width.value, MOST.height / height.value);
  size(width.value * by, height.value * by);
}

/** The banner as the game will show it: 20 by 40 pixels. */
function banner(): HTMLCanvasElement {
  const out = document.createElement("canvas");
  out.width = ACROSS;
  out.height = DOWN;
  const pen = out.getContext("2d")!;
  if (!smooth.value) {
    pen.imageSmoothingEnabled = false;
    pen.drawImage(picture, left.value, top.value, width.value, height.value);
    return out;
  }
  const big = document.createElement("canvas");
  big.width = ACROSS * FINE;
  big.height = DOWN * FINE;
  const bigPen = big.getContext("2d")!;
  bigPen.imageSmoothingQuality = "high";
  bigPen.drawImage(picture, left.value * FINE, top.value * FINE, width.value * FINE, height.value * FINE);
  const from = bigPen.getImageData(0, 0, big.width, big.height).data;
  const made = pen.createImageData(ACROSS, DOWN);
  for (let y = 0; y < DOWN; y++)
    for (let x = 0; x < ACROSS; x++) {
      let red = 0, green = 0, blue = 0, solid = 0; // colours weighed by how solid each is: clear pixels have no colour to add
      for (let dy = 0; dy < FINE; dy++)
        for (let dx = 0; dx < FINE; dx++) {
          const at = ((y * FINE + dy) * big.width + x * FINE + dx) * 4;
          const alpha = from[at + 3];
          red += from[at] * alpha;
          green += from[at + 1] * alpha;
          blue += from[at + 2] * alpha;
          solid += alpha;
        }
      const to = (y * ACROSS + x) * 4;
      if (solid) made.data.set([red / solid, green / solid, blue / solid, solid / (FINE * FINE)], to);
    }
  pen.putImageData(made, 0, 0);
  return out;
}

function draw() {
  if (!ready.value || !stage.value || !preview.value) return;
  const pen = stage.value.getContext("2d")!;
  const x = EDGE.x + left.value * ZOOM, y = EDGE.y + top.value * ZOOM, w = width.value * ZOOM, h = height.value * ZOOM;
  pen.clearRect(0, 0, STAGE.width, STAGE.height);
  pen.imageSmoothingEnabled = smooth.value;
  pen.globalAlpha = 0.25; // what the frame cuts off, faint
  pen.drawImage(picture, x, y, w, h);
  pen.globalAlpha = 1;
  pen.save();
  pen.beginPath();
  pen.rect(EDGE.x, EDGE.y, ACROSS * ZOOM, DOWN * ZOOM);
  pen.clip();
  pen.clearRect(EDGE.x, EDGE.y, ACROSS * ZOOM, DOWN * ZOOM);
  for (let row = 0; row < DOWN / 2; row++) // clear parts of the banner show as a chequer
    for (let column = 0; column < ACROSS / 2; column++) {
      pen.fillStyle = (row + column) % 2 ? "#8a8f9c" : "#b4b9c6";
      pen.fillRect(EDGE.x + column * 2 * ZOOM, EDGE.y + row * 2 * ZOOM, 2 * ZOOM, 2 * ZOOM);
    }
  pen.drawImage(picture, x, y, w, h);
  pen.restore();
  pen.lineWidth = 2;
  pen.strokeStyle = getComputedStyle(stage.value).getPropertyValue("--accent") || "#f2b544";
  pen.strokeRect(EDGE.x - 1, EDGE.y - 1, ACROSS * ZOOM + 2, DOWN * ZOOM + 2);

  const small = preview.value.getContext("2d")!;
  const made = small.createImageData(ACROSS, DOWN);
  made.data.set(pixelsOf(wools(banner())));
  small.putImageData(made, 0, 0);
}

/** A banner's pixels as wools: each the wool nearest its colour, or clear. */
function wools(from: HTMLCanvasElement): number[] {
  return woolsOf(from.getContext("2d")!.getImageData(0, 0, ACROSS, DOWN).data);
}

watch([width, height, left, top, smooth, ready, step], draw, { flush: "post" });

// dragging the picture
let held: { x: number; y: number } | null = null;

function hold(event: PointerEvent) {
  held = { x: event.clientX, y: event.clientY };
  (event.target as HTMLElement).setPointerCapture(event.pointerId);
}

function drag(event: PointerEvent) {
  if (!held) return;
  const shrunk = stage.value!.clientWidth / STAGE.width || 1; // on a narrow screen the stage is shown smaller than it is
  left.value += (event.clientX - held.x) / ZOOM / shrunk;
  top.value += (event.clientY - held.y) / ZOOM / shrunk;
  held = { x: event.clientX, y: event.clientY };
}

function wheel(event: WheelEvent) {
  scale(Math.exp(-event.deltaY * 0.0015));
}

function key(event: KeyboardEvent) {
  const moves: Record<string, [number, number]> = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] };
  if (event.key === "+" || event.key === "=") scale(1.1);
  else if (event.key === "-") scale(1 / 1.1);
  else if (moves[event.key]) {
    left.value += moves[event.key][0];
    top.value += moves[event.key][1];
  } else return;
  event.preventDefault();
}

/** On to the flag itself, as the picture makes it. */
function next() {
  cells.value = wools(banner());
  step.value = "paint";
}

function use() {
  const out = document.createElement("canvas");
  out.width = ACROSS;
  out.height = DOWN;
  const pen = out.getContext("2d")!;
  const made = pen.createImageData(ACROSS, DOWN);
  made.data.set(pixelsOf(cells.value));
  pen.putImageData(made, 0, 0);
  out.toBlob((flag) => (flag ? emit("done", flag) : (problem.value = "The flag could not be made here. Try again.")), "image/png");
}

onMounted(() => {
  dialog.value?.showModal();
  if (props.file) {
    picture.onload = () => {
      shape = picture.naturalWidth / picture.naturalHeight;
      place("fill");
      ready.value = true;
    };
    picture.onerror = () => (problem.value = "This file could not be read as a picture.");
    picture.src = address;
  } else if (props.start) {
    // the flag the team has, to paint on
    const has = new Image();
    has.onload = () => {
      const out = document.createElement("canvas");
      out.width = ACROSS;
      out.height = DOWN;
      out.getContext("2d")!.drawImage(has, 0, 0, ACROSS, DOWN);
      cells.value = wools(out);
    };
    has.onerror = () => (problem.value = "The flag could not be loaded: this one starts clear.");
    has.src = props.start;
  }
});
onBeforeUnmount(() => address && URL.revokeObjectURL(address));
</script>

<template>
  <dialog ref="dialog" class="banner" aria-labelledby="banner-title" @cancel.prevent="emit('cancel')">
    <h3 id="banner-title">Flag of {{ owner }}</h3>
    <p v-if="step === 'cut'" class="hint">
      A flag is shown on a banner: {{ ACROSS }} pixels across and {{ DOWN }} down, in the colours of wool. Drag the picture under the frame and size it; what is outside the frame is
      cut off, and what the picture leaves uncovered stays clear.
    </p>
    <p v-else class="hint">{{ file ? "The flag in the colours of wool, as a banner has them. Touch it up if you like." : "A banner is made of wool: paint with its sixteen colours." }}</p>
    <p v-if="problem" class="err" role="alert">{{ problem }}</p>
    <FlagPaint v-if="step === 'paint'" v-model="cells" :across="ACROSS" :down="DOWN" />
    <div v-else class="work">
      <canvas
        ref="stage"
        class="stage"
        :width="STAGE.width"
        :height="STAGE.height"
        tabindex="0"
        aria-label="The picture under the banner's frame: drag it, or use the arrow keys, + and -"
        @pointerdown="hold"
        @pointermove="drag"
        @pointerup="held = null"
        @pointercancel="held = null"
        @wheel.prevent="wheel"
        @keydown="key"
      />
      <div class="side">
        <div class="shown">
          <canvas ref="preview" class="preview" :width="ACROSS" :height="DOWN" aria-label="The flag this makes, in the colours of wool" />
          <span class="hint">In wool colours</span>
        </div>
        <div class="places">
          <button type="button" class="secondary" title="The banner covered by the picture, its edges cut off" :disabled="!ready" @click="place('fill')">Fill</button>
          <button type="button" class="secondary" title="The whole picture inside the banner" :disabled="!ready" @click="place('fit')">Fit</button>
          <button type="button" class="secondary" title="The whole picture pulled to the banner's shape" :disabled="!ready" @click="place('stretch')">Stretch</button>
          <button type="button" class="secondary" title="The picture back in the middle" :disabled="!ready" @click="centre">Centre</button>
        </div>
        <label class="slide">
          <span>Width <output>{{ Math.round(width) }} px</output></span>
          <input type="range" min="1" :max="MOST.width" step="0.5" :value="width" :disabled="!ready" @input="setWidth(($event.target as HTMLInputElement).valueAsNumber)" />
        </label>
        <label class="slide">
          <span>Height <output>{{ Math.round(height) }} px</output></span>
          <input type="range" min="1" :max="MOST.height" step="0.5" :value="height" :disabled="!ready" @input="setHeight(($event.target as HTMLInputElement).valueAsNumber)" />
        </label>
        <label class="tick" title="Off: width and height are set each alone, and the picture can be pulled out of shape">
          <input v-model="proportions" type="checkbox" /> Keep the picture's proportions
        </label>
        <label class="tick" title="Off: each pixel of the banner is one of the picture's own, unblended. For pixel art">
          <input v-model="smooth" type="checkbox" /> Blend the colours
        </label>
      </div>
    </div>
    <div class="ends">
      <button type="button" class="secondary" @click="emit('cancel')">Cancel</button>
      <template v-if="step === 'cut'">
        <button type="button" class="primary" :disabled="!ready" title="See the flag this makes, and touch it up" @click="next">Next</button>
      </template>
      <template v-else>
        <button v-if="file" type="button" class="secondary" title="Place the picture again: what was painted since is lost" @click="step = 'cut'">Back</button>
        <button type="button" class="primary" :disabled="blank" :title="blank ? 'Paint something first' : undefined" @click="use">{{ label ?? "Use this flag" }}</button>
      </template>
    </div>
  </dialog>
</template>

<style scoped>
.banner {
  width: min(720px, calc(100vw - 32px));
  padding: 18px 20px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
}
.banner::backdrop {
  background: rgba(0, 0, 0, 0.55);
}
h3 {
  margin: 0 0 6px;
  font-size: 16px;
}
.hint {
  margin: 0 0 12px;
}
.work {
  display: flex;
  gap: 20px;
  align-items: stretch;
}
.stage {
  flex: 0 0 auto;
  max-width: 100%;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
  cursor: grab;
  touch-action: none;
}
.stage:active {
  cursor: grabbing;
}
.stage:focus-visible {
  outline: 2px solid var(--accent-2);
  outline-offset: 1px;
}
.side {
  flex: 1 1 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.shown {
  display: flex;
  align-items: end;
  gap: 12px;
}
.shown .hint {
  margin: 0;
}
.preview {
  width: 80px;
  height: 160px;
  image-rendering: pixelated;
  border: 1px solid var(--border);
  border-radius: 4px;
  background: repeating-conic-gradient(#8a8f9c 0% 25%, #b4b9c6 0% 50%) 0 0 / 16px 16px;
}
.places {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}
.slide {
  display: grid;
  gap: 4px;
  font-size: 12px;
  color: var(--muted);
}
.slide span {
  display: flex;
  justify-content: space-between;
}
.slide output {
  color: var(--text);
  font-variant-numeric: tabular-nums;
}
.slide input {
  width: 100%;
  padding: 0;
}
.tick {
  display: flex;
  align-items: center;
  gap: 6px;
}
.ends {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 16px;
}
@media (max-width: 700px) {
  .work {
    flex-direction: column;
  }
}
</style>
