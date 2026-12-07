<script setup lang="ts">
// What a waypoint is given, new or changed: its name, whom it is for, its colour, its icon and its
// category. The categories offered are those that fit whom it is for: the player's own for a waypoint of
// their own, the team's for the team's, none for one that is everyone's.
import { computed } from "vue";
import { COLOURS, ICONS, LEVELS, type Category, type Fields, type Scope } from "./shared";
import WaypointIcon from "./WaypointIcon.vue";

const props = defineProps<{ modelValue: Fields; categories: Category[]; team: string | null; mayMove: boolean; nameId?: string }>();
const emit = defineEmits<{ "update:modelValue": [fields: Fields] }>();

const fits = computed(() => props.categories.filter((each) => !each.built_in && each.scope === props.modelValue.scope));
function set(some: Partial<Fields>) {
  const next = { ...props.modelValue, ...some };
  if (some.scope && some.scope !== props.modelValue.scope) next.category = null; // a category is the player's or the team's, as the waypoint is
  emit("update:modelValue", next);
}
</script>

<template>
  <div class="fields">
    <label
      >Name
      <input :id="nameId" :value="modelValue.name" type="text" maxlength="40" required placeholder="Iron mine" @input="set({ name: ($event.target as HTMLInputElement).value })" />
    </label>
    <label
      >For
      <select :value="modelValue.scope" :disabled="!mayMove" @change="set({ scope: ($event.target as HTMLSelectElement).value as Scope })">
        <option value="personal">{{ LEVELS.personal }}</option>
        <option v-if="team || modelValue.scope === 'team'" value="team">{{ team ? `${LEVELS.team}: ${team}` : LEVELS.team }}</option>
        <option value="global">{{ LEVELS.global }}</option>
      </select>
    </label>
    <label v-if="modelValue.scope !== 'global'"
      >Category
      <select :value="modelValue.category ?? ''" @change="set({ category: Number(($event.target as HTMLSelectElement).value) || null })">
        <option value="">None</option>
        <option v-for="each in fits" :key="each.key" :value="each.id ?? ''">{{ each.name }}</option>
      </select>
    </label>
    <div class="pick">
      <span>Colour</span>
      <div class="swatches" role="radiogroup" aria-label="Colour">
        <button v-for="(hex, name) in COLOURS" :key="name" type="button" role="radio" :aria-checked="modelValue.colour === name" :title="name" :style="{ background: hex }" @click="set({ colour: name })" />
      </div>
    </div>
    <div class="pick">
      <span>Icon</span>
      <div class="icons" role="radiogroup" aria-label="Icon">
        <button v-for="(icon, name) in ICONS" :key="name" type="button" role="radio" :aria-checked="modelValue.icon === name" :title="icon.label" :aria-label="icon.label" @click="set({ icon: name })">
          <WaypointIcon :icon="name" :hex="COLOURS[modelValue.colour] ?? COLOURS.red" :shape="modelValue.scope" :size="22" />
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.fields {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
label,
.pick {
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 12px;
  color: var(--muted);
}
input,
select {
  width: 100%;
}
.swatches {
  display: grid;
  grid-template-columns: repeat(8, 1fr);
  gap: 6px;
}
.swatches button {
  height: 22px;
  padding: 0;
  border: 1px solid var(--border);
  border-radius: 4px;
  cursor: pointer;
}
.swatches button[aria-checked="true"] {
  outline: 2px solid var(--text);
  outline-offset: 1px;
}
.icons {
  display: grid;
  grid-template-columns: repeat(8, 1fr);
  gap: 6px;
}
.icons button {
  display: grid;
  place-items: center;
  height: 30px;
  padding: 0;
  border: 1px solid transparent;
  border-radius: 6px;
  background: none;
  cursor: pointer;
}
.icons button:hover {
  border-color: var(--border);
}
.icons button[aria-checked="true"] {
  border-color: var(--accent);
  background: var(--panel);
}
</style>
