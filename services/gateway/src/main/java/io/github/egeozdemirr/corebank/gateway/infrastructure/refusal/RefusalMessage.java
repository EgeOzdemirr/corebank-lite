package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

/**
 * An event ready to be sent. It is built once, so a message sent again after a failure has the same event id and the
 * audit trail recognises it.
 *
 * @param refusals how many refused requests it stands for
 */
record RefusalMessage(String key, String value, int refusals) {
}
