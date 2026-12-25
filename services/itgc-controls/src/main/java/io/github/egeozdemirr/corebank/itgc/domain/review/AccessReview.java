package io.github.egeozdemirr.corebank.itgc.domain.review;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * A campaign in which reviewers decide, account by account, whether each person keeps the access they have. The
 * accounts are those of the moment it was opened. Nobody decides on their own access: not on the account they are
 * logged in with, nor on another one of the same employee.
 */
public record AccessReview(UUID id, String openedBy, Instant openedAt, List<ReviewedAccount> accounts,
                           List<AccessDecision> decisions, boolean superseded) {

    public AccessReview {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(openedBy, "openedBy");
        Objects.requireNonNull(openedAt, "openedAt");
        accounts = List.copyOf(accounts);
        decisions = List.copyOf(decisions);
        if (accounts.isEmpty()) {
            throw new IllegalArgumentException("an access review needs accounts to decide on");
        }
    }

    public static AccessReview opened(UUID id, String openedBy, Instant openedAt, List<ReviewedAccount> accounts) {
        return new AccessReview(id, openedBy, openedAt, accounts, List.of(), false);
    }

    /** This review with the reviewer's decision, unless a rule refuses it. */
    public AccessReview decide(AccessDecision decision) {
        ReviewedAccount account = account(decision.accountId())
                .orElseThrow(() -> AccessReviewException.notInReview(id));
        ReviewedAccount reviewer = account(decision.decidedBy()).filter(ReviewedAccount::isAnEmployees)
                .orElseThrow(AccessReviewException::unknownReviewer);
        if (reviewer.hasTheSameOwnerAs(account)) {
            throw AccessReviewException.ownAccess();
        }
        if (decisionOn(account.id()).isPresent()) {
            throw AccessReviewException.alreadyDecided();
        }
        if (superseded) {
            throw AccessReviewException.superseded();
        }
        return new AccessReview(id, openedBy, openedAt, accounts,
                Stream.concat(decisions.stream(), Stream.of(decision)).toList(), false);
    }

    public Optional<AccessDecision> decisionOn(String accountId) {
        return decisions.stream().filter(decision -> decision.accountId().equals(accountId)).findFirst();
    }

    public ReviewStatus status() {
        return ReviewStatus.of(decisions.size() == accounts.size(), superseded);
    }

    private Optional<ReviewedAccount> account(String accountId) {
        return accounts.stream().filter(account -> account.id().equals(accountId)).findFirst();
    }
}
