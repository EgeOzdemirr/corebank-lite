package io.github.egeozdemirr.corebank.audit.api;

import io.github.egeozdemirr.corebank.audit.application.AuditRecordView;
import io.github.egeozdemirr.corebank.audit.application.PageResult;
import java.util.List;

/** One page of audit records, newest first. */
public record AuditRecordPageResponse(List<AuditRecordResponse> records, int page, int size, long totalRecords) {

    public AuditRecordPageResponse {
        records = List.copyOf(records);
    }

    static AuditRecordPageResponse from(PageResult<AuditRecordView> result) {
        return new AuditRecordPageResponse(result.items().stream().map(AuditRecordResponse::from).toList(),
                result.page(), result.size(), result.totalItems());
    }
}
