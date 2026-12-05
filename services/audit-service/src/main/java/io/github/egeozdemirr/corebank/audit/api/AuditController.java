package io.github.egeozdemirr.corebank.audit.api;

import io.github.egeozdemirr.corebank.audit.application.VerifyAuditChainService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Audit trail endpoints. A broken chain is a finding, not a failed request: verification answers 200 either way and
 * the body says which (ADR-0011).
 */
@RestController
@SecurityScheme(name = AuditController.BEARER_TOKEN, type = SecuritySchemeType.HTTP, scheme = "bearer",
        bearerFormat = "JWT")
@SecurityRequirement(name = AuditController.BEARER_TOKEN)
@RequestMapping(AuditController.BASE_PATH)
public class AuditController {

    static final String BASE_PATH = "/audit";
    static final String BEARER_TOKEN = "bearerToken";

    private final VerifyAuditChainService verifyAuditChainService;

    public AuditController(VerifyAuditChainService verifyAuditChainService) {
        this.verifyAuditChainService = verifyAuditChainService;
    }

    @Operation(summary = "Verify the whole audit hash chain and report the first break, if any (role AUDIT_READ)")
    @GetMapping("/verify")
    public ChainVerificationResponse verify() {
        return ChainVerificationResponse.from(verifyAuditChainService.verify());
    }
}
