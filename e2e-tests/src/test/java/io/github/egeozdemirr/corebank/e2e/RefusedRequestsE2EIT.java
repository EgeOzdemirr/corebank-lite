package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Requests answered 401 or 403 in the audit chain (ADR-0036), from the gateway over Kafka to audit-service: one record
 * with the user if a valid token names one, a count if not, and nothing of what the caller sent.
 */
class RefusedRequestsE2EIT {

    private static final Duration RECORDED = Duration.ofSeconds(30);
    private static final String ACCESS_REFUSED = "AccessRefused";
    private static final int OK = 200;
    private static final int UNAUTHORIZED = 401;
    private static final int FORBIDDEN = 403;
    private static final int REQUESTS_WITHOUT_TOKEN = 5;

    private final CorebankClient client = new CorebankClient(CorebankEnvironment.get());

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    /** accountadmin1 has a valid token and lacks AUDIT_READ, so audit-service refuses, not the gateway. */
    @Test
    void aRequestTheUserHasNoRoleFor_isOnRecordWithTheUser() {
        String query = "e2e-" + UUID.randomUUID();
        Instant asked = Instant.now();

        assertThat(client.auditRecordsAsAccountAdministrator(query).status()).isEqualTo(FORBIDDEN);

        await().atMost(RECORDED).untilAsserted(() -> assertThat(refusalsSince(asked)).anySatisfy(record -> {
            assertThat(record.path("actorUserId").asString()).isEqualTo(client.accountAdministratorId());
            assertThat(payload(record).path("kind").asString()).isEqualTo("REQUEST");
            assertThat(payload(record).path("pathTemplate").asString()).isEqualTo("/audit/**");
            assertThat(payload(record).path("status").asInt()).isEqualTo(FORBIDDEN);
        }));
        assertThat(client.auditRecordsOfType(ACCESS_REFUSED).body().toString()).doesNotContain(query);
    }

    @Test
    void requestsWithoutAToken_areCountedAndNameNobody() {
        String account = UUID.randomUUID().toString();
        Instant asked = Instant.now();

        IntStream.range(0, REQUESTS_WITHOUT_TOKEN).forEach(request ->
                assertThat(client.balanceWithoutToken(account).status()).isEqualTo(UNAUTHORIZED));

        await().atMost(RECORDED).untilAsserted(() -> {
            List<JsonNode> summaries = refusalsSince(asked).stream()
                    .filter(record -> "SUMMARY".equals(payload(record).path("kind").asString()))
                    .filter(record -> "/api/v1/accounts/**".equals(payload(record).path("pathTemplate").asString()))
                    .toList();
            assertThat(summaries).allSatisfy(record -> assertThat(record.path("actorUserId").asString())
                    .isEqualTo("system:refusal-summary"));
            assertThat(summaries.stream().mapToInt(record -> payload(record).path("count").asInt()).sum())
                    .isGreaterThanOrEqualTo(REQUESTS_WITHOUT_TOKEN);
        });
        assertThat(client.auditRecordsOfType(ACCESS_REFUSED).body().toString()).doesNotContain(account);
        assertThat(client.verifyAuditTrail().text("status")).isEqualTo("VALID");
    }

    private List<JsonNode> refusalsSince(Instant start) {
        Response records = client.auditRecordsOfType(ACCESS_REFUSED);
        assertThat(records.status()).as(records.body().toString()).isEqualTo(OK);
        return records.body().path("records").valueStream()
                .filter(record -> !Instant.parse(record.path("occurredAt").asString()).isBefore(start))
                .toList();
    }

    private static JsonNode payload(JsonNode record) {
        return record.path("message").path("payload");
    }
}
