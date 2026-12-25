package io.github.egeozdemirr.corebank.itgc.domain.review;

import java.util.Objects;

/**
 * The latest decision on an account, where it was to keep its access.
 *
 * @param employeeId whose account it was in that review; null if nobody's
 * @param approvedBy the employee who decided
 */
public record StandingApproval(String accountId, String employeeId, String approvedBy) {

    public StandingApproval {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(approvedBy, "approvedBy");
    }

    boolean isReturnedBy(StandingApproval other) {
        return approvedBy.equals(other.employeeId) && other.approvedBy.equals(employeeId);
    }
}
