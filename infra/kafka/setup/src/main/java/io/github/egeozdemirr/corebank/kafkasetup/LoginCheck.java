package io.github.egeozdemirr.corebank.kafkasetup;

/** Whether Kafka lets a user in with a password. */
@FunctionalInterface
interface LoginCheck {

    boolean accepts(ServiceUser user);
}
