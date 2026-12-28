package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * What became of older payload keys (ADR-0039).
 *
 * @param destroyed the ids of the keys that were destroyed; each is put on record in the chain once
 */
@ConfigurationProperties("corebank.audit.payload-keys")
record PayloadKeyProperties(List<Integer> destroyed) {

    PayloadKeyProperties {
        destroyed = destroyed == null ? List.of() : List.copyOf(destroyed);
    }
}
