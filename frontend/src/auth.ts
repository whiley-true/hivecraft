// Who is logged in on this browser (GET /api/auth), shared by the router, the shell and the pages. A login
// is a cookie the API sets, so nothing is kept here but what the API last said.
import { reactive, ref } from "vue";
import { chooseWorld } from "./world";

export type Me = { role: "host" | "player"; username: string };

export const auth = reactive<{ loaded: boolean; failed: boolean; me: Me | null; hostExists: boolean; hostNames: string[] }>({
  loaded: false,
  failed: false, // the API did not answer
  me: null,
  hostExists: true,
  hostNames: [], // while there is no host: the Minecraft names found on the host's machine
});

/** The tab open on the login page: the page takes the host's colours while it is "host". */
export const loginTab = ref<"player" | "host">("player");

export async function loadAuth() {
  try {
    const response = await fetch("/api/auth");
    if (!response.ok) throw new Error();
    const answer = await response.json();
    auth.me = answer.me;
    auth.hostExists = answer.host_exists;
    auth.hostNames = answer.host_names;
    auth.failed = false;
  } catch {
    auth.failed = true;
  }
  auth.loaded = true;
}

/** Logs in (or makes the host's login). The answer is what went wrong, in words, or "" when it worked. */
export async function logIn(path: "player" | "host" | "host/setup" | "host/ticket/login", body: Record<string, string | boolean>): Promise<string> {
  try {
    const response = await fetch(`/api/auth/${path}`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
    if (response.ok) {
      auth.me = await response.json();
      auth.hostExists = auth.hostExists || path !== "player";
      chooseWorld(""); // a world is chosen after each login
      return "";
    }
    const detail = (await response.json().catch(() => null))?.detail;
    if (response.status === 409) await loadAuth(); // someone made the host's login first
    return typeof detail === "string" ? detail : "That is not a Minecraft name: letters, numbers and _, 16 at most.";
  } catch {
    return "The app is not answering. Try again.";
  }
}

/** Who an invite link is for (GET /api/auth/invite/{token}), or null: the link does not work. */
export async function readInvite(token: string): Promise<{ username: string; expires_at: string | null } | null> {
  try {
    const response = await fetch(`/api/auth/invite/${encodeURIComponent(token)}`);
    return response.ok ? await response.json() : null;
  } catch {
    return null;
  }
}

/** Accepts an invite: the player's password is set and this browser is logged in as them. The answer is
 *  what went wrong, in words, or "" when it worked. */
export async function acceptInvite(token: string, password: string, spectator: boolean): Promise<string> {
  try {
    const response = await fetch(`/api/auth/invite/${encodeURIComponent(token)}`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ password, spectator }) });
    if (response.ok) {
      auth.me = await response.json();
      chooseWorld("");
      return "";
    }
    const detail = (await response.json().catch(() => null))?.detail;
    return typeof detail === "string" ? detail : "A password needs 8 letters at least.";
  } catch {
    return "The app is not answering. Try again.";
  }
}

/** Where players ask the host for help (App config), or "": asked once, for the login and invite pages. */
export const supportLink = ref("");
fetch("/api/config/public")
  .then((response) => (response.ok ? response.json() : null))
  .then((answer) => (supportLink.value = answer?.support_link ?? ""))
  .catch(() => {});

/** A player's new password; `current` is the one they have. The answer is what went wrong, in words, or ""
 *  when it worked. */
export async function changePassword(password: string, current: string): Promise<string> {
  try {
    const response = await fetch("/api/auth/password", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ current, new: password }) });
    if (response.ok) {
      auth.me = await response.json();
      return "";
    }
    const detail = (await response.json().catch(() => null))?.detail;
    return typeof detail === "string" ? detail : "A password needs 8 letters at least.";
  } catch {
    return "The app is not answering. Try again.";
  }
}

export async function logOut() {
  try {
    await fetch("/api/auth/logout", { method: "POST" });
  } catch {
    /* the cookie stays, and so does the login: the page says so by not changing */
  }
  await loadAuth();
  if (!auth.me) chooseWorld("");
}
