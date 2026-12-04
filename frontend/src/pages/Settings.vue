<script setup lang="ts">
// A player's settings: the colours the app is shown in (kept in this browser, theme.ts), and who they are
// logged in as, with the way out. The host has no such page: their pages have colours of their own.
import { ref } from "vue";
import { useRouter } from "vue-router";
import { auth, changePassword, logOut } from "../auth";
import { theme } from "../theme";

const router = useRouter();
const current = ref("");
const password = ref("");
const again = ref("");
const problem = ref("");
const changed = ref(false);

async function change() {
  changed.value = false;
  if (password.value !== again.value) {
    problem.value = "The two new passwords are not the same.";
    return;
  }
  problem.value = await changePassword(password.value, current.value);
  if (!problem.value) {
    current.value = password.value = again.value = "";
    changed.value = true;
  }
}

async function leave() {
  await logOut();
  if (!auth.me) router.push("/login");
}
</script>

<template>
  <main class="page">
    <header class="page-head">
      <h1>Settings</h1>
    </header>

    <section class="card">
      <h2>Theme</h2>
      <div class="themes" role="radiogroup" aria-label="Theme">
        <label :class="{ chosen: theme === 'light' }"><input v-model="theme" type="radio" value="light" /> Light</label>
        <label :class="{ chosen: theme === 'dark' }"><input v-model="theme" type="radio" value="dark" /> Dark</label>
      </div>
      <p class="hint">Kept in this browser.</p>
    </section>

    <section class="card">
      <h2>Login</h2>
      <div class="row-between">
        <span>
          Logged in as <strong>{{ auth.me?.username }}</strong>
        </span>
        <button type="button" class="secondary" @click="leave">Log out</button>
      </div>
    </section>

    <section class="card">
      <h2>Password</h2>
      <form class="password" @submit.prevent="change">
        <label>Current password <input v-model="current" type="password" required maxlength="200" autocomplete="current-password" /></label>
        <label>New password <input v-model="password" type="password" required minlength="8" maxlength="200" autocomplete="new-password" /></label>
        <label>New password again <input v-model="again" type="password" required maxlength="200" autocomplete="new-password" /></label>
        <div class="btns">
          <button type="submit" class="primary">Change password</button>
          <span v-if="problem" class="err" role="alert">{{ problem }}</span>
          <span v-else-if="changed" class="ok">Changed</span>
        </div>
      </form>
      <p class="hint">8 letters at least. Your host cannot see it; if you forget it, they can send you a new invite link to choose another.</p>
    </section>
  </main>
</template>

<style scoped>
.password {
  display: grid;
  gap: 12px;
  max-width: 320px;
  margin-bottom: 10px;
}
.password label {
  display: grid;
  gap: 5px;
  font-size: 12px;
  color: var(--muted);
}
.password input {
  font-size: 14px;
}
.themes {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}
.themes label {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 120px;
  padding: 9px 12px;
  border: 1px solid var(--border);
  border-radius: 8px;
  background: var(--panel-2);
  cursor: pointer;
}
.themes label.chosen {
  border-color: var(--accent);
}
.themes input {
  accent-color: var(--accent);
  margin: 0;
  padding: 0;
}
</style>
