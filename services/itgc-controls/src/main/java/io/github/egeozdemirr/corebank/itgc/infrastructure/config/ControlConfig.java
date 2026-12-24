package io.github.egeozdemirr.corebank.itgc.infrastructure.config;

import io.github.egeozdemirr.corebank.itgc.application.SampleSeeds;
import io.github.egeozdemirr.corebank.itgc.application.SamplingPolicy;
import java.security.SecureRandom;
import java.util.HexFormat;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** How each run's sample is drawn: its size from the settings, its seed from the system's random numbers. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ControlProperties.class)
class ControlConfig {

    private static final int SEED_BYTES = 16;

    @Bean
    SamplingPolicy samplingPolicy(ControlProperties properties) {
        return new SamplingPolicy(properties.sampleSize());
    }

    @Bean
    SampleSeeds sampleSeeds() {
        SecureRandom random = new SecureRandom();
        return () -> {
            byte[] seed = new byte[SEED_BYTES];
            random.nextBytes(seed);
            return HexFormat.of().formatHex(seed);
        };
    }
}
