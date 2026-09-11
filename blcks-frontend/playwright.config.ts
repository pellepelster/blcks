import { defineConfig, devices } from '@playwright/test';

/**
 * Playwright configuration for component stories / end-to-end tests.
 * Reuses a running `npm start` dev server, or starts one if none is up.
 */
export default defineConfig({
  testDir: './e2e',
  fullyParallel: true,
  reporter: 'list',
  // An assertion waits for the app to boot before it can see anything: the router renders a story
  // only once the startup initializer answered, and that waits on keycloak. Playwright's own
  // default of 5 seconds is an assertion budget, not a page budget, and is too tight for the
  // first assertion of a spec.
  expect: { timeout: 15_000 },
  use: {
    baseURL: 'http://localhost:4200',
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] },
    },
  ],
  webServer: {
    command: 'npm start',
    url: 'http://localhost:4200',
    reuseExistingServer: true,
    timeout: 120_000,
  },
});
