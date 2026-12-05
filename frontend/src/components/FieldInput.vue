<script setup lang="ts">
// The control one setting of the Set up game page is changed with, by its kind: a tick box, a number, a
// list to choose from, a row of tick boxes (picks), or text (a list of ids is typed as text, separated by
// commas). A "many" (ways to win) is laid out by the page itself. `disabled` greys it out: a setting that is
// fixed once its world is created.
const props = defineProps<{ field: { id: string; kind: string; low: number | null; high: number | null; step: number | null; options: Record<string, string> }; modelValue: unknown; title?: string; disabled?: boolean }>();
const emit = defineEmits<{ "update:modelValue": [value: unknown] }>();

/** Ticks or unticks one of a setting's picks: the list stays in the options' own order. */
function pick(option: string, on: boolean) {
  const had = props.modelValue as string[];
  emit("update:modelValue", Object.keys(props.field.options).filter((each) => (each === option ? on : had.includes(each))));
}

function number(event: Event) {
  const box = event.target as HTMLInputElement;
  emit("update:modelValue", Number.isNaN(box.valueAsNumber) ? box.value : box.valueAsNumber);
}
</script>

<template>
  <input v-if="field.kind === 'flag'" :disabled="disabled" :id="'f-' + field.id" type="checkbox" :checked="!!modelValue" :title="title" @change="emit('update:modelValue', ($event.target as HTMLInputElement).checked)" />
  <input
    v-else-if="field.kind === 'number'"
    :id="'f-' + field.id"
    type="number"
    :disabled="disabled"
    :value="modelValue"
    :min="field.low!"
    :max="field.high!"
    :step="field.step!"
    :title="title"
    required
    @input="number"
  />
  <select v-else-if="field.kind === 'choice'" :disabled="disabled" :id="'f-' + field.id" :value="modelValue" :title="title" @change="emit('update:modelValue', ($event.target as HTMLSelectElement).value)">
    <option v-for="(words, option) in field.options" :key="option" :value="option">{{ words }}</option>
  </select>
  <span v-else-if="field.kind === 'picks'" class="picks">
    <label v-for="(words, option) in field.options" :key="option">
      <input type="checkbox" :disabled="disabled" :checked="(modelValue as string[]).includes(String(option))" @change="pick(String(option), ($event.target as HTMLInputElement).checked)" />
      {{ words }}
    </label>
  </span>
  <input
    v-else
    :id="'f-' + field.id"
    class="text"
    :disabled="disabled"
    :value="modelValue"
    :maxlength="field.kind === 'list' ? 4000 : 100"
    :placeholder="field.kind === 'list' ? 'none' : undefined"
    :title="title"
    @input="emit('update:modelValue', ($event.target as HTMLInputElement).value)"
  />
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
.picks {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 16px;
}
.picks label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
}
</style>
