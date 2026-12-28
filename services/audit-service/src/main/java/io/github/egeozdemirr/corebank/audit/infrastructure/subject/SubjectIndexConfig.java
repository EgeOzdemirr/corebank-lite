package io.github.egeozdemirr.corebank.audit.infrastructure.subject;

import io.github.egeozdemirr.corebank.audit.application.SubjectIndexFillStep;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReader;
import io.github.egeozdemirr.corebank.audit.application.port.IndexGenerations;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectIndex;
import io.github.egeozdemirr.corebank.audit.application.port.SubjectReader;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexRequirements;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(SubjectIndexProperties.class)
class SubjectIndexConfig {

    @Bean
    IndexRequirements indexRequirements(SubjectIndexProperties properties) {
        return new IndexRequirements(SubjectRules.VERSION, properties.rebuild());
    }

    @Bean
    SubjectIndexFillStep subjectIndexFillStep(AuditTrailReader trail, SubjectReader subjectReader, SubjectIndex index,
                                          IndexGenerations generations, SubjectIndexProperties properties) {
        return new SubjectIndexFillStep(trail, subjectReader, index, generations, properties.pageSize());
    }
}
