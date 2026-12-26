import { expect, Locator, Page, test } from '@playwright/test';
import { PageWatch, reportWhereItStopped, required, signIn } from './support/panel';

const REASON = 'Synthetic: the roles fit the title.';

test.afterEach(({ page }, testInfo) => reportWhereItStopped(page, testInfo));

function rowOf(page: Page, login: string): Locator {
  return page.locator('tbody tr').filter({ has: page.getByText(login, { exact: true }) });
}

async function keep(page: Page, login: string): Promise<void> {
  const row = rowOf(page, login);
  await row.getByRole('button', { name: 'Keep…' }).click();
  await row.getByLabel('Note (').fill(REASON);
  await row.getByRole('button', { name: 'Keep', exact: true }).click();
  await expect(page.getByText(`${login}: KEEP recorded.`)).toBeVisible();
  await expect(rowOf(page, login).getByText(REASON)).toBeVisible();
}

/** The campaign (ADR-0033): nobody is offered their own access, and the reviewers' is for information security. */
test('a reviewer decides on a colleague and information security on a reviewer', async ({
  page,
  browser,
}) => {
  const reviewer = required('REVIEWER_USERNAME');
  const otherReviewer = required('OTHER_REVIEWER');
  const reviewerWatch = new PageWatch(page);
  await page.goto('/itgc-access-reviews');
  await signIn(page, reviewer, required('REVIEWER_PASSWORD'));
  await page.getByRole('button', { name: 'Open a review' }).click();
  await page.getByRole('button', { name: 'Yes, open a review' }).click();
  await expect(page.getByRole('heading', { name: 'Access review', exact: true })).toBeVisible();
  await expect(page.getByText('Status: OPEN')).toBeVisible();
  const reviewPath = new URL(page.url()).pathname;

  await expect(rowOf(page, reviewer).getByText('not decided')).toBeVisible();
  await expect(rowOf(page, otherReviewer).getByText('not decided')).toBeVisible();
  await keep(page, required('COLLEAGUE'));
  await reviewerWatch.expectCleanSession();

  const officerContext = await browser.newContext();
  const officerPage = await officerContext.newPage();
  const officerWatch = new PageWatch(officerPage);
  await officerPage.goto(reviewPath);
  await signIn(officerPage, required('OFFICER_USERNAME'), required('OFFICER_PASSWORD'));
  await expect(rowOf(officerPage, reviewer).getByRole('button', { name: 'Keep…' })).toBeVisible();
  await keep(officerPage, otherReviewer);
  await officerWatch.expectCleanSession();
  await officerContext.close();
});
