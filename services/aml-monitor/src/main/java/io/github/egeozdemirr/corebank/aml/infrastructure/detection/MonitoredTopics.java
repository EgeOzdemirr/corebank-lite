package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.List;
import java.util.Optional;

/**
 * The topics detection reads, and nothing else: Kafka grants aml-monitor read access to these topics alone
 * (infra/kafka/acls.sh, ADR-0028). A rule that needs another topic adds it here and to the ACL in the same change.
 */
final class MonitoredTopics {

    static final List<EventCatalog> EVENTS = List.of(EventCatalog.ACCOUNT_OPENED_V1, EventCatalog.TRANSFER_POSTED_V1);

    private MonitoredTopics() {
    }

    static List<String> names() {
        return EVENTS.stream().map(EventCatalog::topic).toList();
    }

    static Optional<EventCatalog> definitionOf(String topic) {
        return EVENTS.stream().filter(event -> event.topic().equals(topic)).findFirst();
    }
}
