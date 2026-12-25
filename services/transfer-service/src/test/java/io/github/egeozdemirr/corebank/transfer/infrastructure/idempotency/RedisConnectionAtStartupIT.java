package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.RedisContainerConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.RedisTestContainer;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;

/** A context of its own, so that no other test's request can have opened the connection. */
@SpringBootTest
@Import({PostgresContainerConfiguration.class, RedisContainerConfiguration.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
class RedisConnectionAtStartupIT {

    /** An established connection to Redis's port, as the kernel lists it: local port, any peer, state 01. */
    private static final String ESTABLISHED =
            "(?s).*:%04X [0-9A-F]+:[0-9A-F]{4} 01 .*".formatted(RedisTestContainer.REDIS_PORT);

    @Autowired
    private RedisTestContainer redis;

    @Test
    void aStartedService_isConnectedBeforeItsFirstRequest() throws IOException, InterruptedException {
        assertThat(redis.execInContainer("cat", "/proc/net/tcp", "/proc/net/tcp6").getStdout()).matches(ESTABLISHED);
    }
}
