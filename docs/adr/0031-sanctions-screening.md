# ADR-0031: Sanctions screening against synthetic lists in the publishers' formats

- **Status:** Accepted (the lists, name normalisation, the match threshold and screening, amended 2026-12-22; the
  whitelist and re-screening on a new list version, amended 2026-12-23)
- **Date:** 2026-12-19
- **Builds on:** ADR-0028 (aml-monitor), ADR-0030 (personal data in transaction monitoring)

## Context

The P4 guide asks for screening against the public sanctions lists: OFAC's SDN list, the UN Security Council's
consolidated list and the EU's consolidated financial sanctions list. Each is published as XML in a format of its
own. Real lists name real people. Putting them in a repository, a CI run or a demo would copy those names into places
they do not belong, and none of the three states an open licence that could be confirmed (P4 plan, section 3).

The owner decided (K5) that only synthetic lists enter the repository, CI and the demo, and that no download command is
written. The formats must be the real ones, so that a real file could be loaded with no code change.

## Decision

### Synthetic lists in the real formats

`services/aml-monitor/src/main/resources/sanctions/` holds one synthetic file per source, each in its publisher's
structure:

| Source | File | Structure read |
| --- | --- | --- |
| `OFAC_SDN` | `ofac-sdn.xml` | `sdnList`, `publshInformation` (OFAC's spelling) with `Publish_Date` and `Record_Count`, `sdnEntry` with `uid`, `firstName`, `lastName`, `sdnType`, `akaList/aka` with `category` |
| `UN_CONSOLIDATED` | `un-consolidated.xml` | `CONSOLIDATED_LIST@dateGenerated`, `INDIVIDUALS/INDIVIDUAL` and `ENTITIES/ENTITY` with `REFERENCE_NUMBER`, `FIRST_NAME` to `FOURTH_NAME`, `*_ALIAS` with `QUALITY` and `ALIAS_NAME` |
| `EU_FSF` | `eu-fsf.xml` | `export@generationDate`, `sanctionEntity@logicalId`, `subjectType@code`, `nameAlias` with `wholeName` (or its parts) and `strong` |

Every name and id in them is invented, and each file says so in a comment at its top. The names are chosen to test
what screening must handle: Turkish letters and their ASCII forms, transliterations (`sh`, `ch`, `dj`), titles such as
`Hacı`, company suffixes such as `A.Ş.` and `LTD. ŞTİ.`, and one person listed by two publishers.

### What is read, and what is left out

A reader per format (`SanctionsListSource`: `OfacSdnSource`, `UnConsolidatedSource`, `EuFsfSource`) keeps only what
screening needs: the entry's id in its list, whether it is a person or an organisation, and its names, primary name
first. The rest is not stored: programmes, addresses, dates of birth, nationalities.

- **Vessels and aircraft** (OFAC) are left out: a transfer's party is a person or an organisation. `Record_Count` is
  checked against every `sdnEntry` in the file, before they are left out.
- **Weak aliases** (OFAC `category="weak"`, UN `QUALITY` `Low`, EU `strong="false"`) are left out. The publishers mark
  them as too broad to screen against, and they would raise alerts on common names.
- **Publication time.** OFAC gives a date only, taken as midnight UTC; the UN gives a time without a zone, taken as
  UTC; the EU gives a time with its offset.

### Reading a file safely

A list file is input from outside the system. The readers parse it with the JDK's DOM parser, which refuses any
`DOCTYPE`: no entity is expanded and nothing outside the file is fetched (XXE). External DTDs and schemas are
switched off as well. Elements are found by local name, so a publisher's namespace change does not break the reader.

### A version per file, recorded for good

`sanctions_list_version` records each publication loaded: source, publication time, the file's SHA-256, the number of
entries kept, who loaded it and when. `sanctions_list_entry` and `sanctions_list_name` keep its entries and names in
the list's order. A version's id is named by its source and digest, so the same file is one version however many
instances or restarts load it. The first load's time and loader stay.

All three tables refuse updates, deletes and truncation, as `rule_version` does. A sanctions alert (PR 12) names the
version and entry it matched, so the evidence of what the list said must not change.

### Loading at start-up

Each source's file is a Spring resource location (`corebank.aml.sanctions.lists`, defaulting to the files in the
image). Every source must have one, so no list is silently left out. The lists are loaded while the context starts, as
the system actor `system:sanctions-list-load`. A file that cannot be read, is not its publisher's format, declares a
`DOCTYPE`, has an entry without a name or an id twice, or whose record count is wrong stops the start before any
event is read. This is the same rule as an invalid rule parameter (ADR-0028): screening against a list that was not
loaded would silently miss every match.

A new publication is put in force by pointing the location at the new file and restarting. The account holders are
then screened again with it (K7, see the last amendment).

### Normalising a name

Screening compares names after `NameNormaliser` (domain, JDK only) has made them comparable, the same way on every JVM
whatever its default locale:

1. **NFKC**, so compatibility forms (full-width letters, ligatures) become their plain letters.
2. **Turkish letters by an explicit table**: `İ`, `I`, `ı` and `i` all become `i`; `ş`, `ğ`, `ü`, `ö`, `ç` become `s`,
   `g`, `u`, `o`, `c`; circumflexes are dropped. Every other letter is lowered by `Character.toLowerCase(int)`, which
   ignores the locale. `String.toLowerCase()` is not used: under a Turkish default locale it turns `I` into `ı`, and
   under the root locale `İ` into `i` and a combining dot, so the same name would normalise differently on two
   machines.
3. **Other diacritics removed** (NFD, combining marks dropped), apostrophes dropped, and every other character that is
   neither a letter nor a digit a space.
4. **Transliterations folded**: `sh` to `s`, `ch` to `c`, `gh` to `g`, `dj` to `c`, as Turkish names are often
   written in English or French (`AYSHEGUL` is `Ayşegül`, `Djemile` is `Cemile`).
5. **Titles and company forms left out** wherever they stand as whole words, from configuration
   (`corebank.aml.sanctions.ignored-words`: `Hacı`, `Dr.`, `A.Ş.`, `Ltd. Şti.`, `LLC`, `Sanayi ve Ticaret` and others).
   They are normalised as the names are, so `A.Ş.` is the two words `a s`; longer phrases are left out first.
6. **Words sorted**, so the order of given names and surname does not matter.

A name that is nothing but titles normalises to no word and matches nothing.

### Comparing two names

`NameMatcher` (domain) pairs each word of the name with fewer words with one word of the other, the most alike pairs
first, and averages the pairs. The average is taken over the shorter name's words, but over no fewer than the longer
name's words less one: one word the shorter name lacks, such as a middle name, costs nothing, and a second one does. A
name of one word is forgiven nothing, or a given name alone would match every listed name of two words.

The similarity of two words is Jaro-Winkler from Apache Commons Text 1.15.0 (Apache-2.0), behind the domain port
`TokenSimilarity` (K8). It suits short strings that differ by a typo or a transliteration and weights a shared
beginning, which is where a name is least often misspelt. A similarity is kept to four decimal places.

### The match threshold, from a precision and recall curve

The threshold from which a name is taken to be a listed name is chosen on labelled variants of the shipped lists'
primary names (`NameVariants`, seeded, so the set is the same on every build):

- **Variants that name the listed party:** as listed, in ASCII, transliterated (`ş` as `sh`), one swapped, dropped or
  doubled letter in a word, two typos, a missing middle name, reordered words, a title added, a company form changed
  or dropped.
- **Variants that do not:** another given name with the same surname, the same given name with another surname, a
  surname that begins alike and ends otherwise, the given name alone, another company with the same trade words, and
  unrelated names.

The set has **231** variants: **150** that name a listed party and **81** that do not.
Every variant is screened against every listed name; an entry whose best name reaches the threshold is an alert. An
alert on an entry the variant names is a true positive, any other alert a false positive, and a variant that names a
party but raises no alert on it a miss. One party listed by two publishers is two entries, and a variant of its name
names both.

| Threshold | Alerts | True positives | False positives | Precision | Recall | F1 |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 0.80 | 181 | 150 | 31 | 0.829 | 1.000 | 0.907 |
| 0.81 | 170 | 150 | 20 | 0.882 | 1.000 | 0.937 |
| 0.82 | 169 | 150 | 19 | 0.888 | 1.000 | 0.941 |
| 0.83 | 165 | 150 | 15 | 0.909 | 1.000 | 0.952 |
| 0.84 | 165 | 150 | 15 | 0.909 | 1.000 | 0.952 |
| 0.85 | 164 | 150 | 14 | 0.915 | 1.000 | 0.956 |
| 0.86 | 164 | 150 | 14 | 0.915 | 1.000 | 0.956 |
| 0.87 | 164 | 150 | 14 | 0.915 | 1.000 | 0.956 |
| 0.88 | 164 | 150 | 14 | 0.915 | 1.000 | 0.956 |
| 0.89 | 164 | 150 | 14 | 0.915 | 1.000 | 0.956 |
| 0.90 | 164 | 150 | 14 | 0.915 | 1.000 | 0.956 |
| 0.91 | 163 | 149 | 14 | 0.914 | 0.993 | 0.952 |
| 0.92 | 162 | 149 | 13 | 0.920 | 0.993 | 0.955 |
| 0.93 | 162 | 149 | 13 | 0.920 | 0.993 | 0.955 |
| 0.94 | 159 | 149 | 10 | 0.937 | 0.993 | 0.964 |
| 0.95 | 155 | 147 | 8 | 0.948 | 0.980 | 0.964 |
| 0.96 | 152 | 145 | 7 | 0.954 | 0.967 | 0.960 |
| 0.97 | 144 | 141 | 3 | 0.979 | 0.940 | 0.959 |
| 0.98 | 137 | 136 | 1 | 0.993 | 0.907 | 0.948 |
| 0.99 | 100 | 99 | 1 | 0.990 | 0.660 | 0.792 |
The threshold is the one with the highest recall among those that meet the rules' lower bounds (recall at least 0.90,
precision at least 0.80, K9), then the highest precision, then the lowest: a missed sanctioned party is the costlier
error, and of thresholds the set cannot tell apart the lowest leaves the most room for spellings it lacks.
The threshold this gives is **0.85**. At it, by kind of variant:

| Variant | Names the party | Variants | Alert on the party named | Alert on another party |
| --- | --- | ---: | ---: | ---: |
| AS_LISTED | yes | 18 | 18 | 0 |
| ASCII | yes | 11 | 11 | 0 |
| TRANSLITERATED | yes | 8 | 8 | 0 |
| TYPO_SWAPPED_LETTERS | yes | 18 | 18 | 0 |
| TYPO_DROPPED_LETTER | yes | 18 | 18 | 0 |
| TYPO_DOUBLED_LETTER | yes | 18 | 18 | 0 |
| TWO_TYPOS | yes | 18 | 18 | 0 |
| MISSING_MIDDLE_NAME | yes | 5 | 5 | 0 |
| REORDERED | yes | 18 | 18 | 0 |
| WITH_TITLE | yes | 11 | 11 | 0 |
| COMPANY_FORM_CHANGED | yes | 7 | 7 | 0 |
| SAME_SURNAME | no | 11 | 0 | 0 |
| SAME_GIVEN_NAME | no | 11 | 0 | 0 |
| SIMILAR_SURNAME | no | 11 | 0 | 11 |
| GIVEN_NAME_ONLY | no | 11 | 0 | 0 |
| SIMILAR_COMPANY | no | 7 | 0 | 1 |
| UNRELATED | no | 30 | 0 | 0 |

Every spelling of a listed party is found. The false positives are names that begin like a listed name and end
otherwise (`Sahinkaylı` beside `Sahinkayalı`) and one company that shares two of a listed company's three trade words:
string similarity cannot tell a different family from a typo. They are what the whitelist (PR 12) is for: an analyst
proposes, a supervisor approves, and the suppression is counted.

`NameMatchingCalibrationTest` draws the curve on every build and fails if this section's tables or threshold differ
from it. The threshold is rule R05's versioned parameter, and the test also checks that `aml-rules.yml` holds the
threshold the curve gives.

## Consequences

- The formats are real and tested against their structure; the data is not. The README's known limitations say so.
- Listed names are stored in clear text: a sanctions list is published to be matched against, and these are
  invented. The names of a bank's own parties are encrypted (ADR-0030).
- Every load is traceable: which file (SHA-256), when, by whom, and how many entries were kept.
- A change to normalisation, the ignored words or the matcher changes the curve; the build fails until this ADR shows
  the new one, so a change of screening is reviewed as one.

## Known limits

- **A real list is never loaded here.** Loading one in a deployment needs its licence confirmed and the file put
  where the location points; no code changes.
- **A list is loaded only at start-up.** A new publication needs a restart; there is no upload API and no schedule.
- **Only names are screened.** Dates of birth, nationalities and addresses are not stored, so two people with the same
  name cannot be told apart. P4 runs after the transfer (a detective control), so a match is an alert for an analyst,
  not a blocked payment.
- **The variants are generated, not observed.** The curve shows how matching treats the kinds of spelling listed above;
  it says nothing of a kind the set lacks, such as a name in another script or a nickname. A real deployment would
  draw the curve again on its own reviewed matches.
- **Similar surnames are alerts.** Names that differ only in a surname's ending score as high as a typo; the whitelist
  keeps an analyst from reviewing the same pair twice.

## Tests

- `SanctionsListTest`: names without repeats, primary first; empty lists, unnamed entries and repeated ids refused;
  the same file is the same version.
- `SanctionsListSourcesTest`: the three shipped files read as described; weak aliases, vessels and aircraft left out;
  a wrong record count, a `DOCTYPE` (XXE), another publisher's file, a broken date and an unnamed entry refused.
- `LoadSanctionsListServiceTest`, `SanctionsListsConfigTest`: a file loaded twice is one version; a missing or wrong
  file, or a source without a location, stops the start; the recorded digest is the file's SHA-256.
- `NameNormaliserTest`: the dotted and dotless `I` fold alike under the `tr`, `ROOT` and `en` default locales, and a
  decomposed `İ` too; Turkish letters, other diacritics, transliterations, full-width letters, punctuation, titles and
  company forms.
- `NameMatcherTest`: reordered, transliterated and one-middle-name-short names are the same name; a typo is very alike;
  another person with the same surname and a given name alone are not.
- `NameMatchingCalibrationTest`: the curve, the threshold and the table by kind above.
- `SanctionsListsIT` (PostgreSQL): the shipped lists recorded once, names in order, and the database refuses every
  change.

## Amendment: rule R05, screening in detection (2026-12-22)

P4's PR 12a: names are screened as their events arrive. The whitelist (12b) and re-screening when a list changes (12c)
are amendments of their own below.

- **What is screened.** The holder's name when an account opens, and the beneficiary name of every posted transfer. A
  beneficiary match is an alert on the **target** account, the account of the party the name belongs to, not on the
  payer's. P1 takes the beneficiary name as free text, so it can differ from the holder's name, and both are screened.
- **Where.** In the detection topology (`ScreeningTopology`), without state: each name is compared with the lists loaded
  at start-up and dropped. A name exists in memory only, between reading the event and comparing it. It enters no
  store, changelog or repartition topic, so ADR-0028's rule that Streams state holds no name stands.
- **Not a `TransactionRule`.** Those see an account's history; R05 judges one name on its own. It is still a versioned
  rule: threshold and weight in `aml-rules.yml`, its version pinned by `rules.lock` and kept in `rule_version`.
- **Every matching name is an alert** (owner's decision). Each payment to a listed party is a breach of its own, and
  silence on later payments while the first match is reviewed is not acceptable in a sanctions control. One alert per
  account and entry was considered and rejected for that reason, and screening only at account opening because it
  misses a listed name typed into a payment. Repeats on a false match are the whitelist's to stop.
- **Grouping key.** Every R05 alert carries `accountId/listSource/listEntryId`, in the event (`sanctionsMatch.groupingKey`)
  and in `aml_alert_sanctions_match.grouping_key`. It is what an analyst decides about, and cases (PR 16) collect
  repeats by it. The list is part of it because an entry's id is unique only within its list; the list version is not,
  so the key survives a new publication.
- **What an alert says.** The best match only (since 2026-12-23 every match, see the last amendment): list, list version, entry id and similarity, beside the triggering event
  and its transfer. No name, neither the party's nor the listed one. The threshold amount is zero, since R05 has none.
  The alert store refuses an R05 alert without a match, a match on another rule's alert, and a grouping key that is
  not the one of the alert's account and entry.
- **Measured** with the other rules in `docs/aml-evaluation.md`: recall and precision over distinct pairs of account
  and entry, with the number of alerts beside them.

Known limits:

- **The weight, 2.00, is an assumption** for compliance to confirm. Every alert adds its weight to the customer's risk
  score (ADR-0028); since 2026-12-23 the repeats of one match count once.
- **Only the best match was reported** until 2026-12-23: of several entries a name reached the threshold against, the
  most similar one. The last amendment ends that.
- **A payer's name is not screened with the payment.** Transfer events carry no payer name; the payer's own account was
  screened when it opened.
- **An account opened before a list named its holder** is found by re-screening (see the last amendment); until
  12c it was found only when someone paid it.

Tests: `PartyScreeningTest`, `ScreeningTopologyTest`, `StoreAlertServiceTest`, `AlertReaderTest`, `AlertStoreIT`,
`LabelledEvaluationTest`.

## Amendment: the whitelist (2026-12-23)

P4's PR 12b: an analyst says that a match is false, a supervisor who is somebody else agrees, and later matches of the
same account and listed entry are recorded as suppressed instead of raising alerts (K15).

### What an entry covers

- **Key: the matched account and the list entry** (`accountId/listSource/listEntryId`, R05's grouping key). The P4 plan
  said the HMAC of the IBAN and the entry. The owner chose the account id (2026-12-21): it names the same account,
  every event already carries it, and an IBAN's hash is still personal data that would have to be kept, keyed and
  rotated for the life of an entry.
- **A proposal starts from a stored R05 alert.** The analyst names the alert, not an account and an entry, so every
  whitelist entry points at a match somebody examined.
- **It is about one description of the listed entry.** The entry keeps a SHA-256 digest of what the list said about
  it: party type, primary name and aliases. When a later list version describes the entry otherwise, the approval no
  longer counts and the match alerts again. A new version that leaves the entry as it was changes nothing. A proposal
  is refused (`LISTED_ENTRY_CHANGED`) if the list already says something else than it did for the alert.
- **It ends.** The proposal asks for a validity of at most 365 days (`corebank.aml.whitelist.maximum-validity-days`),
  counted from the approval.

### Who decides

`AML_ANALYST` proposes and `AML_SUPERVISOR` approves, rejects or revokes. The proposer never decides, even with both
roles; the domain, and a check constraint in the database, refuse it. One supervisor is enough to revoke, because a
revocation only brings alerts back. A match has one open entry at a time.

### The reason, and the note

A proposal needs a reason code and a note of 20 to 1000 characters (owner's decision). An auditor has to be able to
take a sample of the decisions and make them again, and a code alone is not enough for that. The note can describe a
person, so it is stored only in aml-monitor's database, encrypted under `AML_PII_KEYS`, and never enters an event or a
log. No reply contains it except that of `POST .../note-reveals`, which needs a reason code, logs the opening and
publishes `AmlWhitelistNoteRevealed`. AML staff may open a note, and so may internal audit (see the amendment below). The note is erased, in place, 8 years after its entry ended
(`corebank.aml.whitelist.note-retention`); the decision stays.

### From the database to detection

The database is the source of truth. Every change writes the entry's whole state to the outbox in its own transaction,
as `AmlWhitelistEntryChanged` on `banking.aml.whitelist.v1`. That one topic feeds both the audit trail and detection:

- **Compacted**, with the grouping key as its key, so detection can always rebuild the latest state of every match.
  `min.compaction.lag.ms` equals the other topics' retention, so audit-service has as long as on any other topic to
  read every change before compaction may drop a superseded one.
- **Only aml-monitor may write it** (ACL). A forged entry would keep a sanctions match from raising its alert.

Detection sends each match through a repartition topic, keyed by the grouping key, and joins it with the whitelist in a
`KTable`. **Not a `GlobalKTable`,** which would need no repartitioning: when Kafka refuses a Streams application,
`libs/consumers` replaces its failed threads (ADR-0028), and Kafka Streams cannot replace the thread that fills a
global table, so one refused read would end detection until a restart. The repartition topic holds ids and the match,
never a name.

A match is suppressed only if the entry was approved, the triggering event's `occurredAt` lies from the approval up to
the entry's end or revocation, and the digest is that of the list in force. The match is then published as
`AmlMatchSuppressed` on `banking.aml.suppressions.v1` with the whitelist entry, its approver, the list version and the
triggering event, and counted in `aml.sanctions.matches.suppressed`. Nothing is suppressed silently: the audit trail
holds every suppression. Everything else raises its alert, and so does a state that cannot be read (with an ERROR
line).

### Consequences and limits

- **An approval takes effect a moment late,** once the outbox and Kafka have carried it. A payment in that moment
  alerts although it is covered; one just after a revocation may still be suppressed, on the record.
- **A new proposal replaces the old state on the topic.** An event that occurred under an earlier entry but is read
  after a new proposal alerts. That is the safe direction.
- **If the topic is lost, every match alerts again** until its entry is announced anew, which a job does within minutes
  (last amendment).
- **A suppressed match keeps no parties.** ADR-0030 keeps those of alerted transfers only; after 96 hours they are
  found in the source system by the transfer id.
- **The lists do not say why a person differs.** Dates of birth and nationalities are not stored here, so the analyst
  compares them in the publication itself.
- **For compliance to confirm:** 365 days, 8 years, and the list of reason codes.

Tests: `WhitelistEntryTest`, `WhitelistValuesTest`, `ListEntryDigestTest`, `WhitelistServicesTest`, `WhitelistApiTest`,
`ScreeningTopologyTest`, `SanctionsAlertJsonTest`, `WhitelistIT`, `KafkaAccessControlE2EIT`, `SanctionsWhitelistE2EIT`.

## Amendment: auditors open notes themselves (2026-12-23)

The owner changed the whitelist's first version, in which only AML staff could open a note. **Internal audit is
independent: an auditor's evidence must not depend on the people whose decisions are audited opening it.**

- `AUDIT_READ` may call `POST /api/v1/aml/sanctions-whitelist/{id}/note-reveals`, as AML staff may. A reason
  code is mandatory, for auditors `AUDIT_SAMPLING` and no other (since 2026-12-24), and each opening is logged and
  published as `AmlWhitelistNoteRevealed`, so the audit trail shows the auditors' openings too.
- **Nothing else.** Auditors read no whitelist entry, risk score or alert here and decide nothing. They draw their
  sample from the audit trail, where every `AmlWhitelistEntryChanged` gives the entry's id, reason code, people and
  times (ADR-0021), and open its note by that id.
- **Known limit.** `auditor1`, the synthetic auditor, logs in with P1's demo password, not the AML staff's own
  (ADR-0028). Whoever knows the demo password can therefore open a synthetic note, on the record. A real deployment
  has no shared passwords.

Tests: `WhitelistApiTest`, `SanctionsWhitelistE2EIT`.

## Amendment: re-screening on a new list version (2026-12-23)

P4's PR 12c, decision K7: when a list changes, every account holder is compared with it again. Without this, a person
listed after opening an account would be found only when somebody pays them.

- **The holders are kept.** A plain consumer of its own group (`corebank.aml-monitor.account-holders`, ADR-0010) reads
  `AccountOpened` and stores account id, the opening's event id, currency and the holder's name in `screened_party`,
  the name encrypted under `AML_PII_KEYS` (ADR-0030). The account's row recognises a redelivered opening. The group
  starts at the earliest offset, so the openings Kafka still keeps (7 days) are stored too.
- **What counts as a change.** Each row keeps what it was last screened with, as one id: R05's version and parameters
  and the version of every list in force. A new list version gives another id, and so does a new threshold. The job
  `aml-rescreening` (ShedLock, every 10 minutes) screens the rows whose id is another, in batches of 200. A batch's
  alerts and marks are one transaction, so a run that stops goes on where it stopped.
- **Every entry the name reaches the threshold against is judged,** not only the best one, as in detection since the
  amendment below. A new entry could otherwise hide behind a better match that was decided about long ago.
- **A match is raised only if it says something new:** no alert on the same account and entry was raised while the
  list described the entry as it does now (its digest, as for the whitelist). An unchanged entry, whitelisted or not,
  is known and raises nothing; its digest is taken from the list version the earlier alert names. A new or changed
  entry raises an alert, also if the match was whitelisted before the change.
- **The alert** is the same `AmlAlertRaised` event on the same topic, written through the outbox with the actor
  `system:aml-rescreening`. It names the opening as its trigger, no transfer, and the time of the re-screening as its
  window and detection time. Its id is made from the rule version, account, opening, list version and entry.
- **Counted, not silent.** `aml_sanctions_holders_rescreened_total` and `aml_sanctions_rescreening_matches_total` with
  `outcome` `raised` or `known`. A job that stops is `CorebankJobStale`'s (1 hour).
- **A holder waits 15 minutes** (`corebank.aml.rescreening.settle-time`) before the first re-screening, so that
  detection's own alert on the opening is stored and the match is known. If detection runs further behind than that,
  both find the match; since the amendment below it is then the same alert, stored once.

Known limits:

- **Beneficiary names of past transfers are not screened again.** They are held for 96 hours only (ADR-0030); a holder
  at this bank is found through the account.
- **Accounts opened before the openings Kafka still keeps** have no stored holder and are not screened again. P1 has
  no way to publish them once more.
- **A changed name would not be seen:** P1 has no event for it. Nor has it one for a closed account, so holders of
  closed accounts would go on being screened (ADR-0030).
- **During a rolling update with a new list** two instances can hold different versions and screen the same holders in
  turn, until the old one stops. A match whose alert is stored is known to both.

Tests: `HolderRescreeningTest`, `RescreeningServicesTest`, `AccountHolderReaderTest`, `RescreeningIT` (PostgreSQL and
Kafka: a new list version alerts on a new and a changed entry once and not on an unchanged one; the name is stored
encrypted only), `TransactionMonitoringE2EIT`.

## Amendment: an alert for every listed entry a name matches (2026-12-23)

Detection reported only the entry a name matched best. If an analyst had whitelisted that entry, the match was
suppressed, and another entry the same name also reached was never mentioned: an approval about one listed person
silenced a match with another. The owner's decision:

- **Every entry that reaches the threshold is a match of its own,** in detection as in re-screening. One event raises
  one alert per account and entry, the pair an analyst decides about, precision is measured on and the risk score
  counts. The amendment of 2026-12-22 stands: another payment to the same party is another alert.
- **The whitelist suppresses its own entry only.** Matches meet the whitelist by grouping key, one by one, so the other
  entry's alert is raised beside the recorded suppression.
- **One id for one finding.** An R05 alert's id is made from the rule version, account, event, list version and entry,
  whoever finds it. A match detection and a re-screening both find is stored once, so the order in which they run
  does not matter.
- **The risk score** counts each matched entry once, so a party on two lists now scores two matches. The model becomes
  version 3 (ADR-0028).
- **The cost** on the evaluation's traffic is four more alerts in five runs, all on one synthetic person whom two lists
  name (`docs/aml-evaluation.md`). R05's own version stays 1: its threshold and weight have not changed.

Known limit, unchanged: **a transfer's beneficiary name is screened once, when the payment is posted, against the
lists in force then.** When a list changes later, past transfers' beneficiary names are not screened again; only
account holders are. A beneficiary with an account at this bank is found as its holder.

Tests: `PartyScreeningTest`, `HolderRescreeningTest`, `ScreeningTopologyTest` (a party on two lists; a whitelisted entry
beside a second one), `RescreeningIT` (a holder on two lists alerted on once per entry, and not again),
`LabelledEvaluationTest`.

## Amendment: the topic is put right from the database (2026-12-24)

"The database is the source of truth" was only half true: nothing brought the topic back when Kafka lost it, and every
update did lose it (ADR-0025). A volume makes that rare, not impossible.

- **A comparison** (job `aml-whitelist-restatement`, ShedLock) ten seconds after the start and every five minutes. It
  reads the whole compacted topic, not detection's store, which is empty while it is restored and holds one instance's
  partitions only.
- **An approval in force that the topic lacks** is announced again: the same state in a new event, with the actor
  `system:aml-whitelist-restatement`, through the outbox. Compaction makes a repetition harmless, and the audit trail
  shows it for what it is.
- **An approval the topic still has after its revocation** is announced as revoked. That is the dangerous direction,
  because it keeps alerts back; a topic older than the database can cause it.
- **An approval the database never held** cannot be put right from it. It is reported at ERROR and by the alarm
  `CorebankAmlWhitelistUnfounded`; a new proposal for the match replaces it.
- **No race with a decision.** Entries changed within the last minute are left out, because their own event may still be
  in the outbox. The others are locked and announced as they are at that moment.
- **Measured:** the gauges `aml_whitelist_entries_missing` and `aml_whitelist_entries_unfounded` show what the last
  comparison found. One run puts a loss right, so a value that stays for 15 minutes raises
  `CorebankAmlWhitelistIncomplete` or `CorebankAmlWhitelistUnfounded`.

Until the first run a whitelisted match alerts, the safe direction. Tests: `RestateWhitelistServiceTest`,
`WhitelistRestatementIT`, and the upgrade test, which deletes Kafka's volume and waits for the suppression to return.
