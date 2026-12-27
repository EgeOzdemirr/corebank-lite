# ADR-0032: Alert triage and cases with a second person's approval

- **Status:** Accepted
- **Date:** 2026-12-23; cases per customer and the check on undecided alerts added the same day
- **Builds on:** ADR-0007 (outbox), ADR-0028 (aml-monitor), ADR-0030 (personal data), ADR-0031 (sanctions screening)

## Context

Detection raises alerts and stores them unchanged (ADR-0028). Someone has to say what each of them means, and that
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

A case examines **one customer** (the owner's decision of 2026-12-23): alerts on any of their accounts may join it. An AML
review is about a person, and so is the risk score. Structuring split across several accounts, a known blind spot of
detection (`docs/aml-evaluation.md`), comes together at least here. An analyst opens a case from an alert and adds others
by hand; an alert of somebody else is refused (`ALERT_OF_OTHER_CUSTOMER`).

The case keeps the account of the alert it was opened with. Its customer is looked up in `aml_account`, which the
account openings fill (ADR-0028), and is not stored a second time. An alert can arrive before the opening of its
account: the case can be opened all the same, takes alerts on that one account, and takes the customer's other accounts
as soon as the opening has arrived.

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
  version of the case they looked at; if a person has changed it since, the answer is 409 `CASE_CHANGED`. Repeats that
  joined by themselves do not count as a change.
- **No approval over undecided alerts.** While an alert on any of the customer's accounts is `NEW`, the approval is
  refused with 409 `CUSTOMER_HAS_UNDECIDED_ALERTS`: a new alert could change the conclusion. The answer lists the alerts
  (`undecidedAlertIds`, the first 100, and `undecidedAlertCount`), and `GET /cases/{id}/undecided-alerts` shows them
  before anyone tries. The supervisor sends the case back so that they can join it, or an analyst decides on them
  elsewhere. An alert in another case and a dismissal that waits for its sampled review are decided.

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

The draft is put together from the case record on each read and is not stored. While a closure waits,
only repeats of a match the case already examines join it and appear in the draft; after the closure nothing does, and
only the parties go when they are erased. It carries the notice
`SIMULATED DRAFT - sent to no authority`. Nothing sends it, and it follows no authority's form. The analyst's reasoning
is the note of the proposal and is opened as every note is.

### An alarm for closures that wait

`CorebankAmlCaseAwaitingApproval` (warning) fires once the oldest proposed closure has waited longer than
`corebank.aml.casework.closure-approval-alert-after` (one day, as for P1's reversals, ADR-0018). Repeats
that join meanwhile do not restart that time. Dismissals that wait for their sampled review have no alarm; until
they are reviewed, their parties are not erased.

### Repeats of a sanctions match

Alerts on one account and one listed entry share a grouping key (ADR-0031).

- Opening a case from such an alert takes every other open alert with the key along.
- An alert that arrives later joins the unclosed case on its key by itself, in the transaction that stores it, as the
  step `REPEATS_COLLECTED` by `system:aml-case-collection`.
- **While a closure waits, repeats still join** (owner's decision, 2026-12-23). A repeat on a key the case already
  examines joins it, shows in the record, and does not hold up the approval, even if the supervisor read the case before
  it came. A customer who is paid by a listed name every day would otherwise never have a case closed. Every other alert
  of the customer holds the approval up: another rule's, another listed entry's, or one on another account, because it
  says something the analyst has not concluded about. The database refuses any other addition and any change of the
  proposal while it waits.
- A repeat that arrives after the closure is new and opens a case of its own.

Opening a case and storing an alert take the same transaction-level advisory lock on the key, before any row lock, so an
alert that arrives while its case is being opened always meets it.

A closed false positive does not stop later alerts: only an approved whitelist entry does (ADR-0031).

### Notes

A note may describe a person. It is encrypted under `AML_PII_KEYS`, bound to its table, column and row (ADR-0030), and
appears in no log or event, and in no answer but its recorded opening. A note that contains a Turkish IBAN, a compact IBAN of another country
or a TCKN with valid check digits is refused (`NOTE_NAMES_PERSONAL_NUMBER`), for whitelist entries too: the alerts lead
to the parties, whose data is erased on its own schedule. Until
2026-12-24 names were not refused, because free text does not show what a name is. The names of the parties are known,
however, and a note outlives them by years.

So a note is also refused if it names a party of its alert or case (`NOTE_NAMES_PARTY`): the beneficiary of a
transfer, kept or still held, or the holder of an account. This holds for every note: a case's, a proposal's, a
return's, a dismissal's and a whitelist entry's. Note and names are normalised as in sanctions screening (ADR-0031),
so capitals, Turkish letters, titles and word order make no difference, and the suffix after an apostrophe
(`Yılmaz'ın`) is left out. Two neighbouring words of one name are enough, because a middle name is easily left out. A
single word is not, unless it is the whole name: many surnames are everyday words. The comparison is exact, not by
similarity as in screening, which would refuse too many honest notes. The message does not repeat the name, and each
refusal is on record as `AmlPartyNameRefused`, because it confirms the name (ADR-0034, which also lists what is still
not recognised).

### Opening parties and notes

Every look at an alert, a case or a report draft is on record with its reason (ADR-0038).

An alert's detail shows the parties of its transfers masked, as the audit viewer does (ADR-0021), or says why there are
none: `PENDING` (the hold job keeps them within minutes), `ERASED` or `UNAVAILABLE`. The full values and the notes are
opened with a reason code (`DECISION_REVIEW`, `AUDIT_SAMPLING`, `INVESTIGATION`), which is a POST because it leaves a
record:

| What | Who |
| --- | --- |
| The parties of one transfer of a case | the case's assigned analyst, any supervisor |
| All notes of a case, as of its version | the case's assigned analyst, any supervisor, `AUDIT_READ` for `AUDIT_SAMPLING` |
| The note of a dismissal | any analyst or supervisor, `AUDIT_READ` for `AUDIT_SAMPLING` |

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

All go through the outbox and into the audit trail, keyed by the account; a case's by the account it was opened with, so
that its steps stay in order even if its customer becomes known on the way:

- `AmlAlertTriaged` on `banking.aml.alert-triage.v1`: a dismissal, or its review.
- `AmlCaseChanged` on `banking.aml.cases.v1`: every step of a case, with the state after it and its
  customer (`customerId`, null while not known). A closure names the
  assigned analyst, the proposer and the approver, which is what the control on second approvers (ITGC-APP-02) tests.

- `AmlPersonalDataRevealed` on `banking.aml.personal-data-revealed.v1`: who opened which parties or notes, and why.

They carry ids and codes only. Only aml-monitor may write the topics.

### API

Under `/api/v1/aml`, through the gateway:

| Endpoint | Role |
| --- | --- |
| `GET /alerts?status=`, `GET /alerts/{id}`, `GET /cases?status=`, `GET /cases/{id}`, `GET /cases/{id}/undecided-alerts`, `GET /cases/{id}/report-draft` | analyst, supervisor |
| `POST /alerts/{id}/dismissal`, `POST /cases`, `POST /cases/{id}/alerts`, `/assignment`, `/notes`, `/closure-proposal` | analyst |
| `GET /dismissal-reviews`, `POST /alerts/{id}/dismissal-review`, `POST /cases/{id}/closure-approval`, `/closure-return` | supervisor |
| `POST /cases/{id}/party-reveals` | analyst (assigned), supervisor |
| `POST /cases/{id}/note-reveals`, `POST /alerts/{id}/dismissal-note-reveals` | analyst, supervisor, auditor |

Amounts, scores and similarities are strings, so that their places survive a browser's numbers.

An alert's detail names the version of its rule, the digest of its parameters, and the events and transfers that
triggered it.

### In the panel

The panel has a page for the alert queue and each alert, for cases and each case, for the sampled dismissals, for the
sanctions whitelist and for a customer's risk score (ADR-0022), and one where an auditor opens the notes of a decision. A supervisor's list of cases opens with the closures
that wait. A case shows the customer's undecided alerts above every decision, and its approval button stays disabled
while there is one or while the list is not known; the service refuses in any case. Whether to offer an action is
decided from the token's roles and the person's id, and the service decides again.

An auditor sees neither alerts nor cases (2026-12-26). They come from the sample of ITGC-APP-02 or ITGC-DAT-01
(ADR-0033), which names the decision, or type its id, and open the notes of the case or of the dismissal. Nothing opens
with the page: the auditor asks for it, for `AUDIT_SAMPLING`, the only reason the service takes from them, and the
opening is on record. The page has no way to the parties.

Parties are masked until they are opened for a reason, transfer by transfer, and so are notes. What was opened lives in
the page only and is gone with the next alert or case. Note fields turn the browser's spelling check off, because some
browsers send what they check to their maker. These calls carry no `Idempotency-Key`: after an unknown outcome the panel
says to reload and look, not to try again.

## Consequences

- A repeat joins a waiting closure whatever its amount, so an approval can cover a payment nobody looked at one by one.
  It is on record in the case, with the time it joined; a whitelist entry ends the repeats (ADR-0031).
- An alert on an account whose opening has not arrived is nobody's yet: it holds up no closure of the customer it will
  turn out to belong to. `aml_alerts_without_customer` counts such alerts.
- A customer can have more than one unclosed case; nothing merges them.
- The whole record of a decided alert, notes included, is deleted 8 years after the decision (K6), with an event for each
  record, so that the IT general controls can test the claim (ADR-0034).
- Closing a case does not change the customer's risk score (ADR-0028).
- The two retention periods are the owner's decision of 2026-12-23; legal confirmation is open.
- Notes outlive the parties: a false positive's parties go after 90 days, its notes stay with the case record.
- Reviewing one dismissal in ten finds a careless habit, not every wrong dismissal.

## Alternatives

- **Storing the report draft.** Needed if it could be edited or sent. A copy would hold the parties a second time and
  need its own erasure; the evidence pack with its digest (ADR-0034) is the fixed copy, with the parties encrypted.
- **A status column on the alert.** One query less, but the append-only table would need updates, and a status could
  contradict the decision behind it.
- **A second person for every dismissal (K10 b).** The strongest control, and most of the supervisor's day spent on
  alerts that are plainly wrong.
- **Repeats join a case that waits for approval and withdraw the proposal.** A customer paid every day could keep a case
  from ever closing.
- **A case per account.** The first version of this ADR, because an alert can arrive before the event that names the
  account's customer. Reading the customer when it is needed solves that, and a case per account would have carried a
  blind spot of detection into the investigation.
- **The customer stored on the case.** It would need a job that fills it in once an opening arrives, and could
  contradict `aml_account`.
- **Only a warning before the approval.** A supervisor could overlook it, and the record would not show whether they
  had seen the alerts.
