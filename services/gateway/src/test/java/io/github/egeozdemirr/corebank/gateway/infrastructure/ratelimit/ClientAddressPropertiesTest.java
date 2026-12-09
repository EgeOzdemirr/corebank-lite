package io.github.egeozdemirr.corebank.gateway.infrastructure.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class ClientAddressPropertiesTest {

    @Test
    void trustsNoProxyUnlessConfigured() {
        assertThat(new ClientAddressProperties(null, Duration.ofSeconds(5)).trustedProxies()).isEmpty();
    }

    @Test
    void refusesALookupIntervalThatIsNotPositive() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ClientAddressProperties(null, Duration.ZERO))
                .withMessageContaining("proxy-lookup-interval");
    }
}
