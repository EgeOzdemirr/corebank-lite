package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import javax.sql.DataSource;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockingTaskExecutor;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/** The controls' cluster-wide locks, in this service's database (ADR-0008). */
@Configuration(proxyBeanMethods = false)
class LockConfig {

    /** Lock times come from the database clock, so instances with drifting clocks still agree on them. */
    @Bean
    LockingTaskExecutor lockingTaskExecutor(DataSource dataSource) {
        return new DefaultLockingTaskExecutor(new JdbcTemplateLockProvider(
                JdbcTemplateLockProvider.Configuration.builder()
                        .withJdbcTemplate(new JdbcTemplate(dataSource))
                        .usingDbTime()
                        .build()));
    }
}
