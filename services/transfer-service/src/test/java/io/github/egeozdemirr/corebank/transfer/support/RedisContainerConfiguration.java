package io.github.egeozdemirr.corebank.transfer.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

/**
 * One Redis per Spring test context, with TLS and ACL users as in docker-compose.yml. The user, password and trusted
 * CA come from {@link TestSecretsEnvironmentPostProcessor}; only the address is known once the container runs.
 */
@TestConfiguration(proxyBeanMethods = false)
public class RedisContainerConfiguration {

    @Bean
    RedisTestContainer redisContainer() {
        return new RedisTestContainer();
    }

    @Bean
    DynamicPropertyRegistrar redisAddress(RedisTestContainer redisContainer) {
        return registry -> {
            registry.add("spring.data.redis.host", redisContainer::getHost);
            registry.add("spring.data.redis.port", () -> redisContainer.getMappedPort(RedisTestContainer.REDIS_PORT));
        };
    }
}
