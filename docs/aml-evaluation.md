# Evaluation of the monitoring rules

How well aml-monitor's rules find the patterns they are written for, measured on labelled synthetic traffic: per rule,
true and false positives, missed patterns, precision, recall and F1. The measurement runs in every build
(`LabelledEvaluationTest` in aml-monitor, part of `./mvnw verify`) and fails it when a rule falls below its lower
bounds. It shows that the rules do what they say on traffic made to test them. It says nothing about how they would do
on a real bank's traffic, which this project never sees (see [Limits](#limits)).

## How it runs

- **Traffic:** the synthetic generator (`tools/synthetic-generator`, ADR-0028) with its own settings
  (`synthetic-traffic.yml`, the file its runs use) and a seed of the evaluation's own. One run is 60 days of normal
  traffic among about 320 synthetic customers, about 5,200 events, with 12 instances of each rule's pattern and 12
  near misses of each, 96 labelled patterns in all. A near miss is close to its pattern but outside it on purpose:
  structuring spread over 30 hours, a pass-through whose money leaves after 72 hours, a dormant account quiet for 30
  days, an account's large transfer 20 days after it opened.
- **Detection:** the events are turned into the contracts' JSON with the generator's code, checked against their
  schemas, and published in the generator's order (each account's events in order, the topics interleaved) into
  aml-monitor's whole detection topology on Kafka Streams' `TopologyTestDriver`. This is the service's topology,
  including the envelope check, deduplication, repartitioning by account and the rule versions in force
  (`aml-rules.yml`). No broker and no Docker are involved. The stores are kept in memory instead of RocksDB: the test
  driver commits after every record, and a disk store flushes its checkpoint on each commit. That changes how fast the
  run is, not what is detected. Nothing may be dead-lettered.
- **Matching:** an alert hits a labelled pattern when it is on the pattern's account and shares at least one
  triggering event with it. A true positive hits a suspicious pattern of its own rule; every other alert is a false
  positive. The tables say which false positives hit one of the rule's own near misses, and which were triggered by
  an event of another labelled pattern (an account on the other side of a pattern, or one taking part in two). A
  suspicious pattern no alert of its rule hits is missed. Precision is true positives over alerts, recall is found
  patterns over patterns, and F1 is their harmonic mean, rounded to three places (half even).
- **Seeds:** five seeds of the evaluation's own (`918273645`, `271828182`, `314159265`, `577215664`, `141421356`),
  never the generator's default seed (`20261217`), which the rules were developed and tried against.

## Lower bounds

Every rule, on every one of the five seeds, must reach a **recall of at least 0.90** and a **precision of at least
0.80** (ADR-0028, "labelled evaluation"), or the build fails. With 12 patterns per rule and run, a recall of 0.90 allows
one missed pattern, and a precision of 0.80 allows three false positives on twelve true ones. The test also fails when
the tables below no longer match the run, so a change to a rule, its parameters or the traffic shows here in the same
pull request.

## Results

Seed `918273645`, rule versions v1 of R01-R04:

| Rule | Patterns | Found | Alerts | True positives | False positives | On near misses | Beside other patterns | Precision | Recall | F1 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| R01 | 12 | 12 | 12 | 12 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| R02 | 12 | 12 | 14 | 12 | 2 | 1 | 1 | 0.857 | 1.000 | 0.923 |
| R03 | 12 | 12 | 12 | 12 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| R04 | 12 | 12 | 12 | 12 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |

All five seeds together (each rule's counts added up, then precision and recall over the sum):

| Rule | Patterns | Found | Alerts | True positives | False positives | On near misses | Beside other patterns | Precision | Recall | F1 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| R01 | 60 | 60 | 60 | 60 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |
| R02 | 60 | 60 | 64 | 60 | 4 | 1 | 3 | 0.938 | 1.000 | 0.968 |
| R03 | 60 | 60 | 66 | 60 | 6 | 0 | 6 | 0.909 | 1.000 | 0.952 |
| R04 | 60 | 60 | 60 | 60 | 0 | 0 | 0 | 1.000 | 1.000 | 1.000 |

R01 structuring, R02 pass-through, R03 dormant account, R04 new account; the rules' semantics are in ADR-0028
("rules R01-R04").

## Reading the results

- **Every false positive comes from labelled patterns meeting, none from normal traffic alone.** The generator picks a
  pattern's counterparts among the active accounts, and some of those take part in another pattern too. Each of these
  alerts matches its rule's definition, so they are counted as false positives because no label asked for them, not
  because the rule misread anything:
  - R03 on the payer of a pass-through's large incoming transfer: a customer account whose only earlier activity in the
    data was its opening, months before, so the large payment comes from what looks like a dormant account.
  - R02 on an account that received a large transfer of another pattern (a structuring transfer, or a structuring near
    miss) and, within hours, paid out a large transfer of yet another (a pass-through's incoming, or its own
    structuring near miss).
  - R02 on a pass-through near miss whose money left 72 hours after the labelled incoming transfer, but within a day of
    another large incoming one, a structuring transfer paid into the same account.
- **The near misses hold:** apart from the one above, which met another pattern, no rule alerted on its own near misses,
  so none of them alerts on everything close to its pattern.
- **Recall is 1.000 on every seed,** which is the weaker half of the result: see the first two limits.

## Limits

- **Self-validation.** The rules and the generator were written in the same project by the same people, and the
  generator's patterns were designed from the rules' descriptions. The separate seeds keep the rules from being tuned to
  one run, and the near misses keep a rule that alerts on everything from scoring well; neither makes the patterns
  independent of the rules. An independent check would need traffic labelled by someone else, which P4 does not have.
- **Patterns well inside the time limits.** Structuring is four transfers within 20 hours (the rule needs three within
  24), a pass-through's money leaves within 6 hours (24 allowed), a dormant account was quiet for 180 days (90
  needed), and a new account's large transfer comes within 3 days (7 allowed). Only the amounts reach the edges: a
  structuring transfer anywhere in the rule's band, and a pass-through's share from the rule's minimum of 90%. A recall
  of 1.000 says the rules find clear cases; patterns at the edges of time, or spread across accounts, would score
  lower.
- **Easy noise.** Normal transfers are at most 30,000 TRY and rarely above 7,500, below the large-transfer threshold of
  R03 and R04 (35,000), and no normal account repeats the structuring band. Precision is therefore measured mostly on
  the near misses and on patterns meeting, not on ordinary customers who move large sums.
- **Counterparts' history is not simulated.** Customers who existed before the simulated period have no transfers in
  the data before it, so an account's first large payment in the period can look dormant (the R03 false positives
  above). Against a real ledger these accounts would have a history.
- **Small numbers.** Twelve patterns per rule and run: one false positive moves a run's precision by about 0.07. The
  five-seed totals are steadier, but every count is small.
- **Order.** Events reach detection in event time per account, as P1's relays publish them. Late or reordered events
  beyond that are not part of the generated traffic.

## Running it

```bash
./mvnw -pl services/aml-monitor -am test -Dtest=LabelledEvaluationTest -Dsurefire.failIfNoSpecifiedTests=false
```

The run takes a few seconds. To look at the traffic itself, the generator writes one run's events and labels
(`labels.jsonl`) to files with its default settings (`tools/synthetic-generator`, `corebank.generator.output=FILE`).
