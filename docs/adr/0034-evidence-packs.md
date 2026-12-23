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
deletion and a pack of a case that is not closed. If the pack cannot be made, the case does not close.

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
| `manifest.json` | every file above with its size and SHA-256, the case, its version, and the commit of the build |
| `SHA256SUMS` | the digests again, manifest included, for `sha256sum -c` |

The same record gives the same bytes: no clock, no random id.

**No party and no note is in a pack**, masked or not; both reports say so. A false positive's parties are erased after 90
days, the case record is kept for 8 years (ADR-0032), and a name in a pack that must not change could never be erased.
Transfer ids lead to the parties while they are kept. Notes may describe a person, and opening one leaves a record,
which a copy in a downloaded file would avoid.

### The digest goes into the audit trail

The manifest names every file with its digest, so the manifest's own digest stands for the whole pack. The closing
transaction writes it to the outbox as `AmlEvidencePackGenerated` on `banking.aml.evidence-pack-generated.v1`, and
audit-service puts it into its hash chain, in a database aml-monitor cannot reach. Only aml-monitor may write the topic.

`scripts/verify-evidence-pack.sh <pack.zip> [<digest>]` checks that the pack holds exactly the files its manifest lists,
each with its size and digest, and that the manifest has the digest given, or, without one, the digest it reads from the
audit trail as an auditor, after the whole chain was verified. It works on a copy, without aml-monitor.

### Who reads it

`GET /api/v1/aml/cases/{id}/evidence-pack` for `AML_ANALYST`, `AML_SUPERVISOR` and `AUDIT_READ`; the panel offers it to
AML staff on a closed case. A download is logged with ids and is no event: nothing in the pack is personal data that is
otherwise closed to them. The answer names the digest in `X-Evidence-Manifest-SHA256` for reading only; a check takes it
from the audit trail.

### The commit of the build

The manifest's `applicationRevision` is `COREBANK_REVISION`, which the deployment sets: `scripts/kind-up.sh` and the
compose smoke test do, a plain `docker compose up` says `unknown` unless the shell exports it. The build itself does not
know its commit, because `.git` is not in the image's build context.

### Apache PDFBox

PDFBox 3.0.8 (Apache-2.0) writes the reports, with two of the fonts every PDF reader brings along. They cover ids, codes
and amounts, and a pack holds no free text.

## Consequences

- Cases closed before V12 have no pack, and the API says so (`EVIDENCE_PACK_NOT_FOUND`).
- The digest reaches the audit trail within seconds, not in the same instant: a check right after a closure may be early.
- The pack shows what aml-monitor recorded. It does not prove that the record was right.
- Whoever can write both databases could forge both. Keeping the chain's head outside is ADR-0011's open point.
- A pack of a repeat-heavy case grows with its alerts; it is held in memory while it is made and read.
- The deletion of case records after 8 years (a planned step) deletes the pack too; its digest stays in the audit trail.

## Alternatives

- **A pack on request.** No storage, but it would show the state at the request, and a missing pack would be nobody's
  omission.
- **A signature (cosign or a key of the service).** Proves who made the pack to someone without access to the audit
  trail, and needs a key to keep, rotate and publish. The trail exists already.
- **Masked parties in the pack.** A masked name with a transfer id and a date is still personal data, and could not be
  erased.
- **Object storage with a retention lock.** The usual choice for many large files; one more system for a few kilobytes
  per case.
