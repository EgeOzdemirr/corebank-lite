package io.github.egeozdemirr.corebank.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.gateway.support.FakeServices;
import io.github.egeozdemirr.corebank.gateway.support.FakeServicesConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.RedisContainerConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.gateway.support.TestTokens;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Every request answered 401 or 403 reaches Kafka for the audit trail (ADR-0036), whoever refused it: one event each if
 * a valid token names the user, a count if not. Each test looks for its own user or path template.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
@Import({TestTokenConfiguration.class, RedisContainerConfiguration.class, KafkaContainerConfiguration.class,
        FakeServicesConfiguration.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RefusedRequestsIT {

    private static final Duration RECORDED = Duration.ofSeconds(20);
    private static final String SUMMARY_ACTOR = "system:refusal-summary";

    @Autowired
    private WebTestClient client;

    @Autowired
    private KafkaContainer kafka;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final List<String> messages = new ArrayList<>();
    private KafkaConsumer<String, String> consumer;

    @BeforeAll
    void listen() {
        consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "refused-requests-it",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer());
        consumer.subscribe(List.of(EventCatalog.ACCESS_REFUSED_V1.topic()));
    }

    @AfterAll
    void stopListening() {
        consumer.close();
    }

    @Test
    void aServicesRefusal_isRecordedWithTheUser() {
        String user = newUser();

        send(HttpMethod.POST, "/api/v1/transfers/7/approve", TestTokens.validFor(user), 403, "corr-" + user);

        JsonNode event = onlyEventOf(user);
        assertThat(event.get("eventType").asString()).isEqualTo("AccessRefused");
        assertThat(event.get("correlationId").asString()).isEqualTo("corr-" + user);
        JsonNode payload = event.get("payload");
        assertThat(payload.get("kind").asString()).isEqualTo("REQUEST");
        assertThat(payload.get("method").asString()).isEqualTo("POST");
        assertThat(payload.get("pathTemplate").asString()).isEqualTo("/api/v1/transfers/**");
        assertThat(payload.get("status").asInt()).isEqualTo(403);
    }

    /** The gateway refuses this one itself; the path a caller made up is not kept. */
    @Test
    void aPathTheGatewayDoesNotRoute_isRecordedWithTheUserButNotThePath() {
        String user = newUser();
        String token = TestTokens.validFor(user);

        client.get().uri("/api/v1/customers/ayse-sentetik?iban=TR00").header(HttpHeaders.AUTHORIZATION,
                TestTokens.bearer(token)).exchange().expectStatus().isForbidden();

        assertThat(onlyEventOf(user).at("/payload/pathTemplate").asString()).isEqualTo("UNROUTED");
        assertThat(messages).noneMatch(message -> message.contains("sentetik") || message.contains("TR00")
                || message.contains(token));
    }

    /** A service can refuse a token the gateway accepts, for instance one without the service's audience. */
    @Test
    void aServicesOwn401_isRecordedWithTheUser() {
        String user = newUser();

        send(HttpMethod.GET, "/api/v1/aml/cases", TestTokens.validFor(user), 401, "corr-" + user);

        assertThat(onlyEventOf(user).at("/payload/status").asInt()).isEqualTo(401);
    }

    @Test
    void requestsWithoutAToken_areCountedAndNameNobody() {
        int requests = 25;

        IntStream.range(0, requests).forEach(request -> client.get().uri("/api/v1/itgc/runs/" + UUID.randomUUID())
                .exchange().expectStatus().isUnauthorized());

        await().atMost(RECORDED).untilAsserted(() ->
                assertThat(countedOn("/api/v1/itgc/**")).isEqualTo(requests));
        assertThat(events()).filteredOn(event -> "SUMMARY".equals(event.at("/payload/kind").asString()))
                .allSatisfy(event -> {
                    assertThat(event.get("actorUserId").asString()).isEqualTo(SUMMARY_ACTOR);
                    assertThat(event.at("/payload/method").isNull()).isTrue();
                });
    }

    /** Anybody can write a token that names somebody else; it must not put that name on record. */
    @Test
    void aForgedToken_isCountedAndDoesNotNameItsVictim() {
        String victim = newUser();

        client.get().uri("/api/v1/open-banking/consents/1").header(HttpHeaders.AUTHORIZATION,
                        TestTokens.bearer(TestTokens.forUser(victim).signedByStranger().sign())).exchange()
                .expectStatus().isUnauthorized();

        await().atMost(RECORDED).untilAsserted(() ->
                assertThat(countedOn("/api/v1/open-banking/**")).isEqualTo(1));
        assertThat(messages).noneMatch(message -> message.contains(victim));
    }

    @Test
    void anAnsweredRequest_leavesNoRecord() {
        String served = newUser();
        String refused = newUser();

        send(HttpMethod.GET, "/audit/records", TestTokens.validFor(served), 200, "corr-" + served);
        send(HttpMethod.GET, "/audit/records", TestTokens.validFor(served), 404, "corr-" + served);
        send(HttpMethod.GET, "/audit/records", TestTokens.validFor(refused), 403, "corr-" + refused);

        onlyEventOf(refused);
        assertThat(messages).noneMatch(message -> message.contains(served));
    }

    private void send(HttpMethod method, String path, String token, int serviceAnswers, String correlationId) {
        client.method(method).uri(path)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(token))
                .header(FakeServices.ANSWER_WITH, Integer.toString(serviceAnswers))
                .header("X-Correlation-Id", correlationId)
                .exchange().expectStatus().isEqualTo(serviceAnswers);
    }

    private JsonNode onlyEventOf(String user) {
        await().atMost(RECORDED).untilAsserted(() -> assertThat(eventsOf(user)).hasSize(1));
        return eventsOf(user).getFirst();
    }

    private List<JsonNode> eventsOf(String user) {
        return events().stream().filter(event -> user.equals(event.get("actorUserId").asString())).toList();
    }

    private int countedOn(String pathTemplate) {
        return events().stream().map(event -> event.get("payload"))
                .filter(payload -> "SUMMARY".equals(payload.get("kind").asString()))
                .filter(payload -> pathTemplate.equals(payload.get("pathTemplate").asString()))
                .mapToInt(payload -> payload.get("count").asInt()).sum();
    }

    /** Everything published so far; a consumer belongs to one thread, and these tests run on one. */
    private List<JsonNode> events() {
        consumer.poll(Duration.ofMillis(200)).forEach(message -> messages.add(message.value()));
        return messages.stream().map(jsonMapper::readTree).toList();
    }

    private static String newUser() {
        return UUID.randomUUID().toString();
    }
}
