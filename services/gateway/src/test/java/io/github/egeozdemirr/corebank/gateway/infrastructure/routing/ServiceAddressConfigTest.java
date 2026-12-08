package io.github.egeozdemirr.corebank.gateway.infrastructure.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import reactor.netty.http.client.HttpClient;

class ServiceAddressConfigTest {

    private static final Duration FEW_SECONDS = Duration.ofSeconds(3);

    @Test
    void customizer_capsHowLongAResolvedAddressIsKept() {
        HttpClient customized = new ServiceAddressConfig()
                .serviceAddressCacheLimit(new ServiceAddressProperties(FEW_SECONDS))
                .customize(HttpClient.create());

        assertThat(customized.configuration().getNameResolverProvider().cacheMaxTimeToLive()).isEqualTo(FEW_SECONDS);
    }

    @Test
    void properties_requireAPositiveTimeToLive() {
        assertThatThrownBy(() -> new ServiceAddressProperties(Duration.ZERO))
                .hasMessageContaining("cache-max-time-to-live must be positive");
        assertThatThrownBy(() -> new ServiceAddressProperties(Duration.ofSeconds(-1)))
                .hasMessageContaining("must be positive");
        assertThatThrownBy(() -> new ServiceAddressProperties(null))
                .hasMessageContaining("cache-max-time-to-live");
    }
}
