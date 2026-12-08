/**
 * Replaces the page with a plain message when the panel cannot start (no configuration, Keycloak unreachable). Text
 * only: the message never becomes markup.
 */
export function showStartupFailure(page: Document, error: unknown): void {
  console.error('The panel could not start', error);
  const heading = page.createElement('h1');
  heading.textContent = 'The panel could not start';
  const detail = page.createElement('p');
  detail.textContent = error instanceof Error ? error.message : 'Unknown error';
  page.body.replaceChildren(heading, detail);
}
