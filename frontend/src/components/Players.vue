<script setup lang="ts">
// The host's list of players: who may log in to the app on its Player tab (backend/app/players.py). A
// player is added by Minecraft name and given an invite link, shown here for the host to send them until
// they have used it to choose their password; after that the host can only invite them again, which ends
// the password they chose. The host never sees a password. The link is written with the address in App
// config (AppConfig.vue, which says when that changes); with none set, with the one this browser is on.
import { onMounted, ref } from "vue";

type Player = { username: string; is_host: boolean; invite_link: string | null; invite_expires_at: string | null; invite_expired: boolean; spectator: boolean; added_at: string };

defineExpose({ load });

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

async function invite(player: Player) {
  const warning = player.invite_link
    ? `Make a new invite link for ${player.username}? The one shown now stops working.`
    : `Invite ${player.username} again? The password they chose stops working and they are logged out; you get a new invite link to send them.`;
  if (!confirm(warning)) return;
  await ask(`/${player.username}/invite`, "POST");
  await load();
}

/** The link as it is sent: a whole address, the app's own put before a path. */
function link(player: Player) {
  return player.invite_link!.startsWith("/") ? location.origin + player.invite_link : player.invite_link!;
}

function runsOut(player: Player) {
  if (player.invite_expired) return "run out: make a new one";
  return player.invite_expires_at ? `until ${new Date(player.invite_expires_at).toLocaleDateString()}` : "does not run out";
}

async function remove(player: Player) {
  if (!confirm(`Remove ${player.username}? They can no longer log in to this app.`)) return;
  await ask(`/${player.username}`, "DELETE");
  await load();
}

async function copy(player: Player) {
  try {
    await navigator.clipboard.writeText(link(player));
    copied.value = player.username;
    setTimeout(() => (copied.value = ""), 2000);
  } catch {
    // no clipboard on a page that is not https or this machine's own
    problem.value = "It could not be copied from here: select the link and copy it yourself.";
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
            <th>Invite link</th>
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
                <span v-if="player.spectator" class="badge" title="They said, logging in, that they will join the game as a spectator">spectator</span>
              </template>
            </td>
            <td>
              <div v-if="player.invite_link" class="invite">
                <code class="link" :class="{ out: player.invite_expired }" :title="link(player)">{{ link(player) }}</code>
                <button type="button" class="secondary small" :disabled="player.invite_expired" @click="copy(player)">{{ copied === player.username ? "Copied" : "Copy" }}</button>
                <span class="hint" :class="{ err: player.invite_expired }">{{ runsOut(player) }}</span>
              </div>
              <span v-else class="muted">accepted: password chosen by {{ player.is_host ? "you" : "the player" }}</span>
            </td>
            <td class="muted">{{ new Date(player.added_at).toLocaleDateString() }}</td>
            <td class="actions">
              <button v-if="!player.is_host" type="button" class="secondary small" @click="renaming = player.username; newName = player.username">Rename</button>
              <button type="button" class="secondary small" @click="invite(player)">{{ player.invite_link ? "New link" : "Invite again" }}</button>
              <button v-if="!player.is_host" type="button" class="secondary small danger" @click="remove(player)">Remove</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-else-if="!problem" class="muted">Loading…</p>
    <p class="hint">
      Only the players here can log in to this app, on its Player tab. Send each their invite link: they open it and choose their
      password, which you never see. A link works once; make a new one whenever you like, and the old one stops working. Your own
      entry is for playing: its password is not your host login's.
    </p>
  </section>
</template>

<style scoped>
/* every player is one line: the name, the invite link and its Copy, the date, the buttons. What more there is
   to say about a password is under the table, once, and in the tips of what it is about */
table.list td {
  white-space: nowrap;
  padding-top: 6px;
  padding-bottom: 6px;
}
td .hint {
  margin-left: 8px;
}
/* the link takes the room the table has left and is cut short where it does not fit: Copy has all of it */
.invite {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}
.link {
  flex: 0 1 auto;
  min-width: 0;
  max-width: 46ch;
  overflow: hidden;
  text-overflow: ellipsis;
  padding: 2px 8px;
  font-size: 13px;
  user-select: all;
}
.link.out {
  text-decoration: line-through;
  opacity: 0.6;
}
.invite .hint {
  margin-left: 0;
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
