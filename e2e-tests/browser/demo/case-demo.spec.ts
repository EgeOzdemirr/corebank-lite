import { expect, test } from '@playwright/test';
import {
  caption,
  confirm,
  keepScene,
  LOOK_MS,
  openList,
  RESULT_MS,
  secondsSince,
  signIn,
} from './scene';

/**
 * The README's demo: one monitored case from its alert to the question who looked at it, one scene per test, each with
 * its own video. scripts/demo-gif.sh joins them into docs/demo/demo.gif. It runs on the data of scripts/demo-alerts.sh:
 * a payment to an account opened in a name from the synthetic EU sanctions list. Three people act, because nobody may
 * decide on a case they worked on, and nobody who works on cases audits them (ADR-0032). Each scene starts
 * once its sign-in is done.
 */
test.describe.configure({ mode: 'serial' });

const AML_PASSWORD = 'AML_USER_PASSWORD';
const DEMO_PASSWORD = 'DEMO_USER_PASSWORD';
/** At least 20 characters, and no party's name: the service refuses one (ADR-0032). */
const CLOSURE_NOTE = 'Synthetic: birth date and passport number equal the list entry.';

/** The payment of scripts/demo-alerts.sh to the listed name; the opening of that account is an alert as well. */
const LISTED_PAYMENT = '1,500.00';

/** The case the second scene opens. The scenes run in one worker, one after the other. */
let caseId = '';
let alertPath = '';

test('an analyst opens a sanctions alert', async ({ page }, testInfo) => {
  const startedAt = Date.now();
  await caption(page, '1. Alert: a payment to a name on a (synthetic) sanctions list');
  await page.goto('/aml-alerts');
  await signIn(page, 'amlanalyst1', AML_PASSWORD);

  await expect(page.getByRole('heading', { name: 'Alerts', exact: true })).toBeVisible();
  const sceneStart = secondsSince(startedAt);
  await openList(page, 'List the alerts', 'CASEWORK');
  const alert = page.getByRole('row').filter({ hasText: 'R05' }).filter({ hasText: LISTED_PAYMENT });
  await expect(alert).toHaveCount(1);
  await page.waitForTimeout(LOOK_MS);
  await alert.getByRole('link').first().click();
  await expect(page.getByText('Status: NEW')).toBeVisible();
  alertPath = new URL(page.url()).pathname;
  await page.waitForTimeout(RESULT_MS);
  await keepScene(page, testInfo, 1, sceneStart);
});

test('the analyst works it as a case and proposes the closure', async ({ page }, testInfo) => {
  const startedAt = Date.now();
  await caption(page, '2. Case: the analyst proposes a closure, but cannot approve it');
  await page.goto(alertPath);
  await signIn(page, 'amlanalyst1', AML_PASSWORD);

  await expect(page.getByRole('heading', { name: 'Alert', exact: true })).toBeVisible();
  await openList(page, 'Show the alert', 'CASEWORK');
  await expect(page.getByRole('button', { name: 'Open a case' })).toBeVisible();
  const sceneStart = secondsSince(startedAt);
  await confirm(page, 'Open a case', 'Yes, open a case');
  await expect(page.getByRole('heading', { name: 'Case', exact: true })).toBeVisible();
  caseId = new URL(page.url()).pathname.split('/').pop() ?? '';
  await confirm(page, 'Take the case', 'Yes, take the case');
  await expect(page.getByText('The case is yours.')).toBeVisible();
  await page.waitForTimeout(LOOK_MS / 2);
  await page.getByRole('button', { name: 'Propose closure…' }).click();
  await page.getByLabel('Reason').selectOption('LISTED_PARTY');
  await page.getByLabel('Note (').fill(CLOSURE_NOTE);
  await page.waitForTimeout(LOOK_MS);
  await page.getByRole('button', { name: 'Propose closure', exact: true }).click();
  await expect(page.getByText('Closure proposed.')).toBeVisible();
  await page.waitForTimeout(RESULT_MS);
  await keepScene(page, testInfo, 2, sceneStart);
});

test('a supervisor who has not worked on the case approves the closure', async ({
  page,
}, testInfo) => {
  const startedAt = Date.now();
  await caption(page, '3. Approval: a second person, who never worked on the case');
  await page.goto('/aml-cases');
  await signIn(page, 'amlsupervisor1', AML_PASSWORD);

  await expect(page.getByRole('heading', { name: 'Cases', exact: true })).toBeVisible();
  const sceneStart = secondsSince(startedAt);
  await openList(page, 'List the cases', 'DECISION_REVIEW');
  const waiting = page.locator(`a[title="${caseId}"]`);
  await expect(waiting).toBeVisible();
  await page.waitForTimeout(LOOK_MS);
  await waiting.click();
  await expect(page.getByRole('button', { name: 'Approve closure' })).toBeEnabled();
  await page.waitForTimeout(LOOK_MS);
  await confirm(page, 'Approve closure', 'Yes, approve closure');
  await expect(page.getByText('Case closed.')).toBeVisible();
  await page.waitForTimeout(RESULT_MS);
  await keepScene(page, testInfo, 3, sceneStart);
});

test('the closed case has an evidence pack', async ({ page }, testInfo) => {
  const startedAt = Date.now();
  await caption(page, '4. Evidence pack: its SHA-256 is in the audit trail');
  await page.goto(`/aml-cases/${caseId}`);
  await signIn(page, 'amlsupervisor1', AML_PASSWORD);

  await expect(page.getByRole('heading', { name: 'Case', exact: true })).toBeVisible();
  await openList(page, 'Show the case', 'DECISION_REVIEW');
  const button = page.getByRole('button', { name: 'Download the evidence pack' });
  await expect(button).toBeVisible();
  await button.scrollIntoViewIfNeeded();
  const sceneStart = secondsSince(startedAt);
  await page.waitForTimeout(LOOK_MS);
  const download = page.waitForEvent('download');
  await button.click();
  expect((await download).suggestedFilename()).toBe(`case-${caseId}.zip`);
  await page.waitForTimeout(RESULT_MS);
  await keepScene(page, testInfo, 4, sceneStart);
});

test('an auditor asks who looked at the case', async ({ page }, testInfo) => {
  const startedAt = Date.now();
  await caption(page, '5. Who looked at this case? …0009 is amlanalyst1, …0011 is amlsupervisor1');
  await page.goto('/audit-trail');
  await signIn(page, 'auditor1', DEMO_PASSWORD);

  await expect(page.getByRole('heading', { name: 'Audit trail' })).toBeVisible();
  const sceneStart = secondsSince(startedAt);
  await page.getByLabel('Event type').selectOption('AmlViewed');
  await page.getByLabel('About').selectOption('CASE');
  await page.getByLabel('Its id').fill(caseId);
  await page.waitForTimeout(LOOK_MS / 2);
  await page.getByRole('button', { name: 'Filter', exact: true }).click();
  await openList(page, 'List the records', 'INVESTIGATION');
  await expect(page.locator('tbody tr').first()).toBeVisible();
  await page.waitForTimeout(RESULT_MS);
  // Why they looked is in the record: the reason they had to give, never a name.
  await page.locator('tbody tr').first().getByRole('button', { name: 'Show' }).click();
  await page.waitForTimeout(RESULT_MS + LOOK_MS);
  await keepScene(page, testInfo, 5, sceneStart);
});
