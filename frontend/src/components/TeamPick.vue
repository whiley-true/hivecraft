<script setup lang="ts">
// The line under a team page's title: whose team it shows, and for the host the choice of team.
import type { TeamName } from "../myteam";

defineProps<{ teams: TeamName[]; team: TeamName | null; isHost: boolean; loaded: boolean; down: boolean }>();
const picked = defineModel<number | null>();
</script>

<template>
  <p v-if="down && !loaded" class="err" role="alert">The app is not answering.</p>
  <p v-else-if="!loaded">Loading…</p>
  <p v-else-if="isHost && teams.length" class="pick">
    <label for="team-pick">Team</label>
    <select id="team-pick" :value="team?.team" @change="picked = Number(($event.target as HTMLSelectElement).value)">
      <option v-for="one in teams" :key="one.team" :value="one.team">{{ one.name }}</option>
    </select>
  </p>
  <p v-else-if="team">
    <strong>{{ team.name }}</strong>
  </p>
  <p v-else-if="!teams.length">The game has sent no teams yet. They show here once its world is running.</p>
  <p v-else>You are on no team. <RouterLink to="/game">The Game page</RouterLink> shows the teams, and lets you join one where the game allows it.</p>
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
</style>
