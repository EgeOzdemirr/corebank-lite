package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ServerSocket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

@ExtendWith(OutputCaptureExtension.class)
class RedisConnectionAtStartupTest {

    /** Reads keep working without Redis, so its absence must not keep the service from starting (ADR-0006). */
    @Test
    void withoutRedis_theServiceStartsAndSaysWhatDoesNotWork(CapturedOutput output) throws IOException {
        LettuceConnectionFactory nobodyListens = new LettuceConnectionFactory("localhost", unusedPort());
        nobodyListens.afterPropertiesSet();
        nobodyListens.start();
        try {
            RedisConnectionAtStartup connection = new RedisConnectionAtStartup(nobodyListens);

            connection.start();

            assertThat(connection.isRunning()).isTrue();
            assertThat(output).contains("transfer writes are refused until it answers");
        } finally {
            nobodyListens.destroy();
        }
    }

    @Test
    void itConnects_afterTheFactoryAndBeforeTheWebServer() {
        LettuceConnectionFactory factory = new LettuceConnectionFactory();

        assertThat(new RedisConnectionAtStartup(factory).getPhase()).isGreaterThan(factory.getPhase())
                .isLessThan(WebServerApplicationContext.START_STOP_LIFECYCLE_PHASE);
    }

    private static int unusedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }
}
