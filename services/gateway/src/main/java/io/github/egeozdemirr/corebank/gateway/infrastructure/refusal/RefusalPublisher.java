package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Sends what {@link RefusalRecorder} keeps, on one thread of its own, because a Kafka producer blocks while Kafka is
 * away and a request's thread must not. What Kafka does not take is sent again, unchanged, until it does. Meanwhile
 * the counts of the requests without a valid token go on growing in memory, so an outage costs none of them.
 *
 * <p>Stops after the web server (a lower phase than Spring Boot's) and before the producer, so the last refusals are
 * sent too, if Kafka takes them within the time a shutdown has.
 */
final class RefusalPublisher implements SmartLifecycle {

    private static final Logger LOG = LoggerFactory.getLogger(RefusalPublisher.class);
    private static final int BATCH_SIZE = 500;
    private static final Duration ROUND_INTERVAL = Duration.ofMillis(500);
    private static final int BETWEEN_PRODUCER_AND_WEB_SERVER = 0;

    private final RefusalRecorder recorder;
    private final RefusalMessages messages;
    private final RefusalSender sender;
    private final RefusalMetrics metrics;
    private final RefusalProperties properties;
    private final ThreadPoolTaskScheduler thread = new ThreadPoolTaskScheduler();
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicReference<Future<?>> rounds = new AtomicReference<>();
    /** The fields below are read and written on the publisher's thread only. */
    private List<RefusalMessage> notSent = List.of();
    private long lastSummary = System.nanoTime();
    private long lastFailure;

    RefusalPublisher(RefusalRecorder recorder, RefusalMessages messages, RefusalSender sender, RefusalMetrics metrics,
                     RefusalProperties properties) {
        this.recorder = recorder;
        this.messages = messages;
        this.sender = sender;
        this.metrics = metrics;
        this.properties = properties;
        thread.setPoolSize(1);
        thread.setThreadNamePrefix("refused-requests-");
        thread.setDaemon(true);
    }

    /** The scheduler logs a round that fails unexpectedly and goes on with the next one. */
    @Override
    public void start() {
        thread.initialize();
        rounds.set(thread.scheduleWithFixedDelay(this::publishRound, ROUND_INTERVAL));
        running.set(true);
    }

    /** Interrupts a send that blocks, tries everything that waits once more, and counts what Kafka does not take. */
    @Override
    public void stop() {
        rounds.get().cancel(true);
        Future<?> lastRound = thread.submit(this::publishTheRest);
        try {
            lastRound.get(properties.shutdownDrain().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException notFinished) {
            LOG.warn("The last refused requests are not sent yet: errorType={}",
                    notFinished.getClass().getSimpleName());
            lastRound.cancel(true);
        } catch (InterruptedException interrupted) {
            restoreInterrupt();
        }
        thread.setWaitForTasksToCompleteOnShutdown(true);
        thread.setAwaitTerminationMillis(properties.shutdownDrain().toMillis());
        thread.shutdown();
        running.set(false);
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public int getPhase() {
        return BETWEEN_PRODUCER_AND_WEB_SERVER;
    }

    private void publishRound() {
        if (notSent.isEmpty() || hasPassed(properties.retryPause(), lastFailure)) {
            publishWhatWaits();
        }
    }

    private void publishWhatWaits() {
        List<RefusalMessage> next = notSent.isEmpty() ? nextMessages() : notSent;
        while (!next.isEmpty()) {
            notSent = sender.send(next);
            next = notSent.isEmpty() ? nextMessages() : List.of();
        }
        if (!notSent.isEmpty()) {
            lastFailure = System.nanoTime();
            metrics.sendFailed();
        }
    }

    private List<RefusalMessage> nextMessages() {
        List<RefusalMessage> next = new ArrayList<>(requests(BATCH_SIZE));
        if (hasPassed(properties.summaryInterval(), lastSummary)) {
            lastSummary = System.nanoTime();
            next.addAll(summaries());
        }
        return next;
    }

    private void publishTheRest() {
        List<RefusalMessage> rest = new ArrayList<>(notSent);
        rest.addAll(requests(properties.queueCapacity()));
        rest.addAll(summaries());
        if (rest.isEmpty()) {
            return;
        }
        int lost = sender.send(rest).stream().mapToInt(RefusalMessage::refusals).sum();
        if (lost > 0) {
            metrics.lost(lost);
            LOG.error("Refused requests lost, the gateway stopped before Kafka took them: requests={}", lost);
        }
    }

    private List<RefusalMessage> requests(int limit) {
        return recorder.takeRequests(limit).stream().map(messages::of).toList();
    }

    private List<RefusalMessage> summaries() {
        return recorder.takeSummaries().stream().map(messages::of).toList();
    }

    private static boolean hasPassed(Duration interval, long sinceNanos) {
        return System.nanoTime() - sinceNanos >= interval.toNanos();
    }

    @SuppressWarnings("PMD.DoNotUseThreads") // Interrupted while waiting: the caller has to see it.
    private static void restoreInterrupt() {
        Thread.currentThread().interrupt();
    }
}
