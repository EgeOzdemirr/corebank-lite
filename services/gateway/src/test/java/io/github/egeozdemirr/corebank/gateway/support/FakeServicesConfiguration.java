package io.github.egeozdemirr.corebank.gateway.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/** Routes the gateway to {@link FakeServices}, started once per Spring test context. */
@TestConfiguration(proxyBeanMethods = false)
public class FakeServicesConfiguration {

    @Bean(destroyMethod = "close")
    FakeServices fakeServices() {
        return new FakeServices();
    }

    @Bean
    DynamicPropertyRegistrar fakeServiceAddresses(FakeServices fakeServices) {
        return registry -> {
            registry.add("corebank.gateway.routes.account-service",
                    () -> fakeServices.uri(FakeServices.ACCOUNT_SERVICE));
            registry.add("corebank.gateway.routes.transfer-service",
                    () -> fakeServices.uri(FakeServices.TRANSFER_SERVICE));
            registry.add("corebank.gateway.routes.audit-service",
                    () -> fakeServices.uri(FakeServices.AUDIT_SERVICE));
            registry.add("corebank.gateway.routes.open-banking-service",
                    () -> fakeServices.uri(FakeServices.OPEN_BANKING_SERVICE));
            registry.add("corebank.gateway.routes.aml-monitor",
                    () -> fakeServices.uri(FakeServices.AML_MONITOR));
            registry.add("corebank.gateway.routes.itgc-controls",
                    () -> fakeServices.uri(FakeServices.ITGC_CONTROLS));
        };
    }
}
