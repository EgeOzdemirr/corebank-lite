# ADR-0029: A database role per service

- **Status:** Accepted
- **Date:** 2026-12-18
- **Supersedes:** ADR-0026's section "The database user: the one the services already share"

## Context

Until now every service connected to PostgreSQL as the same user, `corebank`, which is also the superuser the image
creates (`POSTGRES_USER`, ADR-0026). Its password was `ACCOUNT_DB_PASSWORD`, and every other `*_DB_PASSWORD` had to
hold the same value. ADR-0026 recorded this as a known limit and left a user per service for a later decision: a fault
in one service's credentials, or an injection in one service, exposes every service's database, and with superuser
rights.

Three things make that decision due now:

- **Least privilege.** A service needs its own database and nothing else. Kafka already works this way: one SCRAM
  user per service, with only the rights it uses (ADR-0025). The database was the one shared credential left.
- **P4 holds personal data.** aml-monitor will store counterparties' names and IBANs, encrypted (ADR-0030), and alerts
  and cases that point at customers. A credential of notification-service must not open them, and the superuser that
  could read every database must not be in any service's configuration.
- **ITGC-AR-02 reports a shared privileged account as a finding.** The control that lists privileged accounts (P4,
  PR 21) would find a superuser used by six services, with no single owner and no single purpose. The system should
  pass its own control, not explain it away.

## Decision

**A role per service, owning only its database.** Each service logs in with a role of its own and a password of its
own: `account_service`, `transfer_service`, `audit_service`, `notification_service`, `open_banking_service` and
`aml_monitor` (`<SERVICE>_DB_USERNAME` and `<SERVICE>_DB_PASSWORD` in `.env`). The role owns the service's database,
its `public` schema and every table, sequence, view, routine and type in it, so Flyway keeps migrating as before. It is
a plain login role: no superuser, no `CREATEDB`, no `CREATEROLE`, no replication, no row-level security bypass.

**No other role may connect.** `CONNECT` and `TEMPORARY` are taken from `PUBLIC` on every service database and on
PostgreSQL's own `postgres` and `template1`, and given back on a service's database to its role only. A service's role
cannot open another service's database, nor the maintenance database; PostgreSQL refuses the login itself (SQLSTATE
42501), before any table could be named.

**The superuser is for administration only.** `corebank` stays, under its own keys `POSTGRES_ADMIN_USERNAME` and
`POSTGRES_ADMIN_PASSWORD`: it initialises the server and runs `infra/postgres/create-databases.sh`, and no service has
it in its configuration. ITGC-AR-02 lists it as a privileged account with its owner and justification, and that is
not a finding: **`corebank`: administration only (creating databases and roles, upgrades, backups); no service uses
it.** The same report lists every service role with its one database.

**One script sets it up, on every start.** `create-databases.sh` (run by compose's `postgres-databases`, kind's Job
and the end-to-end tests) takes entries `<database>:<role variable>:<password variable>` in `SERVICE_DATABASES`. For
each one it creates the role if it is missing and sets its password from the environment, creates the database if it
is missing, hands the database and everything in it to the role, and revokes `PUBLIC`'s rights. Running it again
changes nothing but the passwords, which it sets every time: rotating a database password is changing `.env` and
starting again. It refuses a role that names the administrator, two databases with the same role, and names outside
lower-case letters, digits and underscores, and it never prints a password.

**The upgrade path keeps every row.** On a data volume from before this ADR the databases and every object in them
belong to `corebank`. The same script moves them: `ALTER DATABASE ... OWNER`, the schema, then each table, view,
sequence not owned by a column, routine and type (`REASSIGN OWNED BY corebank` is not possible: the bootstrap superuser
owns the system catalogues too). Nothing is dropped or copied. `scripts/update-env.sh` moves an existing `.env`:
the administrator keys get the shared user's name and password, which the volume knows; each `*_DB_USERNAME` that
still names the shared user gets its role from `.env.example` and its `*_DB_PASSWORD` a new random value
(`openssl rand -hex 24`). It prints names only, never a password, and changes nothing when run again. CI's Compose
upgrade test starts the previous revision with that revision's own `.env`, runs `update-env.sh`, updates the stack,
and checks that every database and object belongs to its role, that `PUBLIC` may connect nowhere, that one service's
role cannot open another's database, and that the accounts the previous revision stored are still there, read with
account-service's own role. The compose smoke test checks the same ownership and rights on a fresh start, and
`DatabaseIsolationE2EIT` checks every role against every database that is not its own.

## Known limit and its compensating controls

A service's role owns its schema, so it can do what an owner can, including `ALTER TABLE ... DISABLE TRIGGER`: a
service taken over could switch off the append-only triggers of its own tables (the ledger, the audit trail, alerts,
rule versions) and change rows. That was already possible before, with more: the shared user was a superuser over every
database. Until owner and user are split, these controls cover it:

- **The audit trail's hash chain** (ADR-0010, ADR-0011). A changed, removed or inserted audit record breaks the chain,
  and `/audit/verify` reports it; ITGC-OPS-02 runs that check as a control.
- **The nightly reconciliation** (ADR-0023). A changed ledger line or balance that leaves an account's balance apart
  from its lines, or a posting or currency that no longer adds up to zero, is a difference in the next run; ITGC-OPS-01
  checks that a balanced run exists. It does **not** find a change made consistently on both lines of a posting and on
  both balances. The original postings stay in the audit trail as events, so such a change can be shown by comparing
  the ledger with the trail, but no control does that automatically today.
- **The role reaches one database.** Whatever a taken-over service does stays inside its own data.

The full answer is a schema owner role for Flyway apart from a data-only role the application uses (no DDL, no trigger
changes), at the cost of two passwords per service. It is planned as an optional P4 PR.

## Consequences

- `.env` gains `POSTGRES_ADMIN_USERNAME` and `POSTGRES_ADMIN_PASSWORD`; all six `*_DB_USERNAME` values and all six
  `*_DB_PASSWORD` values change on an existing installation (`scripts/update-env.sh`, README). A new installation
  fills every password with `openssl rand -hex 24`, each one different.
- A new service database is one more entry in `SERVICE_DATABASES` with its two variables, in compose and in kind's
  ConfigMap and Secret (`postgres-databases-env`); `scripts/kind-up.sh` maps each service's own keys.
- The P4 compose project (`corebank-p4`) creates the roles and databases of aml-monitor and itgc-controls the same way,
  with its own `postgres-databases`.
- The end-to-end tests read the services' databases as the administrator (`Databases`), as an operator would; the
  services in the tests use their own roles.
- ADR-0026's known limit ("a fault in one service's credentials exposes every service's database") is closed; the
  owner role's trigger rights are the limit that remains, with the controls above.
