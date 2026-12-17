package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** A missing dead-letter topic or an empty window would stop invalid events or duplicates silently. */
class DetectionPropertiesTest {

    private static final String DEAD_LETTERS = "banking.dlt.aml-monitor";

    @Test
    void deadLetterTopic_isRequired() {
        assertThatThrownBy(() -> new DetectionProperties(" ", Duration.ofDays(8)))
                .hasMessageContaining("dead-letter-topic");
        assertThatThrownBy(() -> new DetectionProperties(null, Duration.ofDays(8)))
                .hasMessageContaining("dead-letter-topic");
    }

    @Test
    void deduplicationWindow_mustBePositive() {
        assertThatThrownBy(() -> new DetectionProperties(DEAD_LETTERS, Duration.ZERO))
                .hasMessageContaining("deduplication-window");
        assertThatThrownBy(() -> new DetectionProperties(DEAD_LETTERS, Duration.ofDays(-1)))
                .hasMessageContaining("deduplication-window");
        assertThatThrownBy(() -> new DetectionProperties(DEAD_LETTERS, null))
                .hasMessageContaining("deduplication-window");
    }
}
