// The colours a player has chosen on the Settings page: light unless they chose dark. Kept in the browser.
// The host's pages have colours of their own (styles.css), whatever is chosen here.
import { ref, watch } from "vue";

export type Theme = "light" | "dark";

function kept(): Theme {
  try {
    return localStorage.getItem("hc.theme") === "dark" ? "dark" : "light";
  } catch {
    return "light"; // a browser that keeps nothing
  }
}

export const theme = ref<Theme>(kept());

watch(theme, (now) => {
  try {
    localStorage.setItem("hc.theme", now);
  } catch {
    /* ignore */
  }
});
