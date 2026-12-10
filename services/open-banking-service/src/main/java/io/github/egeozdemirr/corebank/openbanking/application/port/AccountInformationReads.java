package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.application.InformationRead;

/**
 * The record of every account information read, answered or refused (ADR-0026: KVKK asks who read what under which
 * consent). Not an event in the audit chain: reads are many and change nothing.
 */
public interface AccountInformationReads {

    /** {@code outcome} is {@link InformationRead#SERVED} or the error code of the refusal. */
    void record(InformationRead read, String outcome);
}
