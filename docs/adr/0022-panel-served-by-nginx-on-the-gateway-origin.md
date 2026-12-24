# ADR-0022: The panel is served by nginx, which forwards the gateway's paths and reads its settings at start-up

- **Status:** Accepted
- **Date:** 2026-12-08

## Context

The management panel (week 5) is an Angular single-page application for staff. Staff sign in with the public
client `corebank-panel`, authorization code and PKCE (ADR-0020). The skeleton has to settle how the panel reaches
the rest of the system before any page is built on it:

- **Where it is served from, and by what.** An Angular build is static files.
- **How it reaches the gateway** (`8083`, ADR-0015). The gateway has no CORS configuration, so a browser on another
  origin cannot call it.
- **How it learns where Keycloak is.** The address differs between a developer machine, the end-to-end tests and
  production. Building it into the bundle would mean one image per environment.
- **What a script in the page could do.** keycloak-js keeps the tokens in memory (ADR-0020). A script injected into
  the page could still read them, so what the page may load and where it may send data is part of the token's
  protection.

## Decision

**A static build served by nginx as an unprivileged user.** `frontend/panel/Dockerfile` builds the panel with Node
24.23 and copies the result into `nginxinc/nginx-unprivileged:1.30.6-alpine`. nginx runs as uid 101 on port 8080 and
never as root. docker compose also runs the container:

- read-only, with temporary file systems only for nginx's generated configuration and `/tmp`;
- with every Linux capability dropped and `no-new-privileges`;
- on the host's loopback interface only, at `http://localhost:4200` (`PANEL_HOST_PORT`).

**The gateway on the panel's own origin.** nginx forwards `/api/` and `/audit/` to the gateway (`PANEL_GATEWAY_URL`;
in compose `http://gateway:8083`, the gateway's container, ADR-0024). It drops any cookie on the way: the panel
authenticates with its bearer token only. Because of this:

- The browser sees a single origin, so the gateway needs no CORS rules.
- The panel's HTTP client adds the access token only to relative URLs under `/api/` and `/audit/`. A request to any
  other address never carries the token, even one whose path looks the same.
- keycloak-angular refreshes the token before such a request when it is about to expire.

The services keep their own token checks; the panel's route guard only keeps people away from pages whose data they
would be refused.

**Settings read when the container starts.** nginx answers `/config.json` with the Keycloak address, realm and
client id, and the response is never cached. The values come from `PANEL_KEYCLOAK_URL` (required),
`PANEL_KEYCLOAK_REALM` and `PANEL_KEYCLOAK_CLIENT_ID` (defaults `corebank` and `corebank-panel`). The panel fetches
the file before Angular starts. `PANEL_DNS_RESOLVER` (default Docker's DNS, `127.0.0.11`) resolves the gateway's name
per request, so a recreated gateway container is reached at its new address (ADR-0024 amendment).

- If the file is missing or malformed, the panel shows a plain-text error instead of starting.
- A start-up script stops the container before nginx starts when a setting is missing or is anything but a plain
  address or name. A quote, space, semicolon or second line could otherwise change the security policy or the JSON.

**A strict content security policy, with a new nonce for every response:**

- Scripts load only from the panel's origin, and nothing inline runs.
- Requests go only to the panel's origin and to Keycloak. Frames may come only from Keycloak, and no one may frame
  the panel.
- Forms submit only to the panel's origin. There are no plugins and no `<base>` change.
- Styles come from the origin or carry the response's nonce. nginx writes the nonce, `$request_id`, into the policy
  and into the page's `ngCspNonce`. Angular gives it to the component styles it adds, so `'unsafe-inline'` is not
  needed.
- The build does not inline critical CSS, because that uses an inline event handler.
- It has no subresource integrity either, because that adds an inline import map. All scripts come from the panel's
  own origin anyway.

Every response also carries:

- `X-Content-Type-Options: nosniff`;
- `X-Frame-Options: DENY`;
- `Referrer-Policy: no-referrer`;
- `Cross-Origin-Opener-Policy: same-origin`;
- a `Permissions-Policy` that turns off camera, microphone, location and payment.

nginx does not name its version.

**Caching.** Scripts and styles have their content hash in the name, so they are cached as immutable for a year.
`index.html` is revalidated on every load, so a new release takes effect on the next visit. Any other path serves
`index.html`, and the router shows the page.

**Writes: one Idempotency-Key per action, confirmed first, answer read for its status.** The panel's actions are
approving or rejecting a transfer, requesting a reversal, and approving or rejecting a reversal. They follow ADR-0006
and ADR-0016:

- Each action gets a random key (`crypto.randomUUID()`), kept in memory for that action. When the outcome is unknown
  (no answer, a 5xx, or `IDEMPOTENCY_REQUEST_IN_PROGRESS`), the next attempt sends the same key. The service then
  answers with the first result instead of acting twice. A definite answer, success or refusal, ends the action: a
  later attempt is a new one with a new key.
- A decision asks once more before it is sent; the question names the amount.
- The answer's status decides what the person is told. An approval answered 200 can still be `FAILED` with its code,
  and 202 means the posting outcome is not known yet. A refusal is explained from its `errorCode`, never from the
  response's text. The list is read again after every answer.
- A reversal request offers only the fixed reason codes, never free text.
- Buttons appear only for the roles the service accepts: decisions for `TRANSFER_APPROVE`, reversal requests for
  `TRANSFER_REVERSE` on posted transfers. The service still enforces every rule, including that the maker, the
  requester and the transfer's checker cannot decide.

**Session in the browser.** keycloak-js starts with `login-required` and PKCE S256, with no login iframe (it needs
third-party cookies). keycloak-angular's auto-refresh signs the person out after 30 minutes without activity, the
realm's idle session time (ADR-0012). Sign-out ends the Keycloak session too.

**Stack and licences.** All dependencies are pinned in `package-lock.json`:

| Package | Version | Licence |
| --- | --- | --- |
| Angular | 22.3 (standalone components, zoneless, signals) | MIT |
| keycloak-angular | 22.0.0 | MIT |
| keycloak-js | 26.2.5 | Apache-2.0 |
| RxJS | 7.8 | Apache-2.0 |
| tslib | 2 | 0BSD |
| TypeScript | 6.0, `strict` and strict templates (development only) | Apache-2.0 |
| Vitest | 5, with jsdom (development only) | MIT |
| Prettier | 3 (development only) | MIT |
| nginx-unprivileged image | 1.30.6-alpine | Apache-2.0 |

**The CI job "Panel (Angular)"** runs on its own, without Maven:

1. checks the formatting with Prettier;
2. runs the unit tests;
3. builds for production;
4. fails on a known high or critical vulnerability in the runtime dependencies (`npm audit --omit=dev`);
5. builds the image and runs `scripts/smoke-test.sh` on it.

The smoke test checks:

- the configuration, the headers, and a nonce that differs between two responses and matches the page;
- the caching rules, the page fallback, and that both gateway paths are forwarded;
- the uid;
- that the container refuses to start without its settings or with a malformed address.

## Options considered

| Option | For | Against |
| --- | --- | --- |
| **nginx on the gateway's paths, settings at start-up (chosen)** | One origin: no CORS, and the token goes to the panel's origin only; one image for every environment; headers and caching in one reviewed file | One more container; the gateway's address is set in two places (compose and `.env`) |
| CORS on the gateway for the panel's origin | No proxy | Each environment's panel origin in the gateway's configuration; preflight requests on every write; the token leaves for a second origin |
| The gateway serves the panel | One process | Mixes static content and caching into the security component; a panel release needs a gateway release |
| Keycloak address built into the bundle (Angular environments) | No runtime file | One build per environment, so the image that was tested is not the one that runs |
| `style-src 'unsafe-inline'` | No nonce handling | An injected style can still exfiltrate data through selectors and URLs; the nonce costs one `sub_filter` |
| Tokens in session storage, or a silent check-sso iframe | Survives a reload without a redirect | Any script in the page can read storage; the iframe needs third-party cookies, which browsers block |

## Consequences

- **Running the panel.** `docker compose up -d` builds and starts it. The gateway and the services still run on the
  host (week 6 moves them into compose). `COREBANK_PANEL_URL`, Keycloak's only allowed redirect (ADR-0020), must
  stay equal to the panel's address; with `PANEL_HOST_PORT` changed, both change.
- **Developing the panel.** `npm start` in `frontend/panel` serves it at `http://localhost:4200` with live reload.
  The dev server forwards `/api/` and `/audit/` to the gateway (`proxy.conf.json`), and a development build reads
  `dev/config.json` instead of nginx's answer. Angular 22.3 needs Node 24.15 or later (`.nvmrc` pins 24.23).
  Without it, the same commands run in the `node:24.23.0-alpine` container.
- **Adding a page.** A new page is an entry in `navigation.ts` with the staff roles that may use it; the menu and
  the route guard (`requireAnyRole`) both read it. Its data comes from the gateway through the HTTP client, so the
  token handling above applies without further code. The roles are those whose answer from the service is the full
  list: an auditor would get an empty account list and only their own transfers, so they see neither page.
  A page path must not start with a gateway path (`/api/`, `/audit/`), or nginx and the dev server would send it to
  the gateway; the audit trail is therefore `/audit-trail`, and a unit test checks every page path.
- **Adding a staff role.** A new staff role is added to `STAFF_ROLES` as well as to the realm (ADR-0020). A unit test
  compares the list with the realm's scope mapping for `corebank-panel`.
- **Production.** It needs HTTPS in front of nginx, with HSTS there. The policy's Keycloak address is then an
  `https://` origin.
- **Browser test.** `PanelBrowserE2EIT` builds this image in the end-to-end suite and runs a Playwright flow
  (`e2e-tests/browser`): a checker signs in with PKCE and approves a transfer from the approval queue, against the real
  gateway, services and Keycloak. `AmlCaseBrowserE2EIT` runs a second one the same way (P4, 2026-12-24): an analyst
  makes a case of an alert and a supervisor closes it, and opened parties are gone once their page is left. The browser shares the panel container's network, so the panel is on `localhost`, a
  secure context as at `http://localhost:4200`; keycloak-js needs Web Crypto for PKCE, which browsers offer only
  there. The Dockerfile copies the settings script without `--chmod`, because Testcontainers builds without BuildKit;
  git keeps the script executable.
