package io.github.egeozdemirr.corebank.audit.api;

import io.github.egeozdemirr.corebank.audit.application.AuditRecordList;
import io.github.egeozdemirr.corebank.audit.application.AuditRecordView;
import io.github.egeozdemirr.corebank.audit.application.PageResult;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** One page of audit records, newest first. */
public record AuditRecordPageResponse(
        List<AuditRecordResponse> records,
        int page,
        int size,
        long totalRecords,
        @Schema(description = "The highest sequence number of this list. Send it with the next pages: every read "
                + "adds a record, which would shift them.")
        long upTo) {

    public AuditRecordPageResponse {
        records = List.copyOf(records);
    }

    static AuditRecordPageResponse from(AuditRecordList list) {
        PageResult<AuditRecordView> result = list.page();
        return new AuditRecordPageResponse(result.items().stream().map(AuditRecordResponse::from).toList(),
                result.page(), result.size(), result.totalItems(), list.upTo());
    }
}
