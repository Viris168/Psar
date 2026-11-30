/// <reference types="vitest/config" />
import path from 'node:path'
import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: {
      '@': path.resolve(import.meta.dirname, './src'),
    },
  },
  server: {
    // agents: npm run dev -- --port 5174 / 5175 / 5176
    port: 5173,
    proxy: {
      // dev only: forward API calls to Spring Boot. The browser's Origin is dropped so the backend's CORS check
      // (which allows only :5173) doesn't reject writes from the agents' ports 5174-5176; same-origin via the proxy.
      '/api': {
        target: 'http://localhost:8080',
        configure: (proxy) => proxy.on('proxyReq', (request) => request.removeHeader('origin')),
      },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    restoreMocks: true,
  },
})
