package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.support.FakeAccountServiceConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.RedisContainerConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.TestTokenConfiguration;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * The management port (ADR-0018): health and Prometheus metrics without a token, nothing else of the actuator, and no
 * management endpoint on the API port. That labels carry no personal data is shown by account-service's copy of this
 * test and by the end-to-end run.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestGrpcTransport
@Import({PostgresContainerConfiguration.class, RedisContainerConfiguration.class, FakeAccountServiceConfiguration.class,
    TestTokenConfiguration.class})
class ManagementEndpointsIT {

    private static final int OK = 200;
    private static final String PROMETHEUS = "/actuator/prometheus";
    private static final String HEALTH = "/actuator/health";

    private final HttpClient http = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int applicationPort;

    @Value("${local.management.port}")
    private int managementPort;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    @Qualifier("managementSecurity")
    private SecurityFilterChain managementSecurity;

    @Test
    void health_isOpenWithoutATokenAndShowsOnlyTheStatus() throws Exception {
        HttpResponse<String> health = get(managementPort, HEALTH);

        assertThat(health.statusCode()).isEqualTo(OK);
        assertThat(jsonMapper.readTree(health.body()).get("status").asString()).isEqualTo("UP");
        assertThat(health.body()).doesNotContain("components", "details", "postgres", "jdbc");
        assertThat(get(managementPort, HEALTH + "/liveness").statusCode()).isEqualTo(OK);
        assertThat(get(managementPort, HEALTH + "/readiness").statusCode()).isEqualTo(OK);
    }

    @Test
    void prometheus_isOpenWithoutATokenAndNamesTheService() throws Exception {
        HttpResponse<String> metrics = get(managementPort, PROMETHEUS);

        assertThat(metrics.statusCode()).isEqualTo(OK);
        assertThat(metrics.body()).contains("jvm_memory_used_bytes", "application=\"transfer-service\"",
                "corebank_outbox_oldest_unpublished_age_seconds{");
    }

    /**
     * The certificates of every SSL bundle, key store and trust store, with the time left until they expire, for
     * CorebankCertificateExpiring (ADR-0018). Positive: the test certificates are valid.
     */
    @Test
    void prometheus_exportsTheExpiryOfEverySslBundle() throws Exception {
        assertThat(get(managementPort, PROMETHEUS).body())
                .containsPattern(certificateExpiry("grpc-account-service", "truststore"))
                .containsPattern(certificateExpiry("redis", "truststore"));
    }

    private static String certificateExpiry(String bundle, String source) {
        return "(?m)^ssl_chain_expiry_seconds\\{(?=[^}]*bundle=\"" + bundle + "\")(?=[^}]*source=\"" + source
                + "\")[^}]*} [1-9]";
    }

    /**
     * The series the job alarms read exist from startup, under the names the rules use (ADR-0018): runs per outcome,
     * last success, last failure, watched since and the staleness limit of every scheduled job.
     */
    @ParameterizedTest
    @ValueSource(strings = {"outbox-relay", "outbox-cleanup", "posting-recovery", "approval-expiry"})
    void prometheus_exportsTheJobSeriesFromStartup(String job) throws Exception {
        String metrics = get(managementPort, PROMETHEUS).body();

        assertThat(metrics).containsPattern(jobSeries("corebank_jobs_run_seconds_count", job, "outcome=\"failure\""))
                .containsPattern(jobSeries("corebank_jobs_run_seconds_count", job, "outcome=\"success\""))
                .containsPattern(jobSeries("corebank_jobs_last_success_seconds", job, ""))
                .containsPattern(jobSeries("corebank_jobs_last_failure_seconds", job, ""))
                .containsPattern(jobSeries("corebank_jobs_monitored_since_seconds", job, ""))
                .containsPattern(jobSeries("corebank_jobs_stale_after_seconds", job, ""));
    }

    /** The series the review queue and reversal approval alarms read, under the names the rules use (ADR-0018). */
    @ParameterizedTest
    @ValueSource(strings = {"POSTING_ID_CONFLICT", "RECOVERY_EXHAUSTED", "POSTING_ALREADY_REVERSED"})
    void prometheus_exportsTheManualWorkSeries(String reason) throws Exception {
        String metrics = get(managementPort, PROMETHEUS).body();

        assertThat(metrics).containsPattern(reviewQueueSeries("transfer", reason))
                .containsPattern(reviewQueueSeries("reversal", reason))
                .containsPattern("(?m)^corebank_reversals_awaiting_approval_oldest_age_seconds\\{")
                .containsPattern("(?m)^corebank_reversals_awaiting_approval_alert_after_seconds\\{[^}]*} 86400\\.0$");
    }

    private static String reviewQueueSeries(String queue, String reason) {
        return "(?m)^corebank_review_queue_size\\{(?=[^}]*queue=\"" + queue + "\")(?=[^}]*reason=\"" + reason
                + "\")[^}]*}";
    }

    /** A series of the job, with every label in any order. */
    private static String jobSeries(String name, String job, String label) {
        String labels = "\\{(?=[^}]*task=\"" + job + "\")(?=[^}]*" + label + ")[^}]*}";
        return "(?m)^" + name + labels;
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator", "/actuator/env", "/actuator/beans", "/actuator/heapdump",
        "/actuator/threaddump", "/actuator/metrics", "/actuator/loggers", "/actuator/configprops"})
    void otherActuatorEndpoints_areNotReachable(String path) throws Exception {
        HttpResponse<String> response = get(managementPort, path);

        // Paths of endpoints that are not exposed fall to the API's chain, which asks for a token (401) and would deny
        // them with one; the links page is denied by the management chain. None of them answers.
        assertThat(response.statusCode()).isIn(401, 403, 404);
        assertThat(response.body()).doesNotContain("propertySources", "beans", "threads", "_links");
    }

    @ParameterizedTest
    @ValueSource(strings = {HEALTH, PROMETHEUS, "/actuator/env"})
    void apiPort_servesNoManagementEndpoint(String path) throws Exception {
        HttpResponse<String> response = get(applicationPort, path);

        assertThat(response.statusCode()).isIn(401, 403, 404);
        assertThat(response.body()).doesNotContain("jvm_memory_used_bytes", "\"UP\"");
    }

    /**
     * CSRF protection stays on in the management chain (SonarCloud rule java:S4502). A scrape is a GET, which it lets
     * through without opening a session; nothing on the port accepts a write. With CSRF switched off the write is
     * refused as well (tried), so its status says nothing about CSRF; the chain shows that the filter is there.
     */
    @Test
    void managementPort_opensNoSessionAndAcceptsNoWrite() throws Exception {
        HttpResponse<String> scrape = get(managementPort, PROMETHEUS);
        HttpResponse<String> write = http.send(HttpRequest.newBuilder(uri(managementPort, PROMETHEUS))
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());

        assertThat(scrape.statusCode()).isEqualTo(OK);
        assertThat(scrape.headers().firstValue("Set-Cookie")).isEmpty();
        assertThat(write.statusCode()).isIn(401, 403);
        assertThat(managementSecurity.getFilters()).hasAtLeastOneElementOfType(CsrfFilter.class);
    }

    private HttpResponse<String> get(int port, String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(uri(port, path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private static URI uri(int port, String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
