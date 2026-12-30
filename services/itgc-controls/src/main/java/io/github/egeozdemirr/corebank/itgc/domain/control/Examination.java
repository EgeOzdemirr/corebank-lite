package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.List;
import java.util.stream.Stream;

/**
 * What a control's tests saw and found: every item of the population, not a selection, the breaches, the tests the
 * source could not answer, and what the report must show in full.
 */
public record Examination(Population population, List<Finding> findings, List<AcceptedFinding> acceptedFindings,
                          List<UnavailableTest> unavailableTests, List<EvidenceLine> evidence) {

    public Examination {
        findings = List.copyOf(findings);
        acceptedFindings = List.copyOf(acceptedFindings);
        unavailableTests = List.copyOf(unavailableTests);
        evidence = List.copyOf(evidence);
    }

    /** For a control none of whose findings is an accepted risk. */
    public Examination(Population population, List<Finding> findings, List<UnavailableTest> unavailableTests,
                       List<EvidenceLine> evidence) {
        this(population, findings, List.of(), unavailableTests, evidence);
    }

    /** For a control whose source answers all of its tests or none. */
    public Examination(Population population, List<Finding> findings, List<EvidenceLine> evidence) {
        this(population, findings, List.of(), evidence);
    }

    /** For a control whose report needs no more than its findings and sample, too. */
    public Examination(Population population, List<Finding> findings) {
        this(population, findings, List.of());
    }

    /** The same examination with what a further test of the control found. */
    public Examination and(List<Finding> furtherFindings) {
        return new Examination(population, Stream.concat(findings.stream(), furtherFindings.stream()).toList(),
                acceptedFindings, unavailableTests, evidence);
    }

    /** The same examination with the findings whose risk is accepted. */
    public Examination accepting(List<AcceptedFinding> accepted) {
        return new Examination(population, findings, accepted, unavailableTests, evidence);
    }

    /**
     * What the verdict on the period rests on. A finding about something outside the population is about today. With
     * nothing to test in the period there is no verdict: nobody has seen the control work.
     */
    public Examination within(AuditPeriod period) {
        Examination judged = new Examination(population.since(period.startsAt()), findingsBefore(period, false),
                acceptedBefore(period, false), unansweredWithin(period), evidence);
        return judged.hadNothingToTest() ? judged.withoutAnswer(UnavailableTest.nothingToTest()) : judged;
    }

    private boolean hadNothingToTest() {
        return population.size() == 0 && findings.isEmpty() && unavailableTests.isEmpty();
    }

    private Examination withoutAnswer(UnavailableTest test) {
        return new Examination(population, findings, acceptedFindings, List.of(test), evidence);
    }

    /** A test that only events from before the period leave open does not touch the verdict on it. */
    private List<UnavailableTest> unansweredWithin(AuditPeriod period) {
        return unavailableTests.stream().filter(test -> !test.isBefore(period))
                .map(test -> new UnavailableTest(test.test(), test.reason())).toList();
    }

    /** What happened before the period, for a heading of its own. */
    public BeforePeriod before(AuditPeriod period) {
        return new BeforePeriod(population.size() - population.since(period.startsAt()).size(),
                findingsBefore(period, true), acceptedBefore(period, true));
    }

    private List<Finding> findingsBefore(AuditPeriod period, boolean before) {
        return findings.stream().filter(finding -> isBefore(finding, period) == before).toList();
    }

    private List<AcceptedFinding> acceptedBefore(AuditPeriod period, boolean before) {
        return acceptedFindings.stream().filter(accepted -> isBefore(accepted.finding(), period) == before).toList();
    }

    private boolean isBefore(Finding finding, AuditPeriod period) {
        return population.isBefore(finding.subject(), period.startsAt());
    }

    /** The same examination with further lines for its report. */
    public Examination withEvidence(List<EvidenceLine> furtherEvidence) {
        return new Examination(population, findings, acceptedFindings, unavailableTests,
                Stream.concat(evidence.stream(), furtherEvidence.stream()).toList());
    }
}
