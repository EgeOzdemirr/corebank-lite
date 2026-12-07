package io.github.egeozdemirr.corebank.notification.api.messaging;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * The topics that end a transfer or move its money back, the only ones a holder is notified of. A reversal's request,
 * approval and rejection are internal decisions; the holders hear only of a completed reversal (ADR-0016).
 */
@Component(NotifiedTopics.BEAN_NAME)
public class NotifiedTopics {

    static final String BEAN_NAME = "notifiedTopics";

    private static final List<EventCatalog> NOTIFIED = List.of(EventCatalog.TRANSFER_POSTED_V1,
            EventCatalog.TRANSFER_FAILED_V1, EventCatalog.TRANSFER_REVERSED_V1);

    public String[] names() {
        return NOTIFIED.stream().map(EventCatalog::topic).toArray(String[]::new);
    }

    static Optional<EventCatalog> definitionOf(String topic) {
        return NOTIFIED.stream().filter(definition -> definition.topic().equals(topic)).findFirst();
    }
}
