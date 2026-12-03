import { createRouter, createWebHistory } from "vue-router";
import { auth, loadAuth } from "./auth";
import ChoosePassword from "./pages/ChoosePassword.vue";
import Home from "./pages/Home.vue";
import Login from "./pages/Login.vue";
import Settings from "./pages/Settings.vue";
import Setup from "./pages/Setup.vue";
import Wiki from "./pages/Wiki.vue";

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/login", component: Login },
    { path: "/password", component: ChoosePassword },
    { path: "/", component: Home },
    { path: "/setup", component: Setup, meta: { only: "host" } },
    { path: "/settings", component: Settings, meta: { only: "player" } },
    { path: "/wiki", component: Wiki },
    { path: "/wiki/:slug", component: Wiki },
  ],
});

// The login page comes first: nothing else opens until someone is logged in, and a page that is the host's
// or a player's alone sends anyone else home. A player still on the temporary password the host gave them
// gets the page that has them choose their own, and no other.
router.beforeEach(async (to) => {
  if (!auth.loaded) await loadAuth();
  if (!auth.me) return to.path === "/login" ? true : { path: "/login" };
  if (auth.me.temporary) return to.path === "/password" ? true : { path: "/password" };
  if (to.path === "/login" || to.path === "/password") return { path: "/" };
  if (to.meta.only && to.meta.only !== auth.me.role) return { path: "/" };
  return true;
});

export default router;
