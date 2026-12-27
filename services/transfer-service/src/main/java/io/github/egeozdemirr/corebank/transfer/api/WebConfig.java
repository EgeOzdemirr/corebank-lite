package io.github.egeozdemirr.corebank.transfer.api;

import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Lets controllers take the {@code Viewer} of a request as a parameter. */
@Configuration
class WebConfig implements WebMvcConfigurer {

    private final ViewerResolver viewerResolver;

    WebConfig(ViewerResolver viewerResolver) {
        this.viewerResolver = viewerResolver;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(viewerResolver);
    }
}
