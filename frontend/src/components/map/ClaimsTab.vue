<script setup lang="ts">
// The Claims tab of the Map page: how many chunks the team has claimed and keeps loaded, and, for its
// leader (and the host), the changing of them. Pan / Select says what the mouse does on the map while the
// tab is open: Pan moves the map, as everywhere; Select picks chunks (a click picks or drops one, a drag
// picks the block of them it crosses, a shift-click the block from the last one picked), and what is
// picked is then claimed, given up, kept loaded or no longer. The page (Maps.vue) does the picking and the
// asking: this shows it.
import type { Claims } from "./shared";

defineProps<{
  claims: Claims;
  teamColour: string;
  selecting: boolean;
  always: boolean; // the claims are drawn while another tab is open too
  picked: number; // chunks picked
  can: { claim: number; unclaim: number; load: number; unload: number }; // how many of them each button takes
  working: boolean; // an order is with the game
  said: { ok: boolean; text: string } | null; // how the last change went
}>();
const emit = defineEmits<{ "update:selecting": [on: boolean]; "update:always": [on: boolean]; change: [action: "claim" | "unclaim" | "load" | "unload"]; clear: [] }>();
</script>

<template>
  <div class="tab">
    <div class="top">
      <h3>Claims</h3>
      <div v-if="claims.known && claims.may_manage" class="mode" role="group" aria-label="What the mouse does on the map">
        <button type="button" :class="{ on: !selecting }" :aria-pressed="!selecting" title="Dragging moves the map" @click="emit('update:selecting', false)">Pan</button>
        <button type="button" :class="{ on: selecting }" :aria-pressed="selecting" title="Clicking and dragging pick chunks. Shift-click picks the block from the last one picked." @click="emit('update:selecting', true)">Select</button>
      </div>
    </div>
    <template v-if="claims.known">
      <dl>
        <div>
          <dt><i class="key" :style="{ '--team': teamColour }" />Claimed</dt>
          <dd>{{ claims.claimed }}<template v-if="claims.claim_limit"> of {{ claims.claim_limit }}</template></dd>
        </div>
        <div>
          <dt><i class="key loaded" :style="{ '--team': teamColour }" />Kept loaded</dt>
          <dd>{{ claims.loaded }}<template v-if="claims.load_limit"> of {{ claims.load_limit }}</template></dd>
        </div>
      </dl>
      <label class="check"><input type="checkbox" :checked="always" @change="emit('update:always', ($event.target as HTMLInputElement).checked)" /> Show claims on the other tabs too</label>
      <template v-if="claims.may_manage">
        <p class="line">{{ picked ? `${picked} ${picked === 1 ? "chunk" : "chunks"} picked` : selecting ? "Click or drag on the map to pick chunks" : "Switch to Select to pick chunks" }}</p>
        <div class="acts">
          <button type="button" class="primary" :disabled="working || !can.claim" @click="emit('change', 'claim')">Claim{{ can.claim ? ` ${can.claim}` : "" }}</button>
          <button type="button" class="secondary danger" :disabled="working || !can.unclaim" @click="emit('change', 'unclaim')">Give up{{ can.unclaim ? ` ${can.unclaim}` : "" }}</button>
          <button type="button" class="secondary" :disabled="working || !can.load" title="A claimed chunk kept loaded runs while none of the team is near" @click="emit('change', 'load')">Keep loaded{{ can.load ? ` ${can.load}` : "" }}</button>
          <button type="button" class="secondary" :disabled="working || !can.unload" @click="emit('change', 'unload')">Stop loading{{ can.unload ? ` ${can.unload}` : "" }}</button>
          <button type="button" class="secondary all" :disabled="working || !picked" @click="emit('clear')">Clear what is picked</button>
        </div>
        <p v-if="working" class="muted line" role="status">Waiting for the game…</p>
        <p v-else-if="said" class="line" :class="said.ok ? 'muted' : 'err'" role="status">{{ said.text }}</p>
      </template>
      <p v-else class="muted line">Only the team's leader claims chunks and has them kept loaded.</p>
    </template>
    <p v-else class="muted line">The game has not said what the team has claimed yet. It does while it is running.</p>
  </div>
</template>

<style scoped>
.tab {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  min-height: 26px;
}
h3 {
  margin: 0;
  font-size: 11px;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.08em;
  color: var(--muted);
}
/* Pan / Select: two halves of one switch */
.mode {
  display: inline-flex;
  border: 1px solid var(--border);
  border-radius: 6px;
  overflow: hidden;
}
.mode button {
  padding: 3px 10px;
  border: 0;
  background: none;
  font: inherit;
  font-size: 12px;
  color: var(--muted);
  cursor: pointer;
}
.mode button + button {
  border-left: 1px solid var(--border);
}
.mode button.on {
  background: var(--accent);
  color: var(--on-accent);
  font-weight: 600;
}
dl {
  margin: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  font-size: 12px;
}
dl div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
dt {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--muted);
}
dd {
  margin: 0;
  font-variant-numeric: tabular-nums;
}
.key {
  position: relative;
  flex: 0 0 auto;
  width: 14px;
  height: 14px;
  border: 1.5px solid var(--team);
  background: color-mix(in srgb, var(--team) 32%, transparent);
}
.key.loaded {
  background: color-mix(in srgb, var(--team) 52%, transparent);
}
.key.loaded::after {
  content: "";
  position: absolute;
  inset: 3px;
  background: #fff;
  outline: 1px solid rgba(0, 0, 0, 0.7);
}
.check {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  cursor: pointer;
}
.check input {
  width: auto;
  margin: 0;
}
.acts {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
}
.acts button {
  width: 100%;
  white-space: nowrap;
}
.acts .all {
  grid-column: 1 / -1;
}
.line {
  margin: 0;
  font-size: 12px;
}
.danger:hover {
  border-color: var(--danger);
  color: var(--danger);
}
</style>
