package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.staff.DataReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/** Turns a caller's roles into what they may open (ADR-0030): supervisors any case, auditors notes only. */
final class DataReaders {

    private static final String SUPERVISOR = "AML_SUPERVISOR";
    private static final String AUDITOR = "AUDIT_READ";

    private DataReaders() {
    }

    static DataReader ofParties(Authentication caller) {
        return new DataReader(new StaffId(caller.getName()), hasRole(caller, SUPERVISOR));
    }

    static DataReader ofNotes(Authentication caller) {
        return isAuditor(caller) ? DataReader.auditor(new StaffId(caller.getName())) : ofParties(caller);
    }

    static boolean isAuditor(Authentication caller) {
        return hasRole(caller, AUDITOR);
    }

    private static boolean hasRole(Authentication caller, String role) {
        return caller.getAuthorities().stream().map(GrantedAuthority::getAuthority).anyMatch(role::equals);
    }
}
