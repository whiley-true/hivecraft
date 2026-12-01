import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";

// dev only: Vite serves the frontend on 5200 and hands /api to the API on 8200 (see cli.py dev).
// In the container there is no Vite: the API serves the built files itself.
export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5200,
    strictPort: true,
    proxy: { "/api": "http://127.0.0.1:8200" },
  },
});
