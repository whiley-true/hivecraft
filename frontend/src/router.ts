import { createRouter, createWebHistory } from "vue-router";
import { auth, loadAuth } from "./auth";
import Home from "./pages/Home.vue";
import Invite from "./pages/Invite.vue";
import Login from "./pages/Login.vue";
import Maps from "./pages/Maps.vue";
import Settings from "./pages/Settings.vue";
import Setup from "./pages/Setup.vue";
import Wiki from "./pages/Wiki.vue";

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/login", component: Login },
    { path: "/invite/:token", component: Invite },
    { path: "/", component: Home },
    { path: "/setup", component: Setup, meta: { only: "host" } },
    { path: "/settings", component: Settings, meta: { only: "player" } },
    { path: "/maps", component: Maps },
    { path: "/wiki", component: Wiki },
    { path: "/wiki/:slug", component: Wiki },
  ],
});

// The login page comes first: nothing else opens until someone is logged in, and a page that is the host's
// or a player's alone sends anyone else home. An invite link opens for anyone, logged in or not: the word
// in it is what lets them, and accepting it logs this browser in as the player it is for.
router.beforeEach(async (to) => {
  if (!auth.loaded) await loadAuth();
  if (to.path.startsWith("/invite/")) return true;
  if (!auth.me) return to.path === "/login" ? true : { path: "/login" };
  if (to.path === "/login") return { path: "/" };
  if (to.meta.only && to.meta.only !== auth.me.role) return { path: "/" };
  return true;
});

export default router;
