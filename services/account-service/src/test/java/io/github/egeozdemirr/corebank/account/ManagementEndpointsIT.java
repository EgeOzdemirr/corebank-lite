package io.github.egeozdemirr.corebank.account;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.account.support.SyntheticData;
import io.github.egeozdemirr.corebank.account.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.account.support.TestTokens;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * The management port (ADR-0018): health and Prometheus metrics without a token, nothing else of the actuator, and no
 * management endpoint on the API port. The metrics carry no personal data of the requests they count.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({PostgresContainerConfiguration.class, TestTokenConfiguration.class})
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
        assertThat(metrics.body()).contains("jvm_memory_used_bytes", "application=\"account-service\"",
                "corebank_outbox_oldest_unpublished_age_seconds{");
    }

    /**
     * The certificates of every SSL bundle, key store and trust store, with the time left until they expire, for
     * CorebankCertificateExpiring (ADR-0018). Positive: the test certificates are valid.
     */
    @Test
    void prometheus_exportsTheExpiryOfEverySslBundle() throws Exception {
        assertThat(get(managementPort, PROMETHEUS).body())
                .containsPattern(certificateExpiry("grpc-server", "keystore"));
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
    @ValueSource(strings = {"outbox-relay", "outbox-cleanup"})
    void prometheus_exportsTheJobSeriesFromStartup(String job) throws Exception {
        String metrics = get(managementPort, PROMETHEUS).body();

        assertThat(metrics).containsPattern(jobSeries("corebank_jobs_run_seconds_count", job, "outcome=\"failure\""))
                .containsPattern(jobSeries("corebank_jobs_run_seconds_count", job, "outcome=\"success\""))
                .containsPattern(jobSeries("corebank_jobs_last_success_seconds", job, ""))
                .containsPattern(jobSeries("corebank_jobs_last_failure_seconds", job, ""))
                .containsPattern(jobSeries("corebank_jobs_monitored_since_seconds", job, ""))
                .containsPattern(jobSeries("corebank_jobs_stale_after_seconds", job, ""));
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

    /** Requests are counted by their route template, so ids, names, TCKNs and IBANs never become label values. */
    @Test
    void metricsOfAnOpenedAccount_carryNoPersonalData() throws Exception {
        String holderName = SyntheticData.fullName();
        String tckn = SyntheticData.tckn();
        HttpResponse<String> opened = http.send(HttpRequest.newBuilder(uri(applicationPort, "/api/v1/accounts"))
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.accountAdministrator()))
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .POST(HttpRequest.BodyPublishers.ofString("""
                        {"customerId": "%s", "holderName": "%s", "holderTckn": "%s", "currency": "TRY"}
                        """.formatted(UUID.randomUUID(), holderName, tckn)))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(opened.statusCode()).as(opened.body()).isEqualTo(201);
        String accountId = jsonMapper.readTree(opened.body()).get("accountId").asString();
        String iban = jsonMapper.readTree(opened.body()).get("iban").asString();
        assertThat(get(applicationPort, "/api/v1/accounts/" + accountId + "?reason=INVESTIGATION",
                TestTokens.accountAdministrator())
                .statusCode()).isEqualTo(OK);

        String metrics = get(managementPort, PROMETHEUS).body();

        assertThat(metrics).contains("uri=\"/api/v1/accounts\"", "uri=\"/api/v1/accounts/{accountId}\"")
                .doesNotContain(holderName, tckn, iban, accountId);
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

    private HttpResponse<String> get(int port, String path, String token) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(uri(port, path))
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private static URI uri(int port, String path) {
        return URI.create("http://localhost:" + port + path);
    }
}
