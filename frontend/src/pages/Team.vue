<script setup lang="ts">
// A team's own page: for now what is in its team chest, slot by slot as the chest shows it in the game
// (GET /api/game/teams/{team}/chest, sent by the game with its heartbeat). It only shows: nothing is moved
// from here. A player sees their own team's; the host picks a team.
import { computed, onMounted, onUnmounted, ref, watch } from "vue";
import TeamPick from "../components/TeamPick.vue";
import { HEX, get, useMyTeam } from "../myteam";

type Slot = { slot: number; item: string; name: string; count: number };
type Chest = { rows: number; slots: Slot[] };

const { teams, team, number, picked, isHost, loaded, down, load } = useMyTeam();
const chest = ref<Chest | null>(null);
const asked = ref<number | null>(null); // the team the chest shown is of

// every slot the chest shows, in order, empty ones too
const cells = computed(() => {
  if (!chest.value) return [];
  const held = new Map(chest.value.slots.map((slot) => [slot.slot, slot]));
  return Array.from({ length: chest.value.rows * 9 }, (_, index) => held.get(index) ?? null);
});
const used = computed(() => cells.value.filter(Boolean).length);

async function look() {
  await load();
  const of = number.value;
  const answer = of === null ? null : await get<{ chest: Chest | null }>(`/api/game/teams/${of}/chest`);
  if (of !== number.value) return; // another team was picked meanwhile
  if (answer || of === null) chest.value = answer?.chest ?? null;
  asked.value = of;
}

let timer = 0;
onMounted(() => {
  look();
  timer = window.setInterval(look, 5000); // the game sends its heartbeat as often
});
onUnmounted(() => window.clearInterval(timer));
watch(picked, look);
</script>

<template>
  <main class="page">
    <header class="page-head">
      <h1>Team</h1>
      <TeamPick v-model="picked" :teams="teams" :team="team" :is-host="isHost" :loaded="loaded" :down="down" />
    </header>

    <section v-if="team" class="card chest" :style="{ '--team': HEX[team.colour] ?? 'var(--muted)' }">
      <div class="card-head row-between">
        <h2>Team chest</h2>
        <span v-if="chest" class="muted">{{ used }} of {{ cells.length }} slots used</span>
      </div>
      <p v-if="asked !== team.team" class="muted">Loading…</p>
      <p v-else-if="!chest" class="empty">The game has not said what is in the chest yet. It shows here once its world is running.</p>
      <ol v-else class="slots" :aria-label="`The ${cells.length} slots of the team chest`">
        <li v-for="(cell, index) in cells" :key="index" :class="{ held: cell }" :title="cell ? `${cell.name} × ${cell.count} (${cell.item})` : 'Empty'">
          <template v-if="cell">
            <span class="name">{{ cell.name }}</span>
            <strong>{{ cell.count }}</strong>
          </template>
        </li>
      </ol>
      <p v-if="chest" class="hint">One store for the whole team, whichever of its team chests is opened. It is shown here as the game last sent it, within a few seconds.</p>
    </section>
  </main>
</template>

<style scoped>
.chest {
  border-top: 3px solid var(--team);
}
/* the chest as it is in the game: rows of nine */
.slots {
  list-style: none;
  margin: 0 0 10px;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(9, minmax(0, 1fr));
  gap: 6px;
}
.slots li {
  position: relative;
  min-height: 64px;
  padding: 6px 8px 20px;
  border: 1px solid var(--border);
  border-radius: 6px;
  background: var(--panel-2);
  opacity: 0.55;
}
.slots li.held {
  opacity: 1;
  background: var(--panel);
  border-color: color-mix(in srgb, var(--text) 25%, var(--border));
}
.slots .name {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  line-clamp: 2;
  overflow: hidden;
  font-size: 12px;
  line-height: 1.3;
  overflow-wrap: anywhere;
}
.slots strong {
  position: absolute;
  right: 8px;
  bottom: 4px;
  font-variant-numeric: tabular-nums;
}
@media (max-width: 900px) {
  .slots .name {
    font-size: 10px;
  }
}
</style>
