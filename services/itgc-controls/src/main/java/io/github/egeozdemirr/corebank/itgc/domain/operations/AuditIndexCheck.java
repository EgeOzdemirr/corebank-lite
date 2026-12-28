package io.github.egeozdemirr.corebank.itgc.domain.operations;

import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Population;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * What comparing the audit trail's index by subject with its chain found (ADR-0039). Whoever searches the trail relies
 * on the index: a line that is missing hides a record, a line without a reason claims one.
 *
 * @param checkedRecords the records of the chain that were read
 * @param missing        what the index lacks
 * @param unfounded      what it holds without a reason
 * @param unreadable     records nobody can read, and nothing on record says why
 * @param erased         how many records were erased with each key whose destruction is on record, by the key's id
 */
public record AuditIndexCheck(long checkedRecords, Deviation missing, Deviation unfounded, Deviation unreadable,
                              Map<Integer, Long> erased) {

    static final String INDEX_INCOMPLETE = "AUDIT_INDEX_INCOMPLETE";
    static final String INDEX_UNFOUNDED = "AUDIT_INDEX_UNFOUNDED";
    static final String MESSAGE_UNREADABLE = "AUDIT_MESSAGE_UNREADABLE";
    static final String MESSAGES_ERASED = "ERASED_AUDIT_MESSAGES";
    static final Subject INDEX = new Subject("audit-index", "index by subject of the audit trail");

    public AuditIndexCheck {
        Objects.requireNonNull(missing, "missing");
        Objects.requireNonNull(unfounded, "unfounded");
        Objects.requireNonNull(unreadable, "unreadable");
        erased = Map.copyOf(erased);
    }

    /** The tests of the index without an answer, for this reason. */
    public static List<UnavailableTest> unanswered(UnavailableReason reason) {
        return Stream.of(INDEX_INCOMPLETE, INDEX_UNFOUNDED, MESSAGE_UNREADABLE)
                .map(test -> new UnavailableTest(test, reason)).toList();
    }

    /** The examination of the chain with that of its index. */
    public Examination addTo(Examination chain) {
        ExaminedItem index = new ExaminedItem(INDEX, Map.of(
                "checkedRecords", Long.toString(checkedRecords),
                "missing", Long.toString(missing.count()),
                "unfounded", Long.toString(unfounded.count()),
                "unreadable", Long.toString(unreadable.count()),
                "erased", Long.toString(erased.values().stream().mapToLong(Long::longValue).sum())));
        return new Examination(
                new Population(Stream.concat(chain.population().items().stream(), Stream.of(index)).toList()),
                Stream.concat(chain.findings().stream(), findings()).toList(), chain.unavailableTests(),
                erasedMessages());
    }

    private Stream<Finding> findings() {
        return Stream.of(missing.asFinding(INDEX_INCOMPLETE), unfounded.asFinding(INDEX_UNFOUNDED),
                unreadable.asFinding(MESSAGE_UNREADABLE)).flatMap(List::stream);
    }

    /** No finding: that they cannot be read is explained. Whether their time was up is for the reader to judge. */
    private List<EvidenceLine> erasedMessages() {
        return erased.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(key -> new EvidenceLine(MESSAGES_ERASED, new ExaminedItem(
                        new Subject("payload-key:" + key.getKey(), "destroyed payload key " + key.getKey()),
                        Map.of("records", Long.toString(key.getValue()))))).toList();
    }

    /**
     * How often something does not hold.
     *
     * @param firstRecord the first audit record it does not hold for; without a meaning if the count is 0
     */
    public record Deviation(long count, long firstRecord) {

        public static final Deviation NONE = new Deviation(0, 0);

        /** Named by the first record only: the count may grow, and it would be another finding each time. */
        private List<Finding> asFinding(String code) {
            return count == 0 ? List.of() : List.of(new Finding(code, INDEX, "first at record " + firstRecord));
        }
    }
}
