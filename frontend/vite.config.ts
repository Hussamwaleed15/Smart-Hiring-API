import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

// Dev-server proxy target. The enhanced Docker stack publishes the API on 127.0.0.1:8001.
const apiTarget = process.env.VITE_DEV_API_TARGET ?? 'http://127.0.0.1:8001';

export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    port: 5173,
    proxy: {
      '/api': {
        target: apiTarget,
        changeOrigin: true,
      },
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: './src/test/setup.ts',
  },
});
