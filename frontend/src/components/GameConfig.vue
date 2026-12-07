<script setup lang="ts">
// The game's setup in words (GET /api/game/setup/summary): the teams, and every setting that applies, page
// by page as the host set them. Shown in a window from the Score page's View Game Config, and on the page
// an invite link opens, where the word in the link lets its reader see the game they are invited to. The
// world's seed is never among them.
import { computed, onMounted, ref } from "vue";
import { HEX } from "../myteam";

type Row = { id: string; label: string; value: string; help: string; changeable: boolean };
type Section = { id: string; label: string; rows: Row[] };
type Team = { name: string; was?: string | null; colour: string; hive: boolean; alliance: string | null }; // was: the setup's name, where the team has been renamed
export type Summary = { submitted: boolean; world_name: string | null; submitted_at: string | null; teams: Team[]; sections: Section[] };

const props = defineProps<{ invite?: string; inline?: boolean }>();

const summary = ref<Summary | null>(null);
const failed = ref(false);
const find = ref("");
const window_ = ref<HTMLDialogElement | null>(null);

const sections = computed(() => {
  const wanted = find.value.trim().toLowerCase();
  return (summary.value?.sections ?? [])
    .map((section) => ({ ...section, rows: section.rows.filter((row) => !wanted || `${row.label} ${row.value}`.toLowerCase().includes(wanted)) }))
    .filter((section) => section.rows.length);
});

async function load() {
  failed.value = false;
  try {
    const response = await fetch(props.invite ? `/api/game/setup/summary/invite/${encodeURIComponent(props.invite)}` : "/api/game/setup/summary");
    if (response.ok) summary.value = await response.json();
    else failed.value = true;
  } catch {
    failed.value = true;
  }
}

function open() {
  load();
  window_.value?.showModal();
}
defineExpose({ open, load });
onMounted(() => props.inline && load()); // on a page it is there from the start; a window fetches when it opens
</script>

<template>
  <component :is="inline ? 'section' : 'dialog'" ref="window_" class="config" :class="{ inline, card: inline }" aria-labelledby="config-title">
    <header class="top">
      <div>
        <h2 id="config-title">
          {{ inline ? "The game you are invited to" : "Game config" }}<template v-if="summary?.submitted"> - {{ summary.world_name || "A world with no name" }}</template>
        </h2>
        <p v-if="summary?.submitted" class="muted">Settings marked with a <span class="fixed" aria-label="cross">✕</span> may no longer be changed.</p>
      </div>
      <input v-if="summary?.submitted" v-model="find" type="search" placeholder="Find a setting" aria-label="Find a setting" />
      <button v-if="!inline" type="button" class="secondary" @click="window_?.close()">Close</button>
    </header>
    <p v-if="failed" class="err" role="alert">The game's config could not be fetched.</p>
    <p v-else-if="!summary" class="muted">Loading…</p>
    <p v-else-if="!summary.submitted" class="muted">The host has not set a game up yet.</p>
    <div v-else class="body">
      <!-- one line of headings over every section: as many of them show as there are columns under them -->
      <div class="heads" aria-hidden="true">
        <div v-for="n in 8" :key="n"><span class="fixed">✕</span><span>Setting</span><span>Value</span></div>
      </div>
      <section v-if="!find.trim()" class="group">
        <h3>Teams</h3>
        <ul class="teams">
          <li v-for="team in summary.teams" :key="team.name">
            <span class="swatch" :style="{ background: HEX[team.colour] ?? 'var(--muted)' }" />
            <strong>{{ team.name }}</strong>
            <span v-if="team.was" class="muted" :title="`Renamed in the game: the setup calls it ${team.was}`">({{ team.was }})</span>
            <span class="muted">{{ team.hive ? "may have a hive" : "no hive" }}<template v-if="team.alliance"> · {{ team.alliance }}</template></span>
          </li>
        </ul>
      </section>
      <section v-for="section in sections" :key="section.id" class="group">
        <h3>{{ section.label }}</h3>
        <dl>
          <div v-for="row in section.rows" :key="row.id" :title="row.help">
            <span class="fixed" :title="row.changeable ? 'The host may still change this' : 'This may no longer be changed'"><template v-if="!row.changeable">✕<span class="sr">Fixed: </span></template></span>
            <dt>{{ row.label }}</dt>
            <dd>{{ row.value }}</dd>
          </div>
        </dl>
      </section>
      <p v-if="!sections.length" class="muted">No setting matches "{{ find }}".</p>
    </div>
  </component>
</template>

<style scoped>
dialog.config {
  width: min(1100px, calc(100vw - 48px));
  max-height: calc(100vh - 48px);
  padding: 0;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.35);
}
dialog.config[open] {
  display: flex;
  flex-direction: column;
}
dialog.config::backdrop {
  background: rgba(0, 0, 0, 0.5);
}
.config.inline {
  display: flex;
  flex-direction: column;
  min-height: 0;
  padding: 0;
}
.top {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 16px 20px;
  border-bottom: 1px solid var(--border);
}
.top > div {
  flex: 1;
  min-width: 0;
}
.top h2 {
  margin: 0 0 2px;
  font-size: 16px;
  text-transform: none;
  letter-spacing: 0;
  color: var(--text);
}
.top p {
  margin: 0;
  font-size: 13px;
}
.top input {
  width: 190px;
}
.config > p {
  margin: 0;
  padding: 16px 20px;
}
.body {
  flex: 1;
  min-height: 0;
  overflow: auto;
  padding: 0 20px 18px;
}
/* the columns' headings, once for the whole window: the same columns as the settings under them, and only
   their first line, so there is a heading over each column whatever the window's width */
.heads {
  position: sticky;
  top: 0;
  z-index: 1;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(250px, 1fr));
  grid-template-rows: auto;
  grid-auto-rows: 0;
  align-content: start;
  column-gap: 22px;
  box-sizing: border-box;
  height: 31px;
  line-height: 24px;
  overflow: hidden;
  margin: 0 -20px;
  padding: 6px 20px 0;
  background: var(--panel);
  border-bottom: 1px solid var(--border);
  font-size: 11px;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.08em;
  color: var(--muted);
}
.heads div {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
}
.heads div span:nth-child(2) {
  flex: 1 1 0;
}
/* the cross that marks a setting that may no longer be changed, at the left of its line */
.fixed {
  flex: 0 0 12px;
  width: 12px;
  text-align: center;
  font-size: 11px;
  font-weight: 700;
  color: var(--danger);
}
.top p .fixed {
  display: inline-block;
}
.sr {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
}
.group h3 {
  margin: 16px 0 8px;
  font-size: 11px;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.08em;
  color: var(--muted);
}
dl {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(250px, 1fr));
  gap: 6px 22px;
  margin: 0;
}
dl div {
  display: flex;
  align-items: baseline;
  gap: 8px;
  min-width: 0;
  padding: 5px 0;
  border-bottom: 1px solid var(--border);
}
dt {
  flex: 1 1 0;
  min-width: 0;
  font-size: 13px;
  color: var(--muted);
}
dd {
  flex: 0 0 auto;
  margin: 0;
  max-width: 55%;
  text-align: right;
  font-weight: 600;
  overflow-wrap: anywhere;
}
.teams {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 22px;
  margin: 0;
  padding: 0;
  list-style: none;
}
.teams li {
  display: flex;
  align-items: center;
  gap: 8px;
}
.swatch {
  width: 12px;
  height: 12px;
  border-radius: 3px;
  border: 1px solid var(--border);
}
</style>
