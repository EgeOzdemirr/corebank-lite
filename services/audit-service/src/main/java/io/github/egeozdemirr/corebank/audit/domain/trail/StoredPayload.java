package io.github.egeozdemirr.corebank.audit.domain.trail;

/** The message of an audit record as stored; its kind decides the record's {@link HashFormat}. */
public sealed interface StoredPayload permits PlaintextPayload, EncryptedPayload {

    HashFormat hashFormat();
}
