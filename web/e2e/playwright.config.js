const { defineConfig } = require('@playwright/test');

// Tests the built site, so run `./gradlew :web:wasmJsBrowserDistribution` first.
module.exports = defineConfig({
  testDir: '.',
  fullyParallel: true,
  workers: 2,
  timeout: 60_000,
  expect: { timeout: 10_000 },
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: 'http://localhost:8123/',
    viewport: { width: 1280, height: 800 },
    locale: 'en-US',
    screenshot: 'only-on-failure',
  },
  webServer: {
    command: 'node serve.js',
    url: 'http://localhost:8123/',
    reuseExistingServer: !process.env.CI,
  },
});
