package io.github.egeozdemirr.corebank.audit.support;

import io.github.egeozdemirr.corebank.audit.infrastructure.security.AccessTokenConverter;
import io.github.egeozdemirr.corebank.audit.infrastructure.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.audit.infrastructure.security.SecurityConfig;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/** The production HTTP security for {@code @WebMvcTest} slices, which do not scan it on their own. */
@TestConfiguration(proxyBeanMethods = false)
@Import({SecurityConfig.class, AccessTokenConverter.class, ProblemDetailSecurityHandler.class,
        TestTokenConfiguration.class})
public class WebSecurityTestConfiguration {
}
