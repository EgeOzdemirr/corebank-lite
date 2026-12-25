package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.application.AccessReviewService;
import io.github.egeozdemirr.corebank.itgc.application.Reviewer;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewReason;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The access review campaign (ADR-0033): reviewers open it and decide, information security on the reviewers' own
 * access; auditors read it.
 */
@RestController
@RequestMapping("/api/v1/itgc/access-reviews")
class AccessReviewController {

    private static final String DEFAULT_LIMIT = "20";
    private static final int MAX_LIMIT = 100;

    private final AccessReviewService reviews;

    AccessReviewController(AccessReviewService reviews) {
        this.reviews = reviews;
    }

    /** Opens a review over the accounts as they are now; it replaces an unfinished one. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    AccessReviewResponse open(Authentication reviewer) {
        return AccessReviewResponse.from(reviews.open(reviewer.getName()));
    }

    @GetMapping
    AccessReviewListResponse latest(@RequestParam(defaultValue = DEFAULT_LIMIT) @Min(1) @Max(MAX_LIMIT) int limit) {
        return new AccessReviewListResponse(reviews.latest(limit));
    }

    @GetMapping("/{id}")
    AccessReviewResponse get(@PathVariable UUID id) {
        return AccessReviewResponse.from(reviews.get(id));
    }

    /** Decides on one account, once and never on one's own. */
    @PostMapping("/{id}/accounts/{accountId}/decision")
    @ResponseStatus(HttpStatus.CREATED)
    AccessDecisionResponse decide(@PathVariable UUID id, @PathVariable String accountId,
                                  @Valid @RequestBody AccessDecisionRequest request, Authentication reviewer) {
        return AccessDecisionResponse.from(reviews.decide(id, accountId, request.verdict(),
                new ReviewReason(request.reason()), reviewerOf(reviewer)));
    }

    private static Reviewer reviewerOf(Authentication token) {
        return new Reviewer(token.getName(), token.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                .collect(Collectors.toUnmodifiableSet()));
    }
}
