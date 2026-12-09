package io.github.egeozdemirr.corebank.account.support;

import io.github.egeozdemirr.corebank.account.infrastructure.security.RequesterTokenConverter;
import io.github.egeozdemirr.corebank.account.infrastructure.security.SecurityConfig;
import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.TokenProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/** The production HTTP security for {@code @WebMvcTest} slices, which do not scan it on their own. */
@TestConfiguration(proxyBeanMethods = false)
@EnableConfigurationProperties(TokenProperties.class)
@Import({SecurityConfig.class, RequesterTokenConverter.class, ProblemDetailSecurityHandler.class,
        TestTokenConfiguration.class})
public class WebSecurityTestConfiguration {
}
