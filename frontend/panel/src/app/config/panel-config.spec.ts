import {
  loadPanelConfig,
  PANEL_CONFIG_PATH,
  PanelConfigError,
  parsePanelConfig,
} from './panel-config';

const VALID = {
  keycloakUrl: 'http://localhost:8180/',
  realm: 'corebank',
  clientId: 'corebank-panel',
};

function answering(status: number, body: unknown) {
  return vi.fn(async () => new Response(JSON.stringify(body), { status }));
}

describe('panel configuration', () => {
  it('is read from the server, never from a cache, and keeps the Keycloak address without a trailing slash', async () => {
    const fetchConfig = answering(200, VALID);

    const config = await loadPanelConfig(fetchConfig);

    expect(fetchConfig).toHaveBeenCalledWith(PANEL_CONFIG_PATH, { cache: 'no-store' });
    expect(config).toEqual({
      keycloakUrl: 'http://localhost:8180',
      realm: 'corebank',
      clientId: 'corebank-panel',
    });
  });

  it('refuses to start when the server does not answer with the configuration', async () => {
    await expect(loadPanelConfig(answering(404, {}))).rejects.toThrow(
      new PanelConfigError('/config.json answered with status 404'),
    );
  });

  it.each([
    [null, '/config.json is not a JSON object'],
    [{ ...VALID, keycloakUrl: undefined }, 'keycloakUrl must be an http or https address'],
    [
      { ...VALID, keycloakUrl: 'javascript:alert(1)' },
      'keycloakUrl must be an http or https address',
    ],
    [{ ...VALID, keycloakUrl: 'localhost:8180' }, 'keycloakUrl must be an http or https address'],
    [{ ...VALID, realm: '' }, "realm must be 1 to 64 letters, digits, '-' or '_'"],
    [{ ...VALID, realm: '../master' }, "realm must be 1 to 64 letters, digits, '-' or '_'"],
    [{ ...VALID, clientId: 42 }, "clientId must be 1 to 64 letters, digits, '-' or '_'"],
  ])('rejects %j', (candidate, message) => {
    expect(() => parsePanelConfig(candidate)).toThrow(new PanelConfigError(message));
  });
});
