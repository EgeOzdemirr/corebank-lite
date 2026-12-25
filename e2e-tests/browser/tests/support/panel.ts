import { expect, Page, TestInfo } from '@playwright/test';

export function required(name: string): string {
  const value = process.env[name];
  if (!value) {
    throw new Error(`${name} is not set`);
  }
  return value;
}

/** Signs in on Keycloak's page, which the panel sends a visitor without a session to. */
export async function signIn(page: Page, username: string, password: string): Promise<void> {
  await page.locator('#username').fill(username);
  await page.locator('#password').fill(password);
  await page.locator('#kc-login').click();
}

/** What the panel's nginx forwards to the gateway (ADR-0020). */
const GATEWAY_PATH = /^\/(api|audit)\//;

/** What a page did while a test used it, checked at the end: no console error, and tokens only where they belong. */
export class PageWatch {
  private readonly consoleErrors: string[] = [];
  private readonly gatewayCalls: { url: string; bearer: boolean; cookie: boolean }[] = [];

  constructor(private readonly page: Page) {
    page.on('console', (message) => {
      if (message.type() === 'error') {
        this.consoleErrors.push(message.text());
        console.log(`Browser console error: ${message.text()}`);
      }
    });
    page.on('request', (request) => {
      if (GATEWAY_PATH.test(new URL(request.url()).pathname)) {
        const headers = request.headers();
        this.gatewayCalls.push({
          url: request.url(),
          bearer: (headers['authorization'] ?? '').startsWith('Bearer '),
          cookie: headers['cookie'] !== undefined,
        });
      }
    });
  }

  async expectCleanSession(): Promise<void> {
    expect(this.gatewayCalls.length).toBeGreaterThanOrEqual(2);
    expect(this.gatewayCalls.filter((call) => !call.bearer || call.cookie)).toEqual([]);
    expect(await this.page.evaluate(() => localStorage.length + sessionStorage.length)).toBe(0);
    expect(this.consoleErrors).toEqual([]);
  }

  /** No address the page asked the gateway for holds the value, so no access log on the way does. */
  expectNotInAddresses(value: string): void {
    expect(this.gatewayCalls.filter((call) => call.url.includes(value))).toEqual([]);
  }
}

/**
 * On failure, where the browser stood: the address without its query or fragment (a login code would be there) and
 * the page's heading. Synthetic data only, and no token.
 */
export async function reportWhereItStopped(page: Page, testInfo: TestInfo): Promise<void> {
  if (testInfo.status === testInfo.expectedStatus) {
    return;
  }
  const address = new URL(page.url());
  const heading = await page
    .locator('h1')
    .first()
    .textContent({ timeout: 1_000 })
    .catch(() => null);
  console.log(`Stopped at ${address.origin}${address.pathname}, heading: ${heading ?? 'none'}`);
}
