package io.github.egeozdemirr.corebank.transfer.infrastructure.context;

import io.grpc.ServerInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.grpc.server.GlobalServerInterceptor;

/** Puts the caller's correlation id into the logging context of every gRPC call (ADR-0019). */
@Configuration
class GrpcRequestContextConfig {

    @Bean
    @GlobalServerInterceptor
    ServerInterceptor grpcRequestContextInterceptor() {
        return new GrpcRequestContextInterceptor();
    }
}
