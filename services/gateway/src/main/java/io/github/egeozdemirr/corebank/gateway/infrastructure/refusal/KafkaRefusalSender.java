package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import org.apache.kafka.common.KafkaException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Sends to {@code banking.access.refused.v1}, the only topic the gateway's Kafka user may write (ADR-0025, ADR-0036).
 * The gateway has no database and so no outbox (ADR-0007): a message counts as sent once every in-sync replica has it.
 */
final class KafkaRefusalSender implements RefusalSender {

    private static final Logger LOG = LoggerFactory.getLogger(KafkaRefusalSender.class);

    private final KafkaTemplate<String, String> kafkaTemplate;

    KafkaRefusalSender(KafkaTemplate<String, String> kafkaTemplate) {
        this.kafkaTemplate = kafkaTemplate;
    }

    @Override
    public List<RefusalMessage> send(List<RefusalMessage> messages) {
        List<CompletableFuture<?>> started = start(messages);
        List<RefusalMessage> notSent = new ArrayList<>();
        for (int index = 0; index < messages.size(); index++) {
            if (index >= started.size() || !arrived(started.get(index))) {
                notSent.add(messages.get(index));
            }
        }
        return notSent;
    }

    /**
     * Hands the messages to the producer. While Kafka is unreachable each call blocks for {@code max.block.ms}, so the
     * first one that fails ends the attempt and the rest are not tried.
     */
    private List<CompletableFuture<?>> start(List<RefusalMessage> messages) {
        List<CompletableFuture<?>> started = new ArrayList<>();
        try {
            for (RefusalMessage message : messages) {
                started.add(kafkaTemplate.send(RefusalMessages.EVENT.topic(), message.key(), message.value()));
            }
        } catch (KafkaException | org.springframework.kafka.KafkaException exception) {
            logFailure(exception);
        }
        return started;
    }

    /** Waits for the producer, which ends every send itself after {@code delivery.timeout.ms}. */
    @SuppressWarnings("PMD.DoNotUseThreads") // Interrupted by a stopping gateway: the rest of the batch has to see it.
    private static boolean arrived(CompletableFuture<?> sent) {
        try {
            sent.get();
            return true;
        } catch (ExecutionException exception) {
            logFailure(exception);
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** The error types only: a producer's message can quote the record, which names a user. */
    private static void logFailure(Exception exception) {
        Throwable root = exception;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        LOG.warn("A refused request is not recorded yet and is sent again: errorType={}",
                root.getClass().getSimpleName());
    }
}
