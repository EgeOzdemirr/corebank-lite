package io.github.egeozdemirr.corebank.aml;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.aml.support.PostgresContainerConfiguration;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

/**
 * The service has no HTTP API yet; its web server carries only health and Prometheus metrics (ADR-0018). Nothing else
 * of the actuator, and no other path, answers.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
class ManagementEndpointsIT {

    private static final int OK = 200;
    private static final int NOT_FOUND = 404;
    private static final String HEALTH = "/actuator/health";
    private static final String PROMETHEUS = "/actuator/prometheus";

    private final HttpClient http = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    private int managementPort;

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    void health_showsOnlyTheStatus() throws Exception {
        HttpResponse<String> health = get(HEALTH);

        assertThat(health.statusCode()).isEqualTo(OK);
        assertThat(jsonMapper.readTree(health.body()).get("status").asString()).isEqualTo("UP");
        assertThat(health.body()).doesNotContain("components", "details", "kafka");
        assertThat(get(HEALTH + "/liveness").statusCode()).isEqualTo(OK);
        assertThat(get(HEALTH + "/readiness").statusCode()).isEqualTo(OK);
    }

    @Test
    void prometheus_namesTheService() throws Exception {
        HttpResponse<String> metrics = get(PROMETHEUS);

        assertThat(metrics.statusCode()).isEqualTo(OK);
        assertThat(metrics.body()).contains("jvm_memory_used_bytes", "application=\"aml-monitor\"");
    }

    /** Registered at zero on startup, so Prometheus sees the first dead letter as an increase (ADR-0018). */
    @Test
    void prometheus_exportsTheDeadLetterCounterFromStartup() throws Exception {
        assertThat(get(PROMETHEUS).body())
                .containsPattern("(?m)^corebank_consumer_dead_lettered_total\\{[^}]*} 0\\.0$");
    }

    /** The alarm CorebankConsumerNotConsuming reads this series; it exists before the application runs. */
    @Test
    void prometheus_exportsWhetherDetectionConsumes() throws Exception {
        assertThat(get(PROMETHEUS).body()).containsPattern(
                "(?m)^corebank_consumer_consuming\\{[^}]*consumer=\"corebank.aml-monitor.detection\"[^}]*} [01]\\.0$");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/env", "/actuator/beans", "/actuator/heapdump", "/actuator/threaddump",
        "/actuator/metrics", "/actuator/loggers", "/alerts", "/"})
    void nothingElse_answers(String path) throws Exception {
        HttpResponse<String> response = get(path);

        assertThat(response.statusCode()).isEqualTo(NOT_FOUND);
        // The error body names the path, so look for the endpoints' own JSON keys, not their names.
        assertThat(response.body()).doesNotContain("\"propertySources\"", "\"contexts\"", "\"threads\"");
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + managementPort + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
