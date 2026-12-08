import { expect, test } from '@playwright/test';

function required(name: string): string {
  const value = process.env[name];
  if (!value) {
    throw new Error(`${name} is not set`);
  }
  return value;
}

/**
 * On failure, where the browser stood: the address without its query or fragment (a login code would be there), the
 * page's heading and the console's errors. Synthetic data only, and no token.
 */
test.afterEach(async ({ page }, testInfo) => {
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
});

/**
 * The panel's one browser flow (week 5, K9): a checker signs in with the authorization code flow and PKCE, finds the
 * transfer PanelBrowserE2EIT left waiting, and approves it after confirming. The gateway and the services are real.
 */
test('a checker signs in with PKCE and approves a transfer from the approval queue', async ({
  page,
}) => {
  const consoleErrors: string[] = [];
  page.on('console', (message) => {
    if (message.type() === 'error') {
      consoleErrors.push(message.text());
      console.log(`Browser console error: ${message.text()}`);
    }
  });
  const gatewayCalls: { url: string; bearer: boolean; cookie: boolean }[] = [];
  page.on('request', (request) => {
    if (new URL(request.url()).pathname.startsWith('/api/')) {
      const headers = request.headers();
      gatewayCalls.push({
        url: request.url(),
        bearer: (headers['authorization'] ?? '').startsWith('Bearer '),
        cookie: headers['cookie'] !== undefined,
      });
    }
  });

  await page.goto('/approvals');
  await page.locator('#username').fill(required('STAFF_USERNAME'));
  await page.locator('#password').fill(required('STAFF_PASSWORD'));
  await page.locator('#kc-login').click();

  await expect(page.getByRole('heading', { name: 'Transfers waiting for approval' })).toBeVisible();
  const row = page.getByRole('row').filter({ hasText: required('TARGET_IBAN') });
  await expect(row).toHaveCount(1);
  await row.getByRole('button', { name: 'Approve' }).click();
  await row.getByRole('button', { name: 'Yes, approve' }).click();

  await expect(page.getByText('Approved and posted')).toBeVisible();
  await expect(row).toHaveCount(0);
  expect(gatewayCalls.length).toBeGreaterThanOrEqual(2);
  expect(gatewayCalls.filter((call) => !call.bearer || call.cookie)).toEqual([]);
  expect(await page.evaluate(() => localStorage.length + sessionStorage.length)).toBe(0);
  expect(consoleErrors).toEqual([]);
});
