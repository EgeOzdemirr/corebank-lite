package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.application.SubjectIndexBuild;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;

/** Writes that the subject index was built as a message of the form every other record's has. */
public interface SubjectIndexMessages {

    String messageOf(EventEnvelope envelope, SubjectIndexBuild build);
}
