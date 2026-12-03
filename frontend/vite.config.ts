import { defineConfig, loadEnv } from "vite";
import vue from "@vitejs/plugin-vue";

// dev only: Vite serves the frontend on 5200 and hands /api to the API on 8200 (see dev.py run), or to
// the address in HC_API when the API is somewhere else.
// In the container there is no Vite: the API serves the built files itself.
export default defineConfig(({ mode }) => ({
  plugins: [vue()],
  server: {
    port: 5200,
    strictPort: true,
    proxy: { "/api": loadEnv(mode, ".", "HC_").HC_API || "http://127.0.0.1:8200" },
  },
}));
