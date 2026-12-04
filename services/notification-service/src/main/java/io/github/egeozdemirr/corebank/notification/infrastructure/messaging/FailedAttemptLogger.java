package io.github.egeozdemirr.corebank.notification.infrastructure.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.RetryListener;

/**
 * Logs every failed attempt to notify the holders of a transfer outcome. The error handler retries silently, so
 * without this a database outage would stall the consumer without a trace. Lines carry identifiers and the error
 * type only (see {@link MessageLogFields}); the partition and offset locate the waiting message.
 */
final class FailedAttemptLogger implements RetryListener {

    private static final Logger LOG = LoggerFactory.getLogger(FailedAttemptLogger.class);

    @Override
    public void failedDelivery(ConsumerRecord<?, ?> message, @Nullable Exception exception, int deliveryAttempt) {
        LOG.warn("Transfer outcome could not be notified: eventId={} topic={} partition={} offset={} attempt={} "
                        + "errorType={}",
                MessageLogFields.eventId(message), message.topic(), message.partition(), message.offset(),
                deliveryAttempt, MessageLogFields.errorType(exception));
    }

    /** The dead-letter topic could not be reached either; the event stays in place and is tried again. */
    @Override
    public void recoveryFailed(ConsumerRecord<?, ?> message, Exception original, Exception failure) {
        LOG.error("Event could not be sent to the dead-letter topic and will be tried again: eventId={} topic={} "
                        + "partition={} offset={} errorType={}", MessageLogFields.eventId(message), message.topic(),
                message.partition(), message.offset(), MessageLogFields.errorType(failure));
    }
}
