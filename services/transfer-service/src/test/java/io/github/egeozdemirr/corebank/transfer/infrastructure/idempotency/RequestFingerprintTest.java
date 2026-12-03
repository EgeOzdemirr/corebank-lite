package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class RequestFingerprintTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String PATH = "/api/v1/transfers";

    @Test
    void sameJsonWrittenDifferently_hasTheSameFingerprint() {
        String compact = "{\"amount\":{\"amount\":\"10.00\",\"currency\":\"TRY\"},\"channel\":\"API\"}";
        String reordered = "{ \"channel\" : \"API\",\n  \"amount\": {\"currency\": \"TRY\", \"amount\": \"10.00\"} }";

        assertThat(fingerprint("POST", PATH, reordered)).isEqualTo(fingerprint("POST", PATH, compact));
    }

    @Test
    void differentValueMethodOrPath_hasAnotherFingerprint() {
        String body = "{\"amount\":\"10.00\",\"items\":[1,2]}";

        assertThat(fingerprint("POST", PATH, body))
                .isNotEqualTo(fingerprint("POST", PATH, "{\"amount\":\"10.01\",\"items\":[1,2]}"))
                .isNotEqualTo(fingerprint("POST", PATH, "{\"amount\":\"10.00\",\"items\":[2,1]}"))
                .isNotEqualTo(fingerprint("PUT", PATH, body))
                .isNotEqualTo(fingerprint("POST", PATH + "/x/approval", body))
                .hasSize(64);
    }

    @Test
    void emptyOrNonJsonBody_isHashedAsSent() {
        assertThat(fingerprint("POST", PATH, "")).isNotEqualTo(fingerprint("POST", PATH, "{}"));
        assertThat(fingerprint("POST", PATH, "not json")).isEqualTo(fingerprint("POST", PATH, "not json"))
                .isNotEqualTo(fingerprint("POST", PATH, "not json!"));
    }

    private static String fingerprint(String method, String path, String body) {
        return RequestFingerprint.of(method, path, body.getBytes(StandardCharsets.UTF_8), JSON);
    }
}
