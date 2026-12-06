package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.CryptoFixtures;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.KeyedHash;
import io.github.egeozdemirr.corebank.transfer.support.TestKeys;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Provides the in-memory idempotency store to web slice tests, which do not start Redis, and the keyed hash that
 * names its records and fingerprints requests.
 */
@TestConfiguration(proxyBeanMethods = false)
public class InMemoryIdempotencyStoreConfiguration {

    @Bean
    InMemoryIdempotencyStore inMemoryIdempotencyStore() {
        return new InMemoryIdempotencyStore();
    }

    @Bean
    KeyedHash idempotencyHash() {
        return CryptoFixtures.hash(TestKeys.IDEMPOTENCY_HMAC_KEY);
    }
}
