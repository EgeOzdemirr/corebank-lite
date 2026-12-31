import { join } from 'node:path';
import { expect, Locator, Page, test, TestInfo } from '@playwright/test';
import { openList, required, signIn } from './scene';

/**
 * The README's pictures, after the scenes of case-demo.spec.ts: the closed case, the control report and the dashboard,
 * with synthetic data only. The last one is taken apart from them (tag @repository): ITGC-CM-01 over this repository's
 * own changes on GitHub, which are public.
 */
const GRAFANA_URL = process.env['DEMO_GRAFANA_URL'] ?? 'http://grafana:3000';
/** What the dashboard shows: the demo's own minutes, not the day before them. */
const DASHBOARD_RANGE = 'from=now-20m&to=now';
/** High enough for every panel: Grafana loads one only once it is on the screen. */
const DASHBOARD_SIZE = { width: 1440, height: 1720 };
const PANELS_LOAD_MS = 8_000;
const MARGIN = 24;
/** The controls' latest results are metrics once a minute; until then the dashboard shows the run before. */
const METRICS_WAIT_MS = 180_000;
/** Has nothing to test before the demo's case is closed, and is effective after it. */
const CONTROL_OF_CLOSED_CASES = 'ITGC-APP-02';

async function keep(page: Page, testInfo: TestInfo, name: string, fullPage: boolean): Promise<void> {
  await page.screenshot({ path: join(testInfo.project.outputDir, `${name}.png`), fullPage });
}

/** The page from its top to the end of an element, without the empty rest of the screen. */
async function keepDownTo(
  page: Page,
  testInfo: TestInfo,
  name: string,
  last: Locator,
): Promise<void> {
  const box = await last.boundingBox();
  const width = page.viewportSize()?.width;
  if (!box || !width) {
    throw new Error(`nothing to take a picture of for ${name}`);
  }
  await page.screenshot({
    path: join(testInfo.project.outputDir, `${name}.png`),
    clip: { x: 0, y: 0, width, height: box.y + box.height + MARGIN },
  });
}

test('the closed case', async ({ page }, testInfo) => {
  await page.goto('/aml-cases?status=CLOSED');
  await signIn(page, 'amlsupervisor1', 'AML_USER_PASSWORD');
  await openList(page, 'List the cases', 'DECISION_REVIEW');
  await page.locator('tbody a').first().click();
  await expect(page.getByRole('button', { name: 'Download the evidence pack' })).toBeVisible();
  await keep(page, testInfo, 'case', true);
});

test('the control report', async ({ page }, testInfo) => {
  await page.goto('/itgc-controls');
  await signIn(page, 'itgcreviewer1', 'ITGC_USER_PASSWORD');
  await expect(page.locator('tbody tr').first()).toBeVisible();
  await keep(page, testInfo, 'controls', true);
});

test('the dashboard', async ({ page }, testInfo) => {
  test.setTimeout(METRICS_WAIT_MS * 2);
  await page.setViewportSize(DASHBOARD_SIZE);
  await page.goto(`${GRAFANA_URL}/login`);
  await page.locator('input[name=user]').fill('admin');
  await page.locator('input[name=password]').fill(required('GRAFANA_ADMIN_PASSWORD'));
  await page.locator('button[type=submit]').click();
  await expect(page).not.toHaveURL(/\/login/);
  const control = page.getByRole('row').filter({ hasText: CONTROL_OF_CLOSED_CASES });
  await expect(async () => {
    await page.goto(`${GRAFANA_URL}/d/corebank-p4?${DASHBOARD_RANGE}&kiosk`);
    await expect(control).toContainText('EFFECTIVE', { timeout: PANELS_LOAD_MS });
  }).toPass({ timeout: METRICS_WAIT_MS });
  await page.waitForTimeout(PANELS_LOAD_MS);
  await keep(page, testInfo, 'dashboard', false);
});

test('the changes of this repository', { tag: '@repository' }, async ({ page }, testInfo) => {
  await page.goto('/itgc-controls/ITGC-CM-01');
  await signIn(page, 'itgcreviewer1', 'ITGC_USER_PASSWORD');
  await expect(page.locator('tbody a').first()).toBeVisible();
  await keepDownTo(page, testInfo, 'change-management', page.locator('table'));
  await page.locator('tbody a').first().click();
  await expect(page.getByRole('heading', { name: 'Findings', exact: true })).toBeVisible();
  await keep(page, testInfo, 'change-management-run', false);
});
