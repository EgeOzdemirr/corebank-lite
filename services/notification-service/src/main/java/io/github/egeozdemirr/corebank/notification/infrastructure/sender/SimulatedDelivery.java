package io.github.egeozdemirr.corebank.notification.infrastructure.sender;

import io.github.egeozdemirr.corebank.notification.domain.notification.Notification;
import io.github.egeozdemirr.corebank.notification.domain.notification.OutgoingMessage;
import org.slf4j.Logger;

/**
 * What a simulated sender does instead of delivering: one log line with the notification id, template, channel and
 * transfer id. The address, the text, IBANs and names are never logged (KVKK).
 */
final class SimulatedDelivery {

    private SimulatedDelivery() {
    }

    static void deliver(Logger log, OutgoingMessage message) {
        Notification notification = message.notification();
        log.info("Notification sent (simulated): notificationId={} template={} channel={} transferId={}",
                notification.id(), notification.template(), notification.channel(), notification.transferId());
    }
}
