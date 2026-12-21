package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Synthetic messages of the monitored topics, as the relays publish them, with the synthetic bank code 99999. The
 * names and IBANs are personal data in a real event and must never appear in a log line; {@link #PERSONAL_DATA} lists
 * them.
 */
public final class TestMessages {

    public static final String HOLDER_NAME = "Sentetik Hesap Sahibi Yılmaz";
    public static final String SOURCE_IBAN = "TR990999990000000000001111";
    public static final String TARGET_IBAN = "TR990999990000000000002222";
    public static final String BENEFICIARY_NAME = "Sentetik Alıcı Demir";
    public static final List<String> PERSONAL_DATA = List.of(HOLDER_NAME, SOURCE_IBAN, TARGET_IBAN, BENEFICIARY_NAME);
    public static final Instant OCCURRED_AT = Instant.parse("2026-12-17T09:15:30.123456Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<Map<String, Object>> MESSAGE_TYPE = new TypeReference<>() {
    };

    private TestMessages() {
    }

    public static String transferPosted(UUID eventId, UUID sourceAccountId, Instant occurredAt) {
        return envelope(EventCatalog.TRANSFER_POSTED_V1, eventId, occurredAt, Map.of(
                "transferId", UUID.randomUUID().toString(),
                "sourceAccountId", sourceAccountId.toString(),
                "sourceIban", SOURCE_IBAN,
                "targetAccountId", UUID.randomUUID().toString(),
                "targetIban", TARGET_IBAN,
                "beneficiaryName", BENEFICIARY_NAME,
                "amount", Map.of("amount", "1500.50", "currency", "TRY"),
                "channel", "INTERNET",
                "postingId", UUID.randomUUID().toString(),
                "postedAt", occurredAt.toString()));
    }

    /** A posted transfer between two accounts, of an amount in lira. */
    public static String transfer(UUID eventId, UUID transferId, UUID sourceAccountId, UUID targetAccountId,
                                  String amount, Instant occurredAt) {
        return envelope(EventCatalog.TRANSFER_POSTED_V1, eventId, occurredAt, Map.of(
                "transferId", transferId.toString(),
                "sourceAccountId", sourceAccountId.toString(),
                "sourceIban", SOURCE_IBAN,
                "targetAccountId", targetAccountId.toString(),
                "targetIban", TARGET_IBAN,
                "beneficiaryName", BENEFICIARY_NAME,
                "amount", Map.of("amount", amount, "currency", "TRY"),
                "channel", "INTERNET",
                "postingId", UUID.randomUUID().toString(),
                "postedAt", occurredAt.toString()));
    }

    public static String accountOpened(UUID eventId, UUID accountId, Instant occurredAt) {
        return accountOpened(eventId, accountId, UUID.randomUUID(), occurredAt);
    }

    public static String accountOpened(UUID eventId, UUID accountId, UUID customerId, Instant occurredAt) {
        return envelope(EventCatalog.ACCOUNT_OPENED_V1, eventId, occurredAt, Map.of(
                "accountId", accountId.toString(),
                "iban", SOURCE_IBAN,
                "customerId", customerId.toString(),
                "holderName", HOLDER_NAME,
                "currency", "TRY",
                "openedAt", occurredAt.toString()));
    }

    /** A message of the given type with one envelope field replaced, or removed when the value is null. */
    public static String withEnvelopeField(String message, String field, Object value) {
        Map<String, Object> event = new LinkedHashMap<>(JSON.readValue(message, MESSAGE_TYPE));
        if (value == null) {
            event.remove(field);
        } else {
            event.put(field, value);
        }
        return JSON.writeValueAsString(event);
    }

    /** A message with one payload field replaced, or removed when the value is null. */
    @SuppressWarnings("unchecked")
    public static String withPayloadField(String message, String field, Object value) {
        Map<String, Object> event = new LinkedHashMap<>(JSON.readValue(message, MESSAGE_TYPE));
        Map<String, Object> payload = new LinkedHashMap<>((Map<String, Object>) event.get("payload"));
        if (value == null) {
            payload.remove(field);
        } else {
            payload.put(field, value);
        }
        event.put("payload", payload);
        return JSON.writeValueAsString(event);
    }

    private static String envelope(EventCatalog definition, UUID eventId, Instant occurredAt,
                                   Map<String, Object> payload) {
        return JSON.writeValueAsString(Map.of(
                "eventId", eventId.toString(),
                "eventType", definition.eventType(),
                "schemaVersion", definition.schemaVersion(),
                "occurredAt", occurredAt.toString(),
                "correlationId", "corr-aml-test",
                "actorUserId", "maker-1",
                "payload", payload));
    }
}
