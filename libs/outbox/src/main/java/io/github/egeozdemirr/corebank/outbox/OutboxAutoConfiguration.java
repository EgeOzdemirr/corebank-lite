package io.github.egeozdemirr.corebank.outbox;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import java.time.Clock;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.LoggingProducerListener;
import org.springframework.kafka.support.ProducerListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The outbox of a service that publishes events (ADR-0007): the writer its outbox adapter calls, and the relay, cleanup
 * and backlog metric that run on their own. The service provides a {@link OutboxPayloadCodec}, {@link OutboxJobs}, a
 * {@link Clock}, the {@code outbox_event} table and the {@code corebank.outbox.relay} settings. Before Spring Boot's
 * Kafka configuration, so that its producer listener is the one used.
 */
@AutoConfiguration(beforeName = "org.springframework.boot.kafka.autoconfigure.KafkaAutoConfiguration")
@EnableConfigurationProperties(OutboxRelayProperties.class)
public class OutboxAutoConfiguration {

    /**
     * Replaces Spring Boot's default listener, which logs the key and the whole message of every failed send at ERROR
     * level. Outbox messages may carry IBANs and names, which must never reach a log (KVKK); the error itself is
     * still logged, and the relay adds the event id.
     */
    @Bean
    ProducerListener<Object, Object> kafkaProducerListener() {
        LoggingProducerListener<Object, Object> listener = new LoggingProducerListener<>();
        listener.setIncludeContents(false);
        return listener;
    }

    @Bean
    OutboxWriter outboxWriter(JdbcClient jdbcClient, OutboxPayloadCodec codec, Tracer tracer, Propagator propagator) {
        return new OutboxWriter(jdbcClient, codec, new CurrentTraceParent(tracer, propagator));
    }

    @Bean
    JdbcOutboxRelayStore outboxRelayStore(JdbcClient jdbcClient, OutboxPayloadCodec codec) {
        return new JdbcOutboxRelayStore(jdbcClient, codec);
    }

    @Bean
    KafkaOrderedSender outboxSender(KafkaTemplate<String, String> kafkaTemplate, OutboxRelayProperties properties) {
        return new KafkaOrderedSender(kafkaTemplate, properties);
    }

    @Bean
    OutboxRelay outboxRelay(JdbcOutboxRelayStore store, KafkaOrderedSender sender,
                            TransactionTemplate transactionTemplate, OutboxRelayProperties properties, Clock clock,
                            OutboxJobs jobs) {
        return new OutboxRelay(store, sender, transactionTemplate, properties, clock, jobs);
    }

    @Bean
    OutboxCleanup outboxCleanup(JdbcOutboxRelayStore store, OutboxRelayProperties properties, Clock clock,
                                OutboxJobs jobs) {
        return new OutboxCleanup(store, properties, clock, jobs);
    }

    @Bean
    OutboxBacklogMetrics outboxBacklogMetrics(JdbcOutboxRelayStore store, Clock clock, MeterRegistry meters) {
        return new OutboxBacklogMetrics(store, clock, meters);
    }
}
