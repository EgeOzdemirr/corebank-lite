package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.KeyedHash;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;

/** Wires the idempotency check into Spring MVC for the transfer write endpoints (ADR-0006). */
@Configuration
@EnableConfigurationProperties(IdempotencyProperties.class)
class IdempotencyWebConfig implements WebMvcConfigurer {

    private final IdempotencyStore store;
    private final IdempotencyProperties properties;
    private final JsonMapper jsonMapper;
    private final KeyedHash idempotencyHash;
    private final IdempotentEndpoints endpoints = new IdempotentEndpoints();

    IdempotencyWebConfig(IdempotencyStore store, IdempotencyProperties properties, JsonMapper jsonMapper,
                         KeyedHash idempotencyHash) {
        this.store = store;
        this.properties = properties;
        this.jsonMapper = jsonMapper;
        this.idempotencyHash = idempotencyHash;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new IdempotencyInterceptor(store, properties, idempotencyHash,
                        new RequestFingerprint(idempotencyHash, jsonMapper), endpoints))
                .addPathPatterns(IdempotentEndpoints.PATTERNS);
    }

    @Bean
    FilterRegistrationBean<IdempotencyCachingFilter> idempotencyCachingFilter() {
        FilterRegistrationBean<IdempotencyCachingFilter> registration =
                new FilterRegistrationBean<>(new IdempotencyCachingFilter(endpoints));
        registration.addUrlPatterns("/api/v1/transfers", "/api/v1/transfers/*");
        return registration;
    }
}
