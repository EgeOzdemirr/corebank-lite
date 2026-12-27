import { writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { expect, Page, test, TestInfo } from '@playwright/test';

/**
 * The README's demo, one scene per test, each with its own video: scripts/demo-gif.sh joins them into
 * docs/demo/demo.gif. It runs on the data of scripts/demo-data.sh: one transfer above the approval threshold and one
 * posted transfer to reverse. Every scene signs in as another person, because one person may not hold two of these
 * roles (ADR-0012). The first scene shows the PKCE sign-in; the others start once their sign-in is done.
 */
test.describe.configure({ mode: 'serial' });

/** Long enough to read a caption or see a result, short enough to keep the GIF within about 35 seconds. */
const LOOK_MS = 2_000;
const RESULT_MS = 2_800;
const TYPING_DELAY_MS = 60;
const MILLISECONDS_PER_SECOND = 1_000;
const REVERSIBLE_AMOUNT = '750.00';
const REVERSAL_REASON = 'DUPLICATE_TRANSFER';
const VIEW_REASON = 'TRANSACTION_REVIEW';

function required(name: string): string {
  const value = process.env[name];
  if (!value) {
    throw new Error(`${name} is not set`);
  }
  return value;
}

/**
 * A caption at the bottom of every page of the scene, Keycloak's included. It sits outside the application's own
 * elements, takes no clicks and is set through the style object, which every content security policy here allows.
 */
async function caption(page: Page, text: string): Promise<void> {
  await page.addInitScript((captionText: string) => {
    const show = (): void => {
      const element = document.createElement('div');
      element.textContent = captionText;
      const style: Record<string, string> = {
        position: 'fixed',
        left: '50%',
        bottom: '18px',
        transform: 'translateX(-50%)',
        'z-index': '2147483647',
        'pointer-events': 'none',
        padding: '8px 18px',
        'border-radius': '6px',
        background: 'rgba(17, 24, 39, 0.85)',
        color: '#ffffff',
        'font-family': "'Liberation Sans', sans-serif",
        'font-size': '20px',
        'font-weight': '700',
        'white-space': 'nowrap',
      };
      Object.entries(style).forEach(([name, value]) => element.style.setProperty(name, value));
      document.documentElement.appendChild(element);
    };
    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', show);
    } else {
      show();
    }
  }, text);
}

/** Signs in on Keycloak's page; only dots of the password are ever on screen. */
async function signIn(page: Page, username: string): Promise<void> {
  await page.locator('#username').pressSequentially(username, { delay: TYPING_DELAY_MS });
  await page.locator('#password').fill(required('DEMO_USER_PASSWORD'));
  await page.waitForTimeout(LOOK_MS / 2);
  await page.locator('#kc-login').click();
}

/** Keeps the scene's video and the second at which the GIF starts it (after a sign-in it leaves out). */
async function keepScene(page: Page, testInfo: TestInfo, scene: number, startSeconds: number): Promise<void> {
  const video = page.video();
  await page.close();
  if (!video) {
    throw new Error('the scene has no video');
  }
  const directory = testInfo.project.outputDir;
  await video.saveAs(join(directory, `scene-${scene}.webm`));
  await writeFile(join(directory, `scene-${scene}.start`), startSeconds.toFixed(2));
}

/** Staff say why before a list opens; the reason is recorded with every page of it (ADR-0037). */
async function openList(page: Page, button: string): Promise<void> {
  await page.getByRole('button', { name: `${button}…` }).click();
  await page.getByLabel('Reason').selectOption(VIEW_REASON);
  await page.waitForTimeout(LOOK_MS / 2);
  await page.getByRole('button', { name: button, exact: true }).click();
}

function secondsSince(startedAt: number): number {
  return (Date.now() - startedAt) / MILLISECONDS_PER_SECOND;
}

test('a second person approves a transfer above the threshold', async ({ page }, testInfo) => {
  await caption(page, 'Maker-checker: a second person approves a large transfer');
  await page.goto('/approvals');
  await signIn(page, 'checker1');

  await expect(page.getByRole('heading', { name: 'Transfers waiting for approval' })).toBeVisible();
  const row = page.getByRole('row').filter({ has: page.getByRole('button', { name: 'Approve' }) });
  await expect(row).toHaveCount(1);
  await page.waitForTimeout(LOOK_MS);
  await row.getByRole('button', { name: 'Approve' }).click();
  await page.waitForTimeout(LOOK_MS / 2);
  await row.getByRole('button', { name: 'Yes, approve' }).click();
  await expect(page.getByText('Approved and posted')).toBeVisible();
  await page.waitForTimeout(RESULT_MS);
  await keepScene(page, testInfo, 1, 0);
});

test('a reversal is requested with a fixed reason code', async ({ page }, testInfo) => {
  const startedAt = Date.now();
  await caption(page, 'Reversal requested with a fixed reason code');
  await page.goto('/transfers');
  await signIn(page, 'reverser1');

  await expect(page.getByRole('heading', { name: 'Transfers', exact: true })).toBeVisible();
  const sceneStart = secondsSince(startedAt);
  await openList(page, 'List the transfers');
  const row = page.getByRole('row').filter({ hasText: REVERSIBLE_AMOUNT });
  await expect(row).toHaveCount(1);
  await page.waitForTimeout(LOOK_MS);
  await row.getByRole('button', { name: 'Reverse…' }).click();
  await page.waitForTimeout(LOOK_MS / 2);
  await row.getByRole('combobox').selectOption(REVERSAL_REASON);
  await page.waitForTimeout(LOOK_MS / 2);
  await row.getByRole('button', { name: 'Request reversal' }).click();
  await expect(page.getByText('Reversal requested.')).toBeVisible();
  await page.waitForTimeout(RESULT_MS);
  await keepScene(page, testInfo, 2, sceneStart);
});

test('a different checker approves the reversal', async ({ page }, testInfo) => {
  const startedAt = Date.now();
  await caption(page, 'A different checker approves the reversal');
  await page.goto('/reversals');
  await signIn(page, 'checker2');

  await expect(page.getByRole('heading', { name: 'Reversals', exact: true })).toBeVisible();
  const sceneStart = secondsSince(startedAt);
  await openList(page, 'List the reversals');
  const row = page.getByRole('row').filter({ hasText: REVERSAL_REASON });
  await expect(row).toHaveCount(1);
  await page.waitForTimeout(LOOK_MS);
  await row.getByRole('button', { name: 'Approve' }).click();
  await page.waitForTimeout(LOOK_MS / 2);
  await row.getByRole('button', { name: 'Yes, approve' }).click();
  await expect(row.getByRole('button', { name: 'Approve' })).toHaveCount(0);
  // An approved reversal is posted at once: its compensating posting moved the money back (ADR-0009).
  await expect(row).toContainText('POSTED');
  await page.waitForTimeout(RESULT_MS);
  await keepScene(page, testInfo, 3, sceneStart);
});

test('the audit trail is masked and its hash chain verifies', async ({ page }, testInfo) => {
  const startedAt = Date.now();
  await caption(page, 'Audit trail: read for a recorded reason, masked, hash chain verified');
  await page.goto('/audit-trail');
  await signIn(page, 'auditor1');

  await expect(page.getByRole('heading', { name: 'Audit trail' })).toBeVisible();
  const sceneStart = secondsSince(startedAt);
  await page.getByRole('button', { name: 'List the records…' }).click();
  await page.waitForTimeout(LOOK_MS / 2);
  await page.getByLabel('Reason').selectOption('AUDIT_SAMPLING');
  await page.waitForTimeout(LOOK_MS / 2);
  await page.getByRole('button', { name: 'List the records', exact: true }).click();
  await expect(page.getByRole('row').nth(1)).toBeVisible();
  await page.waitForTimeout(LOOK_MS);
  await page.getByRole('button', { name: 'Verify the chain' }).click();
  await expect(page.getByText(/VALID; records checked/)).toBeVisible();
  await page.waitForTimeout(LOOK_MS);
  // The newest record's message, as an auditor sees it: IBANs down to their last four digits, names to initials.
  await page.getByRole('row').nth(1).getByRole('button', { name: 'Show' }).click();
  await page.waitForTimeout(RESULT_MS);
  await keepScene(page, testInfo, 4, sceneStart);
});
