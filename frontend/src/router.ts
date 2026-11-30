import { createRouter, createWebHistory } from "vue-router";
import Home from "./pages/Home.vue";
import Wiki from "./pages/Wiki.vue";

export default createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/", component: Home },
    { path: "/wiki", component: Wiki },
    { path: "/wiki/:slug", component: Wiki },
  ],
});
