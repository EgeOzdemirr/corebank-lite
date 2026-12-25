package io.github.egeozdemirr.corebank.itgc.domain.transfer;

import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventExamination;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventExamination.TestedEvent;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.UntestedEvents;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision.Kind;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Nobody checks what they asked for themselves, and nothing that needs a check takes effect without one. */
public final class TransferSegregation {

    static final String APPROVAL_POLICY = "APPROVAL_POLICY";
    private static final String NO_VERSION = "none";

    private TransferSegregation() {
    }

    public static Examination examine(List<TransferDecision> decisions, List<UntestedEvents> untested) {
        Examination events = EventExamination.of(
                decisions.stream().map(decision -> new TestedEvent(decision.asItem(), decision.happenedAt())).toList(),
                decisions.stream().flatMap(decision -> decision.breaches().stream()).toList(), untested);
        return new Examination(events.population(), events.findings(),
                approvalTestWithoutAnswer(decisions).stream().toList(), approvalPolicies(decisions));
    }

    /**
     * An event from before its publisher said whether a check was needed leaves that test without an answer. One that
     * does not say it any more, after others did, is a fault of the publisher.
     */
    private static Optional<UnavailableTest> approvalTestWithoutAnswer(List<TransferDecision> decisions) {
        Optional<Instant> firstSaid = decisions.stream().filter(decision -> decision.approval().required().isPresent())
                .map(TransferDecision::happenedAt).min(Comparator.naturalOrder());
        return decisions.stream().filter(TransferDecision::leavesApprovalOpen).map(TransferDecision::happenedAt)
                .max(Comparator.naturalOrder())
                .map(latest -> new UnavailableTest(TransferDecision.REQUIRED_CHECK_MISSING,
                        firstSaid.filter(latest::isAfter).isPresent()
                                ? UnavailableReason.NOT_RECORDED : UnavailableReason.NOT_PUBLISHED_YET,
                        Optional.of(latest)));
    }

    /** By which thresholds the transfers were judged, and how many events do not say, whatever their time. */
    private static List<EvidenceLine> approvalPolicies(List<TransferDecision> decisions) {
        Map<String, List<TransferDecision>> byVersion = decisions.stream()
                .filter(decision -> decision.kind() == Kind.TRANSFER)
                .collect(Collectors.groupingBy(decision -> decision.approval().policyVersion()
                        .map(version -> "v" + version).orElse(NO_VERSION), TreeMap::new, Collectors.toList()));
        return byVersion.entrySet().stream().map(policy -> new EvidenceLine(APPROVAL_POLICY, new ExaminedItem(
                new Subject(policy.getKey(), "transfer approval policy " + policy.getKey()),
                Map.of("transfers", count(policy.getValue().stream()),
                        "needingApproval", count(policy.getValue().stream()
                                .filter(decision -> decision.approval().required().orElse(false))),
                        "uncheckedAndNotSaid", count(policy.getValue().stream()
                                .filter(TransferDecision::leavesApprovalOpen)))))).toList();
    }

    private static String count(Stream<TransferDecision> decisions) {
        return Long.toString(decisions.count());
    }
}
