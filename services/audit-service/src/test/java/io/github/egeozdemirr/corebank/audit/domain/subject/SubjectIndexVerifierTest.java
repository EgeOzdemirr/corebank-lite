package io.github.egeozdemirr.corebank.audit.domain.subject;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SubjectIndexVerifierTest {

    private static final int GENERATION = 4;
    private static final int KEY = 1;

    private final SubjectIndexVerifier verifier = new SubjectIndexVerifier(GENERATION);

    @Test
    void theSameEntries_match() {
        verifier.readable(Set.of(entry(1, "a"), entry(1, "b")));
        verifier.readable(Set.of());
        verifier.endPage(Set.of(entry(1, "b"), entry(1, "a")));

        assertThat(verifier.finish()).isEqualTo(new SubjectIndexVerification(GENERATION, 2, Deviation.NONE,
                Deviation.NONE, Deviation.NONE, Map.of()));
        assertThat(verifier.finish().indexMatches()).isTrue();
    }

    @Test
    void whatIsMissingAndWhatHasNoReason_areCountedApart_withTheFirstRecordOfEach() {
        verifier.readable(Set.of(entry(3, "a")));
        verifier.readable(Set.of(entry(2, "a"), entry(2, "b")));
        verifier.endPage(Set.of(entry(2, "c")));
        verifier.readable(Set.of(entry(5, "a")));
        verifier.endPage(Set.of(entry(9, "beyond the chain"), entry(5, "a")));

        SubjectIndexVerification verification = verifier.finish();

        assertThat(verification.missing()).isEqualTo(new Deviation(3, OptionalLong.of(2)));
        assertThat(verification.unfounded()).isEqualTo(new Deviation(2, OptionalLong.of(2)));
        assertThat(verification.indexMatches()).isFalse();
    }

    /** Its subjects are not known, so neither a line nor a missing one can be called wrong. */
    @Test
    void whatTheIndexSaysAboutARecordNobodyCanRead_isNotJudged() {
        verifier.unreadable(1);
        verifier.erased(2, KEY);
        verifier.erased(3, KEY);
        verifier.endPage(Set.of(entry(1, "a"), entry(2, "a")));

        SubjectIndexVerification verification = verifier.finish();

        assertThat(verification.indexMatches()).isTrue();
        assertThat(verification.checkedRecords()).isEqualTo(3);
        assertThat(verification.unreadable()).isEqualTo(new Deviation(1, OptionalLong.of(1)));
        assertThat(verification.erased()).containsExactly(Map.entry(KEY, 2L));
    }

    private static IndexEntry entry(long sequenceNumber, String content) {
        return new IndexEntry(sequenceNumber, content);
    }
}
