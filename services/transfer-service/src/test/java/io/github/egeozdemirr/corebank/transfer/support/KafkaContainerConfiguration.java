package io.github.egeozdemirr.corebank.transfer.support;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.util.Arrays;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * One single-node KRaft broker per Spring test context, same image as docker-compose.yml. The event topics are
 * created explicitly with several partitions, as kafka-init does, so ordering is tested across partitions.
 */
@TestConfiguration(proxyBeanMethods = false)
public class KafkaContainerConfiguration {

    public static final String KAFKA_IMAGE = "apache/kafka:4.3.1";

    private static final int PARTITIONS = 3;

    @Bean
    @ServiceConnection
    KafkaContainer kafkaContainer() {
        return new KafkaContainer(DockerImageName.parse(KAFKA_IMAGE));
    }

    @Bean
    KafkaAdmin.NewTopics eventTopics() {
        return new KafkaAdmin.NewTopics(Arrays.stream(EventCatalog.values())
                .map(definition -> TopicBuilder.name(definition.topic()).partitions(PARTITIONS).replicas(1).build())
                .toArray(NewTopic[]::new));
    }
}
