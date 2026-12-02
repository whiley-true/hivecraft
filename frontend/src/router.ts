import { createRouter, createWebHistory } from "vue-router";
import Home from "./pages/Home.vue";
import Setup from "./pages/Setup.vue";
import Wiki from "./pages/Wiki.vue";

export default createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/", component: Home },
    { path: "/setup", component: Setup },
    { path: "/wiki", component: Wiki },
    { path: "/wiki/:slug", component: Wiki },
  ],
});
