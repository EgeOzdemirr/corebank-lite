package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountActivity;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountHistory;
import io.github.egeozdemirr.corebank.aml.domain.detection.AccountOpening;
import io.github.egeozdemirr.corebank.aml.domain.detection.Direction;
import io.github.egeozdemirr.corebank.aml.domain.detection.Movement;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.apache.kafka.common.serialization.Serde;
import org.apache.kafka.common.serialization.Serdes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JSON form of what detection keeps in Kafka (ADR-0028): account activities on the repartition topic and account
 * histories in their state store and its changelog. Ids, amounts, directions and times only; no name or IBAN exists
 * in these types. Written by this service for itself, so a field that cannot be read is a bug: it fails the stream
 * thread, which is retried, rather than being skipped.
 */
final class StateJson {

    private static final String TYPE = "type";
    private static final String OPENING = "opening";
    private static final String MOVEMENT = "movement";
    private static final String EVENT_ID = "eventId";
    private static final String ACCOUNT = "account";
    private static final String AT = "at";
    private static final String TRANSFER_ID = "transferId";
    private static final String DIRECTION = "direction";
    private static final String AMOUNT = "amount";
    private static final String CURRENCY = "currency";
    private static final String MOVEMENTS = "movements";
    private static final String COUNTERPARTY = "counterparty";
    private static final String LATEST_MOVEMENT_AT = "latestMovementAt";
    private static final String ALERTED_UNTIL = "alertedUntil";

    private final JsonMapper jsonMapper;

    StateJson(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    Serde<AccountActivity> activitySerde() {
        return Serdes.serdeFrom((topic, activity) -> jsonMapper.writeValueAsBytes(write(activity)),
                (topic, bytes) -> activity(jsonMapper.readTree(bytes)));
    }

    Serde<AccountHistory> historySerde() {
        return Serdes.serdeFrom((topic, history) -> jsonMapper.writeValueAsBytes(write(history)),
                (topic, bytes) -> history(jsonMapper.readTree(bytes)));
    }

    private ObjectNode write(AccountActivity activity) {
        ObjectNode node = jsonMapper.createObjectNode()
                .put(EVENT_ID, activity.eventId().toString())
                .put(ACCOUNT, activity.account().toString())
                .put(AT, activity.at().toString());
        return switch (activity) {
            case AccountOpening opening -> node.put(TYPE, OPENING);
            case Movement movement -> node.put(TYPE, MOVEMENT)
                    .put(TRANSFER_ID, movement.transferId().toString())
                    .put(DIRECTION, movement.direction().name())
                    .put(AMOUNT, movement.amount().amount().toPlainString())
                    .put(CURRENCY, movement.amount().currency().getCurrencyCode())
                    .put(COUNTERPARTY, Objects.toString(movement.counterparty(), null));
        };
    }

    private static AccountActivity activity(JsonNode node) {
        EventId eventId = new EventId(uuid(node, EVENT_ID));
        AccountId account = new AccountId(uuid(node, ACCOUNT));
        Instant at = Instant.parse(text(node, AT));
        if (OPENING.equals(text(node, TYPE))) {
            return new AccountOpening(eventId, account, at);
        }
        return new Movement(eventId, new TransferId(uuid(node, TRANSFER_ID)), account,
                Direction.valueOf(text(node, DIRECTION)),
                new Money(new BigDecimal(text(node, AMOUNT)), Currency.getInstance(text(node, CURRENCY))), at,
                counterparty(node));
    }

    private ObjectNode write(AccountHistory history) {
        ObjectNode node = jsonMapper.createObjectNode().put(ACCOUNT, history.account().toString());
        history.opening().ifPresent(opening -> node.set(OPENING, write(opening)));
        ArrayNode movements = node.putArray(MOVEMENTS);
        history.movements().forEach(movement -> movements.add(write(movement)));
        history.latestMovementAt().ifPresent(latest -> node.put(LATEST_MOVEMENT_AT, latest.toString()));
        ObjectNode alerted = node.putObject(ALERTED_UNTIL);
        history.alertedUntil().entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.comparing(RuleId::toString)))
                .forEach(entry -> alerted.put(entry.getKey().toString(), entry.getValue().toString()));
        return node;
    }

    private static AccountHistory history(JsonNode node) {
        Optional<AccountOpening> opening = Optional.ofNullable(node.get(OPENING))
                .map(StateJson::activity).map(AccountOpening.class::cast);
        List<Movement> movements = StreamSupport.stream(node.get(MOVEMENTS).spliterator(), false)
                .map(StateJson::activity).map(Movement.class::cast).toList();
        Optional<Instant> latestMovementAt = Optional.ofNullable(node.get(LATEST_MOVEMENT_AT))
                .map(latest -> Instant.parse(latest.stringValue()));
        Map<RuleId, Instant> alertedUntil = node.get(ALERTED_UNTIL).properties().stream()
                .collect(Collectors.toMap(entry -> new RuleId(entry.getKey()),
                        entry -> Instant.parse(entry.getValue().stringValue())));
        return AccountHistory.restored(new AccountId(uuid(node, ACCOUNT)), opening, movements, latestMovementAt,
                alertedUntil);
    }

    /** State written before counterparties were kept has none (R06); such a movement is with no account. */
    private static AccountId counterparty(JsonNode node) {
        JsonNode counterparty = node.get(COUNTERPARTY);
        return counterparty == null || counterparty.isNull() ? null : new AccountId(uuid(node, COUNTERPARTY));
    }

    private static UUID uuid(JsonNode node, String field) {
        return UUID.fromString(text(node, field));
    }

    private static String text(JsonNode node, String field) {
        return node.get(field).stringValue();
    }
}
