<script setup lang="ts">
// The app's own settings (backend/app/appconfig.py), on the host's home page between Status and Players:
// where the app is reached from outside, which the links it writes are made with, and how long an invite
// link and a login last, and whether a world restarts by itself when its setup is changed. Nothing else here
// is about a game: that is the game's setup.
import { computed, onMounted, ref } from "vue";

type Config = { domain: string; https: boolean; url_prefix: string; game_address: string; invite_days: number; login_days: number; support_link: string; restart_on_setup_change: boolean };

const emit = defineEmits<{ saved: [] }>();
const config = ref<Config | null>(null);
const kept = ref(""); // the settings as they were last saved, to tell whether anything is changed
const problem = ref("");
const busy = ref(false);
const saved = ref(false);

const changed = computed(() => !!config.value && JSON.stringify(config.value) !== kept.value);
// what a link will start with: the address set, or while none is, the one this browser is on
const base = computed(() => {
  const c = config.value;
  if (!c) return "";
  const domain = c.domain.trim();
  const prefix = c.url_prefix.trim().replace(/^\/+|\/+$/g, "");
  return domain ? `${c.https ? "https" : "http"}://${domain}${prefix ? "/" + prefix : ""}` : location.origin;
});

function take(answer: any) {
  const { base_url: _, ...settings } = answer;
  config.value = settings;
  kept.value = JSON.stringify(settings);
}

async function load() {
  try {
    const response = await fetch("/api/config");
    if (response.ok) take(await response.json());
    else problem.value = "The app's settings could not be read.";
  } catch {
    problem.value = "The app is not answering. Try again.";
  }
}

async function save() {
  if (busy.value || !config.value) return;
  busy.value = true;
  problem.value = "";
  saved.value = false;
  try {
    const response = await fetch("/api/config", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify(config.value) });
    const answer = await response.json().catch(() => null);
    if (response.ok) {
      take(answer);
      saved.value = true;
      emit("saved");
    } else {
      const first = Array.isArray(answer?.detail) ? answer.detail[0] : null;
      const names: Record<string, string> = { domain: "Domain", url_prefix: "URL prefix", game_address: "Game address", invite_days: "Invite links last", login_days: "Logins last", support_link: "Help link" };
      problem.value = first ? `${names[first.loc?.at(-1)] ?? "A setting"}: ${String(first.msg).replace(/^Value error, /, "")}.` : "It was not saved. Try again.";
    }
  } catch {
    problem.value = "The app is not answering. Try again.";
  }
  busy.value = false;
}

onMounted(load);
</script>

<template>
  <section class="card">
    <div class="card-head row-between">
      <h2>App config</h2>
      <div class="btns">
        <span v-if="problem" class="err" role="alert">{{ problem }}</span>
        <span v-else-if="saved && !changed" class="ok">Saved</span>
        <button type="button" class="primary" :disabled="busy || !changed" @click="save">Save</button>
      </div>
    </div>
    <form v-if="config" class="settings" @submit.prevent="save">
      <label>
        <span>Domain</span>
        <input v-model="config.domain" maxlength="260" placeholder="hive.example.com" spellcheck="false" autocomplete="off" />
        <small>Where people outside reach this app: a name or number, with a port if it needs one. No http:// and no path.</small>
      </label>
      <label>
        <span>URL prefix</span>
        <input v-model="config.url_prefix" maxlength="100" placeholder="none" spellcheck="false" autocomplete="off" />
        <small>The path the app sits under there, as in /hivecraft, when a proxy serves it from one. Empty for none.</small>
      </label>
      <label class="tick">
        <span>Https</span>
        <span class="box"><input v-model="config.https" type="checkbox" /> The address is reached over https</span>
        <small>Off for an address with no certificate: links are then written with http.</small>
      </label>
      <label>
        <span>Game address</span>
        <input v-model="config.game_address" maxlength="260" placeholder="the same as the domain" spellcheck="false" autocomplete="off" />
        <small>What players type into Minecraft to join, where it is not the domain above. No port: that is the setup's.</small>
      </label>
      <label>
        <span>Invite links last (days)</span>
        <input v-model.number="config.invite_days" type="number" min="0" max="90" step="1" required />
        <small>How long a player has to use their invite link. 0 for links that never run out.</small>
      </label>
      <label>
        <span>Logins last (days)</span>
        <input v-model.number="config.login_days" type="number" min="1" max="365" step="1" required />
        <small>How long a browser stays logged in before the name and password are asked for again.</small>
      </label>
      <label class="tick">
        <span>Restart on setup change</span>
        <span class="box"><input v-model="config.restart_on_setup_change" type="checkbox" /> A world restarts itself to take a changed setup</span>
        <small>On: the game warns in chat, then restarts half a minute later, and players join again. Off: it is held until you restart it.</small>
      </label>
      <label>
        <span>Help link</span>
        <input v-model="config.support_link" maxlength="300" placeholder="https://discord.gg/…" spellcheck="false" autocomplete="off" />
        <small>Where players ask you for help, such as a Discord invite. Shown on the login and invite pages.</small>
      </label>
    </form>
    <p v-else-if="!problem" class="muted">Loading…</p>
    <p class="hint">
      Links are written as <code>{{ base }}/…</code
      ><template v-if="config && !config.domain.trim()">, the address this browser is on: set a domain if players reach the app at another.</template>
      <template v-else>.</template>
    </p>
  </section>
</template>

<style scoped>
/* the settings fill the card's width, as many to a line as fit: each is its name, its box, and a line on
   what it is for */
.settings {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(280px, 1fr));
  gap: 14px 24px;
  margin-bottom: 12px;
}
label {
  display: grid;
  grid-template-rows: auto 34px auto;
  gap: 5px;
  align-content: start;
  min-width: 0;
}
label > span:first-child {
  font-size: 12px;
  color: var(--muted);
}
label input:not([type="checkbox"]) {
  width: 100%;
  height: 34px;
  font-size: 14px;
}
label input[type="number"] {
  width: 110px;
}
.box {
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
}
.box input {
  margin: 0;
  accent-color: var(--accent);
}
small {
  font-size: 12px;
  color: var(--muted);
}
.hint code {
  font-size: 12px;
}
</style>
