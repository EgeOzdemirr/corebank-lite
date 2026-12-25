package io.github.egeozdemirr.corebank.itgc.infrastructure.access;

import io.github.egeozdemirr.corebank.itgc.domain.access.HrRoster;
import io.github.egeozdemirr.corebank.itgc.domain.access.TitleRoles;
import io.github.egeozdemirr.corebank.itgc.domain.access.UnusedAfter;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewScope;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Reads the human resources list and the titles' roles; an invalid one stops the start. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AccessProperties.class)
class AccessConfig {

    @Bean
    HrRoster hrRoster(AccessProperties properties) {
        return HrRosterFile.read(properties.hrRoster());
    }

    @Bean
    TitleRoles titleRoles(AccessProperties properties) {
        return properties.toTitleRoles();
    }

    @Bean
    ReviewScope reviewScope(HrRoster hrRoster, TitleRoles titleRoles) {
        return new ReviewScope(hrRoster, titleRoles);
    }

    @Bean
    UnusedAfter unusedAfter(AccessProperties properties) {
        return new UnusedAfter(properties.unusedAfter());
    }
}
