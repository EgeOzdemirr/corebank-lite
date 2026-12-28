package io.github.egeozdemirr.corebank.audit.api;

import io.github.egeozdemirr.corebank.audit.application.AuditReader;
import io.github.egeozdemirr.corebank.audit.application.AuditRecordFilter;
import io.github.egeozdemirr.corebank.audit.application.AuditRecordQuery;
import io.github.egeozdemirr.corebank.audit.application.PageQuery;
import io.github.egeozdemirr.corebank.audit.application.ReadAuditRecordsService;
import io.github.egeozdemirr.corebank.audit.application.VerifyAuditChainService;
import io.github.egeozdemirr.corebank.audit.application.VerifySubjectIndexService;
import io.github.egeozdemirr.corebank.audit.domain.viewing.ReadReason;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.OptionalLong;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Audit trail endpoints, for {@code AUDIT_READ}; itgc-controls may call the two checks. A broken chain is a finding,
 * not a failed request: verification answers 200 either way and the body says which (ADR-0011), and so does the check
 * of the index by subject (ADR-0039). Records are listed with their messages masked, for a reason, and every list is
 * itself recorded in the chain (ADR-0021).
 */
@RestController
@SecurityScheme(name = AuditController.BEARER_TOKEN, type = SecuritySchemeType.HTTP, scheme = "bearer",
        bearerFormat = "JWT")
@SecurityRequirement(name = AuditController.BEARER_TOKEN)
@RequestMapping(AuditController.BASE_PATH)
public class AuditController {

    static final String BASE_PATH = "/audit";
    static final String BEARER_TOKEN = "bearerToken";
    static final int MAX_PAGE_SIZE = 100;
    private static final String DEFAULT_PAGE_SIZE = "20";
    /** The correlation ids the gateway lets through (ADR-0015), so a filter value is safe to store. */
    static final String CORRELATION_ID_FORMAT = "^[A-Za-z0-9._:-]{1,64}$";
    private static final String EVENT_TYPE_FORMAT = "^[A-Za-z]{1,64}$";

    private final VerifyAuditChainService verifyAuditChainService;
    private final VerifySubjectIndexService verifySubjectIndexService;
    private final ReadAuditRecordsService readAuditRecordsService;

    public AuditController(VerifyAuditChainService verifyAuditChainService,
                           VerifySubjectIndexService verifySubjectIndexService,
                           ReadAuditRecordsService readAuditRecordsService) {
        this.verifyAuditChainService = verifyAuditChainService;
        this.verifySubjectIndexService = verifySubjectIndexService;
        this.readAuditRecordsService = readAuditRecordsService;
    }

    @Operation(summary = "Verify the whole audit hash chain and report the first break, if any (role AUDIT_READ, "
            + "or itgc-controls)")
    @GetMapping("/verify")
    public ChainVerificationResponse verify() {
        return ChainVerificationResponse.from(verifyAuditChainService.verify());
    }

    @Operation(summary = "Compare the index by subject with the whole chain, in both directions (role AUDIT_READ, or "
            + "itgc-controls)")
    @GetMapping("/subjects/verify")
    public SubjectIndexVerificationResponse verifySubjectIndex() {
        return verifySubjectIndexService.verify().map(SubjectIndexVerificationResponse::from)
                .orElseGet(SubjectIndexVerificationResponse::notBuilt);
    }

    @Operation(summary = "List audit records newest first, with IBANs and names masked (role AUDIT_READ); the read "
            + "itself is recorded with its reason")
    @Parameter(name = AuditReaderResolver.REASON, in = ParameterIn.QUERY, required = true,
            schema = @Schema(implementation = ReadReason.class))
    @GetMapping("/records")
    public AuditRecordPageResponse listRecords(
            @Parameter(hidden = true) AuditReader reader,
            @RequestParam(required = false) @Pattern(regexp = CORRELATION_ID_FORMAT) String correlationId,
            @RequestParam(required = false) @Pattern(regexp = EVENT_TYPE_FORMAT) String eventType,
            @RequestParam(required = false) @PositiveOrZero Long upTo,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = DEFAULT_PAGE_SIZE) @Min(1) @Max(MAX_PAGE_SIZE) int size) {
        AuditRecordQuery query = new AuditRecordQuery(new AuditRecordFilter(correlationId, eventType),
                new PageQuery(page, size), upTo == null ? OptionalLong.empty() : OptionalLong.of(upTo));
        return AuditRecordPageResponse.from(readAuditRecordsService.read(query, reader));
    }
}
