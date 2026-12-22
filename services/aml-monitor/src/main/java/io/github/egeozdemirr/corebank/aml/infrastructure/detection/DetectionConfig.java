package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistScreening;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.DeadLetters;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.detection.Detector;
import io.github.egeozdemirr.corebank.aml.domain.detection.MonitoredEvent;
import io.github.egeozdemirr.corebank.aml.domain.detection.TransactionRules;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleSet;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyScreening;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.KStream;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import tools.jackson.databind.json.JsonMapper;

/**
 * The detection application: the checked, deduplicated events, then the rules in force ({@code aml-rules.yml}) and
 * sanctions screening against the lists in force (R05).
 * Spring Kafka builds the topology on its {@link StreamsBuilder} and starts it with the
 * settings under {@code spring.kafka.streams} (application id under the group prefix, exactly once). libs/consumers
 * replaces failed stream threads and reports whether it consumes (ADR-0010, ADR-0028).
 */
@Configuration(proxyBeanMethods = false)
@EnableKafkaStreams
@EnableConfigurationProperties(DetectionProperties.class)
class DetectionConfig {

    /** R05 against the lists in force, asking the whitelist about every match (ADR-0031). */
    @Bean
    ScreeningTopology screeningTopology(PartyScreening partyScreening, WhitelistScreening whitelistScreening,
                                        JsonMapper jsonMapper, MeterRegistry meters) {
        return new ScreeningTopology(partyScreening, new SanctionsWhitelist(whitelistScreening, jsonMapper,
                DetectionStores.PERSISTENT, SuppressionMetrics.register(meters)), new AlertMessages(jsonMapper));
    }

    @Bean
    KStream<String, Alert> alerts(StreamsBuilder builder, JsonMapper jsonMapper, DetectionProperties properties,
                                  MeterRegistry meters, RuleSet rulesInForce, ScreeningTopology screening) {
        KStream<String, MonitoredEvent> monitored = new DetectionTopology(new EventEnvelopeReader(jsonMapper),
                properties, DeadLetters.counter(meters), DetectionStores.PERSISTENT).monitoredEvents(builder);
        screening.screen(builder, monitored);
        Detector detector = new Detector(TransactionRules.inForce(rulesInForce));
        return new RuleTopology(detector, new AlertMessages(jsonMapper), new StateJson(jsonMapper),
                DetectionStores.PERSISTENT, LateOpeningMetrics.register(meters, detector))
                .raiseAlerts(builder, monitored);
    }
}
