package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.infrastructure.detection.CheckedEvent.Refused;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class CheckedEventTest {

    private static final String ERROR_TYPE = "InvalidEventException/MISSING_FIELD";
    private static final String REASON = "eventId is missing";
    private static final String CONTENT = "{\"beneficiaryName\":\"Deniz Sentetik\"}";

    @Test
    void refused_withTheSameBytes_isEqual() {
        Refused first = new Refused(bytes(), ERROR_TYPE, REASON);
        Refused second = new Refused(bytes(), ERROR_TYPE, REASON);

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
    }

    @Test
    void refused_withOtherBytesOrReason_isNotEqual() {
        Refused refused = new Refused(bytes(), ERROR_TYPE, REASON);

        assertThat(refused).isNotEqualTo(new Refused(new byte[] {1}, ERROR_TYPE, REASON))
                .isNotEqualTo(new Refused(bytes(), ERROR_TYPE, "another reason"))
                .isNotEqualTo(new Refused(null, ERROR_TYPE, REASON))
                .isNotEqualTo(REASON);
    }

    @Test
    void refused_toString_namesTheSizeButNeverTheContent() {
        assertThat(new Refused(bytes(), ERROR_TYPE, REASON).toString())
                .contains(bytes().length + " bytes", ERROR_TYPE, REASON).doesNotContain("Deniz");
        assertThat(new Refused(null, ERROR_TYPE, REASON).toString()).contains("message=none");
    }

    private static byte[] bytes() {
        return CONTENT.getBytes(StandardCharsets.UTF_8);
    }
}
