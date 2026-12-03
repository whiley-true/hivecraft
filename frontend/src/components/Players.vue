<script setup lang="ts">
// The host's list of players: who may log in to the app on its Player tab (backend/app/players.py). A
// player is added by Minecraft name and given a temporary password, shown here for the host to send them
// until they have chosen their own; after that the host can only reset it.
import { onMounted, ref } from "vue";

type Player = { username: string; is_host: boolean; temporary_password: string | null; added_at: string };

const players = ref<Player[] | null>(null);
const problem = ref("");
const adding = ref("");
const busy = ref(false);
const renaming = ref(""); // the player whose name is being changed
const newName = ref("");
const copied = ref("");

/** Asks the API. The answer's JSON, or null with the reason shown. */
async function ask(path: string, method = "GET", body?: object): Promise<any> {
  problem.value = "";
  try {
    const response = await fetch(`/api/players${path}`, {
      method,
      headers: body ? { "Content-Type": "application/json" } : undefined,
      body: body && JSON.stringify(body),
    });
    const answer = await response.json().catch(() => null);
    if (response.ok) return answer;
    problem.value = typeof answer?.detail === "string" ? answer.detail : "That is not a Minecraft name: letters, numbers and _, 16 at most.";
  } catch {
    problem.value = "The app is not answering. Try again.";
  }
  return null;
}

async function load() {
  const answer = await ask("");
  if (answer) players.value = answer;
}

async function add() {
  if (busy.value || !adding.value.trim()) return;
  busy.value = true;
  if (await ask("", "POST", { username: adding.value.trim() })) adding.value = "";
  busy.value = false;
  await load();
}

async function rename(player: Player) {
  const name = newName.value.trim();
  if (name === player.username || (await ask(`/${player.username}`, "PUT", { username: name }))) renaming.value = "";
  await load();
}

async function reset(player: Player) {
  const warning = player.temporary_password
    ? `Make a new temporary password for ${player.username}? The one shown now stops working.`
    : `Reset ${player.username}'s password? The one they chose stops working and they are logged out; you get a new temporary password to send them.`;
  if (!confirm(warning)) return;
  await ask(`/${player.username}/password`, "POST");
  await load();
}

async function remove(player: Player) {
  if (!confirm(`Remove ${player.username}? They can no longer log in to this app.`)) return;
  await ask(`/${player.username}`, "DELETE");
  await load();
}

async function copy(player: Player) {
  try {
    await navigator.clipboard.writeText(player.temporary_password!);
    copied.value = player.username;
    setTimeout(() => (copied.value = ""), 2000);
  } catch {
    // no clipboard on a page that is not https or this machine's own
    problem.value = "It could not be copied from here: select the password and copy it yourself.";
  }
}

onMounted(load);
</script>

<template>
  <section class="card">
    <div class="card-head row-between">
      <h2>Players</h2>
      <form class="btns" @submit.prevent="add">
        <input v-model="adding" maxlength="16" pattern="[A-Za-z0-9_]{1,16}" title="Letters, numbers and _, 16 at most" placeholder="Minecraft name" aria-label="Minecraft name of the player to add" />
        <button type="submit" class="primary" :disabled="busy || !adding.trim()">Add player</button>
      </form>
    </div>
    <p v-if="problem" class="err" role="alert">{{ problem }}</p>
    <div v-if="players" class="table-wrap">
      <table class="list">
        <thead>
          <tr>
            <th>Minecraft name</th>
            <th>Password</th>
            <th>Added</th>
            <th></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="player in players" :key="player.username">
            <td class="name">
              <form v-if="renaming === player.username" class="btns" @submit.prevent="rename(player)">
                <input v-model="newName" maxlength="16" pattern="[A-Za-z0-9_]{1,16}" title="Letters, numbers and _, 16 at most" required :aria-label="`New name for ${player.username}`" />
                <button type="submit" class="secondary">Save</button>
                <button type="button" class="secondary" @click="renaming = ''">Cancel</button>
              </form>
              <template v-else>
                {{ player.username }}
                <span v-if="player.is_host" class="badge warn" title="For playing, on the Player tab. This is not your host login's password.">you, the host</span>
              </template>
            </td>
            <td>
              <template v-if="player.temporary_password">
                <code class="temporary" :title="`Temporary: ${player.is_host ? 'you choose your own' : 'they choose their own'} at first login`">{{ player.temporary_password }}</code>
                <button type="button" class="secondary small" @click="copy(player)">{{ copied === player.username ? "Copied" : "Copy" }}</button>
                <span class="hint">temporary</span>
              </template>
              <span v-else class="muted">{{ player.is_host ? "chosen by you" : "chosen by the player" }}</span>
            </td>
            <td class="muted">{{ new Date(player.added_at).toLocaleDateString() }}</td>
            <td class="actions">
              <button v-if="!player.is_host" type="button" class="secondary small" @click="renaming = player.username; newName = player.username">Rename</button>
              <button type="button" class="secondary small" @click="reset(player)">Reset password</button>
              <button v-if="!player.is_host" type="button" class="secondary small danger" @click="remove(player)">Remove</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else-if="!problem" class="muted">Loading…</p>
    <p class="hint">
      Only the players here can log in to this app, on its Player tab. Send each their temporary password; they choose their own
      the first time they log in, and you cannot see it after that. Your own entry is for playing: its password is not your host
      login's.
    </p>
  </section>
</template>

<style scoped>
/* every player is one line: the name, the password and its Copy, the date, the buttons. What more there is
   to say about a password is under the table, once, and in the tips of what it is about */
table.list td {
  white-space: nowrap;
  padding-top: 6px;
  padding-bottom: 6px;
}
td .hint {
  margin-left: 8px;
}
.temporary {
  margin-right: 8px;
  padding: 2px 8px;
  font-size: 13px;
  user-select: all;
}
.small {
  padding: 3px 9px;
  font-size: 12px;
}
.actions {
  text-align: right;
  white-space: nowrap;
}
.actions button + button {
  margin-left: 6px;
}
.danger:hover {
  border-color: var(--danger);
  color: var(--danger);
}
.name .badge {
  margin-left: 6px;
}
.hint:last-child {
  margin-top: 10px;
}
</style>
