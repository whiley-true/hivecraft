<script setup lang="ts">
// The host's own login, on the home page. The host plays under the same Minecraft name as they host under,
// so a browser that keeps passwords would keep one password for that name and offer it for both logins.
// Here the host gives the host login a name of its own, a new password, or both (PUT /api/auth/host/login):
// the browser then keeps the two apart. The Minecraft name still logs in as the host, and is still what
// the host is known by everywhere else. The fields are marked for what they are, so a password manager
// offers to keep the new name and password when the form is saved.
import { computed, onMounted, ref } from "vue";

type Names = { minecraft_name: string; login_name: string | null };

const names = ref<Names | null>(null);
const loginName = ref("");
const newPassword = ref("");
const current = ref("");
const busy = ref(false);
const problem = ref("");
const saved = ref(false);

const changed = computed(() => !!names.value && (loginName.value.trim() !== (names.value.login_name ?? "") || newPassword.value !== ""));

async function load() {
  try {
    const response = await fetch("/api/auth/host/login");
    if (!response.ok) return;
    names.value = await response.json();
    loginName.value = names.value?.login_name ?? "";
  } catch {
    /* the card stays as it is: Save says what is wrong */
  }
}

async function save() {
  if (busy.value || !changed.value) return;
  busy.value = true;
  problem.value = "";
  saved.value = false;
  try {
    const response = await fetch("/api/auth/host/login", {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ current: current.value, login_name: loginName.value.trim() || null, new_password: newPassword.value || null }),
    });
    if (response.ok) {
      names.value = await response.json();
      loginName.value = names.value?.login_name ?? "";
      newPassword.value = current.value = "";
      saved.value = true;
    } else if (response.status === 401) problem.value = "That is not your current host password.";
    else problem.value = "A login name is letters, numbers and _, 16 at most; a password is 8 letters at least.";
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
      <h2>Host login</h2>
      <div class="btns">
        <span v-if="problem" class="err" role="alert">{{ problem }}</span>
        <span v-else-if="saved && !changed" class="ok">Saved</span>
        <button type="submit" form="host-login" class="primary" :disabled="busy || !changed || !current">Save</button>
      </div>
    </div>
    <form v-if="names" id="host-login" class="settings" @submit.prevent="save">
      <label>
        <span>Login name</span>
        <input v-model="loginName" name="username" maxlength="16" pattern="[A-Za-z0-9_]{1,16}" title="Letters, numbers and _, 16 at most" :placeholder="names.minecraft_name" spellcheck="false" autocomplete="username" />
        <small
          >A name of its own for logging in as the host, so your browser keeps this login apart from your player login. Empty for none. Your Minecraft name,
          <strong>{{ names.minecraft_name }}</strong
          >, logs in as the host as well, and is still what you are called everywhere here.</small
        >
      </label>
      <label>
        <span>New password</span>
        <input v-model="newPassword" name="new-password" type="password" minlength="8" maxlength="200" placeholder="keep the one you have" autocomplete="new-password" />
        <small>8 letters at least. Empty to keep your host password as it is. It is not your player password, and need not match it.</small>
      </label>
      <label>
        <span>Current password</span>
        <input v-model="current" name="current-password" type="password" maxlength="200" autocomplete="current-password" :required="changed" />
        <small>Your host password as it is now: needed to save either change.</small>
      </label>
    </form>
    <p v-else class="muted">Loading…</p>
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
