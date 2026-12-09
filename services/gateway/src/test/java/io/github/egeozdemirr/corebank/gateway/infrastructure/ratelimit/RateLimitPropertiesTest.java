package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit.RateLimitProperties.Limit;
import org.junit.jupiter.api.Test;

class RateLimitPropertiesTest {

    private static final Limit VALID = new Limit(1, 1);

    @Test
    void acceptsABucketAtLeastAsLargeAsItsRefill() {
        assertThat(new Limit(5, 10).burstCapacity()).isEqualTo(10);
        assertThat(VALID.replenishRate()).isOne();
    }

    /** Retry-After says one second; that holds only if a bucket refills at least one request per second. */
    @Test
    void refusesARefillBelowOnePerSecond() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Limit(0, 10))
                .withMessageContaining("replenish-rate");
    }

    @Test
    void refusesABucketSmallerThanItsRefill() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Limit(5, 4))
                .withMessageContaining("burst-capacity");
    }

    @Test
    void requiresEveryLimit() {
        assertThatNullPointerException().isThrownBy(() -> new RateLimitProperties(null, VALID, VALID))
                .withMessageContaining("client-address");
        assertThatNullPointerException().isThrownBy(() -> new RateLimitProperties(VALID, null, VALID))
                .withMessageContaining("standard");
        assertThatNullPointerException().isThrownBy(() -> new RateLimitProperties(VALID, VALID, null))
                .withMessageContaining("transfer-write");
    }
}
