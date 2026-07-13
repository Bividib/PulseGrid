import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

const backendUrl = process.env.VITE_BACKEND_URL ?? "http://localhost:8080";

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      "/api": backendUrl,
      "/oauth2": {
        target: backendUrl,
        changeOrigin: false
      },
      "/login/oauth2": {
        target: backendUrl,
        changeOrigin: false
      },
      "/ws": {
        target: backendUrl,
        ws: true
      }
    }
  }
});
