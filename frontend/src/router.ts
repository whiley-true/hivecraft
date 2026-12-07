import { createRouter, createWebHistory } from "vue-router";
import { auth, loadAuth } from "./auth";
import Events from "./pages/Events.vue";
import Game from "./pages/Game.vue";
import Home from "./pages/Home.vue";
import Invite from "./pages/Invite.vue";
import Location from "./pages/Location.vue";
import Login from "./pages/Login.vue";
import MapPreview from "./pages/MapPreview.vue";
import Maps from "./pages/Maps.vue";
import Settings from "./pages/Settings.vue";
import Social from "./pages/Social.vue";
import Modules from "./pages/Modules.vue";
import Record from "./pages/Record.vue";
import Setup from "./pages/Setup.vue";
import Team from "./pages/Team.vue";
import Wiki from "./pages/Wiki.vue";
import Worlds from "./pages/Worlds.vue";
import { chosenWorld } from "./world";

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/login", component: Login },
    { path: "/invite/:token", component: Invite },
    { path: "/worlds", component: Worlds, meta: { only: "player" } },
    { path: "/", component: Home },
    { path: "/setup", component: Setup, meta: { only: "host" } },
    { path: "/settings", component: Settings, meta: { only: "player" } },
    // the game's own pages are the players': the host sets the game up and does not look into a team's
    { path: "/game", component: Game, meta: { only: "player" } },
    { path: "/team", component: Team, meta: { only: "player" } },
    { path: "/modules", component: Modules, meta: { only: "player" } },
    { path: "/maps", component: Maps, meta: { only: "player" } },
    { path: "/map-preview", component: MapPreview, meta: { only: "player" } }, // a window of its own, opened from the Map page's Preview
    { path: "/social", component: Social, meta: { only: "player" } },
    { path: "/moderation", component: Social, meta: { only: "host" } }, // the same page as the host sees it: every post, with Delete, and who is stopped from posting
    { path: "/events", component: Events, meta: { only: "player" } },
    { path: "/location", component: Location, meta: { only: "player" } },
    { path: "/record", component: Record }, // the game's record: the host's while the game is on (where the world lets them), everyone's once it is over
    { path: "/wiki", component: Wiki },
    { path: "/wiki/:slug", component: Wiki },
  ],
});

// The login page comes first: nothing else opens until someone is logged in, and a page that is the host's
// or a player's alone sends anyone else home. An invite link opens for anyone, logged in or not: the word
// in it is what lets them, and accepting it logs this browser in as the player it is for. A player who has
// logged in chooses their world next (Worlds.vue): no other page opens for them until they have, but the
// View Location window, which is a window of its own and is about the player, not a world.
router.beforeEach(async (to) => {
  if (!auth.loaded) await loadAuth();
  if (to.path.startsWith("/invite/")) return true;
  if (!auth.me) return to.path === "/login" ? true : { path: "/login" };
  if (to.path === "/login") return { path: auth.me.role === "player" ? "/game" : "/" };
  if (to.meta.only && to.meta.only !== auth.me.role) return { path: "/" };
  if (auth.me.role === "player" && !chosenWorld.value && to.path !== "/worlds" && to.path !== "/location" && to.path !== "/map-preview") return { path: "/worlds" };
  return true;
});

export default router;
