package io.github.egeozdemirr.corebank.audit.domain.subject;

/** Why the subjects of an audit record are not, or not all, known. */
public enum UnindexedReason {

    /** The message cannot be decrypted or parsed: its key is gone, or the stored bytes are no message. */
    UNREADABLE,

    /** No rule says which fields of this event type name a subject. */
    UNKNOWN_EVENT_TYPE,

    /** A field that names a subject holds something that is no id. */
    INVALID_ID
}
