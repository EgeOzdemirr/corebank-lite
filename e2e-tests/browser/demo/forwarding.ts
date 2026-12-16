import { createConnection, createServer, Server } from 'node:net';

/**
 * Forwards localhost:4200 to the panel and localhost:8180 to Keycloak inside the demo's network, so the browser uses
 * the addresses a person's browser uses: the realm sends a login back only to the panel's address (ADR-0020), and the
 * tokens' issuer is Keycloak's public address (KC_HOSTNAME), which the services check.
 */
const FORWARDS = [
  { localPort: 4200, target: process.env['DEMO_PANEL_ADDRESS'] ?? 'panel:8080' },
  { localPort: 8180, target: process.env['DEMO_KEYCLOAK_ADDRESS'] ?? 'keycloak:8080' },
];
const LOOPBACK = '127.0.0.1';

function forward(localPort: number, target: string): Promise<Server> {
  const [host, port] = target.split(':');
  const server = createServer((client) => {
    const upstream = createConnection({ host, port: Number(port) });
    client.pipe(upstream).pipe(client);
    client.on('error', () => upstream.destroy());
    upstream.on('error', () => client.destroy());
  });
  return new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(localPort, LOOPBACK, () => resolve(server));
  });
}

export default async function startForwarding(): Promise<() => Promise<void>> {
  const servers = await Promise.all(FORWARDS.map(({ localPort, target }) => forward(localPort, target)));
  return async () => {
    await Promise.all(servers.map((server) => new Promise((resolve) => server.close(resolve))));
  };
}
