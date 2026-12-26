import { expect, test } from '@playwright/test';
import { PageWatch, reportWhereItStopped, required, signIn } from './support/panel';

test.afterEach(({ page }, testInfo) => reportWhereItStopped(page, testInfo));

/** The control reports (ADR-0033): from every control to one of its runs and the sample an auditor tests by hand. */
test('a control reviewer reads how a control ran, one of its runs and the findings', async ({
  page,
}) => {
  const controlId = required('CONTROL_ID');
  const watch = new PageWatch(page);

  await page.goto('/itgc-controls');
  await signIn(page, required('REVIEWER_USERNAME'), required('STAFF_PASSWORD'));
  await expect(page.getByRole('heading', { name: 'Controls', exact: true })).toBeVisible();
  await expect(page.getByText('Audit period from')).toBeVisible();
  await expect(page.getByRole('columnheader', { name: 'Missed', exact: true })).toBeVisible();

  await page.getByRole('link', { name: controlId, exact: true }).click();
  await expect(page.getByRole('heading', { name: controlId, exact: true })).toBeVisible();
  await page.locator('tbody a').first().click();
  await expect(page.getByRole('heading', { name: 'Sample', exact: true })).toBeVisible();
  await expect(page.getByText('Drawn with the seed')).toBeVisible();

  await page.getByRole('link', { name: 'Control findings', exact: true }).click();
  await expect(page.getByRole('heading', { name: 'Control findings', exact: true })).toBeVisible();
  await expect(page.getByLabel('State')).toBeVisible();

  await watch.expectCleanSession();
});
