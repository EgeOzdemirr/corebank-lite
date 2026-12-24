package io.github.egeozdemirr.corebank.itgc.infrastructure.sod;

import io.github.egeozdemirr.corebank.itgc.application.RegisterSodMatrixService;
import io.github.egeozdemirr.corebank.itgc.application.SodMatrixInForce;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Registers the matrix of sod-matrix.yml while the service starts; a changed version stops the start. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SodMatrixProperties.class)
class SodMatrixConfig {

    @Bean
    SodMatrixInForce sodMatrixInForce(SodMatrixProperties properties, RegisterSodMatrixService registration) {
        return registration.register(properties.toMatrix());
    }
}
