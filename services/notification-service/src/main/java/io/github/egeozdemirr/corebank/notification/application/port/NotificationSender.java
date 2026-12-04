package io.github.egeozdemirr.corebank.notification.application.port;

import io.github.egeozdemirr.corebank.notification.domain.notification.Channel;
import io.github.egeozdemirr.corebank.notification.domain.notification.OutgoingMessage;

/** Delivers messages over one channel. Implementations never log or keep the address or the text. */
public interface NotificationSender {

    Channel channel();

    void send(OutgoingMessage message);
}
