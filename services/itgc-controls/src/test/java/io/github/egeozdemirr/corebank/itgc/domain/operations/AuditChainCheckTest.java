package io.github.egeozdemirr.corebank.itgc.domain.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AuditChainCheckTest {

    private static final long RECORDS = 41;

    @Test
    void aChainThatHolds_isNoFinding() {
        Examination examination = new AuditChainCheck(RECORDS, Optional.empty()).examine();

        assertThat(examination.findings()).isEmpty();
        assertThat(examination.population().items()).singleElement().satisfies(item -> assertThat(item.facts())
                .containsEntry("verifiedRecords", "41").containsEntry("firstBreak", "none"));
    }

    @Test
    void aBreak_isAFindingThatSaysWhere() {
        assertThat(broken(RECORDS).examine().findings()).singleElement().satisfies(finding -> {
            assertThat(finding.code()).isEqualTo(AuditChainCheck.BROKEN);
            assertThat(finding.matter()).isEqualTo("RECORD_HASH_MISMATCH at record 42");
        });
    }

    /** A chain broken at its first record has no record that holds, and is still broken. */
    @Test
    void aBreakAtTheFirstRecord_isAFinding() {
        assertThat(broken(0).examine().findings()).hasSize(1);
    }

    @Test
    void anEmptyTrail_isNoVerdict() {
        AuditChainCheck empty = new AuditChainCheck(0, Optional.empty());

        assertThatThrownBy(empty::examine).isInstanceOfSatisfying(SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason()).isEqualTo(UnavailableReason.NOT_RECORDED));
    }

    private static AuditChainCheck broken(long verifiedRecords) {
        return new AuditChainCheck(verifiedRecords,
                Optional.of(new AuditChainCheck.Break(verifiedRecords + 1, "RECORD_HASH_MISMATCH")));
    }
}
