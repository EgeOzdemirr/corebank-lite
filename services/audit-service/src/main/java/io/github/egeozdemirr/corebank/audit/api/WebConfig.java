package io.github.egeozdemirr.corebank.audit.api;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Lets controllers take the {@code AuditReader} of a request as a parameter. */
@Configuration
class WebConfig implements WebMvcConfigurer {

    private final AuditReaderResolver auditReaderResolver;

    WebConfig(AuditReaderResolver auditReaderResolver) {
        this.auditReaderResolver = auditReaderResolver;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(auditReaderResolver);
    }
}
