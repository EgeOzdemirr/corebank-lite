package io.github.egeozdemirr.corebank.notification.application.port;

import io.github.egeozdemirr.corebank.notification.domain.notification.Notification;

/** The record of sent notifications: identifiers only, no address and no text. */
public interface NotificationLog {

    void record(Notification notification);
}
