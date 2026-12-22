package io.github.egeozdemirr.corebank.aml.infrastructure.alertstore;

import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.alertRaised;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.payload;
import static io.github.egeozdemirr.corebank.aml.support.TestAlerts.with;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.sanctionsScreening;
import static io.github.egeozdemirr.corebank.aml.support.TestRules.structuring;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.alert.InvalidAlertException;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.Similarity;
import io.github.egeozdemirr.corebank.aml.support.TestAlerts;
import io.github.egeozdemirr.corebank.aml.support.TestMessages;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

class AlertReaderTest {

    private static final RuleDefinition RULE = structuring(1, "1");
    private static final String SECRET_LOOKING_VALUE = "TR990999990000000000001111";

    private final AlertReader reader = new AlertReader(JsonMapper.builder().build());

    @Test
    void readsTheAlertWithItsRuleVersionFactsAndOrderedIdentifiers() {
        UUID eventId = UUID.randomUUID();
        UUID alertId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        Map<String, Object> payload = payload(RULE, alertId, accountId);

        RaisedAlert raised = reader.read(alertRaised(eventId, payload));

        assertThat(raised.eventId()).isEqualTo(new EventId(eventId));
        assertThat(raised.alert().alertId().value()).isEqualTo(alertId);
        assertThat(raised.alert().rule()).isEqualTo(RULE.reference());
        assertThat(raised.alert().parameterDigest()).isEqualTo(RULE.digest());
        assertThat(raised.alert().accountId().value()).isEqualTo(accountId);
        assertThat(raised.alert().triggeringEvents()).map(event -> event.value().toString())
                .containsExactlyElementsOf(stringList(payload.get("triggeringEventIds")));
        assertThat(raised.alert().transfers()).map(transfer -> transfer.value().toString())
                .containsExactlyElementsOf(stringList(payload.get("transferIds")));
        assertThat(raised.alert().totalAmount()).hasToString("98000.00 TRY");
        assertThat(raised.alert().score()).isEqualTo(RULE.weight());
        assertThat(raised.alert().detectedAt()).isEqualTo(TestAlerts.DETECTED_AT);
    }

    @Test
    void anR05Alert_isReadWithTheEntryItMatched_andANullMatchIsNone() {
        UUID versionId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        assertThat(readMatch(accountId, match(versionId, accountId + "/OFAC_SDN/SDN-1001", "SDN-1001"))
                .sanctionsMatch()).contains(new SanctionsMatch(SanctionsSource.OFAC_SDN,
                        new SanctionsListVersionId(versionId), new ListEntryId("SDN-1001"),
                        new Similarity(new BigDecimal("0.9312"))));
        assertThat(readMatch(accountId, null).sanctionsMatch()).isEmpty();
    }

    @Test
    void aMalformedMatch_orAnotherPartysGroupingKey_isInvalid() {
        UUID accountId = UUID.randomUUID();
        Map<String, String> malformed = match(UUID.randomUUID(), accountId + "/OFAC_SDN/ bad id", " bad id");
        Map<String, String> anotherParty = match(UUID.randomUUID(), UUID.randomUUID() + "/OFAC_SDN/SDN-1", "SDN-1");

        assertThatThrownBy(() -> readMatch(accountId, malformed))
                .isInstanceOf(InvalidAlertException.class).hasMessageContaining("listEntryId");
        assertThatThrownBy(() -> readMatch(accountId, anotherParty))
                .isInstanceOf(InvalidAlertException.class).hasMessageContaining("groupingKey");
    }

    private RaisedAlert readMatch(UUID accountId, Map<String, String> match) {
        return reader.read(alertRaised(UUID.randomUUID(), with(payload(sanctionsScreening(1), UUID.randomUUID(),
                accountId), "sanctionsMatch", match)));
    }

    private static Map<String, String> match(UUID versionId, String groupingKey, String entryId) {
        return Map.of("groupingKey", groupingKey, "listSource", "OFAC_SDN", "listVersionId", versionId.toString(),
                "listEntryId", entryId, "similarity", "0.9312");
    }

    @Test
    void anotherEventTypeIsInvalid() {
        String accountOpened = TestMessages.accountOpened(UUID.randomUUID(), UUID.randomUUID(),
                TestMessages.OCCURRED_AT);

        assertThatThrownBy(() -> reader.read(accountOpened)).isInstanceOf(InvalidAlertException.class);
    }

    @Test
    void theListenerReadsTheCatalogsAlertTopic() {
        assertThat(AlertListener.TOPIC).isEqualTo(EventCatalog.AML_ALERT_RAISED_V1.topic());
    }

    @ParameterizedTest
    @MethodSource("malformedPayloads")
    void aMalformedAlertIsInvalidAndItsMessageNamesNoValue(String field, Object value) {
        String message = alertRaised(UUID.randomUUID(), with(payload(RULE, UUID.randomUUID(), UUID.randomUUID()),
                field, value));

        assertThatThrownBy(() -> reader.read(message))
                .isInstanceOf(InvalidAlertException.class)
                .hasMessageNotContaining(SECRET_LOOKING_VALUE);
    }

    @ParameterizedTest
    @MethodSource("malformedMessages")
    void aMessageThatIsNoAlertIsInvalid(String message) {
        assertThatThrownBy(() -> reader.read(message)).isInstanceOf(InvalidAlertException.class);
    }

    static Stream<Arguments> malformedPayloads() {
        String repeated = UUID.randomUUID().toString();
        return Stream.of(
                Arguments.of("ruleId", SECRET_LOOKING_VALUE),
                Arguments.of("ruleVersion", 0),
                Arguments.of("parameterDigest", SECRET_LOOKING_VALUE),
                Arguments.of("accountId", SECRET_LOOKING_VALUE),
                Arguments.of("triggeringEventIds", List.of()),
                Arguments.of("triggeringEventIds", List.of(repeated, repeated)),
                Arguments.of("transferIds", List.of(SECRET_LOOKING_VALUE)),
                Arguments.of("windowFrom", "2026-12-18T00:00:00Z"),
                Arguments.of("transferCount", -1),
                Arguments.of("totalAmount", Map.of("amount", "-1.00", "currency", "TRY")),
                Arguments.of("thresholdAmount", Map.of("amount", "1.00", "currency", "EUR")),
                Arguments.of("score", "0.00"),
                Arguments.of("score", SECRET_LOOKING_VALUE));
    }

    static Stream<String> malformedMessages() {
        return Stream.of("", "not json", "[]", "{\"eventType\":\"AmlAlertRaised\",\"schemaVersion\":1}");
    }

    private static List<String> stringList(Object value) {
        return ((List<?>) value).stream().map(String::valueOf).toList();
    }
}
