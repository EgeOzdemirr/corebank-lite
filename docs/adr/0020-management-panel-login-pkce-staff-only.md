# ADR-0020: The management panel logs staff in with its own public client, authorization code and PKCE

- **Status:** Accepted
- **Date:** 2026-12-08

## Context

Week 5 adds a management panel in the browser (Angular, project guide): accounts, transfers, the approval queue,
reversal requests and the audit viewer. It is for staff only (week 5 decision K2); customers have no panel.

The realm has two clients so far (ADR-0012, ADR-0013): `corebank-cli`, a public client with the password grant for
scripts and the end-to-end tests (development only), and `transfer-service`, a confidential client with its own
service account. Neither fits a browser application:

- A single-page application cannot keep a secret: anything in its code or memory can be read by its user, and by
  any script that runs in the page.
- The password grant hands the user's password to the application instead of to Keycloak, which defeats a second
  factor and the login events, and it is deprecated by OAuth 2.0 Security Best Current Practice.
- A person's token from `corebank-cli` carries every role the person holds, including `TRANSFER_CREATE` and
  `customer_id` for customers.

## Decision

**A public client `corebank-panel` with the authorization code flow and PKCE S256, and nothing else.** No implicit
flow, no password grant, no service account, no device or CIBA grant. Keycloak refuses an authorization request
without an S256 challenge and a code exchange without the matching verifier, so an intercepted code is useless.
Redirects and the allowed web origin are only the panel's own address, `COREBANK_PANEL_URL` (default
`http://localhost:4200`, set in docker compose), so Keycloak never sends a code anywhere else.

**Tokens for the gateway and the services, as with the command-line client.** The panel calls the gateway with the
user's access token, which the gateway passes on; the token names the gateway and the three services as audiences
(ADR-0012, ADR-0015). Its default scopes are `basic` and `roles` only: no name, no e-mail, and no `customer_id`,
which belongs to customers.

**Staff only, enforced by Keycloak twice:**

- *What a token may carry.* The client does not get the person's full scope (`fullScopeAllowed: false`); its scope
  mappings are the roles that have work in the panel: `TRANSFER_APPROVE`, `TRANSFER_REVERSE`, `ACCOUNT_ADMIN`,
  `AUDIT_READ`, and since the AML screens (ADR-0032) `AML_ANALYST` and `AML_SUPERVISOR`, and since the
  control reports and access reviews (ADR-0033) `ITGC_REVIEWER` and `INFOSEC_OFFICER`. A panel token never carries
  `TRANSFER_CREATE`, `USER_ADMIN` or `LEDGER_POSTING`, whatever the person holds. `USER_ADMIN` is left out on purpose:
  user administration happens in Keycloak's own console.
- *Who may log in.* The client overrides the browser flow with "panel browser": the person is identified (an
  existing session or the user name and password form), then a conditional step whose conditions are "does not hold"
  each panel role ends in "deny access" with the message "Only staff can sign in to the management panel." A
  customer or the user administrator never reaches the panel, and the refusal is a login error event. A test checks
  that the flow's roles and the scope mapping are the same set, so a new panel role cannot be added to one alone.

**Refresh tokens are single use** (`revokeRefreshToken`, no reuse) for the whole realm: a refresh token copied from a
browser stops working as soon as the panel has used it. The command-line client and the service account do not use
refresh tokens, so nothing else changes. Access tokens keep their 5 minutes and sessions their 30 minutes idle and 10
hours at most (ADR-0012).

**In the browser: keycloak-angular 22 and keycloak-js 26 (decision K4).** keycloak-angular 22.0.0 declares support
for Angular 22, the current release, so the fallback to angular-oauth2-oidc is not needed. keycloak-js runs the code
flow with PKCE, keeps the tokens in memory only (never in local or session storage) and refreshes them before they
expire. Licences: keycloak-angular MIT, keycloak-js Apache-2.0. Both are added with the panel skeleton (PR 12), which
also decides how the panel reaches the gateway.

## Options considered

| Option | For | Against |
| --- | --- | --- |
| **Public client, code flow with PKCE, staff-only scope and login flow (chosen)** | The current best practice for browser applications; Keycloak enforces who logs in and what the token carries; no secret to protect | A refresh token lives in the browser's memory (mitigated by rotation and the short session) |
| Confidential client behind a backend for the frontend | No token in the browser at all | One more service to build, run and secure in P1, with sessions of its own; out of proportion for an internal panel |
| Reuse `corebank-cli` | Nothing to configure | Password grant in a browser; every role of the person in the token; disabled in production anyway |
| Implicit flow | Simple | Tokens in the URL; removed by OAuth 2.1 |
| Check the roles only in the panel | No Keycloak configuration | A customer would still get a valid token for the gateway through the panel's client; the check would be in code anyone can change in the browser |
| Scope mappings only, no login refusal | One mechanism | A customer could still log in and receive a token without roles; the refusal at the form is clearer and leaves an event |

## Consequences

- A new role with work in the panel must be added to the scope mappings and to the login flow; `RealmExportE2EIT`
  fails if they differ.
- In production the panel's flow also needs the second factor for staff (ADR-0012) and an HTTPS address.
- `PanelLoginE2EIT` logs in through the real login form: staff get tokens with their own panel role only, a customer
  and the user administrator are refused, a code without its verifier, the password grant, a foreign redirect and a
  reused refresh token are rejected, and the gateway accepts a panel token.
- The development realm is still imported on every start, so a changed `COREBANK_PANEL_URL` takes effect when the
  Keycloak container is recreated.
