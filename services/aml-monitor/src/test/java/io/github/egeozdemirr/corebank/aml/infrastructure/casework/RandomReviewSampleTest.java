package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The sample of dismissals supervisors review (ADR-0032, K10). */
class RandomReviewSampleTest {

    private static final int DRAWS = 10_000;

    @Test
    void aboutTheConfiguredShare_isDrawn() {
        RandomReviewSample tenth = new RandomReviewSample(10);

        long drawn = IntStream.range(0, DRAWS).filter(draw -> tenth.drawNext()).count();

        // 1000 expected, standard deviation 30: a false alarm needs more than ten of them.
        assertThat(drawn).isBetween(650L, 1350L);
        assertThat(IntStream.range(0, DRAWS).allMatch(draw -> new RandomReviewSample(100).drawNext())).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 101})
    void aShareThatReviewsNothingOrMoreThanAll_stopsTheStart(int percent) {
        assertThatIllegalArgumentException().isThrownBy(() -> properties(percent, Duration.ofDays(1)));
    }

    @Test
    void aRecordThatGoesBeforeThePersonalDataInIt_stopsTheStart() {
        assertThatIllegalArgumentException().isThrownBy(() -> properties(10, Duration.ofHours(23)));
        assertThat(properties(10, Duration.ofDays(1)).caseRecordRetention()).isEqualTo(Duration.ofDays(1));
    }

    private static CaseworkProperties properties(int percent, Duration recordRetention) {
        return new CaseworkProperties(percent, Duration.ofDays(1), Duration.ofDays(1), recordRetention,
                Duration.ofDays(1));
    }
}
