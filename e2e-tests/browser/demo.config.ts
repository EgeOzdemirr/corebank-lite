import { defineConfig, devices } from '@playwright/test';

/**
 * The README's demo GIF and pictures (scripts/demo-gif.sh), never part of the end-to-end tests: their config reads
 * only `tests`. The browser reaches the panel and Keycloak on localhost, as a person's browser does (demo/forwarding.ts), because
 * keycloak-js needs Web Crypto for PKCE and browsers offer it only on a secure context.
 */
// Wide enough for the panel's widest table with its decision buttons.
const RECORDING_SIZE = { width: 1440, height: 900 };

export default defineConfig({
  testDir: 'demo',
  globalSetup: './demo/forwarding.ts',
  forbidOnly: true,
  retries: 0,
  workers: 1,
  fullyParallel: false,
  timeout: 90_000,
  reporter: [['list']],
  use: {
    ...devices['Desktop Chrome'],
    baseURL: 'http://localhost:4200',
    viewport: RECORDING_SIZE,
    trace: 'off',
    screenshot: 'off',
  },
  // Directories below the mounted one, one each: Playwright empties an output directory by removing it.
  projects: [
    {
      name: 'scenes',
      testMatch: 'case-demo.spec.ts',
      outputDir: '/recording/scenes',
      // The video shows the page only: no address bar, so no login code or other parameter of an address.
      use: { video: { mode: 'on', size: RECORDING_SIZE } },
    },
    { name: 'pictures', testMatch: 'pictures.spec.ts', outputDir: '/recording/pictures' },
  ],
});
