import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

export default defineConfig({
  // GitHub Pages project site sirve en /<repo>/; CI pone BASE_PATH=/debelingo-music-tv/.
  base: process.env.BASE_PATH || "/",
  plugins: [react()],
});
