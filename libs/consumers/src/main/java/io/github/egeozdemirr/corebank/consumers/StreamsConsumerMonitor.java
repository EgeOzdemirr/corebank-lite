package io.github.egeozdemirr.corebank.consumers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import org.apache.kafka.common.errors.AuthenticationException;
import org.apache.kafka.common.errors.AuthorizationException;
import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.errors.StreamsUncaughtExceptionHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps a Kafka Streams application consuming and reports whether it does, as {@link ConsumerStateMetrics} does for
 * listener containers (ADR-0010, ADR-0018, ADR-0028).
 *
 * <p>A stream thread that throws dies, and Kafka Streams' default answer shuts the whole application down for good,
 * which is what a refused credential or a missing ACL causes. That would break ADR-0010's rule that everything but an
 * invalid event is retried without limit, and the service would stay healthy while it processes nothing. Here a failed
 * thread waits {@code corebank.consumers.auth-retry-interval} and is replaced; the new thread continues from the
 * committed offsets, so no event is skipped. Invalid events never get here: the application's own exception handlers
 * send them to its dead-letter topic.
 *
 * <p>The application consumes while its state is {@link KafkaStreams.State#RUNNING}. A failed thread marks it as not
 * consuming until it is running again; replacing the thread rebalances the application, so it passes through
 * {@link KafkaStreams.State#REBALANCING} back to running once Kafka accepts it. The gauge's both tags are the
 * application id, the name of its consumer group.
 *
 * <p>Logs name the exception classes only: a message of a failed record could quote its content (ADR-0010).
 */
// The handler runs on the failed stream thread itself and delays its replacement by waiting there;
// it creates no thread.
@SuppressWarnings("PMD.DoNotUseThreads")
public class StreamsConsumerMonitor implements KafkaStreams.StateListener, StreamsUncaughtExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(StreamsConsumerMonitor.class);

    private final String applicationId;
    private final ConsumerStateMetrics metrics;
    private final Duration retryInterval;
    private final Pause pause;

    public StreamsConsumerMonitor(String applicationId, ConsumerStateMetrics metrics, Duration retryInterval) {
        this(applicationId, metrics, retryInterval, Pause.SLEEP);
    }

    StreamsConsumerMonitor(String applicationId, ConsumerStateMetrics metrics, Duration retryInterval, Pause pause) {
        this.applicationId = applicationId;
        this.metrics = metrics;
        this.retryInterval = retryInterval;
        this.pause = pause;
        metrics.record(applicationId, applicationId, false);
    }

    @Override
    public void onChange(KafkaStreams.State newState, KafkaStreams.State oldState) {
        boolean consuming = newState == KafkaStreams.State.RUNNING;
        boolean changed = metrics.record(applicationId, applicationId, consuming);
        if (consuming && changed) {
            LOG.info("The Streams application {} is running and consuming", applicationId);
        } else if (newState == KafkaStreams.State.PENDING_ERROR || newState == KafkaStreams.State.ERROR) {
            LOG.warn("The Streams application {} is in state {}; it consumes nothing", applicationId, newState);
        }
    }

    @Override
    public StreamThreadExceptionResponse handle(Throwable exception) {
        metrics.record(applicationId, applicationId, false);
        if (isRefusedByKafka(exception)) {
            LOG.warn("Kafka refused the Streams application {} ({}); its thread is replaced in {} and consumes nothing "
                    + "meanwhile", applicationId, causeTypes(exception), retryInterval);
        } else {
            LOG.warn("A thread of the Streams application {} failed ({}); it is replaced in {} and retries from the "
                    + "committed offsets", applicationId, causeTypes(exception), retryInterval);
        }
        waitBeforeReplacing();
        return StreamThreadExceptionResponse.REPLACE_THREAD;
    }

    private void waitBeforeReplacing() {
        try {
            pause.waitFor(retryInterval);
        } catch (InterruptedException interrupted) {
            // An interrupt means the application is closing: stop waiting and keep the flag for whoever closes it.
            Thread.currentThread().interrupt();
        }
    }

    private static boolean isRefusedByKafka(Throwable exception) {
        return causeChain(exception).stream().anyMatch(cause -> cause instanceof AuthenticationException
                || cause instanceof AuthorizationException);
    }

    /** The class names of the exception and its causes, outermost first; never their messages. */
    static String causeTypes(Throwable exception) {
        return String.join(" <- ", causeChain(exception).stream()
                .map(cause -> cause.getClass().getSimpleName())
                .toList());
    }

    /** The exception and its causes, outermost first, each once even if the chain loops. */
    private static List<Throwable> causeChain(Throwable exception) {
        List<Throwable> chain = new ArrayList<>();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = exception; cause != null && seen.add(cause); cause = cause.getCause()) {
            chain.add(cause);
        }
        return chain;
    }

    /** Waits before a failed thread is replaced; a seam so tests need not sleep. */
    @FunctionalInterface
    interface Pause {

        Pause SLEEP = Thread::sleep;

        void waitFor(Duration duration) throws InterruptedException;
    }
}
