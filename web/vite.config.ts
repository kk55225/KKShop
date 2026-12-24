import { defineConfig } from "vite";
import vue from "@vitejs/plugin-vue";
export default defineConfig({
  plugins: [vue()],
  build: {
    outDir: "../src/main/resources/static",
    emptyOutDir: true,
    license: { fileName: "THIRD-PARTY.md" },
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (
            id.includes("/node_modules/echarts/") ||
            id.includes("/node_modules/zrender/")
          )
            return "charts";
        },
      },
    },
  },
  server: { proxy: { "/api": "http://127.0.0.1:4180" } },
});
