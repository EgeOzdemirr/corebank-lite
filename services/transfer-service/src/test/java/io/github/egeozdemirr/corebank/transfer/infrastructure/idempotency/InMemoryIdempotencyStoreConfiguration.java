package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/** Provides the in-memory idempotency store to web slice tests, which do not start Redis. */
@TestConfiguration(proxyBeanMethods = false)
public class InMemoryIdempotencyStoreConfiguration {

    @Bean
    InMemoryIdempotencyStore inMemoryIdempotencyStore() {
        return new InMemoryIdempotencyStore();
    }
}
