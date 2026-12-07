<script setup lang="ts">
// A waypoint's pencil opens this: it is renamed, given another colour, icon or category, made the
// player's own, the team's or everyone's (by its maker), or deleted. What the player may not do with it
// is not offered (backend/app/waypoints.py says who may what). Making it everyone's is asked about first.
import { ref, watch } from "vue";
import GlobalWarning from "./GlobalWarning.vue";
import { send, type Category, type Fields, type Waypoint } from "./shared";
import WaypointFields from "./WaypointFields.vue";

const props = defineProps<{ mark: Waypoint | null; categories: Category[]; team: string | null }>();
const emit = defineEmits<{ close: []; saved: [mark: Waypoint]; deleted: [id: number] }>();

const dialog = ref<HTMLDialogElement | null>(null);
const warning = ref<InstanceType<typeof GlobalWarning> | null>(null);
const fields = ref<Fields>({ name: "", scope: "personal", colour: "red", icon: "pin", category: null });
const busy = ref(false);
const said = ref("");
const deleting = ref(false); // Delete was pressed: asked once more

watch(
  () => props.mark,
  (mark) => {
    if (!mark) {
      if (dialog.value?.open) dialog.value.close();
      return;
    }
    fields.value = { name: mark.name, scope: mark.scope, colour: mark.colour, icon: mark.icon, category: mark.category };
    said.value = "";
    deleting.value = busy.value = false;
    if (!dialog.value?.open) dialog.value?.showModal();
  },
);

async function save() {
  const mark = props.mark;
  if (!mark || busy.value) return;
  if (fields.value.scope === "global" && mark.scope !== "global" && !(await warning.value?.ask())) return;
  busy.value = true;
  said.value = "";
  const change: Partial<Fields> = { name: fields.value.name, colour: fields.value.colour, icon: fields.value.icon, category: fields.value.category };
  if (fields.value.scope !== mark.scope) change.scope = fields.value.scope;
  const sent = await send<Waypoint>("PATCH", `/api/game/waypoints/${mark.id}`, change);
  busy.value = false;
  if (sent.ok) emit("saved", sent.answer);
  else said.value = sent.why;
}
async function remove() {
  const mark = props.mark;
  if (!mark || busy.value) return;
  busy.value = true;
  said.value = "";
  const sent = await send("DELETE", `/api/game/waypoints/${mark.id}`);
  busy.value = false;
  if (sent.ok || sent.status === 404) emit("deleted", mark.id);
  else said.value = sent.why;
}
</script>

<template>
  <dialog ref="dialog" class="editor" aria-labelledby="editor-title" @close="emit('close')">
    <form v-if="mark" @submit.prevent="save">
      <h2 id="editor-title">{{ mark.may_edit ? "Edit waypoint" : mark.name }}</h2>
      <WaypointFields v-if="mark.may_edit" v-model="fields" :categories="categories" :team="team" :may-move="mark.may_move" />
      <p v-else class="note">Set by {{ mark.made_by }}. Only they change it.</p>
      <p v-if="mark.may_edit && !mark.may_move" class="note">Set by {{ mark.made_by }}: only they change whom it is for.</p>
      <p v-if="said" class="err" role="alert">{{ said }}</p>
      <div v-if="deleting" class="btns sure">
        <span>Delete it{{ mark.scope === "team" ? " for the whole team" : mark.scope === "global" ? " for everyone" : "" }}?</span>
        <button type="button" class="secondary danger" :disabled="busy" @click="remove">Delete</button>
        <button type="button" class="secondary" :disabled="busy" @click="deleting = false">Keep</button>
      </div>
      <div v-else class="btns">
        <button v-if="mark.may_edit" type="submit" class="primary" :disabled="busy">Save</button>
        <button type="button" class="secondary" @click="dialog?.close()">{{ mark.may_edit ? "Cancel" : "Close" }}</button>
        <button v-if="mark.may_delete" type="button" class="secondary danger push" :disabled="busy" @click="deleting = true">Delete</button>
      </div>
    </form>
    <GlobalWarning ref="warning" />
  </dialog>
</template>

<style scoped>
.editor {
  width: min(380px, calc(100vw - 32px));
  padding: 18px 20px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.35);
}
.editor::backdrop {
  background: rgba(0, 0, 0, 0.45);
}
.editor form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.editor h2 {
  margin: 0;
  font-size: 16px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.note,
.err {
  margin: 0;
  font-size: 12px;
}
.note {
  color: var(--muted);
}
.btns {
  flex-wrap: nowrap;
}
.btns .push {
  margin-left: auto;
}
.sure span {
  flex: 1 1 auto;
  font-size: 13px;
}
.danger:hover {
  border-color: var(--danger);
  color: var(--danger);
}
</style>
