package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewStatus;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewedAccount;
import java.time.Instant;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** An access review with every account and what was decided about it; a null decision is still to be made. */
record AccessReviewResponse(UUID id, ReviewStatus status, String openedBy, Instant openedAt,
                            List<Account> accounts) {

    static AccessReviewResponse from(AccessReview review) {
        return new AccessReviewResponse(review.id(), review.status(), review.openedBy(), review.openedAt(),
                review.accounts().stream().map(account -> Account.from(account, review)).toList());
    }

    /** The account as it was when the review was opened; employee and title are null if it is nobody's. */
    record Account(String accountId, String login, boolean enabled, List<String> realmRoles,
                   @Nullable String employeeId, @Nullable String title, @Nullable AccessDecisionResponse decision) {

        static Account from(ReviewedAccount account, AccessReview review) {
            return new Account(account.id(), account.subject().name(), account.enabled(),
                    List.copyOf(new TreeSet<>(account.realmRoles())), account.employeeId(), account.title(),
                    review.decisionOn(account.id()).map(AccessDecisionResponse::from).orElse(null));
        }
    }
}
