# ADR-0035: Keycloak's login and administration events are in the audit trail

- **Status:** Accepted
- **Date:** 2026-12-27
- **Builds on:** ADR-0011 (hash chain), ADR-0012 (Keycloak), ADR-0021 (reads of the trail are records). It makes an
  exception to ADR-0033, below

## Context

Who logged in, who was refused and who was given which right is what an investigation asks first. Keycloak records it
and lets it expire after 90 days, in a database its own administrator can empty with one request. BSY 13(3) asks for at
least five years (`docs/control-mapping.md`), and the audit trail already has what that needs: no end, and a chain that
shows every change.

## Decision

### audit-service reads the events every minute

The job `identity-events` asks Keycloak's admin API for the realm's two lists, user events and administration events,
and appends them to the chain, each under Keycloak's own event id. It runs once per cluster (ShedLock, ADR-0008).

- **Nothing is skipped or recorded twice.** The records and the position they lead to (`identity_event_position`) are
  one transaction. Every run reads five minutes of the past again, because an event is stored when its request ends and
  can appear after a later one; `processed_events` recognises what the trail already has. Pages go by time, not by
  number: events that expire meanwhile would shift the numbers.
- **An event listener inside Keycloak was not chosen.** It would be faster, but it is code of ours inside the identity
  provider, to be rebuilt with each of its versions, and what it fails to deliver is lost. A reader that was away reads
  on where it stopped.

### Codes and ids, nothing somebody typed

| Record | What it holds |
| --- | --- |
| `IdentityUserEvent` | type, error, client, account id |
| `IdentityAdministrationEvent` | operation, type and path of what was changed (ids), the roles given or taken away, the administrator's account id and realm |
| `IdentityEventsMissing` | which list, why, from when to when |

Keycloak's events hold more, and none of it is read: IP addresses, the user name as typed (people type their password or
e-mail address there), and what a user looked like after a change, which is a name and an e-mail address. After a login
with an unknown client, Keycloak puts what was typed into the field of the client's id, so that field is withheld then;
so is any value that does not have the form of a code or an id.

Left out are successful token requests: `CLIENT_LOGIN` of the services every few minutes, `CODE_TO_TOKEN` and
`REFRESH_TOKEN`. The login they follow from is recorded. **Every refusal is recorded**, a service with a wrong secret
(`CLIENT_LOGIN_ERROR`) included, and so is a type this version does not know.

### A gap is on record, and a stopped collection raises an alarm

A trail that simply has no logins for an hour looks like a quiet hour. So the job checks every time that the last event
it read is still there, and writes `IdentityEventsMissing` into the chain if not:

- `EVENTS_GONE`: the list was cleared, or Keycloak was made anew. Locally that is every time its container is recreated
  (ADR-0012), so this record is normal there and an incident anywhere else.
- `EXPIRED`: nobody read for longer than Keycloak keeps events.
- `RECORDING_OFF`: Keycloak was told not to record events, administration events or their details, or not to record a
  type the trail needs. It is on record when it is found and again when it ends.

A run that cannot reach Keycloak or finds recording off fails, and the alarms every job has report it (ADR-0018):
`CorebankJobFailing` after a minute, `CorebankJobStale` after ten. A gap itself is an ERROR line and a record, not an
alarm.

### Its own client, with one right

audit-service has a confidential client of the same name. Its service account holds `view-events` of the realm and
nothing else: it cannot list users, roles or clients, and it cannot delete an event (`IdentityEventsE2EIT`). Keycloak's
admin API accepts only tokens with the scope `kc-admin-api`; it is an optional scope of this client, so an ordinary
token of it opens nothing there, and no service accepts either token. ITGC-AR-02 knows the account like every
privileged one (`privileged-accounts.yml`).

**The exception to ADR-0033.** That record gave the scope to itgc-controls and to no other client, and itgc-controls
could already read these events. Letting it pass them on would have been less work, and wrong: itgc-controls tests the
audit trail (ITGC-OPS-02) and the rights in Keycloak (ITGC-AR-01, ITGC-AR-02), and **whoever tests a record does not
write it**. It would also have needed its first right to change something it tests. So a second client may ask for the
scope, with a smaller right than the first. `RealmExportE2EIT` names both and refuses a third.

## Limits

- **A minute.** Whoever administers Keycloak can do something and clear the events before the next run. The trail then
  shows that events are gone, not which.
- **Keycloak's own log and database still hold what this leaves out,** typed user names and IP addresses included. Who
  may read them, and for how long they are kept, is not decided here.
- **What changed in a user is not kept,** only that somebody changed it, and when.
- **Logins to Keycloak's master realm are not read.** What its administrator changes in this realm is.
- **What happened before the first run** is in the trail as far back as Keycloak still had it, 90 days at most.
- **Some access is still not in the trail:** what AML staff look at, and the runs of the reconciliation
  (`docs/control-mapping.md`). Requests refused with 401 or 403 have been in it since ADR-0036, looks at accounts and
  transfers since ADR-0037.

## Consequences

- audit-service depends on Keycloak for one job. While Keycloak is away, everything else goes on, and the job catches
  up.
- The chain grows with every login (ADR-0011, amendment on verification).
- One more secret, `AUDIT_SERVICE_CLIENT_SECRET`, in `.env` and in both containers that need it.
