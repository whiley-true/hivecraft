<script setup lang="ts">
// The page an invite link opens (/invite/<word>): the host added a player and sent them the link, and here
// they choose their password and are logged in (POST /api/auth/invite/{token}). The host never sees the
// password. A link works once, until the host replaces it, and for as long as App config gives it.
import { onMounted, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { acceptInvite, readInvite, supportLink } from "../auth";
import GameConfig from "../components/GameConfig.vue";

const route = useRoute();
const router = useRouter();
const token = String(route.params.token);
const invite = ref<{ username: string; expires_at: string | null } | null>(null);
const checked = ref(false);
const password = ref("");
const again = ref("");
const spectator = ref(false);
const problem = ref("");
const busy = ref(false);

async function submit() {
  if (busy.value) return;
  if (password.value !== again.value) {
    problem.value = "The two passwords are not the same.";
    return;
  }
  busy.value = true;
  problem.value = await acceptInvite(token, password.value, spectator.value);
  busy.value = false;
  if (!problem.value) router.push("/game"); // a player lands on Score
}

onMounted(async () => {
  invite.value = await readInvite(token);
  checked.value = true;
});
</script>

<template>
  <main class="first" :class="{ wide: !!invite }">
    <h1 class="name"><span>HIVE</span>CRAFT</h1>
    <section v-if="!checked" class="card box"><p class="muted">Checking your invite…</p></section>
    <section v-else-if="!invite" class="card box">
      <h2>This invite link does not work</h2>
      <p class="muted">It was used already, was replaced by a newer one, or has run out. Ask your host for a new one.</p>
      <RouterLink to="/login" class="secondary go">Go to the login page</RouterLink>
    </section>
    <div v-else class="two">
    <form class="card box" @submit.prevent="submit">
      <h2>Choose your password</h2>
      <p class="muted">
        Welcome, <strong>{{ invite.username }}</strong
        >. Your host has invited you to this game. Choose a password: you log in with it and your Minecraft name from now on, and
        your host cannot see it.
      </p>
      <label>Password <input v-model="password" type="password" required minlength="8" maxlength="200" autocomplete="new-password" autofocus /><span class="hint">8 letters at least.</span></label>
      <label>Password again <input v-model="again" type="password" required maxlength="200" autocomplete="new-password" /></label>
      <label class="tick" title="Your host sees this among the players. You can change it the next time you log in.">
        <input v-model="spectator" type="checkbox" /> I will be joining the game as a spectator
      </label>
      <p v-if="problem" class="err" role="alert">{{ problem }}</p>
      <button type="submit" class="primary" :disabled="busy">Save and log in</button>
      <p v-if="invite.expires_at" class="hint">This link works until {{ new Date(invite.expires_at).toLocaleString() }}.</p>
    </form>
    <GameConfig :invite="token" inline class="shown" />
    </div>
    <a v-if="supportLink" class="help" :href="supportLink" target="_blank" rel="noopener noreferrer">Need help? Ask your host</a>
  </main>
</template>

<style scoped>
.first {
  min-height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 18px;
  padding: 20px;
}
/* with a working invite the page is the form and, beside it, the game it is for: together they fill the screen */
.first.wide {
  justify-content: flex-start;
  height: 100%;
  padding: 24px;
}
.two {
  flex: 1;
  min-height: 0;
  width: 100%;
  display: grid;
  grid-template-columns: 380px minmax(0, 1fr);
  gap: 20px;
  align-items: start;
}
.two .shown {
  height: 100%;
}
@media (max-width: 900px) {
  .first.wide {
    height: auto;
  }
  .two {
    grid-template-columns: minmax(0, 1fr);
  }
  .two .box {
    max-width: none;
  }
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
  display: grid;
  gap: 14px;
  padding: 20px;
}
.box h2,
.box p {
  margin: 0;
}
label {
  display: grid;
  gap: 5px;
  font-size: 12px;
  color: var(--muted);
}
label input {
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
button,
.go {
  padding: 9px;
  text-align: center;
}
.help {
  font-size: 13px;
  color: var(--muted);
}
</style>
