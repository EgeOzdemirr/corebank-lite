# ADR-0012: Identity comes from Keycloak; the actor is the token's subject, roles are fixed and separated

- **Status:** Accepted
- **Date:** 2026-12-04

## Context

Until now the acting user was a plain `X-Actor-User-Id` header that any caller could set, and account-service fell
back to `anonymous` or `system` without one. Maker-checker, the actor in every event envelope and the later
transaction monitoring component (P4) all depend on knowing who acted, so the actor has to come from something a
caller cannot forge. P4's IT general controls also need stable role names, a record of who logged in and who changed
which user or role, and roles that one person must not hold together (segregation of duties).

## Decision

**Keycloak 26.8.2 is the identity provider.** The realm `corebank` lives in the repository as
`infra/keycloak/realm-export.json` and is imported on every start of the development container, so the file is the
only source of truth. Secrets are not in the file: user passwords and the client secret are `${...}` placeholders
filled from `.env`. The image is published for amd64 and arm64 (checked on the 26.8.2 manifest list).

**The actor is the token's `sub`,** the Keycloak user id (a UUID). It is not the username or e-mail: those are
personal data and can change. Tokens carry no name and no e-mail at all (the clients only have the `basic` and
`roles` scopes). A `sub` starting with `system:` is refused (401): that prefix is reserved for work the server starts
itself (ADR-0008), and only the server may produce it. `X-Actor-User-Id` is removed from every service and ignored if
sent; account-service loses its `anonymous` and `system` fallbacks and fails instead of guessing.

**Services check issuer and audience.** Every service validates the signature, `iss` (the realm URL fixed by
`KC_HOSTNAME`) and that `aud` names the service itself (`account-service`, `transfer-service`, `audit-service`), so a
token issued for one service cannot be replayed at another that does not expect it. Access tokens live 5 minutes.

**Roles are realm roles with fixed names:**

| Role | Held by | Allows |
| --- | --- | --- |
| `TRANSFER_CREATE` | customers, only through the `customers` group | create transfers from their own accounts |
| `TRANSFER_APPROVE` | staff (checker) | approve or reject transfers and reversals of other users |
| `TRANSFER_REVERSE` | staff | request the reversal of a posted transfer; a checker approves it |
| `ACCOUNT_ADMIN` | staff | open accounts, read every account |
| `USER_ADMIN` | staff | manage customer logins (see below) |
| `AUDIT_READ` | staff, auditors | verify the audit chain |
| `LEDGER_POSTING` | the `transfer-service` service account only | the internal gRPC ledger API (ADR-0013) |

**A customer is a login with a `customer_id` claim,** taken from a user profile attribute that only administrators
can see or edit. A customer may start a transfer only from an account whose owner is that customer id; reading
someone else's account or transfer answers 404, so ids cannot be probed. Staff logins have no `customer_id`, so they
cannot create transfers; staff acting for a customer is not part of P1. transfer-service learns the owner from
account-service's `CustomerAccount.customer_id` (a backward-compatible field of `ledger/v1`); an empty value, from an
account-service that predates the field or for a bank-owned account, is treated as "not this customer's", so the
check fails closed. Ownership is checked before the account's state, and before any limit is reserved.

**Endpoint rules** (introduced service by service in the following pull requests):

| Endpoint | Rule |
| --- | --- |
| `POST /api/v1/accounts` | `ACCOUNT_ADMIN` |
| `GET /api/v1/accounts/{id}` (and `/balance`, `/ledger-entries`) | `ACCOUNT_ADMIN`, with a reason and on record (ADR-0037), or the customer who owns it |
| `GET /api/v1/accounts` (list) | any authenticated user; `ACCOUNT_ADMIN` sees every account, with a reason and on record (ADR-0037), a customer their own, anyone else an empty page |
| `POST /api/v1/transfers` | `TRANSFER_CREATE`, a `customer_id`, and ownership of the source account (403 otherwise; nothing is recorded) |
| `POST /api/v1/transfers/{id}/approval`, `/rejection` | `TRANSFER_APPROVE`, not the maker |
| `GET /api/v1/transfers/{id}` | the maker; `TRANSFER_APPROVE` or `TRANSFER_REVERSE`, with a reason and on record (ADR-0037) |
| `GET /api/v1/transfers` (list) | any authenticated user; `TRANSFER_APPROVE` or `TRANSFER_REVERSE` see every transfer, with a reason and on record (ADR-0037), anyone else only the transfers they made |
| `POST /api/v1/transfers/{id}/reversals` | `TRANSFER_REVERSE` |
| `POST /api/v1/transfers/{id}/reversals/{reversalId}/approval`, `/rejection` | `TRANSFER_APPROVE`, neither the reversal's requester nor the transfer's checker (ADR-0016) |
| `GET /api/v1/transfers/{id}/reversals/{reversalId}` | `TRANSFER_APPROVE` or `TRANSFER_REVERSE`, with a reason and on record (ADR-0037); 404 for everyone else, the customer included (ADR-0016) |
| `GET /api/v1/reversals` (the reversal queue) | `TRANSFER_APPROVE` or `TRANSFER_REVERSE` (ADR-0016), with a reason and on record (ADR-0037) |
| `GET /audit/verify` | `AUDIT_READ` |
| `GET /audit/records` | `AUDIT_READ`; messages masked, every read recorded with its reason (ADR-0021) |
| gRPC `corebank.ledger.v1.LedgerService/*` | `LEDGER_POSTING` |

Anything a service does not list is denied (403). A missing or invalid token answers 401 with the RFC 6750
`WWW-Authenticate` header, a missing role 403; both are problem details with the `errorCode` `UNAUTHENTICATED` or
`FORBIDDEN`, like every other error, and never repeat what the token contained. Access is decided before a request
body is read, so a refused request leaves no trace. The API document and Swagger UI need a token as well, except on a
developer machine (a setting that is off by default). Services fetch the realm's signing keys on first use and cache
them, so a service starts while Keycloak is down; `KEYCLOAK_JWK_SET_URI` names the key endpoint when it is not under
the issuer URL.

**Segregation of duties in the realm.** Each synthetic person holds exactly one business role; in particular no one
holds `TRANSFER_CREATE` with `TRANSFER_APPROVE`, or `TRANSFER_REVERSE` with `TRANSFER_APPROVE`. Users that break
these rules on purpose arrive with P4, to prove its controls find them. `RealmExportE2EIT` checks the file for these
rules, for placeholders instead of secrets and for the event settings.

**USER_ADMIN cannot grant roles.** Keycloak's built-in `manage-users` role would let a user administrator map any
non-administrative realm role, `TRANSFER_APPROVE` included, to anyone, themselves too; built-in admin roles also skip
fine-grained permissions entirely. So `USER_ADMIN` does not get `manage-users`. It gets only `query-users` and
`query-groups` (which let the admin console list what permissions allow, nothing more), and the realm turns on
fine-grained admin permissions (v2, `adminPermissionsEnabled`) with a single permission: holders of `USER_ADMIN` may
view and manage the members of the `customers` group and create users in it. Customers get `TRANSFER_CREATE` from
the group, so a user administrator never maps a role. Tried against Keycloak 26.8.2 with a `USER_ADMIN` login:

| Attempt | Result |
| --- | --- |
| list users | only members of `customers` |
| create a user in `customers` / without a group | 201 / 403 |
| map `TRANSFER_APPROVE`, `TRANSFER_CREATE`, `USER_ADMIN` or `LEDGER_POSTING` to a customer or to themselves | 403 |
| add themselves or a checker to `customers` | 403 |
| reset a checker's password / impersonate a customer | 403 / 403 |
| change the roles of the `customers` group, the realm settings, the clients; read admin events | 403 |
| reset a customer's password, edit a customer's attributes, delete a customer | allowed |

Staff logins and their roles are managed only by the realm administrator.

**Login and admin events are recorded,** for P4's access reviews: user events (logins, failed logins, client
credentials logins, ...) and admin events with their representation (who changed which user, group or role, and to
what). Both are kept 90 days. Brute force detection is on (5 failures, increasing wait) and passwords need 12
characters.

**Development realm versus production.** The development container runs `start-dev` without persistence, over HTTP, with
the `corebank-cli` client allowing the password grant so that scripts and end-to-end tests can log in as synthetic
users. In production Keycloak runs `start` with its own PostgreSQL database and TLS, the password grant is disabled (the
management panel has its own authorization code + PKCE client, ADR-0020), staff logins require a second factor, the
master realm and admin console are not reachable from outside, and events are exported to the audit store before they
expire instead of living only in Keycloak's database.

## Consequences

- A caller can no longer choose its identity; every actor in an event is a Keycloak user id or a `system:` principal.
- Keycloak becomes a dependency of every request: tokens are verified locally with cached keys, but nobody can log in
  while it is down.
- Every service carries the same small security configuration (only contracts are shared, ADR-0001).

## Known risks

- **A user administrator controls customer logins.** `USER_ADMIN` can reset a customer's password, and set a login's
  `customer_id` to any customer, which binds that login to the customer's accounts. Keycloak cannot narrow attribute
  editing below "administrators"; the permission exists because creating customer logins is the role's job. Both
  actions leave an admin event with the user administrator's id and the new attribute values, which P4's access
  review and segregation-of-duties controls read. A later customer-service, as the owner of customer identity, should
  be the only writer of `customer_id`.
- **The realm administrator can do anything,** including granting conflicting roles. In production that account is a
  break-glass account with a second factor, and its admin events are reviewed by P4 like everyone else's.
- In development, events and runtime changes are lost when the Keycloak container is recreated. Since ADR-0035
  audit-service reads the events into the audit trail every minute, so what is lost is at most the last minute, and the
  trail says so.
