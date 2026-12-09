import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: { proxy: {
    '^/api/': 'http://127.0.0.1:8080',
    '^/(cart|checkout|orders|checkout-assets)([/\\?]|$)': 'http://127.0.0.1:8080'
  } },
  build: { assetsDir: 'discovery-assets' },
  test: {
    environment: 'jsdom', restoreMocks: true, unstubGlobals: true,
    setupFiles: ['./src/test.setup.ts'], maxWorkers: 1, testTimeout: 45_000
  }
});
