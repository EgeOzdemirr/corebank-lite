package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/** {@code AmlAlertRaised} messages as detection publishes them (EventCatalog.AML_ALERT_RAISED_V1). */
public final class TestAlerts {

    public static final Instant DETECTED_AT = Instant.parse("2026-12-17T09:15:30.123456Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int WINDOW_SECONDS = 86_400;

    private TestAlerts() {
    }

    /** The payload of an alert of the given rule version, with two triggering transfers. */
    public static Map<String, Object> payload(RuleDefinition rule, UUID alertId, UUID accountId) {
        UUID firstTransfer = UUID.randomUUID();
        UUID secondTransfer = UUID.randomUUID();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("alertId", alertId.toString());
        payload.put("ruleId", rule.ruleId().value());
        payload.put("ruleVersion", rule.version().number());
        payload.put("parameterDigest", rule.digest().hex());
        payload.put("accountId", accountId.toString());
        payload.put("triggeringEventIds", List.of(UUID.randomUUID().toString(), UUID.randomUUID().toString()));
        payload.put("transferIds", List.of(firstTransfer.toString(), secondTransfer.toString()));
        payload.put("windowFrom", DETECTED_AT.minusSeconds(WINDOW_SECONDS).toString());
        payload.put("windowUntil", DETECTED_AT.toString());
        payload.put("transferCount", 2);
        payload.put("totalAmount", Map.of("amount", "98000.00", "currency", "TRY"));
        payload.put("thresholdAmount", Map.of("amount", "50000.00", "currency", "TRY"));
        payload.put("score", rule.weight().value().toPlainString());
        return payload;
    }

    /** The payload of an R05 alert on the account and the first shipped listed entry. */
    public static Map<String, Object> sanctionsPayload(RuleDefinition rule, UUID alertId, UUID accountId) {
        WhitelistSubject listed = TestWhitelist.subject(new AccountId(accountId),
                ListEntryDigest.of(TestWhitelist.listedEntry()));
        return with(payload(rule, alertId, accountId), "sanctionsMatch", Map.of(
                "groupingKey", listed.match().toString(),
                "listSource", listed.match().source().name(),
                "listVersionId", listed.listVersion().toString(),
                "listEntryId", listed.match().entry().value(),
                "similarity", "0.9312"));
    }

    public static String alertRaised(UUID eventId, Map<String, Object> payload) {
        return alertRaised(eventId, payload, DETECTED_AT);
    }

    public static String alertRaised(UUID eventId, Map<String, Object> payload, Instant detectedAt) {
        EventCatalog definition = EventCatalog.AML_ALERT_RAISED_V1;
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventId", eventId.toString());
        event.put("eventType", definition.eventType());
        event.put("schemaVersion", definition.schemaVersion());
        event.put("occurredAt", detectedAt.toString());
        event.put("correlationId", "correlation-" + eventId);
        event.put("actorUserId", "system:aml-detection");
        event.put("payload", payload);
        return JSON.writeValueAsString(event);
    }

    /** The payload with one field replaced. */
    public static Map<String, Object> with(Map<String, Object> payload, String field, Object value) {
        Map<String, Object> changed = new LinkedHashMap<>(payload);
        changed.put(field, value);
        return changed;
    }
}
