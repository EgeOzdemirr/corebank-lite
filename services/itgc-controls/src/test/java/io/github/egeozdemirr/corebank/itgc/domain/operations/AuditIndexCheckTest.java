package io.github.egeozdemirr.corebank.itgc.domain.operations;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditIndexCheck.Deviation;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AuditIndexCheckTest {

    private static final Examination CHAIN = new AuditChainCheck(40, Optional.empty()).examine();

    @Test
    void anIndexThatMatches_isNoFinding() {
        Examination examination = check(Deviation.NONE, Deviation.NONE, Deviation.NONE, Map.of()).addTo(CHAIN);

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.evidence()).isEmpty();
        assertThat(examination.population().items()).extracting(item -> item.subject().id())
                .containsExactly("audit-chain", "audit-index");
    }

    @Test
    void everyKindOfDeviation_isAFindingOfItsOwn() {
        assertThat(check(new Deviation(3, 7), new Deviation(1, 8), new Deviation(2, 9), Map.of()).addTo(CHAIN)
                .findings()).containsExactly(
                finding("AUDIT_INDEX_INCOMPLETE", "first at record 7"),
                finding("AUDIT_INDEX_UNFOUNDED", "first at record 8"),
                finding("AUDIT_MESSAGE_UNREADABLE", "first at record 9"));
    }

    /** Otherwise every record written since would make it a new finding, and the old one would look resolved. */
    @Test
    void aGrowingCount_staysTheSameFinding() {
        assertThat(check(Deviation.NONE, Deviation.NONE, new Deviation(2, 9), Map.of()).addTo(CHAIN).findings())
                .isEqualTo(check(Deviation.NONE, Deviation.NONE, new Deviation(5, 9), Map.of()).addTo(CHAIN)
                        .findings());
    }

    @Test
    void messagesErasedWithAKeyWhoseDestructionIsOnRecord_areShownAndNoFinding() {
        Examination examination = check(Deviation.NONE, Deviation.NONE, Deviation.NONE, Map.of(5, 4L, 1, 10L))
                .addTo(CHAIN);

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.evidence()).allSatisfy(line ->
                assertThat(line.kind()).isEqualTo("ERASED_AUDIT_MESSAGES"));
        assertThat(examination.evidence()).extracting(line -> line.item().subject().id() + " "
                + line.item().facts().get("records")).containsExactly("payload-key:1 10", "payload-key:5 4");
    }

    private static AuditIndexCheck check(Deviation missing, Deviation unfounded, Deviation unreadable,
                                         Map<Integer, Long> erased) {
        return new AuditIndexCheck(40, missing, unfounded, unreadable, erased);
    }

    private static Finding finding(String code, String matter) {
        return new Finding(code, AuditIndexCheck.INDEX, matter);
    }
}
