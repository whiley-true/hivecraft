<script setup lang="ts">
// The window the host is always asked in before the active world changes (worlds.ts): making a world that
// was put aside the active one, or starting a new one. It says what happens to the world that is active
// now, and nothing changes until the host says so.
import { ref, watch } from "vue";
import { answerYes, question, worlds } from "../worlds";

const dialog = ref<HTMLDialogElement | null>(null);
const busy = ref(false);
const problem = ref("");

watch(question, (asked) => {
  problem.value = "";
  if (asked && !dialog.value?.open) dialog.value?.showModal();
  if (!asked && dialog.value?.open) dialog.value.close();
});

async function yes() {
  if (busy.value) return;
  busy.value = true;
  problem.value = await answerYes();
  busy.value = false;
}
</script>

<template>
  <dialog ref="dialog" class="switch" aria-labelledby="switch-title" @close="question = null">
    <template v-if="question">
      <h2 id="switch-title">{{ question.to ? `Make "${question.to.name}" the active world?` : "Start a new world?" }}</h2>
      <p v-if="worlds?.active.name">
        <strong>{{ worlds.active.name }}</strong> is put aside<template v-if="worlds.active.running">: it is running now, and its game freezes within a few seconds</template
        ><template v-else-if="worlds.active.paired">: its game stays frozen if it is started</template>. Nothing of it is lost: its setup, its key, its teams, maps and waypoints are kept, and it
        runs again when you make it the active world.
      </p>
      <p v-if="question.to">
        Every page of this app, for you and for the players, shows <strong>{{ question.to.name }}</strong> from then on<template v-if="question.to.paired"
          >, and its game runs again with the pairing key it always had</template
        ><template v-else>. Its world is not created yet: its setup opens where you left it</template>.
      </p>
      <p v-else>The app is left with no world, no key and no setup, ready for you to set a new one up.</p>
      <p v-if="problem" class="err" role="alert">{{ problem }}</p>
      <div class="btns">
        <button type="button" class="primary" :disabled="busy" @click="yes">{{ busy ? "Changing…" : question.to ? "Make it active" : "Put it aside and start new" }}</button>
        <button type="button" class="secondary" :disabled="busy" @click="question = null">Cancel</button>
      </div>
    </template>
  </dialog>
</template>

<style scoped>
.switch {
  width: min(500px, calc(100vw - 32px));
  padding: 18px 20px;
  border: 1px solid var(--border);
  border-radius: 10px;
  background: var(--panel);
  color: var(--text);
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.35);
}
.switch::backdrop {
  background: rgba(0, 0, 0, 0.5);
}
.switch h2 {
  margin: 0 0 8px;
  font-size: 16px;
}
.switch p {
  margin: 0 0 10px;
}
</style>
