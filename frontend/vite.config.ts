import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// In sviluppo (npm run dev) le chiamate /api vanno al backend locale; in Docker ci pensa nginx.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: { '/api': { target: 'http://localhost:8080', changeOrigin: false } },
  },
  build: { chunkSizeWarningLimit: 1500 },
})
