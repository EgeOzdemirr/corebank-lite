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
  - 12 instances of each of six blind spots;

  168 labelled patterns in all.
- **Near misses.** A near miss is close to its pattern but innocent:
  - two transfers in the band within a day (R01 needs three);
  - a pass-through of only 20 to 45% of the incoming amount;
  - a dormant account quiet for 30 days;
  - a new account's large transfer 20 days after it opened.
- **Blind spots.** A blind spot is suspicious, but its rule does not cover it by design (see [Known blind
  spots](#known-blind-spots)).
- **Warm-up.** Normal traffic starts 30 days before the period, among the customers whose accounts were already open.
  Without it, an account's first large payment in the period looked dormant, because the data held no earlier
  transfer. Thirty days follows from the customers' daily activity, not from any rule's setting. The warm-up holds no
  labelled pattern and only gives the accounts a history: alerts raised during it count like any other alert, as false
  positives, and are reported below.
- **Detection.** The generator's code turns the events into the contracts' JSON, checks them against their schemas,
  and publishes them in the generator's order (each account's events in order, the topics interleaved). They go into
  aml-monitor's whole detection topology on Kafka Streams' `TopologyTestDriver`: the service's topology, including the
  envelope check, deduplication, repartitioning by account and the rule versions in force (`aml-rules.yml`). No broker
  and no Docker are involved, and nothing may be dead-lettered.

  The stores are kept in memory instead of RocksDB, because the test driver commits after every record and a disk
  store flushes its checkpoint on each commit. That changes how fast the run is, not what is detected.
- **Matching.**
  - An alert hits a labelled pattern when it is on the pattern's account and shares at least one triggering event
    with it.
  - A true positive hits a suspicious pattern of its own rule. An alert that hits a blind spot is left out of the
    rule's counts: the activity is suspicious, but it is not the rule's pattern.
  - Every other alert is a false positive. The tables say which false positives hit one of the rule's own near
    misses, and which were triggered by an event of another labelled pattern (an account on the other side of a
    pattern, or one taking part in two).
  - A suspicious pattern that no alert of its rule hits is missed.
  - Precision is true positives over alerts, recall is found patterns over patterns, and F1 is their harmonic mean,
    rounded to three places (half even).
- **Seeds.** Five seeds of the evaluation's own (`918273645`, `271828182`, `314159265`, `577215664`, `141421356`),
  never the generator's default seed (`20261217`), which the rules were developed and tried against.

## Lower bounds

On every one of the five seeds, every rule must reach a **recall of at least 0.90** and a **precision of at least
0.80** (ADR-0028, "labelled evaluation"), or the build fails. With 12 patterns per rule and run, a recall of 0.90 allows
one missed pattern, and a precision of 0.80 allows three false positives on twelve true ones. Blind spots are not held
to a bound.

The test also fails when the tables below no longer match the run, so a change to a rule, its parameters or the
traffic shows here in the same pull request.

## Results

Seed `918273645`, rule versions v1 of R01-R04:

| Rule | Patterns | Found | Alerts | True positives | False positives | On near misses | Beside other patterns | Precision | Recall | F1 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| R01 | 12 | 12 | 12 | 12 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| R02 | 12 | 12 | 12 | 12 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| R03 | 12 | 12 | 12 | 12 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| R04 | 12 | 12 | 12 | 12 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |

All five seeds together (each rule's counts added up, then precision and recall over the sum):

| Rule | Patterns | Found | Alerts | True positives | False positives | On near misses | Beside other patterns | Precision | Recall | F1 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| R01 | 60 | 60 | 60 | 60 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| R02 | 60 | 60 | 66 | 60 | 6 | 0 | 6 | 0.909 | 1.000 | 0.952 |
| R03 | 60 | 60 | 60 | 60 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| R04 | 60 | 60 | 60 | 60 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |

Alerts raised during the warm-up, on all five seeds together: **0**.

R01 is structuring, R02 pass-through, R03 dormant account and R04 new account. The rules' semantics are in ADR-0028
("rules R01-R04").

## Reading the results

- **R02 is at its bound on one seed.** On seed `577215664` it raised 15 alerts, 12 of them right: a precision of
  exactly 0.80, the lowest the bound allows. The bound is not changed for it; a change that adds one more false
  positive there fails the build.

  Each of R02's six false positives is an account that paid a labelled pattern's large transfer within a day of
  receiving another large transfer. In five of them the received transfer belonged to another pattern too. One
  example is an account that received a large structuring transfer (as a counterpart) and, within hours, paid a
  pass-through's large incoming transfer (as that pattern's payer). In the sixth it was a large everyday transfer
  (27,998.84). Each alert matches R02's definition. They count as false positives because no label asked for them,
  not because R02 misread anything.
- **No false positive comes from normal traffic alone,** in the period or in the warm-up: each was triggered by at
  least one transfer of a labelled pattern.
- **The near misses hold:** no rule alerted on one of its own near misses, so no rule alerts on everything close to
  its pattern.
- **Recall is 1.000 on every seed,** which is the weaker half of the result: see the first two limits, and the blind
  spots below.

## Known blind spots

Each rule leaves out behaviour that is suspicious but outside its definition. These blind spots are in the traffic on
purpose, so that what the rules miss is measured and reported, not discovered later. They do not count towards any
rule's precision or recall, and no bound applies to them. All five seeds together:

| Blind spot | Gets past | Instances | Alerted by that rule | Alerted by another rule | Other rules |
| --- | --- | ---: | ---: | ---: | --- |
| Structuring over a longer window | R01 | 60 | 0 | 3 | R02 |
| Structuring across accounts | R01 | 60 | 0 | 3 | R02 |
| Structuring below the band | R01 | 60 | 0 | 2 | R02 |
| Slow pass through | R02 | 60 | 1 | 0 | none |
| Large into a dormant account | R03 | 60 | 0 | 0 | none |
| Large into a new account | R04 | 60 | 0 | 0 | none |

- **What each blind spot is:**
  - *Structuring over a longer window:* four transfers in the band, 30 hours apart, so no day holds three.
  - *Structuring across accounts:* four transfers in the band within a day, taken in turn by three accounts of one
    customer (opened 30 days earlier, so none is new or quiet). R01 sees one account at a time.
  - *Structuring below the band:* four transfers at 80 to 89% of the approval threshold within a day.
  - *Slow pass through:* 90 to 100% of a large incoming amount leaves after 48 to 72 hours, beyond R02's day.
  - *Large into a dormant account* and *large into a new account:* a large transfer into the account, which stays
    there. R03 and R04 look at money leaving: the risk in their typologies is funds leaving the bank's control, and
    money that arrives and soon leaves is R02's. Money that arrives and stays is covered by no rule (ADR-0028).
- **"Alerted by that rule"** should stay 0 while the behaviour remains a blind spot. The one slow pass-through R02
  alerted on is not R02 catching slow money. Its account also paid another pattern's large transfer within a day of
  receiving its own incoming amount, and that payment is what R02 matched.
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

With every opening delivered after its account's first transfer, all five seeds raise the same alerts: **2078** openings arrived late, and **60** alerts came only from evaluating transfers again after them.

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
  needed), and a new account's large transfer comes within 3 days (7 allowed). Only the amounts reach the edges: a
  structuring transfer can fall anywhere in the rule's band, and a pass-through's share starts at the rule's minimum of
  90%. A recall of 1.000 says the rules find clear cases. The blind spots show some of what lies beyond the edges.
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
