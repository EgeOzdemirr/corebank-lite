package io.github.egeozdemirr.corebank.audit.api;

import io.github.egeozdemirr.corebank.audit.application.AuditRecordFilter;
import io.github.egeozdemirr.corebank.audit.domain.subject.Subject;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;

/** The query parameters that restrict the list of audit records; each may be left out, a subject only as a whole. */
public record AuditRecordFilterRequest(
        @Pattern(regexp = CORRELATION_ID_FORMAT) String correlationId,
        @Pattern(regexp = EVENT_TYPE_FORMAT) String eventType,
        @Schema(description = "What the records are about; needs subjectId") SubjectType subjectType,
        @Schema(description = "The id of what the records are about, a UUID; needs subjectType")
        @Pattern(regexp = UUID_FORMAT) String subjectId) {

    /** The correlation ids the gateway lets through (ADR-0015), so a filter value is safe to store. */
    static final String CORRELATION_ID_FORMAT = "^[A-Za-z0-9._:-]{1,64}$";
    private static final String EVENT_TYPE_FORMAT = "^[A-Za-z]{1,64}$";
    /** Written out: {@link UUID#fromString} takes shorter texts too and would search for another id. */
    private static final String UUID_FORMAT = "^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$";

    @Hidden
    @AssertTrue(message = "subjectType and subjectId belong together")
    public boolean isSubjectWhole() {
        return (subjectType == null) == (subjectId == null);
    }

    AuditRecordFilter toFilter() {
        return new AuditRecordFilter(correlationId, eventType,
                subjectId == null ? null : new Subject(subjectType, UUID.fromString(subjectId)));
    }
}
