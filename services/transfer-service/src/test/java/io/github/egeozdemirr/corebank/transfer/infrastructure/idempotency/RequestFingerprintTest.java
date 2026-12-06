package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.CryptoFixtures;
import io.github.egeozdemirr.corebank.transfer.support.TestKeys;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class RequestFingerprintTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String PATH = "/api/v1/transfers";
    private static final String HMAC_KEY = TestKeys.newKey();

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

    /** Keyed (ADR-0014): neither the plain SHA-256 of the request, nor the same under another key. */
    @Test
    void fingerprint_isKeyed() throws NoSuchAlgorithmException {
        String body = "{\"amount\":\"10.00\"}";
        String plainHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(("POST\n" + PATH + "\n" + body).getBytes(StandardCharsets.UTF_8)));

        assertThat(fingerprint("POST", PATH, body)).isNotEqualTo(plainHash)
                .isNotEqualTo(new RequestFingerprint(CryptoFixtures.hash(TestKeys.newKey()), JSON)
                        .of("POST", PATH, body.getBytes(StandardCharsets.UTF_8)));
    }

    private static String fingerprint(String method, String path, String body) {
        return new RequestFingerprint(CryptoFixtures.hash(HMAC_KEY), JSON)
                .of(method, path, body.getBytes(StandardCharsets.UTF_8));
    }
}
