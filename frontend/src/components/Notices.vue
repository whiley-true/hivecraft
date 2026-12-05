<script setup lang="ts">
// The small window at the foot of the app, on the right: what waits for the player to decide
// (GET /api/game/notices, asked every ten seconds). A declaration of their team's to vote on: for it,
// against it, or later. For a team's leader, an alliance another team has offered: accept it, refuse it,
// or later. "Later" puts a notice away in this tab for ten minutes; it comes back while it still waits.
// An alliance is an order to the game (teams.py): the notice goes once the game has carried it out.
import { computed, onMounted, onUnmounted, ref } from "vue";

type Notice = { id: string; kind: "vote" | "alliance"; title: string; text: string; declaration: number | null; team: number | null; other: number | null };

const LATER = 10 * 60 * 1000;
const KEPT = "hc.notices.later";

const notices = ref<Notice[]>([]);
const later = ref<Record<string, number>>({}); // when each put-away notice comes back
const asked = ref<Record<string, string>>({}); // what was just asked about a notice, until it goes
const busy = ref(false);
const problem = ref("");
const nowAt = ref(Date.now());

const shown = computed(() => notices.value.filter((notice) => (later.value[notice.id] ?? 0) <= nowAt.value));

function postpone(notice: Notice) {
  later.value = { ...later.value, [notice.id]: Date.now() + LATER };
  try {
    sessionStorage.setItem(KEPT, JSON.stringify(later.value));
  } catch {
    /* kept for this page alone */
  }
}

async function load() {
  nowAt.value = Date.now();
  try {
    const response = await fetch("/api/game/notices");
    if (!response.ok) return;
    notices.value = (await response.json()).notices;
    const waiting = new Set(notices.value.map((notice) => notice.id));
    asked.value = Object.fromEntries(Object.entries(asked.value).filter(([id]) => waiting.has(id)));
  } catch {
    /* asked again soon */
  }
}

async function act(notice: Notice, path: string, method: string, body: object | undefined, said: string) {
  if (busy.value) return;
  busy.value = true;
  problem.value = "";
  try {
    const response = await fetch(path, { method, headers: body ? { "Content-Type": "application/json" } : undefined, body: body && JSON.stringify(body) });
    if (response.ok) asked.value = { ...asked.value, [notice.id]: said };
    else {
      const detail = (await response.json().catch(() => null))?.detail;
      problem.value = typeof detail === "string" ? detail : "That could not be done.";
    }
  } catch {
    problem.value = "The app is not answering. Try again.";
  }
  busy.value = false;
  await load();
}
const vote = (notice: Notice, yes: boolean) => act(notice, `/api/game/declarations/${notice.declaration}/vote`, "POST", { yes }, "");
const accept = (notice: Notice) => act(notice, `/api/game/teams/${notice.team}/alliance/offers`, "POST", { team: notice.other }, "Accepted: waiting for the game…");
const refuse = (notice: Notice) => act(notice, `/api/game/teams/${notice.team}/alliance/offers/from/${notice.other}`, "DELETE", undefined, "Refused: waiting for the game…");

let timer = 0;
onMounted(() => {
  try {
    later.value = JSON.parse(sessionStorage.getItem(KEPT) ?? "{}");
  } catch {
    later.value = {};
  }
  load();
  timer = window.setInterval(load, 10000);
});
onUnmounted(() => window.clearInterval(timer));
</script>

<template>
  <aside v-if="shown.length" class="notices" aria-label="Waiting for you" aria-live="polite">
    <p v-if="problem" class="err" role="alert">{{ problem }}</p>
    <section v-for="notice in shown" :key="notice.id" class="notice">
      <h2>{{ notice.title }}</h2>
      <p>{{ notice.text }}</p>
      <p v-if="asked[notice.id]" class="muted">{{ asked[notice.id] }}</p>
      <div v-else class="btns">
        <template v-if="notice.kind === 'vote'">
          <button type="button" class="primary" :disabled="busy" @click="vote(notice, true)">Vote for</button>
          <button type="button" class="secondary" :disabled="busy" @click="vote(notice, false)">Vote against</button>
        </template>
        <template v-else>
          <button type="button" class="primary" :disabled="busy" @click="accept(notice)">Accept</button>
          <button type="button" class="secondary" :disabled="busy" @click="refuse(notice)">Refuse</button>
        </template>
        <button type="button" class="secondary later" :disabled="busy" title="Put this away for ten minutes" @click="postpone(notice)">Later</button>
      </div>
    </section>
  </aside>
</template>

<style scoped>
.notices {
  position: fixed;
  right: 20px;
  bottom: 20px;
  z-index: 40;
  width: min(340px, calc(100vw - 40px));
  max-height: calc(100vh - 40px);
  overflow-y: auto;
  display: grid;
  gap: 10px;
}
.notice {
  padding: 12px 14px;
  border: 1px solid var(--accent-line);
  border-left: 3px solid var(--accent);
  border-radius: 10px;
  background: var(--panel);
  box-shadow: 0 8px 28px rgba(0, 0, 0, 0.22);
}
.notice h2 {
  margin: 0 0 4px;
  font-size: 13px;
  font-weight: 700;
}
.notice p {
  margin: 0 0 10px;
  font-size: 13px;
  overflow-wrap: anywhere;
}
.notice p.muted {
  margin: 0;
}
.notice .btns button {
  padding: 4px 10px;
  font-size: 12px;
}
.later {
  margin-left: auto;
}
.notices > .err {
  margin: 0;
  padding: 8px 12px;
  border: 1px solid var(--danger-line);
  border-radius: 8px;
  background: var(--panel);
  font-size: 13px;
}
</style>
