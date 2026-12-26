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
  projects: [
    { name: 'chromium', use: { browserName: 'chromium' } },
    // Safari's engine, and every iPhone browser's. It's WebKit built for this computer, not Safari on
    // an iPhone: touch, small screens and iOS itself still need a real phone.
    { name: 'webkit', use: { browserName: 'webkit' } },
  ],
  webServer: [
    {
      command: 'node serve.js',
      url: 'http://localhost:8123/',
      reuseExistingServer: !process.env.CI,
    },
    {
      // A relay of our own, so that tests never open rooms on the public one.
      command: 'go run .',
      cwd: '../../signaling-server',
      env: { PORT: '8090', ALLOWED_ORIGINS: 'http://localhost:8123' },
      url: 'http://localhost:8090/healthz',
      reuseExistingServer: !process.env.CI,
    },
  ],
});
