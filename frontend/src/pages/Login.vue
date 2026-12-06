<script setup lang="ts">
// The first page: one box with two tabs. A player gives their Minecraft name and their password: the host
// adds players and sends each an invite link, where they chose it (Invite.vue). They may tick that they
// mean to watch the game as a spectator, which the host sees among the players. The host gives theirs and a password; while the app has no host, the Host tab makes the host's login instead, offering the names
// found in Prism Launcher on the host's machine (backend/app/auth.py).
//
// The HiveCraft menu (cli.py), having just made the host's login, opens this page as
// /login#host=<name>&ticket=<ticket>: the Host tab is then open and filled in, and Log in as host uses the
// ticket, which stands in for the password the host typed in the menu (good once, for five minutes).
import { computed, ref, watch } from "vue";
import { useRouter } from "vue-router";
import { auth, loadAuth, logIn, supportLink, loginTab as tab } from "../auth";

const OTHER = "\0other"; // "another name" in the list of names found: no Minecraft name can be this

const router = useRouter();
const player = ref("");
const playerPassword = ref("");
const spectator = ref(false);
const host = ref("");
const picked = ref(OTHER);
const password = ref("");
const again = ref("");
const problem = ref("");
const busy = ref(false);

// what the menu sent, taken out of the address at once so it is not kept in the browser's history
const ticket = ref("");
const sent = new URLSearchParams(location.hash.slice(1));
if (/^[A-Za-z0-9_]{1,16}$/.test(sent.get("host") ?? "")) {
  tab.value = "host";
  host.value = sent.get("host")!;
  ticket.value = sent.get("ticket") ?? "";
  history.replaceState(history.state, "", location.pathname);
}

const making = computed(() => !auth.hostExists);
const choosing = computed(() => making.value && auth.hostNames.length > 1);
const hostName = computed(() => (choosing.value && picked.value !== OTHER ? picked.value : host.value.trim()));

// the name found is filled in; with several, the one Prism has in use is chosen and the rest are offered
watch(
  () => auth.hostNames,
  (names) => {
    if (!names.length) return;
    picked.value = names[0];
    if (names.length === 1 && !host.value) host.value = names[0];
  },
  { immediate: true },
);
watch(tab, () => (problem.value = ""));

async function submit() {
  if (busy.value) return;
  problem.value = "";
  if (tab.value === "host" && making.value && password.value !== again.value) {
    problem.value = "The two passwords are not the same.";
    return;
  }
  busy.value = true;
  if (tab.value === "player") problem.value = await logIn("player", { username: player.value.trim(), password: playerPassword.value, spectator: spectator.value });
  else if (ticket.value && !making.value) {
    problem.value = await logIn("host/ticket/login", { ticket: ticket.value });
    ticket.value = ""; // used up, whatever the answer: what is left is typing the password
  } else problem.value = await logIn(making.value ? "host/setup" : "host", { username: hostName.value, password: password.value });
  busy.value = false;
  if (!problem.value) {
    password.value = again.value = playerPassword.value = "";
    router.push(auth.me?.role === "player" ? "/game" : "/"); // a player lands on Score, the host on Home
  }
}
</script>

<template>
  <main class="login">
    <h1 class="name"><span>HIVE</span>CRAFT</h1>
    <section class="card box">
      <div class="tabs" role="tablist" aria-label="Who is logging in">
        <button type="button" role="tab" :aria-selected="tab === 'player'" :class="{ active: tab === 'player' }" @click="tab = 'player'">Player</button>
        <button type="button" role="tab" :aria-selected="tab === 'host'" :class="{ active: tab === 'host' }" @click="tab = 'host'">Host</button>
      </div>

      <div v-if="auth.failed" class="down">
        <p class="err">The app is not answering.</p>
        <button type="button" class="secondary" @click="loadAuth">Try again</button>
      </div>

      <form v-else-if="tab === 'player'" @submit.prevent="submit">
        <p class="muted">Log in with your Minecraft name and the password you chose from your host's invite link.</p>
        <label>Minecraft name <input v-model="player" required maxlength="16" pattern="[A-Za-z0-9_]{1,16}" title="Letters, numbers and _, 16 at most" autocomplete="username" autofocus /></label>
        <label>Password <input v-model="playerPassword" type="password" required maxlength="200" autocomplete="current-password" /></label>
        <label class="tick" title="Your host sees this among the players. You can change it the next time you log in.">
          <input v-model="spectator" type="checkbox" /> I will be joining the game as a spectator
        </label>
        <p v-if="problem" class="err" role="alert">{{ problem }}</p>
        <button type="submit" class="primary" :disabled="busy">Log in</button>
        <p class="hint">No password yet, or forgotten it? Ask your host for an invite link.</p>
      </form>

      <form v-else @submit.prevent="submit">
        <p v-if="making" class="muted">
          This app has no host yet. Choose the name you play as and a password: they are the host's login from now on.
        </p>
        <p v-else class="muted">Log in as the host of this app.</p>

        <label v-if="choosing"
          >Minecraft name
          <select v-model="picked">
            <option v-for="name in auth.hostNames" :key="name" :value="name">{{ name }}</option>
            <option :value="OTHER">Another name…</option>
          </select>
          <span class="hint">Found in Prism Launcher on this machine.</span>
        </label>
        <label v-if="!choosing || picked === OTHER"
          >{{ choosing ? "The name" : making ? "Minecraft name" : "Host name" }}
          <input v-model="host" required maxlength="16" pattern="[A-Za-z0-9_]{1,16}" :title="making ? 'Letters, numbers and _, 16 at most' : 'Your Minecraft name, or the login name you chose for the host login'" autocomplete="username" :readonly="!!ticket && !making" />
          <span v-if="making && auth.hostNames.length === 1 && host === auth.hostNames[0]" class="hint">Found in Prism Launcher on this machine.</span>
        </label>
        <label v-if="ticket && !making"
          >Password
          <input type="password" value="filled in by the menu" readonly aria-label="Password, filled in by the HiveCraft menu" />
          <span class="hint">Filled in by the HiveCraft menu. <a href="#" @click.prevent="ticket = ''">Type it instead</a></span>
        </label>
        <label v-else
          >Password
          <input v-model="password" type="password" required :minlength="making ? 8 : undefined" maxlength="200" :autocomplete="making ? 'new-password' : 'current-password'" />
          <span v-if="making" class="hint">8 letters at least. It is kept in this app, as a hash.</span>
        </label>
        <label v-if="making">Password again <input v-model="again" type="password" required maxlength="200" autocomplete="new-password" /></label>
        <p v-if="problem" class="err" role="alert">{{ problem }}</p>
        <button type="submit" class="primary" :disabled="busy">{{ making ? "Make the host's login" : "Log in as host" }}</button>
      </form>
    </section>
    <a v-if="supportLink" class="help" :href="supportLink" target="_blank" rel="noopener noreferrer">Need help? Ask your host</a>
  </main>
</template>

<style scoped>
.login {
  min-height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 18px;
  padding: 20px;
}
.name {
  margin: 0;
  font-size: 26px;
  letter-spacing: 0.08em;
}
.name span {
  color: var(--accent);
}
.box {
  width: 100%;
  max-width: 380px;
  padding: 0;
  overflow: hidden;
}
/* the two tabs fill the top of the box; the open one is joined to the form under it */
.tabs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  background: var(--panel-2);
}
.tabs button {
  font: inherit;
  font-weight: 600;
  padding: 11px 0;
  color: var(--muted);
  background: transparent;
  border: 0;
  border-bottom: 1px solid var(--border);
  border-top: 3px solid transparent;
  cursor: pointer;
}
.tabs button:hover {
  color: var(--text);
}
.tabs button.active {
  color: var(--text);
  background: var(--panel);
  border-top-color: var(--accent);
  border-bottom-color: transparent;
}
.tabs button:first-child.active {
  border-right: 1px solid var(--border);
}
.tabs button:last-child.active {
  border-left: 1px solid var(--border);
}
form,
.down {
  display: grid;
  gap: 14px;
  padding: 18px 20px 20px;
}
form p {
  margin: 0;
}
label {
  display: grid;
  gap: 5px;
  font-size: 12px;
  color: var(--muted);
}
label input,
label select {
  width: 100%;
  font-size: 14px;
}
label.tick {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--text);
  cursor: pointer;
}
label.tick input {
  width: auto;
  margin: 0;
  accent-color: var(--accent);
}
.help {
  font-size: 13px;
  color: var(--muted);
}
button.primary {
  padding: 9px;
}
</style>
