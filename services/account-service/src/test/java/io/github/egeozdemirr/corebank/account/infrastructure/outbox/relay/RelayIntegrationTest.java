package io.github.egeozdemirr.corebank.account.infrastructure.outbox.relay;

import io.github.egeozdemirr.corebank.account.infrastructure.context.AuthenticatedActorExtension;
import io.github.egeozdemirr.corebank.account.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * PostgreSQL and Kafka in containers, shared by every relay test class (same annotation, same cached context). The
 * producer gives up quickly so tests with an unreachable broker stay short.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
    "spring.kafka.producer.properties.request.timeout.ms=1000",
    "spring.kafka.producer.properties.delivery.timeout.ms=3000",
    "spring.kafka.producer.properties.max.block.ms=2000",
    "corebank.outbox.relay.send-timeout=6s"
})
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class})
@ExtendWith(AuthenticatedActorExtension.class)
@interface RelayIntegrationTest {
}
