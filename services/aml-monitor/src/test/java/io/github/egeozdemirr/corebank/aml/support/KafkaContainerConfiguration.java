package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.stream.Stream;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.StreamsBuilderFactoryBeanConfigurer;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One single-node KRaft broker per Spring test context, same image as docker-compose.yml, with transactions for
 * exactly once. The event topics and the dead-letter topic are created explicitly with several partitions, as
 * kafka-init does; Kafka Streams creates its own internal topics.
 */
@TestConfiguration(proxyBeanMethods = false)
public class KafkaContainerConfiguration {

    public static final String KAFKA_IMAGE = "apache/kafka:4.3.1";
    public static final String DEAD_LETTER_TOPIC = "banking.dlt.aml-monitor";

    private static final int PARTITIONS = 3;

    @Bean
    @ServiceConnection
    KafkaContainer kafkaContainer() {
        return new KafkaContainer(DockerImageName.parse(KAFKA_IMAGE));
    }

    @Bean
    KafkaAdmin.NewTopics eventTopics() {
        return new KafkaAdmin.NewTopics(Stream.concat(
                        Stream.of(EventCatalog.values()).map(EventCatalog::topic), Stream.of(DEAD_LETTER_TOPIC))
                .map(topic -> TopicBuilder.name(topic).partitions(PARTITIONS).replicas(1).build())
                .toArray(NewTopic[]::new));
    }

    /**
     * Spring stops the contexts it caches while another one is in use, and starts them again. A stream does not leave
     * its group when it stops, so the next start would wait for the old member's session to end; stopped again in that
     * time it hangs, keeps the lock on its state directory, and no later start succeeds.
     */
    @Bean
    StreamsBuilderFactoryBeanConfigurer leavesItsGroupOnClose() {
        return factoryBean -> factoryBean.setLeaveGroupOnClose(true);
    }
}
