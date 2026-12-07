<script setup lang="ts">
// Asked before a waypoint is made everyone's: every player will see it. A player who ticks "Don't show
// this again" is not asked the next time (prefs.quiet); the Settings page brings the warning back.
import { ref } from "vue";
import { prefs } from "../../prefs";

const dialog = ref<HTMLDialogElement | null>(null);
const noMore = ref(false);
let answer: ((yes: boolean) => void) | null = null;

/** Whether the waypoint may be made global: asked, unless the player has said not to be. */
function ask(): Promise<boolean> {
  if (prefs.quiet["global-waypoint"]) return Promise.resolve(true);
  noMore.value = false;
  dialog.value?.showModal();
  return new Promise((done) => (answer = done));
}
function say(yes: boolean) {
  if (yes && noMore.value) prefs.quiet["global-waypoint"] = true;
  answer?.(yes);
  answer = null;
  if (dialog.value?.open) dialog.value.close();
}
defineExpose({ ask });
</script>

<template>
  <dialog ref="dialog" class="warn" aria-labelledby="global-title" @close="say(false)">
    <h2 id="global-title">Show this waypoint to everyone?</h2>
    <p>A global waypoint is visible to all players, on every team: on this map and in their game.</p>
    <label><input v-model="noMore" type="checkbox" /> Don't show this again</label>
    <div class="btns">
      <button type="button" class="primary" @click="say(true)">Make it global</button>
      <button type="button" class="secondary" @click="say(false)">Cancel</button>
    </div>
  </dialog>
</template>

<style scoped>
.warn {
  width: min(420px, calc(100vw - 32px));
  padding: 18px 20px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.35);
}
.warn::backdrop {
  background: rgba(0, 0, 0, 0.45);
}
.warn h2 {
  margin: 0 0 8px;
  font-size: 16px;
}
.warn p {
  margin: 0 0 8px;
  color: var(--muted);
}
.warn label {
  display: flex;
  align-items: center;
  gap: 8px;
  margin: 12px 0 14px;
  cursor: pointer;
}
.warn label input {
  width: auto;
  margin: 0;
}
</style>
