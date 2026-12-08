import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { defineConfig, devices } from '@playwright/test';

/**
 * The panel as the browser reaches it: the browser shares the panel container's network, so the panel is on localhost,
 * a secure context, as at http://localhost:4200. keycloak-js needs Web Crypto for PKCE, which browsers offer only there.
 */
const panelUrl = process.env['PANEL_URL'] ?? 'http://localhost:8080';

export default defineConfig({
  testDir: 'tests',
  // The tests' own directory belongs to root and stays read-only for the browser's user; nothing here is kept.
  outputDir: join(tmpdir(), 'corebank-browser-tests'),
  forbidOnly: true,
  retries: 0,
  workers: 1,
  timeout: 60_000,
  reporter: [['list']],
  use: {
    ...devices['Desktop Chrome'],
    baseURL: panelUrl,
    // No traces, screenshots or videos: the run's output is the only record, and it holds no page content.
    trace: 'off',
    screenshot: 'off',
    video: 'off',
  },
});
