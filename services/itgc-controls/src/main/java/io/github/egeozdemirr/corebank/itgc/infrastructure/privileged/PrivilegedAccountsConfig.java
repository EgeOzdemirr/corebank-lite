package io.github.egeozdemirr.corebank.itgc.infrastructure.privileged;

import io.github.egeozdemirr.corebank.itgc.domain.privileged.PrivilegedAccountRegister;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Reads the declarations of privileged-accounts.yml; an incomplete one stops the start. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PrivilegedAccountsProperties.class)
class PrivilegedAccountsConfig {

    @Bean
    PrivilegedAccountRegister privilegedAccountRegister(PrivilegedAccountsProperties properties) {
        return properties.toRegister();
    }
}
