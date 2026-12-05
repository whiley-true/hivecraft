<script setup lang="ts">
// A box for a Minecraft name, or for several separated by commas, that offers the names it is given as the
// host types: the players added to the app. Any name can still be typed; the list only saves the typing.
import { computed, nextTick, ref } from "vue";

const props = defineProps<{ modelValue: string; names: string[]; many?: boolean; placeholder?: string; maxlength?: number }>();
const emit = defineEmits<{ "update:modelValue": [value: string] }>();

const box = ref<HTMLInputElement | null>(null);
const focused = ref(false);
const at = ref(0);

/** What is being typed now: the whole box, or the part after the last comma. */
const typing = computed(() => (props.many ? (props.modelValue.split(",").pop() ?? "") : props.modelValue).trim().toLowerCase());
const already = computed(() => (props.many ? props.modelValue.split(",").slice(0, -1).map((name) => name.trim().toLowerCase()) : []));
const matches = computed(() => {
  const found = props.names.filter((name) => name.toLowerCase().includes(typing.value) && !already.value.includes(name.toLowerCase()));
  // nothing to offer once the name typed is the only one that matches
  return found.length === 1 && found[0].toLowerCase() === typing.value ? [] : found.slice(0, 8);
});
const open = computed(() => focused.value && matches.value.length > 0);

async function pick(name: string) {
  const before = props.many ? props.modelValue.split(",").slice(0, -1).map((part) => part.trim()) : [];
  emit("update:modelValue", props.many ? [...before, name].join(", ") + ", " : name);
  await nextTick();
  // the page listens for input to know its draft has changed: a pick is one
  box.value?.dispatchEvent(new Event("input", { bubbles: true }));
  box.value?.focus();
}

function key(event: KeyboardEvent) {
  if (!open.value) return;
  if (event.key === "ArrowDown") at.value = (at.value + 1) % matches.value.length;
  else if (event.key === "ArrowUp") at.value = (at.value + matches.value.length - 1) % matches.value.length;
  else if (event.key === "Enter" || event.key === "Tab") pick(matches.value[Math.min(at.value, matches.value.length - 1)]);
  else if (event.key === "Escape") focused.value = false;
  else return;
  if (event.key !== "Tab") event.preventDefault();
}
</script>

<template>
  <span class="name-input">
    <input
      ref="box"
      :value="modelValue"
      :placeholder="placeholder"
      :maxlength="maxlength"
      autocomplete="off"
      role="combobox"
      :aria-expanded="open"
      @input="emit('update:modelValue', ($event.target as HTMLInputElement).value); at = 0; focused = true"
      @focus="focused = true"
      @blur="focused = false"
      @keydown="key"
    />
    <ul v-if="open" role="listbox">
      <!-- mousedown, not click: the box must not lose its focus (and close the list) before the pick lands -->
      <li v-for="(name, index) in matches" :key="name" role="option" :aria-selected="index === at" :class="{ at: index === at }" @mousedown.prevent="pick(name)">
        {{ name }}
      </li>
    </ul>
  </span>
</template>

<style scoped>
.name-input {
  position: relative;
  display: block;
}
input {
  width: 100%;
}
ul {
  position: absolute;
  z-index: 5;
  top: calc(100% + 2px);
  left: 0;
  right: 0;
  margin: 0;
  padding: 4px;
  list-style: none;
  max-height: 220px;
  overflow-y: auto;
  background: var(--panel);
  border: 1px solid var(--accent);
  border-radius: 6px;
  box-shadow: 0 6px 18px rgba(0, 0, 0, 0.25);
}
li {
  padding: 5px 8px;
  border-radius: 4px;
  font-size: 13px;
  color: var(--text);
  cursor: pointer;
}
li.at,
li:hover {
  background: var(--panel-2);
}
</style>
