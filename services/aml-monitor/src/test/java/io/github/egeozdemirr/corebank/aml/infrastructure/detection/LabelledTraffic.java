package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.detection.Detector;
import io.github.egeozdemirr.corebank.aml.domain.detection.MonitoredEvent;
import io.github.egeozdemirr.corebank.aml.domain.detection.TransactionRules;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.rule.SanctionsScreeningParameters;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedEntries;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsScreening;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistScreening;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import io.github.egeozdemirr.corebank.aml.infrastructure.rule.RulesProperties;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.ShippedLists;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.YamlSettings;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.generator.domain.AccountId;
import io.github.egeozdemirr.corebank.generator.domain.GeneratedTraffic;
import io.github.egeozdemirr.corebank.generator.domain.GenerationSettings;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.AccountOpening;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.TransferPosting;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent;
import io.github.egeozdemirr.corebank.generator.domain.TrafficGenerator;
import io.github.egeozdemirr.corebank.generator.infrastructure.contract.ContractEvents;
import io.github.egeozdemirr.corebank.generator.infrastructure.contract.ContractMessage;
import io.github.egeozdemirr.corebank.generator.infrastructure.names.DatafakerHolderNames;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;
import org.apache.kafka.common.header.internals.RecordHeaders;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.test.TestRecord;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * One labelled run through detection, without a broker (ADR-0028): the synthetic generator's traffic, made with its
 * own settings (synthetic-traffic.yml) and the given seed, is published in the generator's order into the topology with
 * the rule versions in force (aml-rules.yml) and sanctions screening against the shipped lists (R05), and the alerts
 * it raises are read back from the alerts topic. The sanctions whitelist is empty, so every match raises its alert. The
 * traffic can also deliver each account's opening late, after the account's first transfer, as two services' relays may
 * (ADR-0028).
 */
final class LabelledTraffic {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ConfiguredNameMatching MATCHING = new ConfiguredNameMatching();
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
                defaults.dormantAccount(), defaults.newAccount(), defaults.roundTrip(),
                defaults.sanctionedParty());
    }

    static GeneratedTraffic generate(GenerationSettings settings) {
        return new TrafficGenerator().generate(settings, new DatafakerHolderNames().forSeed(settings.seed()));
    }

    /** Runs the traffic through detection as published and returns the alerts it raised, in the order raised. */
    static List<RaisedAlert> detect(GeneratedTraffic traffic, RuleSet rules, Path stateDirectory) {
        return detect(traffic, rules, stateDirectory, Delivery.AS_PUBLISHED).alerts();
    }

    /** Runs the traffic through detection in the given order: the alerts and what the late openings did. */
    static Detected detect(GeneratedTraffic traffic, RuleSet rules, Path stateDirectory, Delivery delivery) {
        StreamsBuilder builder = new StreamsBuilder();
        DetectionTopology front = new DetectionTopology(new EventEnvelopeReader(JSON),
                new DetectionProperties(DEAD_LETTERS, DEDUPLICATION_WINDOW),
                DeadLetters.counter(new SimpleMeterRegistry()), DetectionStores.IN_MEMORY);
        KStream<String, MonitoredEvent> monitored = front.monitoredEvents(builder);
        Detector detector = new Detector(TransactionRules.inForce(rules));
        MeterRegistry meters = new SimpleMeterRegistry();
        new RuleTopology(detector, new AlertMessages(JSON), new StateJson(JSON), DetectionStores.IN_MEMORY,
                LateOpeningMetrics.register(meters, detector)).raiseAlerts(builder, monitored);
        new ScreeningTopology(new PartyScreening(rules.definitionOf(SanctionsScreeningParameters.RULE),
                new SanctionsScreening(MATCHING.normaliser(), MATCHING.matcher(), ShippedLists.inForce())),
                new SanctionsWhitelist(new WhitelistScreening(new ListedEntries(ShippedLists.inForce())), JSON,
                        DetectionStores.IN_MEMORY, SuppressionMetrics.register(meters)),
                new AlertMessages(JSON)).screen(builder, monitored);
        Properties settings = new Properties();
        settings.put(StreamsConfig.APPLICATION_ID_CONFIG, "corebank.aml-monitor.detection-evaluation");
        settings.put(StreamsConfig.STATE_DIR_CONFIG, stateDirectory.toString());
        try (TopologyTestDriver driver = new TopologyTestDriver(builder.build(), settings)) {
            Map<String, TestInputTopic<String, String>> topics = new HashMap<>();
            ContractEvents contractEvents = new ContractEvents(JSON);
            delivery.order(traffic.events()).forEach(event -> {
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
            List<RaisedAlert> alerts = driver.createOutputTopic(EventCatalog.AML_ALERT_RAISED_V1.topic(),
                            new StringDeserializer(), new StringDeserializer())
                    .readValuesToList().stream().map(LabelledTraffic::read).toList();
            return new Detected(alerts, (long) meters.get(LateOpeningMetrics.REEVALUATIONS).counter().count(),
                    (long) meters.find(LateOpeningMetrics.ALERTS).counters().stream().mapToDouble(Counter::count)
                            .sum());
        }
    }

    private static RaisedAlert read(String message) {
        JsonNode payload = JSON.readTree(message).get("payload");
        return new RaisedAlert(payload.get("ruleId").stringValue(),
                UUID.fromString(payload.get("accountId").stringValue()),
                payload.get("triggeringEventIds").valueStream().map(id -> UUID.fromString(id.stringValue())).toList(),
                Instant.parse(payload.get("windowUntil").stringValue()),
                Optional.ofNullable(payload.get("sanctionsMatch")).filter(match -> !match.isNull())
                        .map(match -> match.get("groupingKey").stringValue()));
    }

    /**
     * What the evaluation needs of an alert: its rule, its account, the events that triggered it and, of a name match
     * (R05), the grouping key of its account and listed entry.
     */
    record RaisedAlert(String ruleId, UUID accountId, List<UUID> triggeringEventIds, Instant detectedAt,
                       Optional<String> groupingKey) {

        /** What an analyst decides about: a name match's account and entry, or else the alert itself. */
        Object decidedAs() {
            return groupingKey.<Object>map(Function.identity()).orElse(this);
        }

        /** Two alerts one decision settles, as one: the events of both. */
        RaisedAlert with(RaisedAlert other) {
            return new RaisedAlert(ruleId, accountId,
                    Stream.concat(triggeringEventIds.stream(), other.triggeringEventIds.stream()).distinct().toList(),
                    detectedAt, groupingKey);
        }
    }

    /** One run's alerts, the late openings it met and the alerts only those raised (ADR-0028's metrics). */
    record Detected(List<RaisedAlert> alerts, long lateOpenings, long lateOpeningAlerts) {

        Detected {
            alerts = List.copyOf(alerts);
        }
    }

    /** The order the traffic reaches detection in. */
    enum Delivery {

        /** The generator's publication order: each account's events in the order they occurred. */
        AS_PUBLISHED {
            @Override
            List<SyntheticEvent> order(List<SyntheticEvent> events) {
                return events;
            }
        },

        /**
         * Each account's opening right after the account's first transfer, either way: account-service and
         * transfer-service relay their events on their own, so nothing keeps an opening ahead of the transfers. The
         * worst case for the rules that need the opening; an account without transfers gets its opening at the end.
         */
        OPENINGS_AFTER_FIRST_TRANSFER {
            /** Local to one call and never shared, so it needs no concurrent map. */
            @Override
            @SuppressWarnings("PMD.UseConcurrentHashMap")
            List<SyntheticEvent> order(List<SyntheticEvent> events) {
                Map<AccountId, SyntheticEvent> waiting = new LinkedHashMap<>();
                List<SyntheticEvent> delivered = new ArrayList<>(events.size());
                for (SyntheticEvent event : events) {
                    if (event instanceof AccountOpening opening) {
                        waiting.put(opening.account().accountId(), opening);
                    } else {
                        delivered.add(event);
                        if (event instanceof TransferPosting transfer) {
                            deliverWaiting(waiting, delivered, transfer.source().accountId());
                            deliverWaiting(waiting, delivered, transfer.target().accountId());
                        }
                    }
                }
                delivered.addAll(waiting.values());
                return delivered;
            }
        };

        abstract List<SyntheticEvent> order(List<SyntheticEvent> events);

        private static void deliverWaiting(Map<AccountId, SyntheticEvent> waiting, List<SyntheticEvent> delivered,
                                           AccountId account) {
            SyntheticEvent opening = waiting.remove(account);
            if (opening != null) {
                delivered.add(opening);
            }
        }
    }
}
