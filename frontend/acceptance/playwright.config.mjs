import {defineConfig} from '@playwright/test';
import {base} from './quality.mjs';
export default defineConfig({
  testDir: './tests', timeout: 120000, workers: 1, reporter: 'list',
  use:{baseURL:base,trace:'retain-on-failure',
    ...(process.env.BROWSER_CHANNEL ? {channel:process.env.BROWSER_CHANNEL} : {})}
});
