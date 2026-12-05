package io.github.egeozdemirr.corebank.account.support;

import io.grpc.ClientInterceptor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.grpc.client.GlobalClientInterceptor;
import org.springframework.grpc.client.interceptor.security.BearerTokenAuthenticationInterceptor;

/** Test clients of the gRPC API call it as transfer-service does: with its service account token (ADR-0013). */
@TestConfiguration(proxyBeanMethods = false)
public class ServiceAccountTokenConfiguration {

    @Bean
    @GlobalClientInterceptor
    ClientInterceptor serviceAccountToken() {
        return new BearerTokenAuthenticationInterceptor(TestTokens::serviceAccount);
    }
}
