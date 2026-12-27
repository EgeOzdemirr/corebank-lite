import { expect, Page, test } from '@playwright/test';
import { PageWatch, reportWhereItStopped, required, signIn } from './support/panel';

/** A note has at least 20 characters and names no party (ADR-0032). */
const CLOSURE_NOTE = 'Synthetic: birth date and passport number equal the list entry.';

test.afterEach(({ page }, testInfo) => reportWhereItStopped(page, testInfo));

/** Turns the list's pages until the link with this title is on one; alerts of other tests may come before it. */
async function followInList(page: Page, title: string): Promise<void> {
  const link = page.locator(`a[title="${title}"]`);
  const next = page.getByRole('link', { name: 'Next', exact: true });
  const position = page.getByLabel('Pages').locator('span');
  await expect(position).toBeVisible();
  while ((await link.count()) === 0) {
    const shown = await position.innerText();
    await next.click({ timeout: 5_000 });
    await expect(position).not.toHaveText(shown);
  }
  await link.click();
}

/** Says why they look at a list; what they open from it is recorded with the same reason (ADR-0038). */
async function lookAt(page: Page, list: string, reason: string): Promise<void> {
  await expect(page.locator('tbody tr')).toHaveCount(0);
  await page.getByRole('button', { name: `${list}…` }).click();
  await page.getByLabel('Reason').selectOption(reason);
  await page.getByRole('button', { name: list, exact: true }).click();
}

/**
 * The panel's AML flow (ADR-0032) on the sanctions alert AmlCaseBrowserE2EIT left in the queue: an analyst opens a
 * case, opens the parties for a reason and proposes the closure; a supervisor, in a browser of their own, approves
 * it, and an auditor opens its notes. Between the first two, the opened parties are on the analyst's page only, and gone once it is left.
 */
test('an analyst works a case, a supervisor closes it and an auditor reads the reasons', async ({ page, browser }) => {
  const alertId = required('ALERT_ID');
  const targetIban = required('TARGET_IBAN');
  const password = required('STAFF_PASSWORD');
  const analystWatch = new PageWatch(page);

  await page.goto('/aml-alerts');
  await signIn(page, required('ANALYST_USERNAME'), password);
  await expect(page.getByRole('heading', { name: 'Alerts', exact: true })).toBeVisible();
  await lookAt(page, 'List the alerts', 'CASEWORK');
  await followInList(page, alertId);
  await expect(page.getByText('Status: NEW')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Dismiss…' })).toHaveCount(0);
  await page.getByRole('button', { name: 'Open a case' }).click();
  await page.getByRole('button', { name: 'Yes, open a case' }).click();

  await expect(page.getByRole('heading', { name: 'Case', exact: true })).toBeVisible();
  const casePath = new URL(page.url()).pathname;
  const caseId = casePath.split('/').pop() ?? '';
  await page.getByRole('button', { name: 'Take the case' }).click();
  await page.getByRole('button', { name: 'Yes, take the case' }).click();
  await expect(page.getByText('The case is yours.')).toBeVisible();

  const alertOfTheCase = page.getByRole('link', { name: alertId.slice(0, 8) }).first();
  await alertOfTheCase.click();
  await expect(page.getByRole('heading', { name: 'Alert', exact: true })).toBeVisible();
  await expect(page.getByText(targetIban)).toHaveCount(0);
  await page.getByRole('button', { name: 'Open…', exact: true }).click();
  await page.getByLabel('Reason').selectOption('INVESTIGATION');
  await page.getByRole('button', { name: 'Open', exact: true }).click();
  await expect(page.getByText(targetIban)).toBeVisible();
  await page.getByRole('link', { name: 'case', exact: true }).click();
  await alertOfTheCase.click();
  await expect(page.getByRole('button', { name: 'Open…', exact: true })).toBeVisible();
  await expect(page.getByText(targetIban)).toHaveCount(0);

  // A reload forgets the reason, and the analyst's own case needs none.
  await page.getByRole('link', { name: 'case', exact: true }).click();
  await page.reload();
  await page.getByRole('button', { name: 'Propose closure…' }).click();
  await page.getByLabel('Reason').selectOption('LISTED_PARTY');
  await page.getByLabel('Note (').fill(CLOSURE_NOTE);
  await page.getByRole('button', { name: 'Propose closure', exact: true }).click();
  await expect(page.getByText('Closure proposed.')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Approve closure' })).toHaveCount(0);
  await analystWatch.expectCleanSession();
  analystWatch.expectNotInAddresses(targetIban);

  const supervisorContext = await browser.newContext();
  const supervisorPage = await supervisorContext.newPage();
  const supervisorWatch = new PageWatch(supervisorPage);
  await supervisorPage.goto('/aml-cases');
  await signIn(supervisorPage, required('SUPERVISOR_USERNAME'), password);
  await expect(supervisorPage.getByRole('heading', { name: 'Cases', exact: true })).toBeVisible();
  await lookAt(supervisorPage, 'List the cases', 'DECISION_REVIEW');
  await followInList(supervisorPage, caseId);
  await supervisorPage.getByRole('button', { name: 'Approve closure' }).click();
  await supervisorPage.getByRole('button', { name: 'Yes, approve closure' }).click();
  await expect(supervisorPage.getByText('Case closed.')).toBeVisible();

  await supervisorPage.getByRole('button', { name: 'Show the draft' }).click();
  await expect(supervisorPage.getByRole('heading', { name: `Alert ${alertId}` })).toBeVisible();
  await expect(supervisorPage.getByText(targetIban)).toHaveCount(0);
  const download = supervisorPage.waitForEvent('download');
  await supervisorPage.getByRole('button', { name: 'Download the evidence pack' }).click();
  expect((await download).suggestedFilename()).toBe(`case-${caseId}.zip`);
  await supervisorWatch.expectCleanSession();
  await supervisorContext.close();

  // An auditor sees no case, but opens the reasons of one from their sample; they stay on that page only.
  const auditorContext = await browser.newContext();
  const auditorPage = await auditorContext.newPage();
  const auditorWatch = new PageWatch(auditorPage);
  await auditorPage.goto(`/aml-notes?case=${caseId}`);
  await signIn(auditorPage, required('AUDITOR_USERNAME'), required('AUDITOR_PASSWORD'));
  await auditorPage.getByRole('button', { name: 'Open for AUDIT_SAMPLING' }).click();
  await expect(auditorPage.getByText(CLOSURE_NOTE)).toBeVisible();
  await expect(auditorPage.getByText(targetIban)).toHaveCount(0);
  await auditorPage.getByRole('link', { name: 'Audit trail', exact: true }).click();
  // The trail lists nothing before a reason is chosen, which is recorded with every page read (ADR-0021).
  await expect(auditorPage.locator('tbody tr')).toHaveCount(0);
  await auditorPage.getByRole('button', { name: 'List the records…' }).click();
  await auditorPage.getByLabel('Reason').selectOption('AUDIT_SAMPLING');
  await auditorPage.getByRole('button', { name: 'List the records', exact: true }).click();
  await expect(auditorPage.locator('tbody tr').first()).toBeVisible();
  await auditorPage.goBack();
  await expect(auditorPage.getByRole('button', { name: 'Open for AUDIT_SAMPLING' })).toBeVisible();
  await expect(auditorPage.getByText(CLOSURE_NOTE)).toHaveCount(0);
  await auditorWatch.expectCleanSession();
  await auditorContext.close();
});
