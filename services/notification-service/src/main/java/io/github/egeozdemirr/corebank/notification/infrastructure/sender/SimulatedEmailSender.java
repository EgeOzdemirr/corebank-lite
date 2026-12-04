package io.github.egeozdemirr.corebank.notification.infrastructure.sender;

import io.github.egeozdemirr.corebank.notification.application.port.NotificationSender;
import io.github.egeozdemirr.corebank.notification.domain.notification.Channel;
import io.github.egeozdemirr.corebank.notification.domain.notification.OutgoingMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Stands in for an e-mail provider; see {@link SimulatedDelivery} for what is logged. */
@Component
class SimulatedEmailSender implements NotificationSender {

    private static final Logger LOG = LoggerFactory.getLogger(SimulatedEmailSender.class);

    @Override
    public Channel channel() {
        return Channel.EMAIL;
    }

    @Override
    public void send(OutgoingMessage message) {
        SimulatedDelivery.deliver(LOG, message);
    }
}
