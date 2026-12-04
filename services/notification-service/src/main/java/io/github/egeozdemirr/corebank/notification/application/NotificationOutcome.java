package io.github.egeozdemirr.corebank.notification.application;

/** What happened to a delivered transfer outcome event. */
public enum NotificationOutcome {

    /** The holders were notified as the policy says. */
    NOTIFIED,

    /** Handled by an earlier delivery; nothing was sent again. */
    DUPLICATE
}
