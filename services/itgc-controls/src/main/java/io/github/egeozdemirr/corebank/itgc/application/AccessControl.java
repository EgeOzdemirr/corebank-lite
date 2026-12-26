package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.access.AccessEvaluation;
import io.github.egeozdemirr.corebank.itgc.domain.access.HrRoster;
import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import io.github.egeozdemirr.corebank.itgc.domain.access.TitleRoles;
import io.github.egeozdemirr.corebank.itgc.domain.access.UnusedAfter;
import io.github.egeozdemirr.corebank.itgc.domain.access.UseOfAccounts;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReciprocalApprovals;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewScope;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * ITGC-AR-01: every account belongs to somebody who works here, is used, and holds what its owner's title needs; what a
 * reviewer decided to remove is gone, and no two people approved each other (ADR-0033). Who used an account comes from
 * the logins on record: without them, or with fewer days of them than the test looks back, that one test has no answer,
 * and the others stand.
 */
@Service
class AccessControl implements ItgcControl {

    private static final ControlId ID = new ControlId("ITGC-AR-01");
    private static final int VERSION = 3;

    private final HrRoster roster;
    private final TitleRoles titleRoles;
    private final PeopleDirectory directory;
    private final LoginRecords logins;
    private final AccessReviews reviews;
    private final UnusedAfter unusedAfter;
    private final Clock clock;

    AccessControl(ReviewScope standard, PeopleDirectory directory, LoginRecords logins, AccessReviews reviews,
                  UnusedAfter unusedAfter, Clock clock) {
        this.roster = standard.roster();
        this.titleRoles = standard.titleRoles();
        this.directory = directory;
        this.logins = logins;
        this.reviews = reviews;
        this.unusedAfter = unusedAfter;
        this.clock = clock;
    }

    @Override
    public ControlDefinition definition() {
        return new ControlDefinition(ID, VERSION, "hr-roster " + roster.version() + " title-roles "
                + titleRoles.version() + " unused-after " + unusedAfter.inWords());
    }

    @Override
    public String title() {
        return "Every account belongs to somebody who needs it";
    }

    @Override
    public Examination examine() {
        List<PersonAccount> people = directory.people();
        return new AccessEvaluation(roster, titleRoles).examine(people, useOf(people)).and(notRemoved(people))
                .and(new ReciprocalApprovals(reviews.standingApprovals()).among(people));
    }

    /** What a reviewer decided to remove and nobody removed: a recommendation alone changes no access. */
    private List<Finding> notRemoved(List<PersonAccount> people) {
        return reviews.recommendedRemovals().stream().flatMap(removal -> people.stream()
                .filter(removal::isOutstandingFor).map(removal::about)).toList();
    }

    private UseOfAccounts useOf(List<PersonAccount> people) {
        Instant since = clock.instant().minus(unusedAfter.period());
        try {
            if (logins.observedSince().isAfter(since)) {
                return new UseOfAccounts.Unknown(UnavailableReason.OBSERVED_TOO_SHORT);
            }
            return new UseOfAccounts.Known(unusedAfter, since, people.stream()
                    .map(PersonAccount::id).filter(id -> logins.loggedInSince(id, since))
                    .collect(Collectors.toUnmodifiableSet()));
        } catch (SourceUnavailableException unavailable) {
            return new UseOfAccounts.Unknown(unavailable.reason());
        }
    }
}
