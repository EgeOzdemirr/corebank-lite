package io.github.egeozdemirr.corebank.itgc.infrastructure.evidence;

import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventPosition;
import io.github.egeozdemirr.corebank.itgc.domain.evidence.EventSource;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** The reader of each topic the controls test. infra/kafka/acls.sh gives this service the same topics (ADR-0033). */
@Component("evidenceReaders")
class EvidenceReaders {

    private final Map<String, EvidenceReader> byTopic;
    private final JsonMapper mapper;

    EvidenceReaders(List<EvidenceReader> readers, JsonMapper mapper) {
        this.byTopic = readers.stream()
                .collect(Collectors.toUnmodifiableMap(reader -> reader.definition().topic(), Function.identity()));
        this.mapper = mapper;
    }

    public String[] topics() {
        return byTopic.keySet().toArray(String[]::new);
    }

    List<String> topicsOf(EventSource source) {
        return byTopic.values().stream().filter(reader -> reader.source() == source)
                .map(reader -> reader.definition().topic()).toList();
    }

    void store(ConsumerRecord<?, ?> message) {
        EvidenceReader reader = byTopic.get(message.topic());
        String text = message.value() instanceof String value ? value : null;
        reader.store(positionOf(message), ContractEvent.read(mapper, text, reader.definition()));
    }

    EventPosition positionOf(ConsumerRecord<?, ?> message) {
        return new EventPosition(byTopic.get(message.topic()).source(), message.topic(), message.partition(),
                message.offset(), Instant.ofEpochMilli(message.timestamp()));
    }
}
