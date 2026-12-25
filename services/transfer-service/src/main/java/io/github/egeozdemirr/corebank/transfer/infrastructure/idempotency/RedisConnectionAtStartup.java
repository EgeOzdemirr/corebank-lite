package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.SmartLifecycle;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Component;

/**
 * Connects to Redis before the service takes its first request. The first connection of a cold service loads the TLS
 * and Redis client classes; on a busy machine that takes as long as a request may wait for Redis (1 s), and the first
 * transfer after a start was refused with 503 although Redis was up (ADR-0006).
 *
 * <p>Without Redis the service starts all the same: reads work, and each write is refused until Redis answers.
 */
@Component
class RedisConnectionAtStartup implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(RedisConnectionAtStartup.class);
    /** Right before the web server, and so after the connection factory, whose own phase is 0. */
    private static final int BEFORE_THE_WEB_SERVER = WebServerApplicationContext.START_STOP_LIFECYCLE_PHASE - 1;

    private final RedisConnectionFactory connections;
    private final AtomicBoolean running = new AtomicBoolean();

    RedisConnectionAtStartup(RedisConnectionFactory connections) {
        this.connections = connections;
    }

    @Override
    public void start() {
        running.set(true);
        try {
            connections.getConnection().close();
        } catch (DataAccessException unreachable) {
            LOG.warn("Redis cannot be reached at start-up; transfer writes are refused until it answers", unreachable);
        }
    }

    @Override
    public void stop() {
        running.set(false);
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public int getPhase() {
        return BEFORE_THE_WEB_SERVER;
    }
}
