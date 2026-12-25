package io.github.egeozdemirr.corebank.itgc.domain.review;

import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;

import java.util.List;
import java.util.stream.Stream;

/**
 * Two people who each approved the other's access: neither approval is independent of the other, whichever roles they
 * hold and whichever reviews they decided in. It ends when somebody else decides on either of them.
 */
public record ReciprocalApprovals(List<StandingApproval> approvals) {

    public static final String RECIPROCAL_APPROVAL = "RECIPROCAL_APPROVAL";

    public ReciprocalApprovals {
        approvals = List.copyOf(approvals);
    }

    /** One finding for each account approved that way, of either of the two. */
    public List<Finding> among(List<PersonAccount> people) {
        return approvals.stream().filter(this::isReturned)
                .flatMap(approval -> people.stream().filter(person -> person.id().equals(approval.accountId()))
                        .map(person -> about(person, approval))).toList();
    }

    private boolean isReturned(StandingApproval approval) {
        return approvals.stream().anyMatch(approval::isReturnedBy);
    }

    /** The two in a fixed order, so the finding is the same one on both accounts and in every run. */
    private static Finding about(PersonAccount person, StandingApproval approval) {
        List<String> both = Stream.of(approval.employeeId(), approval.approvedBy()).sorted().toList();
        return new Finding(RECIPROCAL_APPROVAL, person.account().subject(),
                String.join(" and ", both) + " approved each other");
    }
}
