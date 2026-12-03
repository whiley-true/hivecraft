<script setup lang="ts">
// The control one setting of the Set up game page is changed with, by its kind: a tick box, a number, a
// list to choose from, or text. A "many" (ways to win) is laid out by the page itself.
defineProps<{ field: { id: string; kind: string; low: number | null; high: number | null; step: number | null; options: Record<string, string> }; modelValue: unknown; title?: string }>();
const emit = defineEmits<{ "update:modelValue": [value: unknown] }>();

function number(event: Event) {
  const box = event.target as HTMLInputElement;
  emit("update:modelValue", Number.isNaN(box.valueAsNumber) ? box.value : box.valueAsNumber);
}
</script>

<template>
  <input v-if="field.kind === 'flag'" :id="'f-' + field.id" type="checkbox" :checked="!!modelValue" :title="title" @change="emit('update:modelValue', ($event.target as HTMLInputElement).checked)" />
  <input
    v-else-if="field.kind === 'number'"
    :id="'f-' + field.id"
    type="number"
    :value="modelValue"
    :min="field.low!"
    :max="field.high!"
    :step="field.step!"
    :title="title"
    required
    @input="number"
  />
  <select v-else-if="field.kind === 'choice'" :id="'f-' + field.id" :value="modelValue" :title="title" @change="emit('update:modelValue', ($event.target as HTMLSelectElement).value)">
    <option v-for="(words, option) in field.options" :key="option" :value="option">{{ words }}</option>
  </select>
  <input v-else :id="'f-' + field.id" class="text" :value="modelValue" maxlength="100" :title="title" @input="emit('update:modelValue', ($event.target as HTMLInputElement).value)" />
</template>

<style scoped>
input[type="number"] {
  width: 110px;
}
input.text {
  width: 100%;
}
select {
  max-width: 100%;
}
</style>
