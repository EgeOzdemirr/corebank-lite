import { expect, test } from '@playwright/test';
import { PageWatch, reportWhereItStopped, required, signIn } from './support/panel';

test.afterEach(({ page }, testInfo) => reportWhereItStopped(page, testInfo));

/**
 * The panel's transfer flow (week 5, K9): a checker signs in with the authorization code flow and PKCE, finds the
 * transfer PanelBrowserE2EIT left waiting, and approves it after confirming. The gateway and the services are real.
 */
test('a checker signs in with PKCE and approves a transfer from the approval queue', async ({
  page,
}) => {
  const watch = new PageWatch(page);

  await page.goto('/approvals');
  await signIn(page, required('STAFF_USERNAME'), required('STAFF_PASSWORD'));

  await expect(page.getByRole('heading', { name: 'Transfers waiting for approval' })).toBeVisible();
  const row = page.getByRole('row').filter({ hasText: required('TARGET_IBAN') });
  await expect(row).toHaveCount(1);
  await row.getByRole('button', { name: 'Approve' }).click();
  await row.getByRole('button', { name: 'Yes, approve' }).click();

  await expect(page.getByText('Approved and posted')).toBeVisible();
  await expect(row).toHaveCount(0);
  await watch.expectCleanSession();
});
