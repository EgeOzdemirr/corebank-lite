package io.github.egeozdemirr.corebank.aml.infrastructure.casework;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How alerts are triaged (ADR-0032).
 *
 * @param dismissalReviewPercent the share of dismissed alerts a supervisor reviews (K10)
 */
@ConfigurationProperties("corebank.aml.casework")
public record CaseworkProperties(int dismissalReviewPercent) {

    static final int ALL = 100;

    public CaseworkProperties {
        if (dismissalReviewPercent < 1 || dismissalReviewPercent > ALL) {
            throw new IllegalArgumentException("corebank.aml.casework.dismissal-review-percent is from 1 to 100");
        }
    }
}
