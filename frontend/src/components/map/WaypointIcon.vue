<script setup lang="ts">
// A waypoint's badge: its icon on its colour. Its shape says whom it is for: a circle is the player's own,
// a square the team's, a diamond everyone's. Drawn the same on the map, in the lists and in the Preview.
import { computed } from "vue";
import { ICONS, ink, type Scope } from "./shared";

const props = withDefaults(defineProps<{ icon: string; hex: string; shape?: Scope; size?: number }>(), { shape: "personal", size: 20 });
const path = computed(() => (ICONS[props.icon] ?? ICONS.pin).path);
</script>

<template>
  <svg class="pip" :width="size" :height="size" viewBox="0 0 24 24" aria-hidden="true">
    <rect v-if="shape === 'team'" x="2.5" y="2.5" width="19" height="19" rx="4" :fill="hex" />
    <rect v-else-if="shape === 'global'" x="4" y="4" width="16" height="16" rx="2.5" :fill="hex" transform="rotate(45 12 12)" />
    <circle v-else cx="12" cy="12" r="10" :fill="hex" />
    <path :d="path" :fill="ink(hex)" fill-rule="evenodd" :transform="shape === 'global' ? 'translate(6.4 6.4) scale(0.7)' : 'translate(4 4)'" />
  </svg>
</template>

<style scoped>
.pip {
  flex: 0 0 auto;
  display: block;
  overflow: visible;
}
.pip rect,
.pip circle {
  stroke: #fff;
  stroke-width: 1.5;
  filter: drop-shadow(0 0 1px rgba(0, 0, 0, 0.7));
}
</style>
