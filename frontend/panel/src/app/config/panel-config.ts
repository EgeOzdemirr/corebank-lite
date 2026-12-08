/**
 * Where the panel finds Keycloak. Read at start-up from the server that serves the panel, so one image runs in every
 * environment without a rebuild (ADR-0022).
 */
export interface PanelConfig {
  readonly keycloakUrl: string;
  readonly realm: string;
  readonly clientId: string;
}

export const PANEL_CONFIG_PATH = '/config.json';

const KEYCLOAK_NAME_PATTERN = /^[A-Za-z0-9_-]{1,64}$/;
const WEB_PROTOCOLS: readonly string[] = ['http:', 'https:'];

export class PanelConfigError extends Error {
  override readonly name = 'PanelConfigError';
}

export type ConfigFetcher = (path: string, init: RequestInit) => Promise<Response>;

export async function loadPanelConfig(fetchConfig: ConfigFetcher): Promise<PanelConfig> {
  const response = await fetchConfig(PANEL_CONFIG_PATH, { cache: 'no-store' });
  if (!response.ok) {
    throw new PanelConfigError(`${PANEL_CONFIG_PATH} answered with status ${response.status}`);
  }
  return parsePanelConfig(await response.json());
}

export function parsePanelConfig(candidate: unknown): PanelConfig {
  if (typeof candidate !== 'object' || candidate === null) {
    throw new PanelConfigError(`${PANEL_CONFIG_PATH} is not a JSON object`);
  }
  const fields = candidate as Record<string, unknown>;
  return {
    keycloakUrl: webAddress(fields['keycloakUrl'], 'keycloakUrl'),
    realm: keycloakName(fields['realm'], 'realm'),
    clientId: keycloakName(fields['clientId'], 'clientId'),
  };
}

function webAddress(value: unknown, field: string): string {
  const address = typeof value === 'string' && URL.canParse(value) ? new URL(value) : undefined;
  if (address === undefined || !WEB_PROTOCOLS.includes(address.protocol)) {
    throw new PanelConfigError(`${field} must be an http or https address`);
  }
  return address.href.replace(/\/$/, '');
}

function keycloakName(value: unknown, field: string): string {
  if (typeof value !== 'string' || !KEYCLOAK_NAME_PATTERN.test(value)) {
    throw new PanelConfigError(`${field} must be 1 to 64 letters, digits, '-' or '_'`);
  }
  return value;
}
