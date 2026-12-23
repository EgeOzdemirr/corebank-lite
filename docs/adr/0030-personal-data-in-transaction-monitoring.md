# ADR-0030: Personal data in transaction monitoring

- **Status:** Accepted (amended 2026-12-23)
- **Date:** 2026-12-18
- **Builds on:** ADR-0014 (field encryption and keys), ADR-0028 ("Personal data stays where it is needed")

## Context

An alert of aml-monitor (ADR-0028) names an account, a rule and the transfers that triggered it. An analyst who opens
the case must also see who sent and who received the money: the source and target IBANs and the beneficiary's name.
P1's `TransferPosted` events carry them; P4's own events, its Kafka Streams state and its changelog topics never do
(ADR-0028).

Detection does not know, when a transfer arrives, whether it will ever be part of an alert. A structuring alert (R01)
names transfers up to 24 hours old; a pass-through alert (R02) names the incoming transfer when the outgoing one
arrives; a new-account alert (R04) may be raised only when an account's opening arrives late, after its transfers
(ADR-0028, amendment "late account openings"). So the parties of a transfer must be available for some time after it,
whether it ends up in an alert or not. The question is where, for how long and in which form.

The legal frame, cited by article only and to be confirmed by the bank's legal and compliance function before any
period is set: KVKK (Law No. 6698) art. 5/2(ç) (processing required by a legal obligation, here Law No. 5549 and the
MASAK regulations on monitoring and reporting), art. 4 (purpose limitation, data minimisation, kept only as long as
needed) and art. 7 with the regulation on erasure (periodic destruction once the purpose ends).

## Decision

### Two tables: a short hold for every transfer, kept parties for alerted ones

- **`held_transfer_party`.** A plain Kafka consumer (`corebank.aml-monitor.party-hold`, under ADR-0010's rules:
  `processed_events` in the same transaction, unlimited retries, invalid events to `banking.dlt.aml-monitor`) reads
  `banking.transfers.posted.v1` and holds each transfer's parties: transfer id, event time, the time it was recorded,
  both IBANs and the beneficiary's name. Nothing else of the event is stored.
- **`aml_alert_party`.** The parties of the transfers alerts name, kept as long as the case needs them.
- **The hold job (`aml-party-hold`, `system:aml-party-hold`, ShedLock, every minute)** does three things in this order,
  each in a transaction of its own: it copies the held parties of alerted transfers into `aml_alert_party`, marks
  alerted transfers whose parties can no longer arrive as `UNAVAILABLE`, and deletes every held row older than the hold
  (`corebank.aml.parties.hold`, 96 hours), alerted or not.

The copy is made by the job, not by the alert store's consumer as first proposed. Detection (Kafka Streams) and the
holding consumer run apart, so an alert may be stored before or after the parties of its transfers are held. A job
that runs after both have committed needs no order between them; the alert store would have to wait for, or miss,
parties that arrive after the alert. ADR-0028's late-opening fix came from the same kind of race.

### Minimisation: why every transfer is held, and why 96 hours

Holding the parties of transfers that will never be part of an alert is processing personal data without an alert.
It is proportionate for four reasons:

- **The obligation covers every transaction.** Monitoring under Law No. 5549 is not limited to suspicious transfers;
  every transfer is examined, and its parties must be at hand until it is clear whether it is part of an alert.
- **The hold follows the rules, never the other way round.** A rule's window comes from its typology: how long the
  behaviour it looks for takes. The hold is then derived from the longest window: it must outlast that window, the
  allowance for late events (`corebank.aml.parties.late-arrival-allowance`, 12 hours: a late account opening, a
  consumer catching up) and the job's interval. The longest window is R06's (round trips, P4's PR 13): 72 hours,
  because money sent out and brought back within one to three days is the pattern. 72 hours, 12 hours and a minute
  make just over 84 hours; 96 hours (4 days) leaves about 12 hours beyond the allowance for an outage of the hold job
  itself. When the hold was decided the longest window was 24 hours and the hold 48; it became 96 with R06. A rule
  that needs a longer window brings a longer hold, decided here, in the same change.
- **96 hours is short, and the data is encrypted for all of it.** Names and IBANs are held only under
  `AML_PII_KEYS`, IBANs searched only by their keyed hash, and every row is deleted when the hold ends, whether or
  not it was ever read. Nothing is kept longer unless a transfer is part of an alert.
- **It adds no exposure P1 does not already have.** P1's topics keep the same names and IBANs in plain text for 7 days
  (`KAFKA_TOPIC_RETENTION_MS`, ADR-0014's known limit). The hold keeps them for 4 days, encrypted.

**The hold is checked against the rules when the service starts.** The service refuses to start
(`PartyHoldTooShortException`) unless the hold is longer than the longest rule window plus the late-arrival allowance
plus the job's interval. A rule window made longer in `aml-rules.yml` without a longer hold would otherwise lose the
parties of its alerts without anyone noticing.

### Alternatives considered

- **Ask the source system by transfer id when an alert is raised** (a gRPC call to transfer-service). Rejected: P4 must
  run without P1 (ADR-0028, project `corebank-p4`), where there is no transfer-service to ask. It would also need a new
  trust between services: a client and role for aml-monitor and a gRPC API of transfer-service that reads any transfer's
  parties, a right no service has today (ADR-0013). A reader of every transfer's parties is a larger exposure than a
  96-hour encrypted hold.
- **Read the event again from Kafka by offset when the alert is stored.** Rejected: the alert would depend on the
  topic's retention and on the offset being known, the read would need a consumer outside any group's ordering, and the
  synthetic generator's record timestamps are send times, not event times, so a search by time is unreliable.
- **Keep the parties in Kafka Streams state.** Rejected by ADR-0028: state stores and their compacted changelog topics
  keep data without end and hold no name.

### Encryption, search and masking

- **Encryption.** Every name and IBAN in both tables is encrypted with `libs/crypto` (AES-256-GCM, ADR-0014) under
  `AML_PII_KEYS`, keys of aml-monitor's own. The ciphertext is bound to its table, column and transfer id (associated
  data `held_transfer_party.<column>` or `aml_alert_party.<column>` and the id), so it cannot be moved to another row
  or column; copying a held row into `aml_alert_party` decrypts and encrypts it again.
- **Search.** IBANs are searched only by their HMAC-SHA256 under `AML_IBAN_INDEX_KEY` (32 bytes, indexed); a keyed
  hash cannot be turned back into an IBAN without the key. Rows are matched only by transfer id and event time,
  never by a name.
- **Masking.** `Iban` and `PartyName` (aml-monitor's domain) mask themselves in `toString`: an IBAN shows its last four
  digits (`TR** **** **** **** **** ** 1234`, as ADR-0021), a name the first letter of each part (`Ş*** Ö***`). Logs and
  exceptions therefore never hold a full value. The API and the panel show parties masked by default (PR 16, PR 17);
  opening the full value takes a case assignment and a reason code, and is logged and audited (PR 16).

### Erasure: the mechanism now, the periods with the cases

`aml_alert_party` is never deleted from, because the case record outlives the personal data (K6). Instead:

- **`erase_after`.** When a case closes, PR 16 sets the time the row's personal fields are erased: 90 days after closure
  for a false positive, 8 years for a case with a report draft (proposals, from configuration, pending legal
  confirmation). Until a case sets it, the column is empty and nothing is erased.
- **The retention job (`aml-retention`, `system:aml-retention`, ShedLock, hourly)** sets every personal field of a
  due row to NULL, marks it `ERASED` and records when. The case record (alert, rule, version, triggering transfers,
  decisions) is untouched and stays readable.
- **The database refuses anything else.** A check refuses a half-erased row (`KEPT` has every field, `ERASED` and
  `UNAVAILABLE` have none) and a trigger refuses a delete, a truncate, a change of transfer id or recording time, an
  erase time moved earlier or removed, a change of a kept field, and every state change but `UNAVAILABLE` to `KEPT`
  and `KEPT` to `ERASED`.
- **Crypto-shredding by key period.** A field key is retired by putting a new one first in `AML_PII_KEYS`; new rows
  use the new key. The gauge `aml_personal_data_rows{key_id}` counts the rows each key still protects (both tables,
  read from the key id in the ciphertext's header). Once a retired key protects no row, it can be destroyed, which
  makes every copy encrypted with it, backups included, unreadable.

### Visible when it does not work

- `aml_parties_overdue`: held rows older than the hold, read from the database on each scrape. Zero while the hold
  job keeps up; above zero for 15 minutes fires `CorebankPersonalDataOverdue`.
- A job that does not run at all is `CorebankJobStale`'s (`aml-party-hold` 10 minutes, `aml-retention` 3 hours,
  `corebank.jobs.monitoring.stale-after`), and one that keeps failing is `CorebankJobFailing`'s.
- `aml_parties_unavailable_total`, with a WARN line per transfer id: parties of an alerted transfer that were gone
  before they could be kept, for example after detection or the consumer was down longer than the hold allows. It fires
  `CorebankAlertPartiesUnavailable` for a day. The row says `UNAVAILABLE`, never silently missing, and becomes `KEPT` if
  the parties arrive after all.
- `aml_parties_kept_total`, `aml_parties_released_total` and `aml_parties_erased_total` count each step.

## Consequences

- Every posted transfer's parties are processed by aml-monitor for up to 96 hours, encrypted, and only those of
  alerted transfers are kept longer. Names and IBANs never reach P4's events, Streams state or logs.
- aml-monitor needs two new secrets, `AML_PII_KEYS` and `AML_IBAN_INDEX_KEY`, and does not start without them.
  `scripts/update-env.sh` adds them to an existing `.env` if they have no value, and never replaces one: data encrypted
  with a lost key cannot be read again.
- The alert store's dead-letter handling now covers two consumers; an invalid `TransferPosted` (an IBAN or a name
  missing or invalid) goes to `banking.dlt.aml-monitor` from the hold's consumer, while detection keeps its own rules.
- Nothing is erased until PR 16 closes cases and sets `erase_after`; the mechanism, its constraints and its metrics
  are in place and tested before any data is due.

## Known limits

- **The periods need legal confirmation.** The 96-hour hold, 90 days and 8 years are proposals; the bank's legal and
  compliance function confirms them, and they come from configuration, never from code.
- **Kafka still holds the parties in plain text for 7 days** (ADR-0014's known limit). The hold does not widen that
  exposure, and it cannot reduce it.
- **A detection outage longer than the hold loses parties.** Such alerts are marked `UNAVAILABLE` and alarmed; the
  parties must then be looked up in the source system by transfer id, a manual step outside aml-monitor.
- **Destroying a key is manual.** The gauge says when a retired key protects nothing; destroying it, in `.env` and in
  every backup of it, is an operator's step.

## Tests

- `PartyValuesTest`, `PartyHoldTest`: masking, validation, and a hold the rules outgrow refused.
- `PartyServicesTest`: holding once per event and transfer, keeping only alerted transfers, releasing after the hold,
  marking and later keeping unavailable parties, erasing only due rows (in-memory ports).
- `TransferPartiesReaderTest`, `PartyHoldConfigTest`: what the consumer reads and refuses without quoting a value; the
  service does not start with a hold that is too short.
- `PersonalDataIT` (PostgreSQL and Kafka): held rows hold no plain value and only keyed hashes of IBANs; an invalid
  event reaches the dead-letter topic; the jobs keep, release, mark and erase; the database refuses every other change.
- `infra/prometheus/tests/corebank-personal-data.test.yml`: both alerts fire and clear as described.

## Amendment: the whitelist's notes (2026-12-23)

The note an analyst writes on a whitelist entry (ADR-0031) is free text that can describe a person, so it follows this
ADR. It is encrypted under `AML_PII_KEYS`, bound to its table, column and entry, and counted by the gauge that says
which key still protects data. Opening one takes a reason code, is logged and enters the audit chain. The hourly
retention job erases it in place 8 years after the entry ended, counted in `aml_whitelist_notes_erased_total`; for a
rejected proposal the period starts with the rejection. A proposal nobody decides keeps its note.

## Amendment: the account holders kept for re-screening (2026-12-23)

Sanctions screening compares every account holder again when a list changes (ADR-0031, K7), so aml-monitor needs their
names after the opening. `screened_party` holds one row per account: account id, the opening's event id, currency and
the holder's name, encrypted under `AML_PII_KEYS`, bound to its table, column and account id, and counted by the gauge
that says which key still protects data. No IBAN, customer id or TCKN. The name is decrypted only while it is compared,
no reply or event contains it, and the domain's value object masks itself in a log.

- **Why everybody's name.** The obligation is towards the list, not towards an alert: a person can be listed on any day
  while the account is open. Keeping only the names that resembled an entry before would miss exactly the new ones.
  Asking account-service for the names at each list change was considered: it would need a new P1 interface that hands
  out every customer's name, a wider exposure than one encrypted column.
- **How long.** As long as the account is open. P1 publishes no event when an account closes, so **nothing erases a
  row yet**. The event and the erasure that follows it have to come before accounts can close; this is an open limit.
- **For legal and compliance to confirm,** with the periods above: keeping holders' names in the monitoring system for
  the life of the account.

## Amendment: notes of dismissals and cases (2026-12-23)

ADR-0032 adds two encrypted columns under `AML_PII_KEYS`: `aml_alert_dismissal.note`, bound to the alert's id, and
`aml_case_step.note`, bound to the step's id. They are part of the case record and are kept as long as it is. The key
usage metric counts them, so a key that still protects a note is not taken for unused. A new note, a whitelist entry's
included, is refused if it contains an IBAN or a TCKN, and since 2026-12-24 if it names a party of its alert or case
(`NOTE_NAMES_PARTY`, ADR-0032). For that comparison the names are decrypted in memory and nothing of them is kept, logged
or answered. Notes accepted before a rule stay readable.

## Amendment: erase times and openings (2026-12-23)

This replaces "When a case closes, PR 16 sets the time" above. The retention job sets `erase_after` from the decisions
about all alerts on a transfer (ADR-0032): 90 days after the last one if all were false positives, else 8 years after
the latest of the others, and it erases nothing while one of them is undecided. A case closed as a true positive without
a report is kept as long as one with a report draft. The view `aml_alert_decision` says when each alert was decided.

Full values are opened through a case, by its assigned analyst or a supervisor, with a reason code; each opening is
logged and is an event in the audit trail. Auditors open notes only, and only for `AUDIT_SAMPLING`, wherever the note is:
a whitelist entry's, a dismissal's, a case's or the key of those in an evidence pack (`AUDIT_REASON_REQUIRED`).

## Amendment: the copy in evidence packs (2026-12-23)

ADR-0034 puts a closed case's notes and parties into its evidence pack, which must never change. They are in two files,
each encrypted with a key of its own. The parties' key is destroyed at the same time as the parties here are erased: 90
days after a false positive, 8 years after any other outcome. The notes' key goes with the case record after 8 years.
Both are stored under `AML_PII_KEYS`, in `aml_evidence_key` and `aml_evidence_notes_key`, bound to the case's id and
counted by the gauge that says which key still protects something. Auditors are given the notes' key and never the parties'.

ADR-0034 also ends what this ADR left open: the case record itself is deleted 8 years after its decision, and with the
last alert on a transfer goes the empty row its erased parties left in `aml_alert_party`.
