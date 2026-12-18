# ADR-0031: Sanctions screening against synthetic lists in the publishers' formats

- **Status:** Accepted (the lists; name normalisation and the match threshold follow in P4's PR 11, screening and the
  whitelist in PR 12)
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

A new publication is put in force by pointing the location at the new file and restarting. Screening everything again
against a new version is PR 12 (K7).

## Consequences

- The formats are real and tested against their structure; the data is not. The README's known limitations say so.
- Listed names are stored in clear text: a sanctions list is published to be matched against, and these are
  invented. The names of a bank's own parties are encrypted (ADR-0030).
- Every load is traceable: which file (SHA-256), when, by whom, and how many entries were kept.

## Known limits

- **A real list is never loaded here.** Loading one in a deployment needs its licence confirmed and the file put
  where the location points; no code changes.
- **A list is loaded only at start-up.** A new publication needs a restart; there is no upload API and no schedule.
- **Only names are screened.** Dates of birth, nationalities and addresses are not stored, so two people with the same
  name cannot be told apart. P4 runs after the transfer (a detective control), so a match is an alert for an analyst,
  not a blocked payment.

## Tests

- `SanctionsListTest`: names without repeats, primary first; empty lists, unnamed entries and repeated ids refused;
  the same file is the same version.
- `SanctionsListSourcesTest`: the three shipped files read as described; weak aliases, vessels and aircraft left out;
  a wrong record count, a `DOCTYPE` (XXE), another publisher's file, a broken date and an unnamed entry refused.
- `LoadSanctionsListServiceTest`, `SanctionsListsConfigTest`: a file loaded twice is one version; a missing or wrong
  file, or a source without a location, stops the start; the recorded digest is the file's SHA-256.
- `SanctionsListsIT` (PostgreSQL): the shipped lists recorded once, names in order, and the database refuses every
  change.
