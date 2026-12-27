package io.github.egeozdemirr.corebank.account.api;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Lets controllers take the {@code AccountViewer} of a request as a parameter. */
@Configuration
class WebConfig implements WebMvcConfigurer {

    private final AccountViewerResolver accountViewerResolver;

    WebConfig(AccountViewerResolver accountViewerResolver) {
        this.accountViewerResolver = accountViewerResolver;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(accountViewerResolver);
    }
}
