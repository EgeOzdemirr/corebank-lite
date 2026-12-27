# corebank-lite management panel

Angular 22 single-page application for staff (ADR-0020, ADR-0022). Staff sign in through Keycloak with the
authorization code flow and PKCE; the panel calls the gateway on its own origin with the access token.

## Run it

With docker compose (from the repository root), at <http://localhost:4200>:

```bash
docker compose up -d --build panel
```

For development with live reload, Node 24.15 or later (`.nvmrc`):

```bash
npm ci
npm start      # http://localhost:4200, /api/ and /audit/ forwarded to the gateway on localhost:8083
```

Keycloak (`docker compose up -d keycloak`) and the gateway with the services must be running. Sign in as one of the
realm's staff users (`checker1`, `reverser1`, `accountadmin1`, `auditor1`); customers are refused (ADR-0020).

Without a recent enough Node, run the same commands in a container, e.g.
`docker run --rm -v "$PWD":/panel -w /panel node:24.23.0-alpine npm test`.

## Check it

```bash
npm run format:check   # Prettier
npm test               # unit tests (Vitest)
npm run build          # production build in dist/panel/browser
docker build -t corebank-panel:local . && scripts/smoke-test.sh corebank-panel:local
```

CI runs all of them in the job "Panel (Angular)".

## Layout

- `src/main.ts` reads `/config.json` (nginx's answer, or `dev/config.json` in a development build), then starts
  Angular.
- `src/app/auth/`: the staff roles, the signed-in session and the route guard `requireAnyRole`.
- `src/app/navigation.ts`: the pages and the roles that open them; the menu and the routes both use it.
- `src/app/accounts/`, `src/app/transfers/`: the lists, each with the shape of its service's response. They load
  with `httpResource` and keep the page and filter in the address bar. Accounts, transfers and reversals are listed only
  after a reason is chosen (`src/app/shared/view-reason.ts`), which is recorded with every page (ADR-0037).
- `src/app/approvals/`, `src/app/reversals/`: the checkers' queue and the reversal queue. The checkers' queue does not
  ask: its reason is always `TRANSACTION_REVIEW`.
- `src/app/audit/`: the audit trail and the chain verification. Its page path is `/audit-trail`, because `/audit/`
  belongs to the gateway; a test checks every page path against the gateway paths and `proxy.conf.json`.
- `src/app/aml/`: alerts, cases, dismissal reviews, the sanctions whitelist and a customer's risk score (ADR-0032).
  `aml-views.ts` holds the reason for looking, in memory only: a list asks for it on every visit, and what is opened from
  it takes it along (ADR-0038).
  `aml-actions.ts` sends the decisions, `reason-form.ts` asks for a reason code and a note.
- `src/app/transfers/transfer-decisions.ts`: every write on transfers and reversals, with its Idempotency-Key and the reading of the answer.
- `src/app/shared/`: paging, error messages (never a response body), amounts (decimal strings only grouped by
  thousands), the confirming button and the Idempotency-Keys.
- `src/app/app.config.ts`: Keycloak, the token for gateway calls only, the router.
- `nginx/`: the server configuration and security headers, filled in from `PANEL_*` variables at start-up.
- `docker/05-require-panel-settings.sh`: refuses to start with a missing or malformed setting.
