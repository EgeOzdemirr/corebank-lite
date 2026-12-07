package io.github.egeozdemirr.corebank.notification.application;

import io.github.egeozdemirr.corebank.notification.application.port.ContactDirectory;
import io.github.egeozdemirr.corebank.notification.application.port.NotificationLog;
import io.github.egeozdemirr.corebank.notification.application.port.ProcessedEvents;
import io.github.egeozdemirr.corebank.notification.domain.notification.Contact;
import io.github.egeozdemirr.corebank.notification.domain.notification.Notification;
import io.github.egeozdemirr.corebank.notification.domain.notification.NotificationTemplate;
import io.github.egeozdemirr.corebank.notification.domain.notification.OutgoingMessage;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferOutcome;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tells the account holders how a transfer ended: a posted transfer notifies the sender and the beneficiary, a failed
 * one only the sender, a reversed one both again (the sender got the money back, the beneficiary lost it). The
 * channels per message come from {@link NotificationPolicy}.
 *
 * <p>One transaction marks the event as processed and records every notification; a redelivered event stops at the
 * first step. Sending happens inside that transaction: if a send fails, nothing is recorded and the event is retried,
 * so a message sent before the failure can go out twice under the same notification id (at least once, ADR-0010).
 */
@Service
public class NotifyTransferOutcomeService {

    private static final Logger LOG = LoggerFactory.getLogger(NotifyTransferOutcomeService.class);

    private final ProcessedEvents processedEvents;
    private final ContactDirectory contactDirectory;
    private final NotificationLog notificationLog;
    private final NotificationSenders senders;
    private final NotificationPolicy policy;
    private final Clock clock;

    public NotifyTransferOutcomeService(ProcessedEvents processedEvents, ContactDirectory contactDirectory,
                                        NotificationLog notificationLog, NotificationSenders senders,
                                        NotificationPolicy policy, Clock clock) {
        this.processedEvents = processedEvents;
        this.contactDirectory = contactDirectory;
        this.notificationLog = notificationLog;
        this.senders = senders;
        this.policy = policy;
        this.clock = clock;
    }

    @Transactional
    public NotificationOutcome notifyHolders(TransferOutcome outcome) {
        if (!processedEvents.markProcessed(outcome.eventId(), clock.instant())) {
            LOG.info("Transfer outcome already notified, delivery ignored: eventId={} transferId={}",
                    outcome.eventId(), outcome.transferId());
            return NotificationOutcome.DUPLICATE;
        }
        NotificationTemplate.forOutcome(outcome.outcome()).forEach(template -> sendAll(outcome, template));
        return NotificationOutcome.NOTIFIED;
    }

    private void sendAll(TransferOutcome outcome, NotificationTemplate template) {
        Contact contact = contactDirectory.contactOf(template.recipientRole().partyOf(outcome).accountId());
        String body = template.render(outcome);
        policy.channelsFor(template).forEach(channel -> {
            Notification notification = Notification.of(outcome, template, channel, clock.instant());
            notificationLog.record(notification);
            senders.senderFor(channel).send(new OutgoingMessage(notification, contact.addressFor(channel), body));
        });
    }
}
