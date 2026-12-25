package io.github.egeozdemirr.corebank.itgc.domain.acceptance;

import io.github.egeozdemirr.corebank.itgc.domain.control.AcceptedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Every risk acceptance on record, with its version; at most one for each kind of finding of a control. */
public record RiskAcceptances(int version, List<RiskAcceptance> entries) {

    private static final String RISK_ACCEPTANCE = "RISK_ACCEPTANCE";

    public RiskAcceptances {
        entries = List.copyOf(entries);
        if (version <= 0) {
            throw new IllegalArgumentException("the risk acceptances need a version");
        }
        if (hasTwice(entries.stream().map(RiskAcceptance::id))
                || hasTwice(entries.stream().map(entry -> entry.control() + " " + entry.findingCode()))) {
            throw new IllegalArgumentException("a risk is accepted twice, or two acceptances share an id");
        }
    }

    /**
     * The findings an acceptance covers on that day. One whose compensating controls do not all hold is left out: it
     * stays open.
     *
     * @param holding the verified compensating controls that hold, by the subject of the finding
     */
    public List<AcceptedFinding> covering(ControlId control, List<Finding> findings,
                                          Map<Subject, Set<CompensatingControl>> holding, LocalDate day) {
        return findings.stream().flatMap(finding -> about(control)
                .filter(entry -> entry.isAbout(control, finding) && entry.isInForceOn(day))
                .filter(entry -> entry.isCompensatedBy(holding.getOrDefault(finding.subject(), Set.of())))
                .map(entry -> new AcceptedFinding(finding, entry.id()))).toList();
    }

    public Set<String> idsInForceOn(LocalDate day) {
        return entries.stream().filter(entry -> entry.isInForceOn(day))
                .map(RiskAcceptance::id).collect(Collectors.toSet());
    }

    /** The control's acceptances for its report: each in full, whether it still counts, and how much it covers. */
    public List<EvidenceLine> asEvidence(ControlId control, List<Finding> findings,
                                         Collection<AcceptedFinding> accepted, LocalDate day) {
        return about(control).map(entry -> {
            long inScope = findings.stream().filter(finding -> entry.isAbout(control, finding)).count();
            long covered = accepted.stream().filter(finding -> finding.acceptanceId().equals(entry.id())).count();
            SortedMap<String, String> facts = describe(entry, day);
            facts.put("coveredFindings", String.valueOf(covered));
            facts.put("openFindings", String.valueOf(inScope - covered));
            return new EvidenceLine(RISK_ACCEPTANCE,
                    new ExaminedItem(new Subject(entry.id(), entry.findingCode()), facts));
        }).toList();
    }

    private static SortedMap<String, String> describe(RiskAcceptance entry, LocalDate day) {
        SortedMap<String, String> facts = new TreeMap<>();
        facts.put("state", entry.period().stateOn(day).name());
        facts.put("reviewOverdue", String.valueOf(entry.period().reviewOverdueOn(day)));
        facts.put("scope", entry.scope());
        facts.put("owner", entry.owner());
        facts.put("rationale", entry.rationale());
        facts.put("verifiedCompensatingControls", namesOf(entry, true));
        facts.put("declaredCompensatingControls", namesOf(entry, false));
        facts.put("acceptedOn", entry.period().acceptedOn().toString());
        facts.put("validUntil", entry.period().validUntil().toString());
        facts.put("nextReview", entry.period().nextReview().toString());
        return facts;
    }

    private static String namesOf(RiskAcceptance entry, boolean verified) {
        return entry.compensatingControls().stream().filter(compensating -> compensating.isVerified() == verified)
                .map(CompensatingControl::name).sorted().collect(Collectors.joining(", "));
    }

    private Stream<RiskAcceptance> about(ControlId control) {
        return entries.stream().filter(entry -> entry.control().equals(control));
    }

    private static boolean hasTwice(Stream<String> names) {
        Set<String> seen = new HashSet<>();
        return names.anyMatch(name -> !seen.add(name));
    }
}
