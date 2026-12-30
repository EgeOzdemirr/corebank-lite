# ADR-0033: IT general controls that are independent of what they control

- **Status:** Accepted (the service and its rights; the controls follow step by step during P4)
- **Date:** 2026-12-24; a role of its own in place of `AUDIT_READ` the same day; an independent approval for the
  reviewers, change management on GitHub, accepted risks and audit periods on 2026-12-25
- **Builds on:** ADR-0012 (realm), ADR-0015 (gateway), ADR-0025 (Kafka users), ADR-0028 (two P4 services), ADR-0029
  (database roles)

## Context

The IT general controls test P1 and transaction monitoring: who holds which rights, whether two people took part where
two are required, whether changes were reviewed, whether jobs, reconciliation and the audit chain are in order.
Internal audit relies on their verdicts, and a verdict is worth as much as the independence of whoever gives it.

In the three lines of defence, operations own the risk (P1's staff), compliance monitors it (the AML staff) and
internal audit gives assurance on both. The controls serve the third line. ADR-0028 therefore gave them a service of
their own. This record says what the service may do, what it may not, and what keeps it so.

## Decision

### It reads the systems it tests and writes only to itself

`services/itgc-controls` changes nothing outside its own database. If it could change a role, a transfer or a case, it
could also make its own test pass, and a finding could be blamed on the tester. Each way out is closed twice, by the
system that would be changed and by the service's own code:

| System | What the service holds | What refuses a write | Test |
| --- | --- | --- | --- |
| PostgreSQL | the role `itgc_controls`, owner of `corebank_itgc` | it may connect to no other database (ADR-0029) | `DatabaseIsolationE2EIT` |
| Keycloak | the client `itgc-controls` with `view-users`, `view-events` and a look at the client `realm-management` | the admin API: 403 | `ItgcControlsE2EIT` |
| The services, through the gateway | the realm role `ITGC_COLLECTOR` in the same client's token | every service's endpoint rules and audiences | `ItgcControlsE2EIT` |
| GitHub | a token for this repository only, with read access to contents, pull requests and workflow runs | the token's permissions | ArchUnit below |
| Kafka | the user `itgc-controls`: Read on the topics below | Kafka's access control lists | `KafkaAccessControlE2EIT` |
| Its own code | - | ArchUnit: HTTP calls only read; no Kafka producer or administration client, no Keycloak administration client, no internal gRPC API | `IndependenceRules` |

`IndependenceRulesTest` shows that each ArchUnit rule finds the breach it forbids, so a rule that no longer matches
anything does not pass unnoticed.

Two writes are not exceptions to this. The service may publish events about its own work (`banking.itgc.*`, from the
first control run on), through its outbox: they are its results, and no controlled system reads them. An event it cannot
read goes to its own dead-letter topic (ADR-0010).

### Rights in Keycloak

- **A client of its own.** `itgc-controls` is a confidential client with a service account and no login flow.
  aml-monitor has no client and no service account, and none of its staff can read the user directory: whoever is
  tested holds no key of the tester, and the other way round.
- **Two rights of `realm-management`:** `view-users` (which includes looking up users and groups) and `view-events`.
  Neither `manage-*` nor `view-clients` or `view-realm`. A control that needs more asks for it in its own change.
- **A look at one client.** With these two rights alone Keycloak hides who holds a role of `realm-management`, which is
  who administers the realm, and does so behind an empty answer. The realm therefore has a fine-grained permission
  that lets this service's account view the client `realm-management`: its roles and who holds them. `view-clients`
  would have done the same and shown every client's settings, their secrets included.
- **`ITGC_COLLECTOR` and nothing else** of the realm roles, not even the default ones. It opens `GET /audit/verify`,
  `GET /audit/subjects/verify` (ADR-0039) and `GET /ops/reconciliation-runs`, not `/audit/records`; a control that needs another read adds it in its own change.
- **Audiences:** `gateway`, `audit-service` and `account-service`; every other service refuses the token.
- **The admin API's token is asked for separately.** Since 26.8 Keycloak's admin API accepts only tokens with the
  scope `kc-admin-api`. It is an optional scope of this client, so the token sent to the services does not open the user
  directory if one of them leaks it. One other client of the realm file may ask for it, audit-service's, to read events
  only: whoever tests the audit trail does not write it (ADR-0035).

### A machine does not hold the auditors' role

The client first held `AUDIT_READ`, the role of internal auditors. That role also opens the notes of decisions and gives
out the notes' key of an evidence pack, for the reason `AUDIT_SAMPLING` (ADR-0032, ADR-0034). Only the missing audience
kept the service from them: one more line in the realm file, and a service account could have read why an analyst
decided as they did. A control needs the fact of a decision and who took it, never its reason, and a machine cannot
answer for the reason it gives. So there are three barriers now, each enough by itself:

1. The role: `ITGC_COLLECTOR` opens nothing in aml-monitor.
2. The audience: the token does not name aml-monitor.
3. aml-monitor gives roles to people only. A token without a login session (the claim `sid`) carries no role there,
   whatever its account holds, so every endpoint answers 403: notes, parties, keys, packs and everything else.

The third asks for what a person's token has, not for what a service account's has. Keycloak's `client_id` claim and its
`service-account-…` user name come from an optional scope, and the clients of the realm file do not have it: their
tokens look like a person's but for the session. A check for those claims would have refused nothing.
`AmlApiE2EIT` proves it with a client made for the test that holds `AUDIT_READ` and names aml-monitor.

### Rights in Kafka

Read on six topics by name: `banking.transfers.posted.v1` and `banking.transfers.reversed.v1` (maker and checker),
`banking.aml.alert-triage.v1` and `banking.aml.cases.v1` (second approvers), `banking.aml.case-record-deleted.v1` and
`banking.aml.evidence-key-destroyed.v1` (retention). ADR-0028 planned the prefixes `banking.transfers.` and
`banking.aml.`; named topics are less: neither requested or failed transfers nor who opened whose personal data reach
the service unless a control needs them. The group prefix is `corebank.itgc-controls.`.

Transfer events carry names and IBANs, which Kafka cannot leave out. The service stores identifiers, actors and states
only (ADR-0028) and logs no message content.

### A container gets a credential with its first use

The user, the client and their rights existed before the first control, so the tests above pinned them first; the
running container got the Kafka password and the client secret only with the control framework, whose results go through
the outbox and whose first control asks Keycloak. The token's client credentials flow is the one POST the service sends
to another system. It is in `libs/security`, which lost its tie to gRPC for this, because the service may not know the
internal gRPC APIs.

### The reviewer

`ITGC_REVIEWER` is a person: it reads the controls and decides in access reviews. There are two synthetic reviewers,
`itgcreviewer1` and `itgcreviewer2`, since nobody reviews their own access. They have a password of their own
(`COREBANK_ITGC_USER_PASSWORD`), because the demo password opens the logins of those they review. Auditors
(`AUDIT_READ`) read the same API. Nobody else does, and a token without a login session has no role here either
(`StaffTokenConverter`, now in `libs/security`): a decision is a person's.

### Who approves the reviewers

Amended on 2026-12-25. With reviewers only, `itgcreviewer1` and `itgcreviewer2` were the only ones who could decide on
each other, and two people who approve each other prove nothing. So the access of an account with `ITGC_REVIEWER` is
decided on by `INFOSEC_OFFICER`, information security, which has no other part in the controls: it reads access reviews
and decides on the reviewers' accounts, opens no review and reads no control's result. Banks give this to information
security or to the reviewer's manager. A manager is inside the line that is reviewed and may be a reviewer too;
information security already answers for who has access to what, and its role is one the matrix can keep apart.

The realm has two synthetic officers, `infosecofficer1` and `infosecofficer2`, whose own accounts the reviewers decide
on. With one, whoever approved the officer would always be approved by them. They have a password of their own
(`COREBANK_INFOSEC_USER_PASSWORD`): with the reviewers' password, a reviewer could log in as the one who approves them.

### The segregation of duties matrix is data with a version

Which roles one person must not hold together is in `sod-matrix.yml` with the reason of each pair, changed only through
a pull request. The service stores every version it has run with in an append-only table, and does not start when a
known version's content has changed: a verdict names the version it was given under, and that version must stay what it
was. `GET /api/v1/itgc/sod-matrix` shows the one in force.

Besides the pairs P1 and ADR-0028 already kept apart, the reviewer conflicts with three roles:

- `USER_ADMIN`: whoever grants access would review it.
- `AML_ANALYST` and `AML_SUPERVISOR`: whoever works cases would review the controls on them.

`INFOSEC_OFFICER` conflicts with the same three and with `ITGC_REVIEWER` itself (version 3): whoever approves the
reviewers is not one of them, does not give out access, and does not work what they test.

The roles of services and of third parties are listed as well (`service-roles`, `ITGC_COLLECTOR` among them since version
2): no person may hold one. An end-to-end test compares the matrix the service serves with the pairs and the client
roles the realm's test uses, so they cannot drift apart.

### One frame for every control

A control says what it is and tests its source; everything else is the same for all of them:

- **The whole population is tested**, not a selection. In addition an auditor gets a sample to test again by hand.
  Nobody chooses it and anybody can draw it again: it is the items whose SHA-256 of `seed:subject id` is lowest, and
  the random seed is kept with the run. The population itself is not kept, only its size and the SHA-256 of its sorted
  ids, so the service does not become a second user directory.
- **Three outcomes.** `EFFECTIVE`, `NOT_EFFECTIVE` as soon as there is one finding, and `SOURCE_UNAVAILABLE` when the
  source could not be read, with the reason. The last one is no verdict and never a clean one.
- **A test without an answer is not clean either.** One source can answer some of a control's tests and not another.
  Then the others' findings stand, the run names the test and the reason, and without any finding the outcome is
  `SOURCE_UNAVAILABLE`, never `EFFECTIVE`. What the test found before stays `OPEN` until a run can run it again.
- **Nothing to test is no verdict** (2026-12-31, asked for by the owner). A source can be read whole and hold nothing in
  the audit period: no case yet, or transfers only from before it. Until then such a run was `EFFECTIVE`, which claims
  that something was seen to work. Now it is `SOURCE_UNAVAILABLE` with the reason `NOTHING_TO_TEST`, on the test
  `WHOLE_POPULATION`. A finding still stands without a population: a reconciliation that never ran is one.
  - **Shown apart from a source nobody could read:** as `NOTHING_TO_TEST` in the panel and on the dashboard (a series of its
    own), by its reason in `runs.csv` and `controls.csv`, and in words in the pack's report. The event keeps its closed
    list of reasons (`NOT_RECORDED`) and names `NOTHING_TO_TEST` among its unavailable tests.
  - **No alarm.** Nobody can do anything about it, so the job counts as succeeded. `corebank-nothing-to-test.test.yml`
    loads every alarm rule and holds that none of them rings, for two and a half days.
  - **The runs from before stay as they were recorded.** The table is append-only, and a record that is corrected later is
    worth less than one that is wrong and says so. A run that is `EFFECTIVE` over an empty population is marked wherever it
    is shown (`verdictOnEmptyPopulation`, `verdict_on_empty_population`), and each control's report counts them. Packs
    made before the change stay as they are, too; a new pack of the period marks the same runs.
- **A run names what it judged by:** the control, the version of its test and that of its data, such as `sod-matrix v2`.
- **Runs, findings and samples are append-only**, by trigger. A finding's state is derived from the runs: `OPEN` if the
  latest run that had an answer to its test has it, `RESOLVED` if a later one no longer does. A run without its source
  changes neither. A finding that comes back is a new line, so each line has one opening, one resolution and the time
  between them. `RISK_ACCEPTED` stands for `OPEN` while an acceptance covers it (below), and changes no outcome.
- **Each run enters the audit chain** as `ItgcControlRunCompleted` on `banking.itgc.control-run.v1`, in the transaction
  that stores it, by the actor `system:itgc-<control>`. It holds the outcome and counts and nobody's id.
- **Each control is a job** of its own name (`itgc-sod-01`), every six hours, under a lock and the job metrics of
  ADR-0018. A run without its source counts as failed, so a control without a verdict raises `CorebankJobFailing`
  within a minute, and `CorebankJobStale` (critical) after 13 hours.
- **An open finding raises an alarm.** `CorebankItgcControlNotEffective` (warning) fires for a control while
  `corebank_itgc_open_findings` is above zero: findings of the audit period that are still there and that nobody
  accepted, counted from the database every five minutes. It does not follow the latest outcome, which stays
  `NOT_EFFECTIVE` while a risk is accepted and is never `EFFECTIVE` for ITGC-CM-01; that alarm would ring for good. An
  acceptance that ends brings it back without a new run. A test nobody can answer (`NEEDS_WRITE_ACCESS`,
  `OBSERVED_TOO_SHORT`, `NOT_PUBLISHED_YET`) raises none, as before, and neither does `NOTHING_TO_TEST`.

The reviewer and auditors read runs under `/api/v1/itgc/control-runs` and findings under `/api/v1/itgc/findings`. Nobody
starts a run, changes one or dismisses a finding there.

### Did the control run throughout the period?

(2026-12-26, asked for by the owner.) A verdict says what a run found. An auditor asks first whether the control ran at all
between two verdicts, and nothing in a clean run shows that the ten before it are missing. So
`GET /api/v1/itgc/controls` lists every control, also one that never ran, with:

- **the expected interval**, today six hours from the end of a run to the start of the next, and **the runs** counted;
- **the missed runs:** a pause of `n` whole intervals between two runs, or since the last one, holds `n - 1` runs that
  were due and did not start. A late run is not a missed one;
- **the longest pause** without a run, with its start and end;
- **the runs without a verdict**, how many of them had nothing to test, and the longest time without one. A control that
  runs every six hours and never reads its source is regular and still says nothing.

Counting starts with the audit period, or with a control's first run if that came later, and the report says which.
The time before a control's first run is no pause: there was no control, and hiding that in a number of missed runs, or
leaving it out, would both be wrong. The stack is a demo that its owner stops, so its pauses are real and shown as such.
Everything is derived from the runs on record, which nobody can add later or remove. The interval is today's setting,
not kept with each run: a change of it is a pull request, which ITGC-CM-01 tests.

Reviewers and auditors read all of this in the management panel too (`Controls`, `Control findings`; ADR-0020). It shows
what the API gives and starts, changes or dismisses nothing.

### Every verdict is on an audit period

An audit answers for a period. Without one, what went wrong before a control existed would count against it for ever, and
nobody could see whether it works now. So every run judges the period in `audit-period.yml`, in the frame, for every
control:

- **What happened in the period decides.** Outcome, population, digest, sample and counts are the period's.
- **What happened before it is reported, not hidden.** It is tested the same way, and each run shows it under a heading
  of its own (`beforePeriod`) with its own counts and every finding. The findings list marks it, and the audit trail's
  event counts it apart (`findingCountBeforePeriod`).
- **What exists now belongs to the period**, however old it is: an account with two roles that must not meet has them
  today. ITGC-SOD-01, ITGC-AR-01 and ITGC-AR-02 test what exists, so all they find is the period's. ITGC-CM-01 tests
  events.
- **Whoever is tested does not choose the date.** A pull request counts by GitHub's time of its merge. The date of a
  commit pushed without one is whatever its author wrote, so it is not used: such a commit is no later than the next
  pull request merged on top of it, and belongs to the period unless that one was merged before the period.
- **The start has a version.** The service keeps each version it has run with in the append-only
  `audit_period_version`, and every run names its own. A start changed under a known version, or one that lies in the
  future, stops the service.

**The first period starts on 9 December 2026** (Istanbul time). The start follows from the day the control was put into
operation, not from its result: it is the first full day on which the required checks and SonarCloud's quality gate ran
together on `main` (evidence: the merge commit of #56, `82d4eae`, on the evening of 8 December). The findings from before
it stay visible in every report. Moving the start takes a pull request, so the move itself is in ITGC-CM-01's scope.

### ITGC-SOD-01: roles that must not meet

The control reads every account of the realm with its effective realm roles, those from groups and composite roles
included, and compares them with the matrix. It finds two roles the matrix keeps apart on one account
(`CONFLICTING_ROLES`), on a service's too, and a service role on a person (`SERVICE_ROLE_HELD_BY_PERSON`). A disabled
account counts: enabling it gives both roles back at once.

Keycloak answers some questions a client has no right to with an empty list and status 200 (found on 26.8.2). Read as
it stands, that would be "nobody holds anything". So before anything else the control reads the roles of its own account,
which holds one for certain, and ends with `OWN_RIGHTS_NOT_VISIBLE` if they are not there.

Keycloak also leaves service accounts out of its list of users, and this client may not list clients. Their names come
from the settings (`corebank.itgc.keycloak.service-clients`). **A service account of a client that is not named there is
not tested.** ITGC-AR-02 narrows that gap; it does not close it.

### ITGC-AR-01: every account belongs to somebody who needs it

The control compares every person's account with a human resources list (`hr-roster.csv`, synthetic) and with the roles
each title needs (`title-roles.yml`). Both are named in each run by the start of their SHA-256.

| Finding | What it means |
| --- | --- |
| `ACCOUNT_NOT_IN_HR` | nobody in the list has this login, and it is no customer's |
| `LEAVER_STILL_ENABLED` | its owner has left and it still works |
| `ROLE_BEYOND_TITLE` | it holds a role its owner's title does not need |
| `UNUSED_ACCOUNT` | nobody has logged in to it for 60 days, and it is older than that |
| `REVIEWED_ACCESS_NOT_REMOVED` | a reviewer decided to remove its access, and it is still there (next section) |
| `RECIPROCAL_APPROVAL` | its access was approved by somebody whose own access its owner approved (next section) |

Customers are the members of the group `customers`. They are in no human resources list and may stay away, but hold a
customer's roles only, and whoever is in the list is staff in any group: the group is no way around the review.
Service accounts are ITGC-AR-02's.

**Whether an account is used** comes from Keycloak's login events, and an empty list of them has three meanings: nobody
logged in, recording is off, or the events are gone. Keycloak answers 200 to all three, does not say when somebody
deletes them, and a development Keycloak made anew has none (ADR-0012). So the control first looks for two events. Its
own login of a moment ago must be on record, or logins are not recorded (`NOT_RECORDED`). The oldest event must be older
than the 60 days, or the record is too short (`OBSERVED_TOO_SHORT`). Otherwise the test for unused accounts has no
answer, and the others stand. The period must stay below the 90 days the realm keeps events for.

A record that is too short does not fail the job: only time cures it, and an alarm for 60 days would be switched off.
Every other missing answer does.

**Violations on purpose.** `scripts/itgc-violations.sh` adds accounts that break these rules through Keycloak's admin
API, and `itgc-violations.json` lists every finding they must cause; the end-to-end test expects all of them. They are
not in the realm file, which must stay free of conflicts (ADR-0012), and have no password.

What it does not see:

- A pause in recording that was over before the last login of this service: whoever logged in only then looks unused.
  That error is a finding too many, never one too few.
- An administrator can set an account's date of creation, and a later one makes it look too young to be unused.
- The list has no date of its own. A real one would, and a run without a fresh list would have no answer.

### The access review campaign

Rules find what breaks a rule. Whether somebody still needs a role that fits their title is a judgement, so people make
it. A reviewer opens a campaign (`POST /api/v1/itgc/access-reviews`); it holds every account as it is at that moment,
except customers with a customer's roles only. Reviewers then decide on each: `KEEP` or `REMOVE`, with a reason.

**Nobody decides on their own access.** That is the account they are logged in with and every other account of the same
employee, so a second login is no way around it. Three layers hold it, each with its own test:

1. the domain (`AccessReview.decide`) compares the accounts and the employees;
2. the API takes the reviewer from the token, never from the request, and answers 403 `OWN_ACCESS`;
3. the database refuses the row, by a check and a trigger, whatever the application says.

**The reviewers do not decide on each other.** An account that held `ITGC_REVIEWER` when the campaign was opened is for
`INFOSEC_OFFICER` to decide on, and every other one for `ITGC_REVIEWER`. The same three layers hold it: the domain
(`ReviewDuty`), the API (403 `INDEPENDENT_APPROVAL_REQUIRED` or `CONTROL_REVIEWER_REQUIRED`) and the trigger (V7). The
role counts only if it was held at the opening and is held now, and whoever holds both roles is not independent.

**Two people who approved each other are a finding.** ITGC-AR-01 looks at the latest decision on each account, in
whichever campaign: where A's access was kept by B and B's by A, it reports `RECIPROCAL_APPROVAL` on every account
approved that way, with both employee numbers. It compares employees, not accounts, so a second login does not hide it.
The rule above leaves an officer and a reviewer who approve each other, a reviewer's second account without the role,
and what was decided before the rule. The finding ends when somebody else decides on either of them.

Whoever is no employee in the campaign cannot decide in it: nobody could tell whose access is their own. A new
colleague decides in the next campaign.

- **`REMOVE` is a recommendation.** This service has no right to change Keycloak and gets none for this. An
  administrator removes the access; ITGC-AR-01's next run reports `REVIEWED_ACCESS_NOT_REMOVED` until the account is
  disabled or has lost every role the reviewer saw. The latest decision on an account counts, in whichever campaign.
- **Campaigns, accounts and decisions are append-only.** A decision is final; a new campaign decides anew. The status
  is derived: `COMPLETED` once every account is decided, `SUPERSEDED` if a newer campaign came first.
- **Each step enters the audit chain** as `AccessReviewChanged` on `banking.itgc.access-review.v1`: who, which account,
  which verdict. The reason stays in the service's database, where auditors read it. A reason with a long number, such
  as a TCKN, an IBAN or a phone number, is refused.
- **Without Keycloak there is no campaign:** 503, never an empty one, which would be complete at once.

**In the panel** (2026-12-26, ADR-0020) a reviewer opens a campaign and decides, information security decides on the
reviewers, and auditors read every decision with its reason. The page offers people only the accounts they may decide on;
it is a help and not a layer: the three above refuse whatever a page sends.

What it does not see: a circle of three or more, in which each approves the next. The audit trail shows who decided on
whom. Without an officer the reviewers' accounts stay undecided and the campaign open; it never falls back to a
colleague. An account whose owner is unknown (`ACCOUNT_NOT_IN_HR`) may belong to the reviewer; it is a finding of its
own until it is explained.

### ITGC-AR-02: every privileged account has an owner and a reason

`privileged-accounts.yml` declares each one: its system, its owner (a function, not a person), why it exists and the
most it may hold. A change to it is a pull request, and each run names the file's content by the start of its SHA-256.
The control compares it with what the systems show:

- **Keycloak:** whoever holds a role of `realm-management` or `USER_ADMIN`, and every service account.
- **PostgreSQL:** every role that can log in, with its attributes, memberships and the databases it may connect to. Any
  login may read that catalogue, so this needed no new right. The services' roles count, too: each opens a database, and
  one that reaches a second one breaks ADR-0029.

A finding is an account without a declaration (`UNDECLARED_ACCOUNT`), a privilege beyond it (`UNDECLARED_PRIVILEGE`) or a
declaration whose account is gone (`DECLARED_ACCOUNT_MISSING`). The run keeps the full list with owners and reasons, and
who gave or took which role in the last 30 days, in the append-only `itgc_evidence`: here the list itself is the
evidence. The PostgreSQL superuser is on it as what it is, for administration only and used by no service.

What it cannot see is said, not left out:

- **The administrator of the master realm** administers Keycloak itself and is invisible from the bank's realm. The
  report lists it as declared, with `observed: false`, and never as tested.
- **Service accounts of unknown clients** are found if they hold a role of `realm-management` directly or were given any
  role in the last 30 days. One that was given only a realm role earlier is not found.
- **Role changes** are those Keycloak still has. A realm imported again, as the local stack does when Keycloak's
  container is replaced, starts without any.

### ITGC-CM-01: every change on `main` was approved and tested

The control reads this repository on GitHub. Its population is every commit on `main`; `change-policy.yml` says what
each of them must have been through, and a change to it is a pull request with a new version.

| Finding | What it says |
| --- | --- |
| `CHANGE_WITHOUT_PULL_REQUEST` | No pull request names the commit as its merge. A commit that also belongs to an open or closed one is still a push past it |
| `NO_INDEPENDENT_APPROVAL` | Nobody had approved when it was merged |
| `SELF_APPROVED` | Only whoever opened it had |
| `REQUIRED_CHECK_NOT_GREEN` | A check the branch required at that time had not succeeded on the merged commit |
| `BRANCH_RULES_DIFFER` | The branch's rules or required checks on GitHub are not the declared ones |

- **Judged as it stood at the merge.** An approval counts if it is the reviewer's latest verdict and was given for the
  very commit that was merged; one that came later, was withdrawn or was given before the last push does not. A check
  counts by its last result before the merge: a new attempt afterwards changes nothing, and a skipped check did not pass.
- **A check counts from the day it was required.** Two of today's six checks came with the end-to-end tests, two more
  when these were split. The policy names each one's time, from the ruleset's own history. GitHub shows that history only
  to administrators, so the times are declared, and `BRANCH_RULES_DIFFER` reports it when policy and ruleset part.
- **Results come from the workflow runs.** GitHub's API of checks is closed to a token for one repository only; the
  runs' jobs, every attempt of them, say the same.
- **The report shows the branch's rules** as GitHub applies them (`BRANCH_RULE`), such as
  `required_approving_review_count: 0`.
- **Who may bypass the rules stays unseen, and the run says so.** GitHub shows that list only to whoever may change it.
  Every run names the test `BYPASS_ALLOWED` as unavailable (`NEEDS_WRITE_ACCESS`), so this control never says
  `EFFECTIVE`. It raises no alarm, since the only cure would be a right the service must not have. A bypass that was used
  does show: as a commit without a pull request or a check that was not green.

**The token.** A fine-grained personal access token for this repository only, with read access to its contents, pull
requests and workflow runs, given to this service alone (`GITHUB_ITGC_TOKEN`). It can change nothing on GitHub, and the
adapter sends only GET.

**The control watches its own source.** The repository is public, so GitHub answers 200 without a token too, with the same
data. A 200 therefore proves nothing about the token. Every single answer is checked:

- The request limit (`x-ratelimit-limit`) must be above the anonymous 60, or the run ends with `TOKEN_NOT_COUNTED`.
- The expiry (`github-authentication-token-expiration`) is on every report (`SOURCE_TOKEN`). From 14 days before, the
  report and the log warn (`EXPIRES_SOON`), and `CorebankItgcTokenExpiring` fires, critical from 3 days on. A token
  without an expiry is reported as `NO_EXPIRY_DATE`.
- No token (`NO_TOKEN`), an expired one (`TOKEN_EXPIRED`) or a refused one (`ACCESS_REFUSED`) end the run with
  `SOURCE_UNAVAILABLE`; the job counts as failed, so `CorebankJobFailing` and `CorebankJobStale` fire. The service itself
  starts and runs its other controls without a token.
- A list that GitHub cuts short ends the run, too. A partial history would look clean.

The audit trail's event is older than three of these reasons. It names the wider one they belong to (`ACCESS_REFUSED`,
`OWN_RIGHTS_NOT_VISIBLE`); the run itself keeps the exact one.

**The missing second person.** This is one developer's project, so every pull request is a `NO_INDEPENDENT_APPROVAL`. The
owner accepted that risk (RA-2026-001, next section); a `SELF_APPROVED` one, a red check or a push without a pull request
is not accepted.

**A way out.** GitHub is on the internet, and the services' network has no route there (ADR-0015). itgc-controls alone
is also on a network of its own, `itgc-sources`, which publishes nothing and holds nobody else; on Kubernetes a policy
allows it HTTPS to public addresses.

**Known limit: that way out is not limited to `api.github.com`.** A Kubernetes NetworkPolicy knows addresses and ports, not
host names, and GitHub's addresses change, so the policy allows port 443 on every public address; compose cannot limit
its network either. Whoever took over this service could therefore send out what it holds: logins, roles and findings,
but no customer's data. A deployment would close this with an egress proxy or a network plugin that filters by host
name, with `api.github.com` as the only entry.

**The seeded violations** are answers of GitHub made up for a test (`github/violations.json`), since nobody pushes an
unapproved change to `main` to try a control. `SeededViolationsTest` reads them over HTTP with the real adapter and
policy and expects every listed finding and no other. Replayed with this repository's real answers on 2026-12-25 (134
commits), the control found the first commit, which was pushed before the branch had rules, 133 pull requests without
an independent approval, and no required check that was not green. Of these, the first commit and #1 to #57 are from
before the audit period.

What it does not see: an approver who also pushed to the branch counts as independent of its author, and runs GitHub
has deleted would appear as checks that were not green.

### ITGC-OPS-01 and ITGC-OPS-02: the reconciliation runs, and the audit trail holds

Both read P1 through the gateway, like everybody else (ADR-0015), with the token that carries `ITGC_COLLECTOR`. It is
asked for without `kc-admin-api`, apart from the one for Keycloak.

| Control | Finding | What it says |
| --- | --- | --- |
| ITGC-OPS-01 | `NO_RECENT_RECONCILIATION` | Balances and ledger (ADR-0023) were not compared in the last 26 hours, or never |
| ITGC-OPS-01 | `LEDGER_NOT_BALANCED` | The latest comparison found a difference |
| ITGC-OPS-02 | `AUDIT_CHAIN_BROKEN` | The hash chain (ADR-0011) does not hold, with the reason and the first record |
| ITGC-OPS-02 | `AUDIT_INDEX_INCOMPLETE`, `AUDIT_INDEX_UNFOUNDED` | The index that finds records by subject (ADR-0039) hides one, or claims one, since version 2 |
| ITGC-OPS-02 | `AUDIT_MESSAGE_UNREADABLE` | A message cannot be read and no destroyed key on record explains it (ADR-0039), since version 2 |

- **Both judge today.** A difference that a later comparison no longer sees was put right, which is what comparing is for.
  Its run stays in the report (`UNBALANCED_RECONCILIATION`), and the finding of that night is `RESOLVED`, not gone.
- **The population of ITGC-OPS-01 is every run on record.** An answer with fewer runs than it announces is no verdict.
- **An empty audit trail is no verdict either** (`NOT_RECORDED`). audit-service calls it valid, since nothing in it is
  wrong. The controls' own results are in the trail, so an empty one was emptied or is not being written.
- **Known limits.** A night without a comparison is found while it is missing, not from the runs afterwards: if
  itgc-controls was down as well, only the gap between two runs shows it. ITGC-OPS-02 asks audit-service about its own
  chain, so it sees no more than ADR-0011 does: whoever rewrites every record and the head consistently is not found.

### ITGC-APP-01 and ITGC-APP-02: a second person decided

The two controls over events. The service reads the topics itself, in the group `corebank.itgc-controls.evidence`, and
keeps for each event who asked, who decided, when and with which code (`tested_transfer_decision`, `tested_case_step`):
no amount, IBAN, name or free text. Both tables are append-only.

| Control | Finding | What it says |
| --- | --- | --- |
| ITGC-APP-01 | `MAKER_IS_CHECKER` | Somebody checked a transfer they had made |
| ITGC-APP-01 | `TRANSFER_WITHOUT_REQUIRED_CHECKER` | A transfer above the approval threshold was posted and nobody had checked it |
| ITGC-APP-01 | `REVERSAL_REQUESTER_IS_CHECKER` | Somebody checked a reversal they had asked for |
| ITGC-APP-01 | `REVERSAL_WITHOUT_CHECKER` | Nobody checked a reversal, which always needs a second person (ADR-0009) |
| ITGC-APP-02 | `APPROVER_IS_PROPOSER`, `APPROVER_IS_ASSIGNEE` | Whoever approved the closure had proposed it, or had the case |
| ITGC-APP-02 | `APPROVER_WORKED_ON_CASE` | They had worked on it earlier, at any time (ADR-0032) |
| ITGC-APP-02 | `CLOSURE_WITHOUT_APPROVER`, `CLOSURE_WITHOUT_REASON` | The closure names no approver or no reason |
| ITGC-APP-02 | `CASE_STEPS_NOT_SEEN` | Earlier steps of the case are not on record, so nobody can say who worked on it |
| Both | `EVENT_NOT_TESTED` | Events on the topic that no test could look at |

- **What is not read yet gives no verdict.** A control first asks Kafka for the end of its topics and waits until the
  consumer has stored everything up to there. After 30 seconds the run ends with `EVENTS_NOT_READ`.
- **What can never be read is a finding, not a gap in silence.** An event that is not what its contract says goes to the
  dead-letter topic (ADR-0010) and is `EVENT_NOT_TESTED`. So are events Kafka deleted before the service had read them:
  a partition's offsets have no holes, so a skipped one shows. Auditors do the same: an item that cannot be tested is
  treated as a deviation (ISA 530).
- **What a later control needs is kept from the start.** An event is read once and its row never changes, so a case step
  also keeps the outcome, which decides how long the case's records may stay (ITGC-DAT-01).
- **Whether a check was needed is in the event, not the amount** (`approvalRequired` in `TransferPosted`, since
  2026-12-25, ADR-0001), with the version of the thresholds that decided it (`approvalPolicyVersion`). transfer-service
  registers every version with its values and does not start with other values under a known one. Each run lists how many
  transfers each version judged (`APPROVAL_POLICY`).
- **An event that does not say leaves that one test without an answer.** A transfer without a checker from before the
  field makes `TRANSFER_WITHOUT_REQUIRED_CHECKER` an unavailable test (`NOT_PUBLISHED_YET`), so the run is never
  `EFFECTIVE`, as long as such an event is in the audit period. That raises no alarm, since only a later period cures it.
  An event that no longer says it after others did is `NOT_RECORDED`, which does.
- **The population is every event**, dated by the time the publishing service gave it. No user can set that time.
- **The dead-letter topic is the one thing the service sends to Kafka itself.** `IndependenceRules` allows it to one
  class, and Kafka's rights allow that topic and `banking.itgc.` only.
- **Known limits.** What Kafka lost together with its topics, as every update did before it had a volume (ADR-0025),
  leaves no trace in the offsets. Whether a transfer needed a checker is transfer-service's own word: thresholds that
  are wrong, or applied wrongly, are not found here, only which version was applied. Two accounts of one person look
  like two people; ITGC-AR-01 looks for those.

### ITGC-DAT-01: deleted when due, and not before

ADR-0034 gives everything kept about a decision an end: the record of a case or of a dismissed alert and the key of the
pack's notes after 8 years, the key of its parties after 90 days for a false positive and after 8 years for any other
outcome. The control reads the decisions (`AmlCaseChanged`, `AmlAlertTriaged`) and the deletions
(`AmlCaseRecordDeleted`, `AmlEvidenceKeyDestroyed`) and compares them.

| Finding | What it says |
| --- | --- |
| `NOT_DELETED_IN_TIME` | The period ended more than 2 days ago and no deletion is on record |
| `DELETED_LATE` | It was deleted, but more than 2 days after its period had ended; this stays a finding |
| `DELETED_EARLY` | It was deleted before its period had ended |
| `DELETED_WITHOUT_DECISION` | No decision about it is on record, although one from that time would be |
| `DECISION_NOT_SEEN` | The deletion names a decision from before this service's first record of one, so nobody can tell |
| `EVENT_NOT_TESTED` | As above; the event may be the decision or the deletion that is missing |

- **The period starts with the decision's own event**, not with the `decidedAt` or `closedAt` in the deletion: a job that
  deletes too early would claim an early decision as well.
- **The periods are stated here a second time** (`corebank.itgc.retention`) and are part of every run's record. Read from
  aml-monitor, a wrong period there would look right.
- **Known limits.** The control has no access to the monitoring's database: a deletion that was announced but did not
  happen is not seen, and one that happened unannounced shows only when it was due. A closure without an outcome counts
  with the longer period. The parties' rows in the database (ADR-0030) end without an event and are not tested.

### An accepted risk is reported, not hidden

`risk-acceptances.yml` lists what an owner accepts for a while: one kind of finding of one control, with scope, owner,
rationale, compensating controls, and the days it was accepted, is reviewed next and ends. A missing field, an
acceptance without an end or two for the same risk stop the start. A change to it is a pull request with a new version,
which each run names in its basis.

- **The finding stays a finding.** A covered one is reported with the acceptance's id and the state `RISK_ACCEPTED`, the
  accepted ones are counted apart (`acceptedFindingCount`, in the audit trail's event too), and the control stays
  `NOT_EFFECTIVE`.
- **Compensating controls are tested for each finding.** `REQUIRED_CI_CHECKS`: every check required at the time was green
  on the merged commit. `SONARCLOUD_QUALITY_GATE`: so was the job that waits for SonarCloud's gate. If one fails, that
  finding is `OPEN`. `AI_REVIEW_OWNER_APPROVAL` is the owner's word, with the pull request template's checklist and
  `docs/ai-workflow.md` behind it; the report lists it as declared, never as tested.
- **It ends by itself.** After `valid-until` the findings are `OPEN` again. The state is derived when it is read, so that
  holds also while the control cannot read its source, and for an acceptance taken out of the file.
- **Each report shows the acceptance in full** (`RISK_ACCEPTANCE`): its state (`IN_FORCE`, `EXPIRED`), whether its review is
  overdue. Which findings it covers stands at each finding.

The first acceptance covers the pull requests since #56, the first one SonarCloud analysed. The 55 before it and #57,
whose branch was older than the analysis, had no quality gate that anybody could verify, so these 56 stay `OPEN`, and so
does the first commit, which had no pull request. The control found #57, not the author of this record. All 57 are from
before the audit period, so they are reported there and do not count against it.

### The controls' own records are kept for 8 years

A control finds breaches in what others keep, so what it keeps itself needs an end too. It holds data about staff:
logins and user ids, employee numbers, titles and roles, who asked for, checked or decided what, and the reasons
reviewers wrote. Of customers it holds logins and user ids, as holders of an account and as those who asked for a
transfer. No field holds a name, an IBAN or a TCKN; a reviewer's reason is free text.

| Record | Kept until |
| --- | --- |
| A run with its findings, accepted findings, sample, evidence and tests without an answer | 8 years after the run finished |
| An access review with its accounts and decisions | 8 years after its last decision, or after its opening if nobody decided |
| What the controls keep of events: decisions on transfers, reversals and cases, and events nobody could test | 8 years after it happened |
| The decisions and deletions ITGC-DAT-01 compares | 8 years after the deletion: without its decision, a deletion in time would look like one nobody decided on |
| The key of an evidence pack's encrypted file | 8 years after the pack was made; the pack itself stays, readable without its people (ADR-0034) |
| Versions of the matrix and of the audit period | For good: they name no person, and older runs are read by them |

- **Why 8 years.** It is the period of the case records (ADR-0034), so that a decision and the evidence that somebody
  independent checked it end together. It is the owner's decision, not a period a law sets for these records.
- **Legal confirmation is pending.** The records identify employees, also after they left. Whether 8 years is proportionate
  for staff data under KVKK (Law No. 6698, art. 4 and 7), on what ground of art. 5 it rests, and what staff are told
  about it, is for the bank's legal and data protection functions to confirm before real staff data enters the system.
  The customers' user ids belong in the same question. Everything in this repository is synthetic.
- **Only the keys are destroyed so far** (`itgc-pack-retention`). Nothing deletes the other records yet: their tables
  refuse every deletion, and the first record is due in December 2034. That job is
  a step of its own in the plan: one guarded way out of the append-only tables, as aml-monitor has (ADR-0034), an event
  for every deletion, and ITGC-DAT-01 tests this service's own deletions like the monitoring's. That last part is a
  self-review, which the report has to say.
- **The audit trail keeps its events about the runs** (`ItgcControlRunCompleted`, `AccessReviewChanged`) under ADR-0011:
  ids, verdicts and counts, never a login, a role or a reason. A reason leaves the service's database in one way only:
  encrypted, in an evidence pack (ADR-0034).

## Options considered

| Option | For | Against |
| --- | --- | --- |
| **A service of its own that only reads (chosen)** | Independent of both systems it tests; one compromise does not reach names and the user directory together | One more service, database, user and client |
| A package inside aml-monitor | Less to run | The second line would test itself; a change to aml-monitor could change what is reported about it; the user directory would sit next to names and IBANs |
| A command-line tool, run by hand or in CI | Nothing to run all day | No schedule, no access review by a person, no record of its own; it would run with an administrator's credentials |
| `AUDIT_READ` for the service, kept from aml-monitor by the audience alone | No new role | A machine with a role made for people; one line away from the reasons of decisions |
| aml-monitor's or an administrator's client in Keycloak | No new client | Whoever is tested holds the tester's key, or the tester may change what it tests |
| Reading the services' databases directly | Everything in reach, no API needed | Breaks ADR-0029, ties the controls to tables P1 may change, and reaches encrypted personal data |
| Keeping the whole population of every run | An auditor needs no access to the source to draw the sample again | A copy of the user directory every six hours; the digest proves the same with nobody's data |
| Storing a finding's state | A simple query | Two truths: a state could say "resolved" against the runs |
| `view-clients` to see who administers the realm | One word in the realm file | It shows every client with its secret |
| Calling an account unused as soon as no login is on record | An answer from the first day | After every new Keycloak each account would be a finding, or, with the test left out, the control would look clean |
| One outcome for the whole control as soon as one test has no answer | Simpler | A leaver found today would disappear behind a missing login record |
| Carrying out a reviewer's `REMOVE` in Keycloak | Nothing is forgotten | The tester would change what it tests; its client would need the rights of a user administrator |
| Comparing only the account ids for one's own access | No list of employees needed | A second login of the same person would be enough to approve oneself |
| Reporting reviewers who approve each other, without keeping them from it | No further role | With two reviewers every complete campaign would have the finding, and a finding that is always there is soon ignored |
| Internal audit (`AUDIT_READ`) approves the reviewers | No further role | Audit examines the reviews afterwards; it would examine its own decision, and its role reads only |
| The user administrator approves the reviewers | No further role | Whoever gives out the access would approve it |
| Refusing a decision that would be mutual | It never happens | With few people a campaign could not be finished, and two campaigns apart it may be harmless; a person judges a finding |
| A campaign that must be finished before the next one | None is left undone | One missing reviewer would block every later campaign; a superseded one stays on record as unfinished |
| Leaving accepted findings out of the report | A clean report | Nobody would see what was accepted, or that it had grown |
| `EFFECTIVE` once every finding is accepted | A goal one can reach | Accepting a risk does not make the control work |
| Accepting the pull requests from before SonarCloud as well | No old open findings | The acceptance names a compensating control they did not have |
| Storing the acceptance's end with the finding | One table to ask | An acceptance taken back would go on until the next run that reads its source |
| One token for Keycloak and the services | One client registration | A service that leaks it would open the user directory |
| Every unbalanced comparison is a finding for good | Nothing to look up in the report | A difference that was found and put right would count against the control that found it |
| Reading the decisions from audit-service instead of Kafka | One source, already checked by ITGC-OPS-02 | It needs `AUDIT_READ` or a new way into records with personal data, for a machine |
| Leaving out what cannot be read, with a note | No finding about something nobody did | The population looks clean although nobody has seen all of it |
| ITGC-DAT-01 trusts the times in the deletion's own event | One event is enough, also for decisions never seen | The job that is tested would supply the proof |
| An audit period for ITGC-CM-01 only | Less to build | The next control over events would need its own, and two controls could judge different periods in one report |
| Leaving out what happened before the period | A shorter report | Nobody would see what the start of the period takes out of the verdict |
| Dating a change by its commit | One field, always there | Whoever pushes past the pull requests writes that date, and could move the push out of the period |
| Reading GitHub without a token, as the repository is public | No secret at all | 60 requests an hour, about a fifth of one run; the day it became private the control would go blind |
| Trusting a 200 from GitHub | Nothing to check | An expired or mistyped setting would go unnoticed as long as the repository is public |
| A GitHub App instead of a personal token | Belongs to no person, short-lived tokens | A private key to keep and a second kind of login in the service, for one repository with one owner; right for an organisation |
| `Administration: read` for the token, to see the rules' history | No declared dates | It opens far more than the rules, and still not who may bypass them |
| Judging every change by today's required checks | No dates in the policy | Each change from before a check existed would be a finding nobody can resolve |
| itgc-controls on the `edge` network | One network fewer | The panel and the other containers there would reach its API without the gateway |
| Leaving the service's own database roles out of the privileged accounts | A shorter list | Nobody would notice a role that reaches a second database |
| Switching off Keycloak's audience check | One token for everything | Every token of an administrator, wherever it was meant to go, would open the admin API |

## Consequences

- A control can report a finding, never fix it. The owner of the system fixes it, and the next run shows it.
- What the service cannot read, it cannot test. Each new source is a new right, visible in a pull request together with
  the test that pins it.
- Its verdicts still depend on the systems telling the truth: an administrator of Keycloak or Kafka can change what the
  service sees. Admin events, the audit chain and, on GitHub, reviews are the counterweight, and privileged accounts are
  a control of their own (ITGC-AR-02).
- `view-users` shows names and e-mail addresses of users. The service reads the user's id, login, state and roles from
  the answer, nothing more, and keeps them only for findings and samples.
- Without P1 (`corebank-p4`) only ITGC-APP-01 gives a verdict, over synthetic transfers. The others say why they give
  none, and `scripts/p4-standalone.sh` checks each of the nine (ADR-0028, amendment of 2026-12-31).
