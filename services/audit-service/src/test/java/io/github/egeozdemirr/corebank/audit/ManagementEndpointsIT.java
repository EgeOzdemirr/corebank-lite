package io.github.egeozdemirr.corebank.audit;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.PostgresContainerConfiguration;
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
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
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
        assertThat(metrics.body()).contains("jvm_memory_used_bytes", "application=\"audit-service\"");
    }

    /** Registered at zero on startup, so Prometheus sees the first dead letter as an increase (ADR-0018). */
    @Test
    void prometheus_exportsTheDeadLetterCounterFromStartup() throws Exception {
        assertThat(get(managementPort, PROMETHEUS).body())
                .containsPattern("(?m)^corebank_consumer_dead_lettered_total\\{[^}]*} 0\\.0$");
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
