import { writeFile } from 'node:fs/promises';
import { join } from 'node:path';
import { Page, TestInfo } from '@playwright/test';

/** Long enough to read a caption or see a result, short enough to keep the GIF within its 50 seconds. */
export const LOOK_MS = 1_500;
export const RESULT_MS = 2_400;
const TYPING_DELAY_MS = 60;
const MILLISECONDS_PER_SECOND = 1_000;

export function required(name: string): string {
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
export async function caption(page: Page, text: string): Promise<void> {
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
        'font-size': '22px',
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
export async function signIn(page: Page, username: string, passwordName: string): Promise<void> {
  await page.locator('#username').pressSequentially(username, { delay: TYPING_DELAY_MS });
  await page.locator('#password').fill(required(passwordName));
  await page.waitForTimeout(LOOK_MS / 2);
  await page.locator('#kc-login').click();
}

/** Staff say why before a list opens; the reason is recorded with every page of it (ADR-0037, ADR-0038). */
export async function openList(page: Page, button: string, reason: string): Promise<void> {
  await page.getByRole('button', { name: `${button}…` }).click();
  await page.getByLabel('Reason').selectOption(reason);
  await page.waitForTimeout(LOOK_MS / 2);
  await page.getByRole('button', { name: button, exact: true }).click();
}

/** A click on a button that asks once more before it acts. */
export async function confirm(page: Page, label: string, answer: string): Promise<void> {
  await page.getByRole('button', { name: label, exact: true }).click();
  await page.waitForTimeout(LOOK_MS / 2);
  await page.getByRole('button', { name: answer }).click();
}

/** Keeps the scene's video and the second at which the GIF starts it (after a sign-in it leaves out). */
export async function keepScene(
  page: Page,
  testInfo: TestInfo,
  scene: number,
  startSeconds: number,
): Promise<void> {
  const video = page.video();
  await page.close();
  if (!video) {
    throw new Error('the scene has no video');
  }
  const directory = testInfo.project.outputDir;
  await video.saveAs(join(directory, `scene-${scene}.webm`));
  await writeFile(join(directory, `scene-${scene}.start`), startSeconds.toFixed(2));
}

export function secondsSince(startedAt: number): number {
  return (Date.now() - startedAt) / MILLISECONDS_PER_SECOND;
}
