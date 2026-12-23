package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.casework.CaseReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/** Turns a caller's roles into what they may open (ADR-0030): supervisors any case, auditors its notes only. */
final class CaseReaders {

    private static final String SUPERVISOR = "AML_SUPERVISOR";
    private static final String AUDITOR = "AUDIT_READ";

    private CaseReaders() {
    }

    static CaseReader ofParties(Authentication caller) {
        return new CaseReader(new StaffId(caller.getName()), hasRole(caller, SUPERVISOR));
    }

    static CaseReader ofNotes(Authentication caller) {
        return new CaseReader(new StaffId(caller.getName()), hasRole(caller, SUPERVISOR) || hasRole(caller, AUDITOR));
    }

    private static boolean hasRole(Authentication caller, String role) {
        return caller.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(role::equals);
    }
}
