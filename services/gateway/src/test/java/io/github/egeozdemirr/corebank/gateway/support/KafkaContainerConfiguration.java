package io.github.egeozdemirr.corebank.gateway.support;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

/** One single-node KRaft broker, same image as docker-compose.yml, with the topic of refused requests (ADR-0036). */
@TestConfiguration(proxyBeanMethods = false)
public class KafkaContainerConfiguration {

    private static final String KAFKA_IMAGE = "apache/kafka:4.3.1";
    private static final int PARTITIONS = 3;

    @Bean
    @ServiceConnection
    KafkaContainer kafkaContainer() {
        return new KafkaContainer(DockerImageName.parse(KAFKA_IMAGE));
    }

    @Bean
    NewTopic refusedRequestsTopic() {
        return TopicBuilder.name(EventCatalog.ACCESS_REFUSED_V1.topic()).partitions(PARTITIONS).replicas(1).build();
    }
}
