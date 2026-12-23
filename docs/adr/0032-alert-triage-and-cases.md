# ADR-0032: Alert triage and cases with a second person's approval

- **Status:** Accepted
- **Date:** 2026-12-23
- **Builds on:** ADR-0007 (outbox), ADR-0028 (aml-monitor), ADR-0030 (personal data), ADR-0031 (sanctions screening)

## Context

Detection raises alerts and stores them for good (ADR-0028). Someone has to say what each of them means, and that
decision is what a regulator or an auditor asks about later: who looked at it, what they concluded, why, and who else
agreed. The P4 guide asks for the way from an alert to a case, its review and its closure, with a mandatory reason and
a second person's approval, or a draft of a suspicious transaction report.

Two facts shape the design. A name that matches a sanctions list raises an alert on every payment (the owner's decision
of 2026-12-22), so one customer can fill the queue with repeats of one question. And false positives are the normal
result of screening, so closing them must be cheap where that is safe and controlled where it is not.

## Decision

### An alert has no status of its own

`aml_alert` stays append-only. Where an alert stands follows from the decisions about it, in tables of their own (V9):

| Status | When |
| --- | --- |
| `NEW` | nothing was decided, or a supervisor overturned its dismissal |
| `DISMISSED` | one analyst dismissed it (`aml_alert_dismissal`) |
| `IN_CASE` | it joined a case (`aml_case_alert`) |

An alert is dismissed or in one case, never both. Both decisions lock the alert's row first, and triggers refuse the
combination.

### Dismissal by one analyst, with a sample for the supervisor (K10)

An analyst dismisses an alert with a reason code and a note. About one dismissal in ten
(`corebank.aml.casework.dismissal-review-percent`) is drawn for a supervisor's review when it is made. The draw is
random and not derived from the alert, and no answer to an analyst says whether an alert was drawn. The supervisor, who
is never the analyst, upholds the dismissal or overturns it. An overturned dismissal stays on record, and its alert can
only go into a case: the same shortcut is not offered twice.

**A sanctions alert (R05) is never dismissed by one person** (the owner's decision of 2026-12-23). It is closed only
through a case. Whitelisting a match takes two people (K15); a dismissal by one would have been the way around that.

### Cases

A case examines alerts on **one account**. An analyst opens it from an alert and may add others on the same account.

```
OPEN --assignment--> UNDER_REVIEW --closure proposal--> PENDING_CLOSURE --approval--> CLOSED
                          ^                                    |
                          +--------------- return -------------+
```

- **Assignment.** An analyst takes a case on, or over from a colleague; nobody assigns one to somebody else. aml-monitor
  cannot ask Keycloak who is an analyst, and does not need to: the caller's token says so.
- **Closure proposal.** Only the assigned analyst proposes one, with an outcome, a reason code of that outcome and a
  note.
- **Approval or return.** A supervisor approves, or sends the case back with a reason code and a note. Both name the
  version of the case they looked at; if it has changed since, the answer is 409 `CASE_CHANGED`.

| Outcome | Reason codes |
| --- | --- |
| `FALSE_POSITIVE` | `EXPECTED_ACTIVITY`, `NOT_THE_LISTED_PARTY`, `DATA_ERROR` |
| `TRUE_POSITIVE_NO_REPORT` | `SOURCE_OF_FUNDS_DOCUMENTED`, `PURPOSE_DOCUMENTED` |
| `STR_DRAFTED` | `UNEXPLAINED_ACTIVITY`, `LISTED_PARTY` |

The codes are proposals, to be confirmed by the bank's compliance function, as the whitelist's are.

**The second person.** Whoever approves or returns a closure has not worked on the case: not opened it, had it, added an
alert or a note, or proposed the closure, at any time. That is stricter than "not the proposer": with both roles in one
hand, handing the case to a colleague and approving their proposal would otherwise pass. Returning a case is not work on
it, so the same supervisor may approve it later. The domain enforces this, and so does a trigger on the case's steps.

**The record.** Every step is a row of `aml_case_step`, numbered without gaps, append-only. `aml_case` holds the state
after the latest step; its version is that step's number, and a trigger allows only the paths above.

### The report draft

A case that concludes `STR_DRAFTED` has a draft of a suspicious transaction report: the case, its reason code, the
analyst and, once closed, the supervisor, the period of the activity, and every alert with its rule version, facts and
transfers, parties masked. It can be read from the proposal on, because the supervisor approves what it says.

The draft is put together from the case record on each read and is not stored. Nothing joins a case while a closure
waits or after it, so the draft does not change; only its parties go when they are erased. It carries the notice
`SIMULATED DRAFT - sent to no authority`. Nothing sends it, and it follows no authority's form. The analyst's reasoning
is the note of the proposal and is opened as every note is.

### An alarm for closures that wait

`CorebankAmlCaseAwaitingApproval` (warning) fires once the oldest proposed closure has waited longer than
`corebank.aml.casework.closure-approval-alert-after` (one day, as for P1's reversals, ADR-0018). While a closure waits,
repeats of its sanctions match stay in the queue. Dismissals that wait for their sampled review have no alarm; until
they are reviewed, their parties are not erased.

### Repeats of a sanctions match

Alerts on one account and one listed entry share a grouping key (ADR-0031).

- Opening a case from such an alert takes every other open alert with the key along.
- An alert that arrives later joins the unclosed case on its key by itself, in the transaction that stores it, as the
  step `REPEATS_COLLECTED` by `system:aml-case-collection`.
- **While a closure waits, the case takes nothing.** The supervisor approves exactly what the analyst concluded about.
  A repeat waits in the queue; it joins if the case is sent back, and opens a case of its own once the case is closed.
  Until then opening a second case on the key is refused (`MATCH_AWAITS_CLOSURE`).

Opening a case and storing an alert take the same transaction-level advisory lock on the key, before any row lock, so an
alert that arrives while its case is being opened always meets it.

A closed false positive does not stop later alerts: only an approved whitelist entry does (ADR-0031).

### Notes

A note may describe a person. It is encrypted under `AML_PII_KEYS`, bound to its table, column and row (ADR-0030), and
appears in no log or event, and in no answer but its recorded opening. A note that contains a Turkish IBAN, a compact IBAN of another country
or a TCKN with valid check digits is refused (`NOTE_NAMES_PERSONAL_NUMBER`), for whitelist entries too: the alerts lead
to the parties, whose data is erased on its own schedule. Names cannot be recognised and are not refused.

### Opening parties and notes

An alert's detail shows the parties of its transfers masked, as the audit viewer does (ADR-0021), or says why there are
none: `PENDING` (the hold job keeps them within minutes), `ERASED` or `UNAVAILABLE`. The full values and the notes are
opened with a reason code (`DECISION_REVIEW`, `AUDIT_SAMPLING`, `INVESTIGATION`), which is a POST because it leaves a
record:

| What | Who |
| --- | --- |
| The parties of one transfer of a case | the case's assigned analyst, any supervisor |
| All notes of a case, as of its version | the case's assigned analyst, any supervisor, `AUDIT_READ` |
| The note of a dismissal | any analyst or supervisor, `AUDIT_READ` |

An analyst who only opened a case, or gave it up, opens nothing: taking a case on is what makes its data their
business. Parties are opened only inside a case. Auditors open notes, as they do for the whitelist, and never parties.
Each opening is an `AmlPersonalDataRevealed` event, stored in the transaction that reads the value: if the record
cannot be written, the value is not shown.

### When the parties are erased

The retention job works the time out from the decisions; nothing writes it when a case closes. The parties of a
transfer are erased once **every** alert that names it is decided and the latest of these times has passed:

| Decision | Kept after it |
| --- | --- |
| Case closed as `FALSE_POSITIVE`; dismissal not sampled, or upheld | 90 days (`false-positive-retention`) |
| Case closed as `TRUE_POSITIVE_NO_REPORT` or `STR_DRAFTED` | 8 years (`true-positive-retention`) |

An alert in the queue or in an unclosed case, an overturned dismissal and a sampled dismissal nobody has reviewed yet are
undecided. A new alert on a transfer whose time has already come keeps its parties until it is decided too. Writing the
time at closure would have missed parties kept after it and transfers two cases share.

### Events

All go through the outbox, keyed by the account, and into the audit trail:

- `AmlAlertTriaged` on `banking.aml.alert-triage.v1`: a dismissal, or its review.
- `AmlCaseChanged` on `banking.aml.cases.v1`: every step of a case, with the state after it. A closure names the
  assigned analyst, the proposer and the approver, which is what the control on second approvers (ITGC-APP-02) tests.

- `AmlPersonalDataRevealed` on `banking.aml.personal-data-revealed.v1`: who opened which parties or notes, and why.

They carry ids and codes only. Only aml-monitor may write the topics.

### API

Under `/api/v1/aml`, through the gateway:

| Endpoint | Role |
| --- | --- |
| `GET /alerts?status=`, `GET /alerts/{id}`, `GET /cases?status=`, `GET /cases/{id}`, `GET /cases/{id}/report-draft` | analyst, supervisor |
| `POST /alerts/{id}/dismissal`, `POST /cases`, `POST /cases/{id}/alerts`, `/assignment`, `/notes`, `/closure-proposal` | analyst |
| `GET /dismissal-reviews`, `POST /alerts/{id}/dismissal-review`, `POST /cases/{id}/closure-approval`, `/closure-return` | supervisor |
| `POST /cases/{id}/party-reveals` | analyst (assigned), supervisor |
| `POST /cases/{id}/note-reveals`, `POST /alerts/{id}/dismissal-note-reveals` | analyst, supervisor, auditor |

An alert's detail names the version of its rule, the digest of its parameters, and the events and transfers that
triggered it.

## Not in this step

- **The panel's screens** (step 17) and **evidence packs** (step 18).

## Consequences

- A case per account keeps a customer's accounts apart. Activity split across them (a known blind spot of detection,
  ADR-0028) is not brought together by a case either.
- The case record, notes included, is kept for good for now. It is due for deletion 8 years after the closure (K6); no
  case can reach that age before a job for it exists, and the job is not written.
- Closing a case does not change the customer's risk score (ADR-0028).
- The two retention periods are the owner's decision of 2026-12-23; legal confirmation is open.
- Notes outlive the parties: a false positive's parties go after 90 days, its notes stay with the case record.
- Reviewing one dismissal in ten finds a careless habit, not every wrong dismissal.

## Alternatives

- **Storing the report draft.** Needed if it could be edited or sent. A copy would hold the parties a second time and
  need its own erasure; the evidence pack with its digest (step 18) is the fixed copy.
- **A status column on the alert.** One query less, but the append-only table would need updates, and a status could
  contradict the decision behind it.
- **A second person for every dismissal (K10 b).** The strongest control, and most of the supervisor's day spent on
  alerts that are plainly wrong.
- **Repeats join a case that waits for approval and withdraw the proposal.** A customer paid every day could keep a case
  from ever closing.
- **A case per customer.** Closer to how investigators think, but an alert can arrive before the event that names the
  account's customer, and such an alert could then belong to no case.
