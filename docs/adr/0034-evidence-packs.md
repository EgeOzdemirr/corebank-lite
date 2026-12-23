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
| `personal-data.json.enc` | the notes of every step, the closure's reason among them, and the IBANs and beneficiary name of every transfer the case examined, encrypted |
| `manifest.json` | every file above with its size and SHA-256, the case, its version, and the commit of the build |
| `SHA256SUMS` | the digests again, manifest included, for `sha256sum -c` |

Apart from the encrypted file, the same record gives the same bytes: no clock, no random id.

### Notes and parties, under a key of the case's own

A code does not say why a case was closed; the note does. And a transfer id leads nowhere once the parties are erased.
Both belong in the evidence, and both may describe a person: a false positive's parties must be gone after 90 days,
everybody else's after 8 years (K6), while a pack must never change. **Crypto-shredding** answers both. The notes and
parties are in one file of their own, encrypted with a key made for this case. When their time is up the key is
destroyed and nothing else: every byte of the pack stays, its digest still matches, and nobody can read that file again,
in any copy.

- **The manifest names the encrypted file's digest**, like every other file's. It does not have the digest of the text:
  with it, anyone could test a guess of a name or a note for ever.
- **The format is OpenSSL's**, so a holder of the key needs neither this service nor its code to read a pack years later:
  `openssl enc -d -aes-256-ctr -pbkdf2 -md sha256 -iter 600000`. The manifest names the cipher and the iterations.

  | Parameter | Value |
  | --- | --- |
  | Cipher | AES-256 in counter mode (CTR) |
  | Pass phrase | the case's key: 256 random bits, as 64 hexadecimal digits |
  | Derivation | PBKDF2 with HMAC-SHA-256, 600 000 iterations; not OpenSSL's old `EVP_BytesToKey` |
  | Salt | 8 random bytes for every file, in its header after `Salted__` (the length the format fixes) |
  | Derived | 48 bytes: the AES key (32) and the initialisation vector (16) |

  `OpenSslEncryptionTest` opens a file with the real `openssl` and these parameters, and with no others.
- **The vector is derived, not drawn at random**, because the format has no place for another one. SonarCloud's rule S3329
  objects; the exception is in the code, on that one method, with its reason. No pair of AES key and vector is used twice:
  each file has a new salt and each key one file. A random vector would need `openssl -K`, which shows the key in the
  process list of the machine that opens the pack.
- **The key** is in `aml_evidence_key` (V13), encrypted with `AML_PII_KEYS` and bound to its case (ADR-0014).
- The parties are those the case could show at its closure. Parties the hold job had not kept yet are read from the
  hold; a transfer without parties says why (`UNAVAILABLE`, `ERASED`). The name of an account's holder is not a
  transfer's party and is not in the pack.

### Compensating control: `openssl enc` does not authenticate

**The encryption keeps the file secret and does not prove it unchanged.** `openssl enc` offers no authenticated mode.
In CTR mode, whoever changes a bit of the file changes that bit of the text, without the key, and `openssl` decrypts it
without an error. The integrity of the encrypted part comes from two other controls, and only from them:

1. **The manifest has the SHA-256 of the encrypted file.** A changed file does not match it.
2. **The manifest's own SHA-256 is in the audit trail's hash chain**, in a database aml-monitor cannot reach. A forger
   who also writes a new manifest and new sums has a pack that agrees with itself and not with the trail.

`scripts/verify-evidence-pack.sh` checks both before it decrypts anything, and prints nothing of a pack that fails.
`VerifyEvidencePackScriptTest` shows both cases, with and without a new manifest. Whoever decrypts the file by hand,
without the script, has to check the digests first; without that, what they read proves nothing.

### When the key is destroyed

The job `system:aml-case-retention` runs daily and destroys the key of every case closed long enough ago: 90 days after
`FALSE_POSITIVE`, 8 years after any other outcome, the periods of the parties themselves (ADR-0032). Each destruction
is an `AmlEvidenceKeyDestroyed` event in the same transaction, with the outcome, the closure and the time, so the audit
trail shows whether a key went too early or too late (ITGC-DAT-01).

The periods are in V13 a second time, on purpose: the database refuses to delete a key that is not due. A wrong setting
or a mistake in the job would destroy evidence for good, so shortening a period takes a migration as well.

### When the whole record is deleted

The same job then deletes the record of every alert decided 8 years ago or earlier (`case-record-retention`, K6),
whatever the decision: a closed case with its steps, notes, alerts and evidence pack, or a dismissed alert with its
dismissal and note. An unclosed case, a sampled dismissal nobody reviewed and an overturned one are not decided and stay.

- **The tables stay append-only but for this one way out** (V14). Before a record goes, its id and times are written to
  `aml_record_deletion`, which nothing leaves; the database accepts the entry only if the record is decided, 8 years old
  and without an evidence key, and deletes no row of a case or an alert that is not entered.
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

### Who gets the key

`POST /api/v1/aml/cases/{id}/evidence-key-reveals` with a reason code, for the case's assigned analyst and any
supervisor, as for the parties; each time is an `AmlEvidenceKeyRevealed` event. **Auditors do not get it**, because it
opens names and IBANs, which they never see (ADR-0030). They download and verify the pack, and open the notes through the
API, on record, as before. A destroyed key is answered with `EVIDENCE_KEY_NOT_KEPT`.

### The digest goes into the audit trail

The manifest names every file with its digest, so the manifest's own digest stands for the whole pack. The closing
transaction writes it to the outbox as `AmlEvidencePackGenerated` on `banking.aml.evidence-pack-generated.v1`, and
audit-service puts it into its hash chain, in a database aml-monitor cannot reach. Only aml-monitor may write the topic.

`scripts/verify-evidence-pack.sh <pack.zip> [<digest>]` checks that the pack holds exactly the files its manifest lists,
each with its size and digest, and that the manifest has the digest given, or, without one, the digest it reads from the
audit trail as an auditor, after the whole chain was verified. It works on a copy, without aml-monitor, before and after
the key is destroyed. With `--open` it then decrypts the notes and parties, with a key from its environment or one it
asks aml-monitor for as a supervisor, and prints them; if the key is gone it says so and exits with 3.

### Who reads it

`GET /api/v1/aml/cases/{id}/evidence-pack` for `AML_ANALYST`, `AML_SUPERVISOR` and `AUDIT_READ`; the panel offers it to
AML staff on a closed case. A download is logged with ids and is no event: what may describe a person cannot be read
without the key. The answer names the digest in `X-Evidence-Manifest-SHA256` for reading only; a check takes it
from the audit trail.

### The commit of the build

The manifest's `applicationRevision` is `COREBANK_REVISION`, which the deployment sets: `scripts/kind-up.sh` and the
compose smoke test do, a plain `docker compose up` says `unknown` unless the shell exports it. The build itself does not
know its commit, because `.git` is not in the image's build context.

### Apache PDFBox

PDFBox 3.0.8 (Apache-2.0) writes the reports, with two of the fonts every PDF reader brings along. They cover ids, codes
and amounts, and a pack holds no free text.

## Consequences

- Cases closed before V12 have no pack, and the API says so (`EVIDENCE_PACK_NOT_FOUND`). Packs made before V13 have no
  encrypted file and no key.
- **A key that was given out can be kept.** Whoever was given one and stored it, with a copy of the pack, can read the
  notes and parties after the key was destroyed here. The audit trail says who was given it.
- **A database backup holds the key** until the backup is gone or the `AML_PII_KEYS` key that encrypted it is retired
  (ADR-0030, crypto-shredding by key period).
- After 90 days a false positive's note can no longer be read in its pack, but still in the case record, on record.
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
- **Encrypting with `AML_PII_KEYS`.** No second key, but one key for many cases can only be destroyed for all of them.
- **An encrypted ZIP entry or PDF.** Common tools open them, but their key handling is weaker or differs by tool.
- **AES-GCM.** Detects changes by itself, but `openssl enc` cannot read it; the compensating control above detects them.
- **Masked parties in the pack.** A masked name with a transfer id and a date is still personal data, and could not be
  erased.
- **Object storage with a retention lock.** The usual choice for many large files; one more system for a few kilobytes
  per case.
