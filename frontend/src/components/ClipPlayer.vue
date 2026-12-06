<script setup lang="ts">
// Plays a clip: a short video a player took with a camera in the game (backend/app/social.py). A clip is
// no video a browser knows: it is its frames, each a JPEG picture, in one file ("HCV1", a byte of frames a
// second, how many frames, how wide and how tall, then each frame as four bytes of length and its JPEG).
// Until it is played only its picture is shown, which is its first frame, so a page of clips fetches none
// of them. Pressing it fetches the file, and draws the frames one after another, over and over; pressing
// again stops it.
import { onUnmounted, ref } from "vue";

const props = defineProps<{ src: string; poster: string; alt: string; autoplay?: boolean }>();

const canvas = ref<HTMLCanvasElement | null>(null);
const ready = ref(false); // the frames are fetched
const playing = ref(false);
const loading = ref(false);
const failed = ref(false);
let frames: ImageBitmap[] = [];
let fps = 10;
let shown = 0;
let timer = 0;

function draw() {
  const context = canvas.value?.getContext("2d");
  if (!context || !frames.length) return;
  context.drawImage(frames[shown % frames.length], 0, 0);
  shown = (shown + 1) % frames.length;
}

async function fetched() {
  const response = await fetch(props.src);
  if (!response.ok) throw new Error("no clip");
  const file = await response.arrayBuffer();
  const view = new DataView(file);
  if (file.byteLength < 11 || view.getUint32(0) !== 0x48435631) throw new Error("not a clip"); // "HCV1"
  fps = Math.min(30, Math.max(1, view.getUint8(4)));
  const count = view.getUint16(5);
  const pictures: Blob[] = [];
  let at = 11;
  for (let frame = 0; frame < count; frame++) {
    const length = view.getUint32(at);
    at += 4;
    pictures.push(new Blob([file.slice(at, at + length)], { type: "image/jpeg" }));
    at += length;
  }
  frames = await Promise.all(pictures.map((picture) => createImageBitmap(picture)));
  if (!frames.length || !canvas.value) throw new Error("an empty clip");
  canvas.value.width = frames[0].width;
  canvas.value.height = frames[0].height;
}

async function toggle() {
  if (loading.value) return;
  if (playing.value) {
    window.clearInterval(timer);
    playing.value = false;
    return;
  }
  if (!ready.value) {
    loading.value = true;
    failed.value = false;
    try {
      await fetched();
      ready.value = true;
    } catch {
      failed.value = true;
    }
    loading.value = false;
    if (failed.value) return;
  }
  playing.value = true;
  draw();
  timer = window.setInterval(draw, 1000 / fps);
}

if (props.autoplay) toggle();
onUnmounted(() => {
  window.clearInterval(timer);
  frames.forEach((frame) => frame.close());
  frames = [];
});
</script>

<template>
  <button type="button" class="clip" :aria-label="`${playing ? 'Stop' : 'Play'} the clip: ${alt}`" :aria-pressed="playing" @click="toggle">
    <img v-show="!ready" :src="poster" :alt="alt" loading="lazy" />
    <canvas v-show="ready" ref="canvas" />
    <span v-if="!playing" class="mark" aria-hidden="true">{{ loading ? "…" : "▶" }}</span>
    <span v-if="failed" class="failed">The clip could not be played.</span>
  </button>
</template>

<style scoped>
.clip {
  position: relative;
  display: block;
  width: 100%;
  padding: 0;
  border: 0;
  background: #000;
  border-radius: 6px;
  overflow: hidden;
  cursor: pointer;
}
.clip img,
.clip canvas {
  display: block;
  width: 100%;
  max-height: 72vh;
  object-fit: contain;
}
.mark {
  position: absolute;
  left: 50%;
  top: 50%;
  transform: translate(-50%, -50%);
  width: 56px;
  height: 56px;
  border-radius: 50%;
  background: rgba(0, 0, 0, 0.6);
  color: #fff;
  font-size: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
  padding-left: 3px;
}
.failed {
  position: absolute;
  left: 8px;
  bottom: 8px;
  background: rgba(0, 0, 0, 0.7);
  color: #fff;
  font-size: 12px;
  padding: 3px 8px;
  border-radius: 4px;
}
</style>
