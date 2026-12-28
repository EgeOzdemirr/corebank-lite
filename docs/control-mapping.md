# Controls mapped to COBIT 2019 and BDDK (draft)

> **Draft, waiting for the owner's review.** It says which article a control is about. It does not say that
> corebank-lite complies with it: this is a portfolio project, not a bank, and no lawyer or auditor has read this page.

The short table is in the [README](../README.md#controls-mapped-to-cobit-2019-and-bddk-draft). This page says what each
article asks for in our own words, what the control does about it and what stays open.

## How it was made

- **Articles** were read in the official text on 2026-12-26, from the files of the state's legislation portal
  (mevzuat.gov.tr) listed below. For BSY the articles used here were also compared with the text first published in the
  gazette: they are the same. Whatever could not be read would say "not verified"; today nothing does.
- **COBIT 2019** appears as codes of objectives only, chosen by us, **not compared with ISACA's text**, which is not
  free. No text of ISACA's is copied here. Before anybody relies on that column, it has to be compared with the
  publication.
- **No translation is official.** The Turkish text decides; the sentences here are summaries.

## Sources

| Short name | Regulation | Gazette | In force since | Last change shown on 2026-12-26 |
| --- | --- | --- | --- | --- |
| [BSY] | BDDK, Bankaların Bilgi Sistemleri ve Elektronik Bankacılık Hizmetleri Hakkında Yönetmelik | 2020-03-15, 31069 | Article 13: 2020-07-01, the other articles used here: 2021-01-01 (article 46) | 2020-06-20, 31161 |
| [İSEDES] | BDDK, Bankaların İç Sistemleri ve İçsel Sermaye Yeterliliği Değerlendirme Süreci Hakkında Yönetmelik | 2014-07-11, 29057 | 2014-07-11 (article 66) | 2017-03-04, 29997 |
| [5549] | Suç Gelirlerinin Aklanmasının Önlenmesi Hakkında Kanun | 2006-10-18, 26323 | 2006-10-18 (article 29) | 2024-07-26, law 7521 |
| [Uyum] | MASAK, Suç Gelirlerinin Aklanmasının ve Terörün Finansmanının Önlenmesine İlişkin Yükümlülüklere Uyum Programı Hakkında Yönetmelik | 2008-09-16, 26999 | 2009-03-01 (article 33); the sentences of 7(1) on freezing decisions: 2025-02-25 | 2025-08-22, 32994 |
| [Tedbirler] | MASAK, Suç Gelirlerinin Aklanmasının ve Terörün Finansmanının Önlenmesine Dair Tedbirler Hakkında Yönetmelik | 2008-01-09, 26751 | 2008-04-01 (article 51) | 2026-10-07, decision 11845 |
| [6415] | Terörizmin Finansmanının Önlenmesi Hakkında Kanun | 2013-02-16, 28561 | 2013-02-16 (article 20); 5(1) as it reads now: 2020-12-31 | 2020-12-31, law 7262 |
| [7262] | Kitle İmha Silahlarının Yayılmasının Finansmanının Önlenmesine İlişkin Kanun | 2020-12-31, 31351 (5th repeated issue) | 2020-12-31 (article 43) | 2025-03-01, Constitutional Court |

Only BSY and İSEDES are BDDK's. Money laundering is MASAK's field, so the monitoring's rows stand on its regulations.

## IT general controls

| Control | What the articles ask for | What the control does | What stays open |
| --- | --- | --- | --- |
| ITGC-SOD-01 | BSY 11(1), 11(5): access follows segregation of duties; nobody starts, approves and completes a critical transaction alone. İSEDES 10(1): conflicting functions lie with different staff | Compares every account's effective roles with a versioned matrix of pairs that must not meet | Rights inside a database or on GitHub |
| ITGC-AR-01 | BSY 11(6): access only as needed. 11(9): accounts follow changes in human resources without delay. 11(10): a code of one's own per user. 11(12): automatic reports on locked and disabled accounts and on passwords that expired or never do. 11(14): profiles of normal use, to find unusual logins and unused accounts, and to block the latter if nobody needs them | Finds accounts without an employee, leavers whose account still works, roles beyond the title, accounts unused for 60 days, and removals that were decided and not done | 11(12): none of its reports. 11(14): unused accounts are reported, not blocked, and there are no profiles. The HR list is synthetic |
| Access review campaign | BSY 11(6): the owner of the asset reviews its users at least once a year | People decide on every staff account, with a reason; nobody on their own, and `INFOSEC_OFFICER` on the reviewers | The reviewer is not the asset's owner, and nothing reports a year without a campaign |
| ITGC-AR-02 | BSY 11(7): privileged accounts get extra login controls, go only to whoever needs them, are logged and reviewed, raise an alert when made or deleted, are not shared, and change their passwords | Compares every administrator, service account and database login with a register of owner, reason and privileges; keeps the changes of roles of the last 30 days as evidence | The extra login controls, the alerts and the passwords |
| ITGC-CM-01 | BSY 22(1): nobody alone writes code and moves it to production. 22(9): version control protects the integrity of code that moves between environments, and its owner approves before production. 24(1), 24(3): every change is requested, assessed, authorised, tested and recorded. 24(2): the main version is recorded, and every change in order with its date | Tests every commit on `main`: a pull request, an independent approval, green required checks on the merged commit, and the branch's rules as declared. Git holds the history that 24(2) describes: each change, in order, dated | No second person approves (RA-2026-001). No production, so no release and no approval before one. No version has been released: every build is `0.1.0-SNAPSHOT` with its commit |
| ITGC-OPS-01 | BSY 12(1), 12(2): records are correct, complete and not duplicated. 23(1): applications control what they take in, process and give out, reconciliation included. İSEDES 15(2)(ç): accounts are compared and reconciled regularly | Tests that the nightly comparison of balances with the ledger ran and found nothing | Nothing outside the bank is compared |
| ITGC-OPS-02 | BSY 13(6): changes to the audit records are prevented and found, and nobody touches the records of their own actions | Has audit-service recompute the whole hash chain and compare its index by subject with it (ADR-0039), and tests the answers | The chain is anchored nowhere outside its database (ADR-0011) |
| ITGC-APP-01 | BSY 11(5), 23(1): one person starts, another approves, where needed. İSEDES 15(2)(c): dual control, and approval above set limits | Looks at every posted transfer and reversal: whoever checked it is not whoever asked for it, and nobody left out a check that was needed | Whether a check was needed is transfer-service's own word |
| ITGC-APP-02 | BSY 11(5), as above. Uyum 8(2): whoever monitors, controls or audits transactions does not carry them out | Looks at every closed case: its approver neither proposed the closure nor ever worked on the case | Dismissed alerts |
| ITGC-DAT-01 | 5549 8(1), Tedbirler 46(1): documents, books and identification records are kept for eight years. Tedbirler 46(2): that includes the reasons for not reporting a suspicious transaction | Compares every decision with its deletion: nothing of the record goes before its 8 years, and all of it goes after them | The monitoring's records only. Its copy of the names in a false positive ends after 90 days; the transfer itself stays with transfer-service. Personal data law (KVKK) was not read for this page |

## Other main controls

| Control | What the articles ask for | What it does | What stays open |
| --- | --- | --- | --- |
| Maker-checker (ADR-0005, ADR-0016) | BSY 11(5), 23(1); İSEDES 15(2)(c), as for ITGC-APP-01 | A transfer above the threshold and every reversal need a second person | Transfers up to the threshold |
| Audit trail (ADR-0010, ADR-0011, ADR-0035, ADR-0036, ADR-0037, ADR-0038) | BSY 13(1): which system, when, what changed, who. 13(2): good enough to investigate an incident. 13(3): at least five years for changes to banking records, every access to sensitive or secret data, changes of access rights and refused access. 13(4): queries to other institutions' data and their purpose for five years, reviewed at least monthly. 13(6), as for ITGC-OPS-02 | Keeps every business event, every login, refused login, refused request, change of rights and look of staff at an account, transfer, reversal or AML case in an append-only hash chain | See the next section |
| Field encryption (ADR-0014) | BSY 9(2): current algorithms, keys long enough for a set lifetime, blocked once it ends, safe throughout. 9(3): sensitive data is stored encrypted and sent over connections secured end to end | Encrypts names, identity numbers and messages of the audit trail with keys per service; internal gRPC and Kafka use TLS | No set lifetime for keys, no KMS or HSM, Kafka stores its events unencrypted, and HTTP, PostgreSQL and Redis connections between the containers have no TLS |
| AML rules R01-R04, R06 (ADR-0028) | 5549 4(1), Tedbirler 27(1): suspicious transactions are reported. Tedbirler 28(2): within ten business days. Tedbirler 18(1), Uyum 15(3)(c): complex and unusual transactions get attention. Uyum 15(3)(d): linked transactions are watched together. Tedbirler 19(1), Uyum 15(3)(ç): transactions fit the customer. Uyum 15(3)(a): high-risk customers are watched | Detects structuring and other patterns, scores customers, and has analysts decide with a reason | Nothing is sent to MASAK, and nothing watches the ten days. No country risk, Uyum 15(3)(b) |
| Sanctions screening and whitelist (ADR-0031) | 6415 5(1), 12(4); 7262 3(1), 3(4): freezing decisions are carried out without delay. Uyum 7(1): customers and transactions are watched against them, with criteria for possible matches | Screens account holders and beneficiaries, now and when a list changes; a second person approves a false match | The lists are synthetic and nothing is frozen. No article on a whitelist was found; it stands on Uyum 7(1)'s criteria for possible matches only |
| Accepted risks (ADR-0033) | BSY 32(2): findings are followed in an action plan, and those without a date, overdue, extended by more than a year or cancelled go to the audit committee. 32(3): internal control or internal audit, whichever found it, decides that a finding is closed | An accepted finding stays a finding, has an owner, a reason and an end, and leaves the control `NOT_EFFECTIVE` | See the next section |
| Evidence packs (ADR-0034) | BSY 30(3), 31(5): evidence of internal control and internal audit work is kept for at least three years | Packs of closed cases and of the audit period, with their digest in the audit trail; names and reasons are encrypted and readable for 8 years | No signature |

## Requirements known not to be met, and one that does not apply

**BSY 13(3), five years for access records.** For what is in the audit trail this is met: audit-service has no job,
setting or API that deletes a record, and its database refuses `UPDATE`, `DELETE` and `TRUNCATE` (ADR-0011), so nothing
in the trail ends before five years. A retention rule, if one ever comes, must not be shorter than that. Since ADR-0038
every access of staff to customers' data **through the services** is in the trail, also what AML staff look at in
aml-monitor. One kind of access is not:

- **Direct access to a database.** Whoever logs in to PostgreSQL as its administrator, or with a service's own password,
  reads what the database holds, and nothing records it. Names, identity numbers and notes are encrypted there
  (ADR-0014); accounts' IBANs, balances, amounts, and which customer has an AML case are not. ITGC-AR-02 checks who
  holds such a login, not what they read.

**Outside 13(3): the runs of the reconciliation in account-service.** The article is about access to sensitive or secret
data, and `GET /ops/reconciliation-runs` and `/{runId}` hold none: totals, identifiers of accounts and postings, and
differences. No balance, IBAN or name is in the answer (ADR-0023), so looking at it is not recorded. Whoever needs the
balance behind a difference opens the account, with a reason and on record (ADR-0037).

What is in it: what staff look at in account-service and transfer-service (ADR-0037) and in aml-monitor (ADR-0038), with
its reason, the reads by third parties (ADR-0026), every read of the trail itself (ADR-0021), and refused access: a
refused login, of a person or of a service (ADR-0035), a request refused with 401 or 403, with the user if a valid token
names one and as a count if not (ADR-0036), and somebody else's account or transfer that was answered with "not found"
(ADR-0037).

Logins, refused logins and changes of rights come from Keycloak, which keeps them for 90 days; audit-service brings them
into the trail every minute (ADR-0035). The trail has them from its first run on and up to 90 days before, and it says so
where Keycloak lost some.

**BSY 13(4), API queries kept for five years and reviewed monthly: does not apply today.** The article is about queries
the **bank** sends to data held by **other institutions**, and why it sent them. corebank-lite sends none. Whoever adds
such a query has to add its record and the monthly review with it. Open banking here runs the other way: others query
this bank, and those reads are access to customers' secret data, which is 13(3), above.

**BSY 13(5), backups of the audit records.** The repository sets up no backup of any database.

**BSY 11(12), reports on accounts.** Nothing reports locked or disabled accounts or the age of passwords.

**BSY 32(2) and 32(3), findings.** The regulation has overdue and extended findings reported to the audit committee, and
leaves the decision that a finding is closed to internal control or internal audit. Here the owner of the repository
accepts a risk through a pull request, on their own word: there is no committee, and the person who accepts is the
person whose changes were found. The control softens this and does not cure it: the acceptance ends by itself, its
overdue review is shown, and the finding stays in every report.

[BSY]: https://www.mevzuat.gov.tr/File/GeneratePdf?mevzuatNo=34360&mevzuatTur=KurumVeKurulusYonetmeligi&mevzuatTertip=5
[İSEDES]: https://www.mevzuat.gov.tr/File/GeneratePdf?mevzuatNo=19864&mevzuatTur=KurumVeKurulusYonetmeligi&mevzuatTertip=5
[Uyum]: https://mevzuat.gov.tr/File/GeneratePdf?mevzuatNo=12426&mevzuatTur=KurumVeKurulusYonetmeligi&mevzuatTertip=5
[Tedbirler]: https://www.mevzuat.gov.tr/MevzuatMetin/21.5.200713012.pdf
[5549]: https://www.mevzuat.gov.tr/MevzuatMetin/1.5.5549.pdf
[6415]: https://www.mevzuat.gov.tr/MevzuatMetin/1.5.6415.pdf
[7262]: https://www.mevzuat.gov.tr/MevzuatMetin/1.5.7262.pdf
