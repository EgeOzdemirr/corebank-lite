package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.detection.Detector;
import io.github.egeozdemirr.corebank.aml.domain.detection.TransactionRules;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import io.github.egeozdemirr.corebank.aml.infrastructure.rule.RulesProperties;
import io.github.egeozdemirr.corebank.aml.support.YamlSettings;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;
import io.github.egeozdemirr.corebank.generator.domain.GenerationSettings;
import io.github.egeozdemirr.corebank.generator.domain.TrafficGenerator;
import io.github.egeozdemirr.corebank.generator.infrastructure.contract.ContractEvents;
import io.github.egeozdemirr.corebank.generator.infrastructure.contract.ContractMessage;
import io.github.egeozdemirr.corebank.generator.infrastructure.names.DatafakerHolderNames;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.test.TestRecord;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * One labelled run through detection, without a broker (ADR-0028): the synthetic generator's traffic, made with its
 * own settings (synthetic-traffic.yml) and the given seed, is published in the generator's order into the topology with
 * the rule versions in force (aml-rules.yml), and the alerts it raises are read back from the alerts topic.
 */
final class LabelledTraffic {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String DEAD_LETTERS = "banking.dlt.aml-monitor";
    private static final Duration DEDUPLICATION_WINDOW = Duration.ofDays(8);

    private LabelledTraffic() {
    }

    /** The rule versions in force, as the service binds them. */
    static RuleSet rulesInForce() {
        return YamlSettings.bind("aml-rules.yml", "corebank.aml.rules", RulesProperties.class).toRuleSet();
    }

    /** The generator's settings with another seed: the same patterns, near misses and noise, drawn anew. */
    static GenerationSettings settings(long seed) {
        GenerationSettings defaults = YamlSettings.bind("synthetic-traffic.yml", "corebank.generator.traffic",
                GenerationSettings.class);
        return new GenerationSettings(seed, defaults.start(), defaults.days(), defaults.maximumPublicationLag(),
                defaults.bank(), defaults.normal(), defaults.structuring(), defaults.passThrough(),
                defaults.dormantAccount(), defaults.newAccount());
    }

    static GeneratedTraffic generate(GenerationSettings settings) {
        return new TrafficGenerator().generate(settings, new DatafakerHolderNames().forSeed(settings.seed()));
    }

    /** Runs the traffic through detection and returns the alerts it raised, in the order they were raised. */
    static List<RaisedAlert> detect(GeneratedTraffic traffic, RuleSet rules, Path stateDirectory) {
        StreamsBuilder builder = new StreamsBuilder();
        DetectionTopology front = new DetectionTopology(new EventEnvelopeReader(JSON),
                new DetectionProperties(DEAD_LETTERS, DEDUPLICATION_WINDOW),
                DeadLetters.counter(new SimpleMeterRegistry()), DetectionStores.IN_MEMORY);
        new RuleTopology(new Detector(TransactionRules.inForce(rules)), new AlertMessages(JSON), new StateJson(JSON),
                DetectionStores.IN_MEMORY).raiseAlerts(builder, front.monitoredEvents(builder));
        Properties settings = new Properties();
        settings.put(StreamsConfig.APPLICATION_ID_CONFIG, "corebank.aml-monitor.detection-evaluation");
        settings.put(StreamsConfig.STATE_DIR_CONFIG, stateDirectory.toString());
        try (TopologyTestDriver driver = new TopologyTestDriver(builder.build(), settings)) {
            Map<String, TestInputTopic<String, String>> topics = new HashMap<>();
            ContractEvents contractEvents = new ContractEvents(JSON);
            traffic.events().forEach(event -> {
                ContractMessage message = contractEvents.toMessage(event);
                RecordHeaders headers = new RecordHeaders();
                headers.add(DeadLetters.EVENT_ID_HEADER, message.eventId().getBytes(StandardCharsets.UTF_8));
                topics.computeIfAbsent(message.topic(), topic -> driver.createInputTopic(topic,
                                new StringSerializer(), new StringSerializer()))
                        .pipeInput(new TestRecord<>(message.key(), message.json(), headers, event.occurredAt()));
            });
            if (!driver.createOutputTopic(DEAD_LETTERS, new StringDeserializer(), new StringDeserializer())
                    .isEmpty()) {
                throw new IllegalStateException("the generator's traffic was dead-lettered");
            }
            return driver.createOutputTopic(EventCatalog.AML_ALERT_RAISED_V1.topic(), new StringDeserializer(),
                            new StringDeserializer())
                    .readValuesToList().stream().map(LabelledTraffic::read).toList();
        }
    }

    private static RaisedAlert read(String message) {
        JsonNode payload = JSON.readTree(message).get("payload");
        return new RaisedAlert(payload.get("ruleId").stringValue(),
                UUID.fromString(payload.get("accountId").stringValue()),
                payload.get("triggeringEventIds").valueStream().map(id -> UUID.fromString(id.stringValue())).toList(),
                Instant.parse(payload.get("windowUntil").stringValue()));
    }

    /** What the evaluation needs of an alert: its rule, its account and the events that triggered it. */
    record RaisedAlert(String ruleId, UUID accountId, List<UUID> triggeringEventIds, Instant detectedAt) {
    }
}
