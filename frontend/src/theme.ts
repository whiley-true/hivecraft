// The colours a player has chosen on the Settings page: light unless they chose dark. Kept in the browser
// under their own name, with the rest of what they have chosen (prefs.ts); the login page shows the ones
// last used. The host's pages have colours of their own (styles.css), whatever is chosen here.
import { computed } from "vue";
import { prefs } from "./prefs";

export type Theme = "light" | "dark";

export const theme = computed<Theme>({
  get: () => prefs.theme,
  set: (now) => {
    prefs.theme = now;
  },
});
