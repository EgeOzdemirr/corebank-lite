package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import io.github.egeozdemirr.corebank.crypto.KeyedHash;
import org.springframework.stereotype.Component;

/**
 * The keyed hashes the subject index holds in place of ids (ADR-0039): equal subjects have equal tags, and whoever
 * reads the table without the key learns no id from it. The type is part of the hash, so an account and a case with
 * the same id differ.
 */
@Component
public class SubjectTags {

    private static final String SEPARATOR = ":";
    /** No subject's text: a type's name has no small letters. */
    private static final String KEY_CHECK = "key-check";

    private final KeyedHash subjectIndex;

    SubjectTags(KeyedHash subjectIndex) {
        this.subjectIndex = subjectIndex;
    }

    public byte[] of(Subject subject) {
        return subjectIndex.of(subject.type().name() + SEPARATOR + subject.id());
    }

    /** The hash of a fixed text: another key gives another one. */
    public byte[] keyCheck() {
        return subjectIndex.of(KEY_CHECK);
    }
}
