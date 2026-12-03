<script setup lang="ts">
// A player's first login: they came in on the temporary password the host gave them, and choose their own
// here before anything else opens (POST /api/auth/password). The host cannot see what they choose.
import { ref } from "vue";
import { useRouter } from "vue-router";
import { auth, changePassword, logOut } from "../auth";

const router = useRouter();
const password = ref("");
const again = ref("");
const problem = ref("");
const busy = ref(false);

async function submit() {
  if (busy.value) return;
  if (password.value !== again.value) {
    problem.value = "The two passwords are not the same.";
    return;
  }
  busy.value = true;
  problem.value = await changePassword(password.value);
  busy.value = false;
  if (!problem.value) router.push("/");
}

async function leave() {
  await logOut();
  router.push("/login");
}
</script>

<template>
  <main class="first">
    <h1 class="name"><span>HIVE</span>CRAFT</h1>
    <form class="card" @submit.prevent="submit">
      <h2>Choose your password</h2>
      <p class="muted">
        Welcome, <strong>{{ auth.me?.username }}</strong
        >. You logged in with the temporary password your host gave you. Choose your own now: it replaces that one, and your
        host cannot see it.
      </p>
      <label>New password <input v-model="password" type="password" required minlength="8" maxlength="200" autocomplete="new-password" autofocus /><span class="hint">8 letters at least.</span></label>
      <label>New password again <input v-model="again" type="password" required maxlength="200" autocomplete="new-password" /></label>
      <p v-if="problem" class="err" role="alert">{{ problem }}</p>
      <button type="submit" class="primary" :disabled="busy">Save and continue</button>
      <button type="button" class="secondary" @click="leave">Log out</button>
    </form>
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
.name {
  margin: 0;
  font-size: 26px;
  letter-spacing: 0.08em;
}
.name span {
  color: var(--accent);
}
form {
  width: 100%;
  max-width: 380px;
  display: grid;
  gap: 14px;
  padding: 20px;
}
form h2,
form p {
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
button {
  padding: 9px;
}
</style>
