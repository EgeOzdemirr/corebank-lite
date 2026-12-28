package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.PersonalData;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Every service's management port (ADR-0018) answers health and Prometheus metrics without a token, after a transfer
 * has passed through all of them, and none of the metrics carries the personal data that transfer sent. Every
 * application metric an alarm rule reads is among them. The gateway does not route the management endpoints.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class MetricsE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(60);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final int OK = 200;
    private static final int CREATED = 201;
    private static final String PROMETHEUS = "/actuator/prometheus";
    private static final String HEALTH = "/actuator/health";
    /** Any Turkish IBAN, whether or not this class sent it. */
    private static final Pattern IBAN = Pattern.compile("TR\\d{24}");
    /** Part of every synthetic name this class sends. */
    private static final String SYNTHETIC_NAME_PART = "Sentetik";
    private static final String ALARM_RULES = "infra/prometheus/rules";
    /** The application's own metrics; the JVM's and Spring's are there whatever the rules say. */
    private static final Pattern COREBANK_METRIC = Pattern.compile("\\b(?:corebank|aml)_[a-z_]+");
    /** Comments and the texts for people, which name tables, too. */
    private static final Pattern PROSE = Pattern.compile("\\s*(?:#|summary:|description:)");
    private static final List<String> SERVICES = List.of(CorebankEnvironment.ACCOUNT_SERVICE,
            CorebankEnvironment.TRANSFER_SERVICE, CorebankEnvironment.AUDIT_SERVICE,
            CorebankEnvironment.NOTIFICATION_SERVICE, CorebankEnvironment.OPEN_BANKING_SERVICE,
            CorebankEnvironment.AML_MONITOR, CorebankEnvironment.ITGC_CONTROLS, CorebankEnvironment.GATEWAY);

    private static final PersonalData PERSONAL_DATA = new PersonalData();

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();

    /** Personal data passes through every service: account, transfer, audit trail, notifications. */
    @Test
    @Order(1)
    void aTransferPassesThroughEveryService() {
        Response source = openAccount("Derya Sentetik Metrik", "800.00");
        Response target = openAccount("Emre Sentetik Metrik", null);

        Response transfer = client.createTransfer(source.text("accountId"), target.text("iban"),
                PERSONAL_DATA.remember("Emre Sentetik Metrik"), "250.00");

        assertThat(transfer.status()).isEqualTo(CREATED);
        assertThat(transfer.text("status")).isEqualTo("POSTED");
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(environment.databases()
                .notificationsOfTransfer(transfer.text("transferId"))).isNotEmpty());
    }

    @ParameterizedTest
    @Order(2)
    @ValueSource(strings = {CorebankEnvironment.ACCOUNT_SERVICE, CorebankEnvironment.TRANSFER_SERVICE,
        CorebankEnvironment.AUDIT_SERVICE, CorebankEnvironment.NOTIFICATION_SERVICE,
        CorebankEnvironment.OPEN_BANKING_SERVICE, CorebankEnvironment.AML_MONITOR, CorebankEnvironment.ITGC_CONTROLS,
        CorebankEnvironment.GATEWAY})
    void managementPort_servesMetricsWithoutPersonalData(String service) {
        HttpResponse<String> metrics = get(environment.managementUrl(service) + PROMETHEUS);

        assertThat(metrics.statusCode()).as(service).isEqualTo(OK);
        assertThat(metrics.body()).as(service)
                .contains("application=\"" + service + "\"", "jvm_memory_used_bytes")
                .doesNotContain(SYNTHETIC_NAME_PART)
                .doesNotContainPattern(IBAN);
        PERSONAL_DATA.values().forEach(value -> assertThat(metrics.body()).as(service).doesNotContain(value));
    }

    @ParameterizedTest
    @Order(2)
    @ValueSource(strings = {CorebankEnvironment.ACCOUNT_SERVICE, CorebankEnvironment.TRANSFER_SERVICE,
        CorebankEnvironment.AUDIT_SERVICE, CorebankEnvironment.NOTIFICATION_SERVICE,
        CorebankEnvironment.OPEN_BANKING_SERVICE, CorebankEnvironment.AML_MONITOR, CorebankEnvironment.ITGC_CONTROLS,
        CorebankEnvironment.GATEWAY})
    void managementPort_reportsHealthWithoutDetails(String service) {
        HttpResponse<String> health = get(environment.managementUrl(service) + HEALTH);

        assertThat(health.statusCode()).as(service).isEqualTo(OK);
        assertThat(health.body()).as(service).contains("\"UP\"").doesNotContain("components", "details");
    }

    /**
     * An alarm on a metric no service exports never fires and never says so (ADR-0018): every corebank metric the
     * Prometheus rules read is exported by at least one service, some of them once their job has run after the start.
     */
    @Test
    @Order(2)
    void everyMetricTheAlarmRulesRead_isExportedByAService() {
        Set<String> read = metricsReadByAlarmRules();

        await().atMost(EVENTUAL).untilAsserted(() -> {
            String exported = metricsOfEveryService();
            assertThat(read).isNotEmpty().allSatisfy(metric -> assertThat(exported).as(metric)
                    .containsPattern(Pattern.compile("^" + metric + "[{ ]", Pattern.MULTILINE)));
        });
    }

    @Test
    @Order(2)
    void gateway_doesNotRouteTheManagementEndpoints() {
        HttpResponse<String> throughGateway = get(environment.baseUrl(CorebankEnvironment.GATEWAY) + PROMETHEUS);

        assertThat(throughGateway.statusCode()).isNotEqualTo(OK);
        assertThat(throughGateway.body()).doesNotContain("jvm_memory_used_bytes");
    }

    private Response openAccount(String holderName, String openingDeposit) {
        Response account = client.openAccount(PERSONAL_DATA.remember(holderName),
                PERSONAL_DATA.remember(SyntheticTckn.next()), openingDeposit);
        assertThat(account.status()).as(account.body().toString()).isEqualTo(CREATED);
        PERSONAL_DATA.remember(account.text("iban"));
        return account;
    }

    private String metricsOfEveryService() {
        return SERVICES.stream().map(service -> get(environment.managementUrl(service) + PROMETHEUS).body())
                .collect(Collectors.joining("\n"));
    }

    private Set<String> metricsReadByAlarmRules() {
        try (Stream<Path> rules = Files.list(environment.repositoryPath(ALARM_RULES))) {
            return rules.filter(file -> file.getFileName().toString().endsWith(".yml"))
                    .flatMap(MetricsE2EIT::metricNamesIn)
                    .collect(Collectors.toSet());
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the alarm rules", exception);
        }
    }

    private static Stream<String> metricNamesIn(Path rules) {
        try {
            return Files.readAllLines(rules).stream().filter(line -> !PROSE.matcher(line).lookingAt())
                    .flatMap(line -> COREBANK_METRIC.matcher(line).results().map(MatchResult::group));
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read " + rules, exception);
        }
    }

    private HttpResponse<String> get(String url) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(REQUEST_TIMEOUT).GET().build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException exception) {
            throw new IllegalStateException("Request to " + url + " failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while calling " + url, exception);
        }
    }
}
