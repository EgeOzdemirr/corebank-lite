# ADR-0038: Who looked at an AML case is on record, and the assigned analyst is not asked why

- **Status:** Accepted
- **Date:** 2026-12-27
- **Builds on:** ADR-0007 (outbox), ADR-0011 (hash chain), ADR-0031 (whitelist), ADR-0032 (alerts and cases), ADR-0034
  (evidence packs), ADR-0037 (staff views of customers' data)

## Context

That a customer is under review for money laundering is sensitive in itself. Whoever tells them ("tipping off") spoils
the review, so "who looked at this case?" needs an answer. BSY 13(3) asks for a record of every access to sensitive or
secret data anyway (`docs/control-mapping.md`).

aml-monitor recorded who decided and who opened a party or a note in full (ADR-0032). Whoever looked at the queue, a
case, a risk score or a report draft, or downloaded an evidence pack, left nothing but a line in a log.

An analyst opens the case they work on dozens of times a day. Asked for a reason each time, they would soon pick the
first one on the list, and the record would say nothing.

## Decision

### What is recorded

`AmlViewed` on `banking.aml.viewed.v1`, by way of the outbox, for everything the AML API shows:

| `resource` | Request, under `/api/v1/aml` |
| --- | --- |
| `ALERT_LIST`, `ALERT` | `GET /alerts`, `/alerts/{id}` |
| `DISMISSAL_REVIEW_LIST` | `GET /dismissal-reviews` |
| `CASE_LIST`, `CASE` | `GET /cases`, `/cases/{id}` |
| `UNDECIDED_ALERT_LIST` | `GET /cases/{id}/undecided-alerts` |
| `REPORT_DRAFT` | `GET /cases/{id}/report-draft` |
| `EVIDENCE_PACK` | `GET /cases/{id}/evidence-pack` |
| `RISK_SCORE` | `GET /customers/{id}/risk-score` |
| `WHITELIST`, `WHITELIST_ENTRY` | `GET /sanctions-whitelist`, `/sanctions-whitelist/{id}` |

With it go the viewer (also the partition key), the reason, and the ids of the alerts, cases, accounts, customers and
whitelist entries that were shown. Never a name, an IBAN, an amount, a score or a note. An empty page is a record too:
somebody looked at the queue. The topic is for audit-service only; aml-monitor may write it and nobody else.

The event is stored in the transaction that reads the data, before the answer: no record, no answer (ADR-0037).

### The reason

| Code | When | Who gives it |
| --- | --- | --- |
| `ASSIGNED_CASE` | the case is in the viewer's hands | aml-monitor, from the assignment |
| `CASEWORK` | work on the queues: an alert to triage, a case to take on, a match to whitelist | the viewer |
| `DECISION_REVIEW` | somebody else's decision or proposal is checked | the viewer |
| `INVESTIGATION` | an incident, a finding or a suspicion; checks of the system itself use it too | the viewer |
| `AUDIT_SAMPLING` | an auditor takes a sample again | auditors, and it is their only one |

The viewer sends it as the query parameter `reason`. Without one the answer is 400 `VIEW_REASON_REQUIRED`, also for an id
that nothing has, so the refusal does not tell whether a case exists.

**`ASSIGNED_CASE` is found, never claimed.** aml-monitor takes it from the case's assignment, and a request that sends
it gets 400 `VIEW_REASON_NOT_ALLOWED`. It covers the case, its alerts, its report draft and the customer's undecided
alerts. If the assigned analyst sends another reason, the record still says `ASSIGNED_CASE`, because that is what is so.
It ends when the case is closed: the assignment stays in the record of the case, but there is no work left to do on it.

Everything else is asked, the lists included, since they show other people's cases. So is every evidence pack: a pack is
a copy that leaves the system, and only a closed case has one.

The panel asks once per visit to a list and takes the reason along to the alerts, cases and scores opened from it. It
keeps the reason in memory only, so a reload asks again. An alert or case opened without one is requested as it is, and
the panel asks only if aml-monitor does.

## Limits

- **An analyst can take a case over and then look at it as `ASSIGNED_CASE`.** Nobody's consent is needed for that
  (ADR-0032). The takeover is a step of the case and an event of its own, `AmlCaseChanged`, so the trail shows that they
  took the case and when.
- **The reason is what staff say,** as in ADR-0037, and nobody is alarmed about somebody who looks at a lot.
- **The trail cannot be searched by a case yet.** The records hold the case's id, but audit-service filters by event type
  and correlation id only. Until it can search by subject, "who looked at this case" means reading the `AmlViewed`
  records and filtering them.
- **The trail outlives the case.** A case's record is deleted after 8 years (ADR-0034); its id and the customer's stay in
  the chain, here as in the other AML events.
- **Decisions are no views.** The answer to a step shows the case, and the step's own event names who took it
  (ADR-0037).
- **Direct access to the database** leaves no record here.

## Consequences

- Every client of these requests sends `reason`; the panel, the demo and smoke scripts and the tests do.
- A read is no longer a read-only transaction and writes one outbox row.
- aml-monitor may write one more topic (`infra/kafka/acls.sh`); `KafkaAccessControlE2EIT` pins that nobody else may, and
  that itgc-controls cannot read it.
- Tests: `RecordedViewsTest` (who is asked, what is recorded, no record and no answer), `CaseworkApiTest`,
  `WhitelistApiTest` and `RiskScoreApiTest` (400 without a reason or with one that is not theirs), `RecordedViewsIT`
  (every resource and reason against the schema), `CaseworkIT` (the event in Kafka), `AmlCaseFlowE2EIT` from the gateway
  to the chain, and `AmlCaseBrowserE2EIT` in the panel.

## Alternatives

- **No reason for anybody assigned to any case.** Simpler, and it would let an analyst with one case look at all others
  unasked.
- **The assigned analyst says `CASEWORK` like everybody else.** The record would hold a claim where the system knows the
  fact, and nobody could tell the two apart.
- **A record without a reason.** It would say who looked and leave the question why to a talk months later.
