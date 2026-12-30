# ADR-0034: Evidence packs whose digest is in the audit trail

- **Status:** Accepted
- **Date:** 2026-12-23
- **Builds on:** ADR-0010 and ADR-0011 (audit trail), ADR-0030 (personal data), ADR-0032 (cases). ADR-0033 is reserved
  for the IT general controls service, whose packs will have the same format

## Context

A closed case is asked about years later, by an auditor or a regulator who does not trust the system that answers. They
need a copy they can keep, read without the panel, and check: is this what was decided then, or was it changed since?
The P4 guide asks for an evidence pack per case (PDF and CSV) with a SHA-256 digest that matches when it is computed
again.

A digest inside the pack proves nothing alone: whoever changes a file can compute the digest again. It has to be kept
somewhere the pack's maker cannot rewrite.

## Decision

### Made by the closure, not on request

The pack is made in the transaction that closes the case, from the same data the supervisor approved, and stored in
`aml_evidence_pack` (V12). There is no closed case without a pack, nobody chooses which cases get one, and a pack made
years later could only show what the database says years later. One case has one pack; triggers refuse an update, a
deletion and a pack of a case that is not closed.

If the pack cannot be made, the case does not close. The supervisor sees an error, and so does whoever watches the
service: `aml_evidence_pack_failures_total` counts the failure although its transaction is undone, an ERROR line names
the case, and `CorebankAmlEvidencePackFailed` fires for a day. A case nobody comes back to then fires
`CorebankAmlCaseAwaitingApproval` (ADR-0032), because its proposal still waits.

### What is in it

A ZIP file:

| File | Content |
| --- | --- |
| `case.csv` | the case: customer, account, outcome, reason, who opened, proposed and approved it, and when |
| `steps.csv` | every step, with its actor, reason code and alerts |
| `alerts.csv` | every alert: rule and version, facts, score, and the listed entry of a sanctions match |
| `alert-triggers.csv` | the events and transfers that raised each alert |
| `rule-versions.csv` | the parameters of every rule version the alerts name, and their digest |
| `report.pdf` | the same, for a person to read |
| `report-draft.pdf` | only if the case ended in `STR_DRAFTED`: the draft, marked as simulated |
| `notes.json.enc` | the notes of every step, the closure's reason among them, encrypted |
| `parties.json.enc` | the IBANs and beneficiary name of every transfer the case examined, encrypted with another key |
| `manifest.json` | every file above with its size and SHA-256, the case, its version, and the commit of the build |
| `SHA256SUMS` | the digests again, manifest included, for `sha256sum -c` |

Apart from the encrypted files, the same record gives the same bytes: no clock, no random id.

### Notes and parties, each under a key of its own

A code does not say why a case was closed; the note does. And a transfer id leads nowhere once the parties are erased.
Both belong in the evidence, but not for the same time nor for the same readers (the owner's decision of 2026-12-24):

| File | What it is | Its key is kept | Who is given the key |
| --- | --- | --- | --- |
| `notes.json.enc` | the reason of a decision, not personal data | 8 years, as long as the case record | the case's assigned analyst, any supervisor, `AUDIT_READ` for `AUDIT_SAMPLING` |
| `parties.json.enc` | names and IBANs | 90 days after a false positive, 8 years after any other outcome, as long as the parties themselves (K6) | the case's assigned analyst, any supervisor |

- **The pack and the case record say the same.** A false positive's note stays in the record for 8 years, so it stays
  readable in the pack for 8 years.
- **An auditor's evidence does not depend on those they audit.** They verify a pack and read its reasons without asking
  anybody of the AML staff. Auditors open notes and never parties, in the pack as in the API (ADR-0030, ADR-0032).

A pack must never change, and what is in it must be gone in time. **Crypto-shredding** answers both. Each file is
encrypted with a key made for it. When its time is up the key is destroyed and nothing else: every byte of the pack
stays, its digest still matches, and nobody can read that file again, in any copy.

- **The manifest names each encrypted file's digest**, like every other file's. It does not have the digest of the text:
  with it, anyone could test a guess of a name or a note for ever.
- **The format is OpenSSL's**, so a holder of the key needs neither this service nor its code to read a pack years later:
  `openssl enc -d -aes-256-ctr -pbkdf2 -md sha256 -iter 600000`. The manifest names each file's part, cipher and iterations.

  | Parameter | Value |
  | --- | --- |
  | Cipher | AES-256 in counter mode (CTR) |
  | Pass phrase | the file's key: 256 random bits, as 64 hexadecimal digits |
  | Derivation | PBKDF2 with HMAC-SHA-256, 600 000 iterations; not OpenSSL's old `EVP_BytesToKey` |
  | Salt | 8 random bytes for every file, in its header after `Salted__` (the length the format fixes) |
  | Derived | 48 bytes: the AES key (32) and the initialisation vector (16) |

  `OpenSslEncryptionTest` opens a file with the real `openssl` and these parameters, and with no others.
- **The vector is derived, not drawn at random**, because the format has no place for another one. SonarCloud's rule S3329
  objects; the exception is in the code, on that one method, with its reason. No pair of AES key and vector is used twice:
  each file has a new salt and each key one file. A random vector would need `openssl -K`, which shows the key in the
  process list of the machine that opens the pack.
- **The keys** are in `aml_evidence_key` (V13, the parties') and `aml_evidence_notes_key` (V15), encrypted with
  `AML_PII_KEYS` and bound to their case and part (ADR-0014).
- The parties are those the case could show at its closure. Parties the hold job had not kept yet are read from the
  hold; a transfer without parties says why (`UNAVAILABLE`, `ERASED`). The name of an account's holder is not a
  transfer's party and is not in the pack.

### Compensating control: `openssl enc` does not authenticate

**The encryption keeps a file secret and does not prove it unchanged.** `openssl enc` offers no authenticated mode.
In CTR mode, whoever changes a bit of the file changes that bit of the text, without the key, and `openssl` decrypts it
without an error. The integrity of the encrypted files comes from two other controls, and only from them:

1. **The manifest has the SHA-256 of both encrypted files.** A changed file does not match it.
2. **The manifest's own SHA-256 is in the audit trail's hash chain**, in a database aml-monitor cannot reach. A forger
   who also writes a new manifest and new sums has a pack that agrees with itself and not with the trail.

`scripts/verify-evidence-pack.sh` checks both before it decrypts anything, and prints nothing of a pack that fails.
`VerifyEvidencePackScriptTest` shows both cases, with and without a new manifest. Whoever decrypts the file by hand,
without the script, has to check the digests first; without that, what they read proves nothing.

### When a key is destroyed

The job `system:aml-case-retention` runs daily and destroys every key whose time in the table above has come, counted from
the closure. Each destruction is an `AmlEvidenceKeyDestroyed` event in the same transaction, with the part, the outcome,
the closure and the time, so the audit trail shows whether a key went too early or too late (ITGC-DAT-01).

The periods are in V13 and V15 a second time, on purpose: the database refuses to delete a key that is not due. A wrong
setting or a mistake in the job would destroy evidence for good, so shortening a period takes a migration as well.

### When the whole record is deleted

The same job then deletes the record of every alert decided 8 years ago or earlier (`case-record-retention`, K6),
whatever the decision: a closed case with its steps, notes, alerts and evidence pack, or a dismissed alert with its
dismissal and note. An unclosed case, a sampled dismissal nobody reviewed and an overturned one are not decided and stay.

- **The tables stay append-only but for this one way out** (V14). Before a record goes, its id and times are written to
  `aml_record_deletion`, which nothing leaves; the database accepts the entry only if the record is decided, 8 years old
  and without either evidence key, and deletes no row of a case or an alert that is not entered.
- **Each deletion is an `AmlCaseRecordDeleted` event** in the same transaction: the id, the decision's time and the
  deletion's, never a content. A control compares it with the decision the audit trail has from the time it was made, not
  with what the job says about itself: a decision without its deletion is late, a deletion before its time is early
  (ITGC-DAT-01, built with the other data controls in `itgc-controls`).
- A record waits while parties only it needs are still kept: the retention job erases and counts those (ADR-0032). Parties
  that a younger alert names stay with that alert.
- The customer's risk score is deleted with an alert it was calculated from, and calculated again within the hour.
- A whitelist entry keeps the id of the alert it was proposed from and has its own periods (ADR-0031).

The stored pack goes with its case. A copy somebody downloaded can still be verified: its digest stays in the audit
trail.

### How a key is given

`POST /api/v1/aml/cases/{id}/evidence-notes-key-reveals` and `.../evidence-parties-key-reveals`, with a reason code. An
auditor's only reason is `AUDIT_SAMPLING`; any other is refused with `AUDIT_REASON_REQUIRED`, so the trail never shows them
as if they had worked on a case. The same holds when they open a note over the API (ADR-0030): one rule for the same data. Each time is an `AmlEvidenceKeyRevealed` event with the part, stored in the transaction
that reads the key. A destroyed key is answered with `EVIDENCE_KEY_NOT_KEPT`.

### The digest goes into the audit trail

The manifest names every file with its digest, so the manifest's own digest stands for the whole pack. The closing
transaction writes it to the outbox as `AmlEvidencePackGenerated` on `banking.aml.evidence-pack-generated.v1`, and
audit-service puts it into its hash chain, in a database aml-monitor cannot reach. Only aml-monitor may write the topic.

`scripts/verify-evidence-pack.sh <pack.zip> [<digest>]` checks that the pack holds exactly the files its manifest lists,
each with its size and digest, and that the manifest has the digest given, or, without one, the digest it reads from the
audit trail as an auditor, after the whole chain was verified. It works on a copy, without aml-monitor, before and after
a key is destroyed. With `--open notes` or `--open parties` it then decrypts that file and prints it, with a key from its
environment or one it asks aml-monitor for: the notes' as an auditor, the parties' as a supervisor. If the key is gone it
says so and exits with 3.

### Who reads it

`GET /api/v1/aml/cases/{id}/evidence-pack` for `AML_ANALYST`, `AML_SUPERVISOR` and `AUDIT_READ`; the panel offers it to
AML staff on a closed case. A download needs a reason and is on record since ADR-0038, although what may describe a
person cannot be read without a key: the pack still says that the customer was under review. The answer names the digest in `X-Evidence-Manifest-SHA256` for reading only; a check takes it
from the audit trail.

### The commit of the build

The manifest's `applicationRevision` is `COREBANK_REVISION`, which the deployment sets: `scripts/kind-up.sh` and the
compose smoke test do, a plain `docker compose up` says `unknown` unless the shell exports it. The build itself does not
know its commit, because `.git` is not in the image's build context.

### One library for every pack

Since 2026-12-26 the archive, the manifest, the encryption and the keys are in `libs/evidence` (ADR-0001), which the
period packs of itgc-controls use too. What a case's pack holds, its tables and its periods stay in aml-monitor.

### The pack of the IT general controls' audit period

An auditor asks of the controls themselves: did each of them run throughout the period, what did it find, and what became
of that? itgc-controls answers with a pack of its own type (`packType` `ITGC_PERIOD`; a case's is `AML_CASE`), under the
same rules: the ZIP is stored append-only as it was made, its manifest's digest goes into the audit trail
(`ItgcEvidencePackGenerated`), whatever says whom it is about is encrypted under a key of the pack's own, and
`scripts/verify-evidence-pack.sh` checks it.

- **Made on request, by `ITGC_REVIEWER` or `AUDIT_READ`.** A period has no closure that could make its pack. Nobody chooses
  what goes in: a pack always covers the whole period, from its start to the moment it is made, and every one made stays
  listed and announced, so nobody can make packs until one looks right and show only that one. All of it is read in one
  database snapshot.
- **What anybody who may read the pack sees.** `controls.csv` (each control in operation, how often it is due, its runs, the
  missed ones, the longest pause and the longest time without a verdict), `runs.csv` (every run of the period; one that
  had nothing to test, and an old clean verdict on an empty population, are marked in both, ADR-0033),
  `populations.csv` (the digest of each control's latest tested population and the seed of its sample), `findings.csv`
  (every finding that was open in the period, when it was found and resolved, and how long that took),
  `access-decisions.csv` and `report.pdf`.
- **What is encrypted** (`people.json.enc`): whom or what each finding is about, the samples and evidence of each control's
  latest concluded run, and the access reviews with logins, employee ids, titles, roles and the reviewers' reasons. A
  subject's id and a finding's matter can hold a login too, and which ones do depends on the control. So no readable
  table names a subject at all, only the finding's number. That is more than logins and reasons, and no new control can
  leak a login by it. The readable tables do hold the user ids of whoever decided or made the pack, as the audit trail
  does. The reasons are the evidence: without them the pack could not be understood on its own.
- **Its key is given to `AUDIT_READ` for `AUDIT_SAMPLING` only**, never to a reviewer, whose own decisions are in the file.
  Each time is announced (`ItgcEvidenceKeyRevealed`). The key is stored encrypted under `ITGC_PII_KEYS`, bound to its pack.
- **The key is destroyed 8 years after the pack was made** by the job `itgc-pack-retention`, and that is announced
  (`ItgcEvidenceKeyDestroyed`). The database refuses it earlier (V13). A pack holds records older than itself, so the key
  can outlive the record of an early run or review by as long as the period had lasted when the pack was made.
- **What it leaves out, and says so in the report.** Populations are not kept, only their digests. The samples and
  evidence of earlier runs stay in the service's record.

### Apache PDFBox

PDFBox 3.0.8 (Apache-2.0) writes the reports, with two of the fonts every PDF reader brings along. They cover ids, codes
and amounts, and a pack holds no free text.

## Consequences

- Cases closed before V12 have no pack, and the API says so (`EVIDENCE_PACK_NOT_FOUND`). Packs made before V13 have no
  encrypted file and no key. Packs made between V13 and V15 have both parts in `personal-data.json.enc`; their key opens
  names and IBANs, so it is a parties' key in every respect, and `--open parties` opens the file.
- **A note is treated as no personal data, and nothing proves that it is none.** Notes are refused if they hold an IBAN
  or a TCKN, or the name of a party of their alert or case (ADR-0032). What is left, readable for 8 years and for auditors
  too: **the name of a third person**, whom nothing here knows; one word of a party's name, such as the surname alone; a
  Turkish suffix written without its apostrophe; and a name this service did not connect with the alert when the
  note was written, above all the sender's of an incoming transfer: P1's events name the beneficiary only.
- **A refused note confirms a guess, and is on record for it.** An analyst who writes a name into a note learns
  whether it is a party's, without the opening and its reason. So every refusal is an `AmlPartyNameRefused` event in
  the audit trail: who, the alert or the case, and when; never the name or the note. It has a transaction of its own,
  because the refusal undoes the writer's, and without a record there is no answer but an error. Three of one person
  within an hour fire `CorebankAmlPartyNamesTried`. What is left: the first two guesses raise no alarm, nor do slow
  ones; the trail has them all. The count is kept in memory, so a restart of the service begins it again. A note that
  is accepted tells its writer that the name is no party's as far as this service knows, and leaves only the note.
- **A key that was given out can be kept.** Whoever was given one and stored it, with a copy of the pack, can read the
  file after the key was destroyed here. The audit trail says who was given it.
- **A database backup holds the keys** until the backup is gone or the `AML_PII_KEYS` key that encrypted them is retired
  (ADR-0030, crypto-shredding by key period).
- The digest reaches the audit trail within seconds, not in the same instant: a check right after a closure may be early.
- The pack shows what aml-monitor recorded. It does not prove that the record was right.
- Whoever can write both databases could forge both. Keeping the chain's head outside is ADR-0011's open point.
- A pack of a repeat-heavy case grows with its alerts; it is held in memory while it is made and read.
- After a record is deleted, nothing here says what was decided about the alert; the audit trail still has the codes, ids
  and people of every step. If a list changes afterwards, a re-screening can raise the old match again (ADR-0031), because
  the alert that kept it quiet is gone.

## Alternatives

- **A pack on request.** No storage, but it would show the state at the request, and a missing pack would be nobody's
  omission.
- **A signature (cosign or a key of the service).** Proves who made the pack to someone without access to the audit
  trail, and needs a key to keep, rotate and publish. The trail exists already.
- **Codes only, without notes and parties** (this ADR's first version). Nothing to erase, but the pack said what was
  decided and not why.
- **Notes and parties in one file, under one key** (V13). After 90 days a false positive's pack no longer said why it was
  closed while the case record still did, and an auditor had to ask the audited for the reason.
- **Encrypting with `AML_PII_KEYS`.** No second key, but one key for many cases can only be destroyed for all of them.
- **An encrypted ZIP entry or PDF.** Common tools open them, but their key handling is weaker or differs by tool.
- **AES-GCM.** Detects changes by itself, but `openssl enc` cannot read it; the compensating control above detects them.
- **Masked parties in the pack.** A masked name with a transfer id and a date is still personal data, and could not be
  erased.
- **Object storage with a retention lock.** The usual choice for many large files; one more system for a few kilobytes
  per case.
