import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  // Keep the tab on one origin even when just Checkout is being hot-reloaded.
  server: { proxy: {
    '^/api/': 'http://127.0.0.1:8080',
    '^/(?:$|\\?|search(?:[/?]|$)|products/|discovery-assets/)': 'http://127.0.0.1:8080'
  } },
  build: { assetsDir: 'checkout-assets' },
  test: {
    environment: 'jsdom', restoreMocks: true, unstubGlobals: true,
    setupFiles: ['./src/test.setup.ts'], maxWorkers: 1, testTimeout: 45_000
  }
});
