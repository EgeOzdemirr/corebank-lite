package io.github.egeozdemirr.corebank.generator.infrastructure.contract;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.Objects;

/**
 * One event as P1's relay publishes it: its topic and type from the catalog, the partition key, and the JSON value.
 */
public record ContractMessage(EventCatalog definition, String key, String eventId, String json) {

    public ContractMessage {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(json, "json");
    }

    public String topic() {
        return definition.topic();
    }
}
