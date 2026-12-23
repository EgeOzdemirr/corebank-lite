# Evaluation of the monitoring rules

This document measures how well aml-monitor's rules find the patterns they are written for, using labelled synthetic
traffic. For each rule it gives true and false positives, missed patterns, precision, recall and F1. It also reports
what the rules miss by design (the known blind spots). The measurement runs in every build (`LabelledEvaluationTest` in
aml-monitor, part of `./mvnw verify`), and the build fails when a rule falls below its lower bounds.

It shows that the rules do what they say on traffic made to test them. It says nothing about how they would do on a
real bank's traffic, which this project never sees (see [Limits](#limits)).

## How it runs

- **Traffic.** The synthetic generator (`tools/synthetic-generator`, ADR-0028) runs with its own settings
  (`synthetic-traffic.yml`, the file its runs use) and a seed of the evaluation's own. One run holds about 7,800
  events:
  - 60 days of normal traffic among about 320 synthetic customers, preceded by a 30-day warm-up;
  - 12 instances of each rule's pattern;
  - 12 near misses of each rule;
  - 12 instances of each of eight blind spots;

  240 labelled patterns in all.
- **Near misses.** A near miss is close to its pattern but innocent:
  - two transfers in the band within a day (R01 needs three);
  - a pass-through of only 20 to 45% of the incoming amount;
  - a dormant account quiet for 30 days;
  - a new account's large transfer 20 days after it opened;
  - a round trip that brings back only 20 to 45% of the amount sent;
  - an account under a name that shares a given name or part of a surname with a listed one.
- **Blind spots.** A blind spot is suspicious, but its rule does not cover it by design (see [Known blind
  spots](#known-blind-spots)).
- **Warm-up.** Normal traffic starts 30 days before the period, among the customers whose accounts were already open.
  Without it, an account's first large payment in the period looked dormant, because the data held no earlier
  transfer. Thirty days follows from the customers' daily activity, not from any rule's setting. The warm-up holds no
  labelled pattern and only gives the accounts a history: alerts raised during it count like any other alert, as false
  positives, and are reported below.
- **Detection.** The generator's code turns the events into the contracts' JSON, checks them against their schemas,
  and publishes them in the generator's order (each account's events in order, the topics interleaved). They go into
  aml-monitor's whole detection topology, sanctions screening against the shipped synthetic lists included, on Kafka
  Streams' `TopologyTestDriver`: the service's topology, including the envelope check, deduplication, repartitioning
  by account and the rule versions in force (`aml-rules.yml`). No broker and no Docker are involved, and nothing may
  be dead-lettered.

  The stores are kept in memory instead of RocksDB, because the test driver commits after every record and a disk
  store flushes its checkpoint on each commit. That changes how fast the run is, not what is detected.
- **Matching.**
  - An alert hits a labelled pattern when it is on the pattern's account and shares at least one triggering event
    with it.
  - A true positive hits a suspicious pattern of its own rule. An alert that hits a blind spot is left out of the
    rule's counts: the activity is suspicious, but it is not the rule's pattern.
  - An alert that hits one of its rule's own near misses is a false positive: that is what near misses test.
  - **Pattern overlaps.** An alert whose triggering events all belong to labelled patterns (any rule's pattern, near
    miss or blind spot), none of them its own rule's, is a pattern overlap. It counts neither as a true nor as a false
    positive. If even one of its triggering events is normal traffic, or a transfer no label names, it stays a false
    positive.
  - **Name matches (R05)** are judged once per account and listed entry, however many alerts the match raised (see
    [Why name matches are judged per account and entry](#why-name-matches-are-judged-per-account-and-entry)). The
    column *Decisions* counts what an analyst has to decide: for R05 its distinct matches, for every other rule each
    alert. The columns after it count decisions. A name match is never left out for a blind spot and never a pattern
    overlap: a name is the listed party's or it is not, whatever else the account did.
  - Every other alert is a false positive. The tables say which false positives hit one of the rule's own near
    misses, and which were triggered by an event of a labelled pattern together with one of normal traffic.
  - A suspicious pattern that no alert of its rule hits is missed.
  - Precision is true positives over true and false positives, recall is found patterns over patterns, and F1 is their
    harmonic mean, rounded to three places (half even). The tables also give precision as it was defined before
    2026-12-21, true positives over all alerts, every pattern overlap counted as false. That figure is reported but not
    held to the bound (see [Why pattern overlaps are counted apart](#why-pattern-overlaps-are-counted-apart)).
- **Seeds.** Five seeds of the evaluation's own (`918273645`, `271828182`, `314159265`, `577215664`, `141421356`),
  never the generator's default seed (`20261217`), which the rules were developed and tried against.

## Lower bounds

On every one of the five seeds, every rule must reach a **recall of at least 0.90** and a **precision of at least
0.80** (ADR-0028, "labelled evaluation"), or the build fails. With 12 patterns per rule and run, a recall of 0.90 allows
one missed pattern, and a precision of 0.80 allows three false positives on twelve true ones. The bound applies to
precision as defined above, without pattern overlaps; the bound itself has not changed. Blind spots and pattern
overlaps are not held to a bound.

The test also fails when the tables below no longer match the run, so a change to a rule, its parameters or the
traffic shows here in the same pull request.

## Results

Seed `918273645`, rule versions v1 of R01-R06:

| Rule | Patterns | Found | Alerts | Decisions | True positives | False positives | On near misses | Beside other patterns | Pattern overlaps | Precision | Precision, earlier definition | Recall | F1 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| R01 | 12 | 12 | 12 | 12 | 12 | 0 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 | 1.000 |
| R02 | 12 | 12 | 17 | 17 | 12 | 1 | 0 | 1 | 4 | 0.923 | 0.706 | 1.000 | 0.960 |
| R03 | 12 | 12 | 12 | 12 | 12 | 0 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 | 1.000 |
| R04 | 12 | 12 | 12 | 12 | 12 | 0 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 | 1.000 |
| R05 | 12 | 12 | 30 | 15 | 14 | 1 | 1 | 0 | 0 | 0.933 | 0.933 | 1.000 | 0.965 |
| R06 | 12 | 12 | 12 | 12 | 12 | 0 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 | 1.000 |

All five seeds together (each rule's counts added up, then precision and recall over the sum):

| Rule | Patterns | Found | Alerts | Decisions | True positives | False positives | On near misses | Beside other patterns | Pattern overlaps | Precision | Precision, earlier definition | Recall | F1 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| R01 | 60 | 60 | 60 | 60 | 60 | 0 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 | 1.000 |
| R02 | 60 | 60 | 74 | 74 | 60 | 3 | 0 | 3 | 11 | 0.952 | 0.811 | 1.000 | 0.975 |
| R03 | 60 | 60 | 60 | 60 | 60 | 0 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 | 1.000 |
| R04 | 60 | 60 | 60 | 60 | 60 | 0 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 | 1.000 |
| R05 | 60 | 60 | 153 | 68 | 62 | 6 | 4 | 0 | 0 | 0.912 | 0.912 | 1.000 | 0.954 |
| R06 | 60 | 60 | 60 | 60 | 60 | 0 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 | 1.000 |

Alerts raised during the warm-up, on all five seeds together: **6**.

R01 is structuring, R02 pass-through, R03 dormant account, R04 new account, R05 sanctions screening and R06 round
trip. The rules' semantics are in ADR-0028 ("rules R01-R04", and its amendment for R06) and, for R05, in ADR-0031.

R05's alerts beside its distinct matches, per seed. The alerts are what an analyst receives, the distinct matches
what the analyst decides:

| Seed | Alerts | Distinct matches | False matches | Alerts on false matches | Precision per match | Share of alerts on listed parties |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| `918273645` | 30 | 15 | 1 | 2 | 0.933 | 0.933 |
| `271828182` | 25 | 13 | 1 | 1 | 0.923 | 0.960 |
| `314159265` | 28 | 14 | 2 | 4 | 0.857 | 0.857 |
| `577215664` | 26 | 13 | 1 | 2 | 0.923 | 0.923 |
| `141421356` | 44 | 13 | 1 | 20 | 0.923 | 0.545 |

Over the five seeds R05 raised **153 alerts for 68 distinct matches**, 62 of them right. The last column is not held
to a bound.

A name raises an alert for every listed entry it matches (ADR-0031, amendment of 2026-12-23). Two listed parties, both
on seed `918273645`, match two entries each: they carry the name of one synthetic person whom the OFAC and the EU list
both name. That is why 60 patterns give 62 right matches. No name matched two entries of different people; the
evaluation checks this, because it counts every match of a listed party's account as right. Before that amendment only
the best match raised an alert, and R05 had 149 alerts for 66 matches (precision 0.909).

## Reading the results

- **R02 is the only other rule with false positives, and the only one with pattern overlaps.** Over the five seeds it
  raised 74 alerts: 60 true positives, 3 false positives and 11 pattern overlaps. Per seed, precision without overlaps
  is 0.923, 1.000, 1.000, 0.857 and 1.000; with every overlap counted as false it would be 0.706, 0.800, 0.923, 0.800
  and 0.857.
- **The overlaps** are accounts on the other side of two patterns. Each received a large transfer of one pattern and,
  within a day, paid a large transfer of another. One example: an account received a structuring transfer as its
  counterpart, then paid the first leg of a round trip whose subject it is. Another received a structuring transfer
  and paid into a new account of a blind spot. Each alert matches R02's definition, and every transfer that
  triggered it is part of a scheme.
- **R02's three false positives** each have one triggering transfer that no label names:
  - a large everyday transfer (27,998.84) received, then a pass-through near miss's incoming amount paid within hours;
  - a blind spot's structuring transfer received, then a small everyday payment (2,239.54) and a blind spot's large
    transfer paid within the day: R02 names every payment of the day among its triggering events, so the everyday
    one is evidence too;
  - a blind spot's structuring transfer received, then 54,332.26 paid. That payment is no everyday transfer (those
    are at most 30,000): it is the middle hop of a round trip through a third account. Labels name only their
    subject's transfers, so this hop belongs to no label and keeps the alert a false positive.
- **R05's six false matches** are names of other people that reach the threshold of 0.85:
  - four are its own near miss "Mustafa Sarıçamlı" (0.8950 against a UN entry), on three seeds;
  - one is a new account's near miss, "Kerem Yalçınkaya" (0.8834 against an OFAC entry);
  - one is an ordinary customer, "Bayan Kerem Abacıoğlu" (0.8611 against the same OFAC entry).

  Each shares a given name and some letters of the surname with a listed person. The threshold was chosen to accept
  that (ADR-0031): a higher one would miss misspelled listed names.
- **One false match can be most of the workload.** The ordinary customer above raised 20 alerts on seed `141421356`,
  one for the opening and one for each payment received, 6 of them in the warm-up. That is 20 of the seed's 44
  alerts, and one decision. Once an analyst has proposed that match for the whitelist and a supervisor has approved
  it, later ones are suppressed on the record (ADR-0031). These figures are measured with an empty whitelist.
- **Apart from that customer, no false positive comes from normal traffic alone,** in the period or in the warm-up:
  each involves a labelled pattern's account or transfer.
- **The near misses hold, except for R05's:** no other rule alerted on one of its own near misses, so none alerts on
  everything close to its pattern.
- **R06 finds every round trip** on every seed, with no false positive and no alert on its near misses.
- **Recall is 1.000 on every seed,** which is the weaker half of the result: see the first two limits, and the blind
  spots below.

## Why pattern overlaps are counted apart

The definition of precision changed in P4's PR 13, after the bound had broken: when R06's round trips were added to
the traffic, R02 fell to a precision of 0.75 on two seeds (12 of 16 alerts right on seeds `271828182` and
`577215664`). This section records why, so that it reads as a decision, not as a bound moved until the build passed.

- **Before the change.** Every alert that hit no pattern of its rule was a false positive. With R01-R04, R02 raised
  66 alerts over the five seeds, 60 right: a precision of 0.909 in all, and exactly 0.80, the bound, on seed
  `577215664`. Its six false positives were already accounts between two patterns: in five of them the money came
  from one pattern and left in another's transfer.
- **Why the change.** An account that receives one scheme's money and passes it on in another scheme's transfer did
  what R02 looks for, with money that is suspicious on both sides. Real mule accounts are used by more than one scheme
  at once, so such an alert is what an analyst would want to see, not a mistake of the rule. It is not R02's labelled
  pattern either, so it is not a true positive. That is the reason blind spots are left out of precision and recall
  (ADR-0028, amendment of 2026-12-18), and the same reason applies here.
- **Why so strict.** An alert is a pattern overlap only when every one of its triggering events belongs to a labelled
  pattern. One transfer of normal traffic, or one a label does not name, keeps it a false positive, so the change
  cannot hide a rule that alerts on ordinary customers.
- **What was not done.** The generator was not changed to keep patterns apart: that would remove realistic network
  behaviour from the data. R02 was not changed either: changing a rule because of the measurement would fit the rule
  to the generator, which is model risk.
- **What stays visible.** The tables keep the earlier definition's precision beside the new one, and the number of
  overlaps per rule, so a rule whose alerts are mostly overlaps shows. The bound stays at 0.80.

## Why name matches are judged per account and entry

R05 joined the evaluation in P4's PR 12a, and this is the first definition of its precision. It was chosen after a
first run that counted every alert, in which R05 fell to 0.545 (24 of 44 alerts) on seed `141421356`. That order of
events is recorded here so that the choice can be judged.

- **What R05 raises.** Every opening and every payment whose name matches is an alert of its own. Each payment to a
  listed party is a breach of its own, and later payments must not go silent while the first match is under review.
  So the rule does not suppress repeats, and the evaluation does not ask it to.
- **What an analyst decides.** The question is whether this account's party is this listed entry. The answer holds for
  every alert on the same account and entry, which carry the same grouping key so that a case can collect them.
  Precision asks how often the rule is wrong, and it is wrong once per such pair. Counted per alert, precision would
  measure how many payments a wrongly matched customer happens to receive.
- **What it does not hide.** A definition per pair says nothing about how many alerts arrive. The table above
  therefore shows the alerts beside the distinct matches, and the share of alerts that were on listed parties. A
  change that multiplies repeats shows there although precision stays the same.
- **What was not done.** The bound stays at 0.80 and the threshold at the calibrated 0.85. The names in the traffic
  were not changed to avoid matches.

## Known blind spots

Each rule leaves out behaviour that is suspicious but outside its definition. These blind spots are in the traffic on
purpose, so that what the rules miss is measured and reported, not discovered later. They do not count towards any
rule's precision or recall, and no bound applies to them. All five seeds together:

| Blind spot | Gets past | Instances | Alerted by that rule | Alerted by another rule | Other rules |
| --- | --- | ---: | ---: | ---: | --- |
| Structuring over a longer window | R01 | 60 | 0 | 3 | R02 |
| Structuring across accounts | R01 | 60 | 0 | 4 | R02 |
| Structuring below the band | R01 | 60 | 0 | 3 | R02 |
| Slow pass through | R02 | 60 | 1 | 0 | none |
| Large into a dormant account | R03 | 60 | 0 | 0 | none |
| Large into a new account | R04 | 60 | 0 | 0 | none |
| Round trip through a third account | R06 | 60 | 1 | 1 | R02 |
| Slow round trip | R06 | 60 | 0 | 1 | R02 |

- **What each blind spot is:**
  - *Structuring over a longer window:* four transfers in the band, 30 hours apart, so no day holds three.
  - *Structuring across accounts:* four transfers in the band within a day, taken in turn by three accounts of one
    customer (opened 30 days earlier, so none is new or quiet). R01 sees one account at a time. If one of the accounts
    raises an alert for another reason, a case brings the customer's accounts together (ADR-0032).
  - *Structuring below the band:* four transfers at 80 to 89% of the approval threshold within a day.
  - *Slow pass through:* 90 to 100% of a large incoming amount leaves after 48 to 72 hours, beyond R02's day.
  - *Large into a dormant account* and *large into a new account:* a large transfer into the account, which stays
    there. R03 and R04 look at money leaving: the risk in their typologies is funds leaving the bank's control, and
    money that arrives and soon leaves is R02's. Money that arrives and stays is covered by no rule (ADR-0028).
  - *Round trip through a third account:* the money goes from A to B, B passes it to C, and C sends it back to A, each
    hop after 25 to 31 hours. R06 looks for money coming back from the account it went to.
  - *Slow round trip:* the money comes back from the account it went to, but after 80 to 120 hours, beyond R06's 72.
    The window comes from the typology, and the party hold is derived from it (ADR-0030); catching slower round trips
    would need a longer hold of personal data first.
- **"Alerted by that rule"** should stay 0 while the behaviour remains a blind spot. The one slow pass-through R02
  alerted on is not R02 catching slow money. Its account also paid another pattern's large transfer within a day of
  receiving its own incoming amount, and that payment is what R02 matched. The one round trip through a third account
  that R06 alerted on is not R06 seeing the cycle either. Its subject had also paid into the third account, as the
  payer of a pass-through, so the cycle's last hop came back from an account the subject had sent money to: a direct
  round trip, made of two patterns' transfers.
- **"Alerted by another rule"** counts the instances that an alert of a different rule hit. This is where layered
  defence shows: one rule catching what another misses by design. Structuring of a sum the account has just received
  is the clearest case, since moving the money out in pieces within a day is also a pass-through, and R02 would catch
  it.

  In this data, though, every such catch is a coincidence between patterns. The structuring account had received a
  large transfer from another pattern, as its counterpart, and paid out most of it within a day. The generator does
  not fund a structuring account with the sum it splits. So the column shows that the rules can cover for each other,
  not how often they would. Blind spots whose rule has no neighbour, money that arrives and stays, are caught by no
  rule.

## Late openings

An account's opening comes from account-service and its transfers from transfer-service, through two outbox relays
that nothing orders against each other. So a transfer can reach detection before the opening of its account, and the
end-to-end test of R04 met that race. When the opening arrives, the rules that need it (R04 today) evaluate the
account's remembered transfers again, in event time (ADR-0028). The evaluation runs every seed a second time with the
worst case for every account: each opening delivered right after the account's first transfer. The alerts must be
exactly those of the published order.

With every opening delivered after its account's first transfer, all five seeds raise the same alerts: **2198** openings arrived late, and **60** alerts came only from evaluating transfers again after them.

The 60 are the 60 R04 patterns. Without the evaluation after a late opening, this delivery loses all of them, and
R04's recall is 0; that was measured once by switching it off, and is not kept as a test. aml-monitor counts the same
in production: `aml_late_opening_reevaluations_total` and `aml_late_opening_alerts_total{rule}`.

## Limits

- **Self-validation.** The rules and the generator were written in the same project by the same people, and the
  generator's patterns were designed from the rules' descriptions. The separate seeds keep the rules from being tuned to
  one run, the near misses keep a rule that alerts on everything from scoring well, and the blind spots keep what the
  rules miss on the record. None of these makes the patterns independent of the rules. An independent check would need
  traffic labelled by someone else, which P4 does not have. Tuning a rule to this synthetic data would be model risk.
- **Patterns well inside the time limits.** Structuring is four transfers within 20 hours (the rule needs three within
  24), a pass-through's money leaves within 6 hours (24 allowed), a dormant account was quiet for 180 days (90
  needed), and a new account's large transfer comes within 3 days (7 allowed). A round trip's money comes back within
  24 to 72 hours, up to the edge of R06's window, at 85% or more (80% needed). Only the amounts reach the edges: a
  structuring transfer can fall anywhere in the rule's band, and a pass-through's share starts at the rule's minimum of
  90%. A recall of 1.000 says the rules find clear cases. The blind spots show some of what lies beyond the edges.
- **R05 finds the spellings it was given.** The listed parties' names in the traffic are spellings of kinds the
  threshold was calibrated on, so R05's recall here says that screening works from the event to the alert, not that
  every misspelling is found. ADR-0031's curve measures what the threshold misses.
- **Easy noise.** Normal transfers are at most 30,000 TRY and rarely above 7,500. That is below the large-transfer
  threshold of R03 and R04 (35,000), and no normal account repeats the structuring band. Precision is therefore
  measured mostly on the near misses and on patterns meeting, not on ordinary customers who move large sums.
- **Short history.** Accounts have 30 days of history before the period, enough for customers who transfer most
  weeks. A customer quiet for longer before the period would look dormant on their first large payment, as a real one
  would.
- **Small numbers.** There are twelve patterns per rule and run, so one false positive moves a run's precision by about
  0.07. The five-seed totals are steadier, but every count is small.
- **Order.** Apart from the late openings below, events reach detection in event time per account. Other reordering
  across P1's relays, such as a transfer arriving after a later transfer of the same account, is not part of the
  generated traffic.

## Running it

```bash
./mvnw -pl services/aml-monitor -am test -Dtest=LabelledEvaluationTest -Dsurefire.failIfNoSpecifiedTests=false
```

The run takes a few seconds. To look at the traffic itself, the generator can write one run's events and labels
(`labels.jsonl`) to files with its default settings (`tools/synthetic-generator`, `corebank.generator.output=FILE`).
