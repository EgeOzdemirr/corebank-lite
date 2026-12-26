package io.github.egeozdemirr.corebank.itgc.infrastructure.pack;

import io.github.egeozdemirr.corebank.itgc.application.PeriodEvidence;
import io.github.egeozdemirr.corebank.itgc.application.TrackedFinding;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult.Concluded;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessDecision;
import io.github.egeozdemirr.corebank.itgc.domain.review.AccessReview;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewVerdict;
import io.github.egeozdemirr.corebank.itgc.domain.review.ReviewedAccount;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedMap;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The pack's encrypted file: whom or what each finding is about, the samples and evidence of the latest runs, and the
 * access reviews with accounts and reasons (ADR-0034). A subject's id, a finding's matter and a test's facts can each
 * hold a login, so all of them are here and none is in a readable file, whatever the control.
 */
record PeopleFile(UUID packId, List<FoundSubject> findings, List<ExaminedRun> runs, List<Review> accessReviews) {

    static final String PATH = "people.json.enc";
    static final String PART = "PEOPLE";

    PeopleFile {
        findings = List.copyOf(findings);
        runs = List.copyOf(runs);
        accessReviews = List.copyOf(accessReviews);
    }

    static PeopleFile of(PeriodEvidence evidence) {
        return new PeopleFile(evidence.packId(), subjectsOf(evidence.findings()),
                evidence.latestConcluded().stream().map(ExaminedRun::of).toList(),
                evidence.accessReviews().stream().map(Review::of).toList());
    }

    /** The numbers are those of findings.csv. */
    private static List<FoundSubject> subjectsOf(List<TrackedFinding> findings) {
        List<FoundSubject> subjects = new ArrayList<>();
        for (TrackedFinding tracked : findings) {
            subjects.add(new FoundSubject(subjects.size() + 1, tracked.finding().code(),
                    tracked.finding().subject().id(), tracked.finding().subject().name(),
                    tracked.finding().matter()));
        }
        return subjects;
    }

    record FoundSubject(int finding, String code, String subjectId, String subjectName, String matter) {
    }

    record ExaminedRun(UUID runId, String controlId, List<Item> sample, List<Line> evidence) {

        ExaminedRun {
            sample = List.copyOf(sample);
            evidence = List.copyOf(evidence);
        }

        static ExaminedRun of(ControlRun run) {
            Concluded concluded = (Concluded) run.result();
            return new ExaminedRun(run.id(), run.control().id().value(),
                    concluded.sample().items().stream().map(Item::of).toList(),
                    concluded.evidence().stream().map(line -> new Line(line.kind(), Item.of(line.item()))).toList());
        }
    }

    record Item(String subjectId, String subjectName, SortedMap<String, String> facts) {

        static Item of(ExaminedItem item) {
            return new Item(item.subject().id(), item.subject().name(), item.facts());
        }
    }

    record Line(String kind, Item item) {
    }

    record Review(UUID reviewId, Instant openedAt, String openedBy, List<Account> accounts) {

        Review {
            accounts = List.copyOf(accounts);
        }

        static Review of(AccessReview review) {
            return new Review(review.id(), review.openedAt(), review.openedBy(), review.accounts().stream()
                    .map(account -> Account.of(account, review.decisionOn(account.id()).orElse(null))).toList());
        }
    }

    /** The employee is null if the human resources list knows none, and the decision until somebody decides. */
    record Account(String accountId, String login, boolean enabled, List<String> realmRoles,
                   @Nullable String employeeId, @Nullable String title, @Nullable Decision decision) {

        Account {
            realmRoles = List.copyOf(realmRoles);
        }

        static Account of(ReviewedAccount account, @Nullable AccessDecision decision) {
            return new Account(account.id(), account.subject().name(), account.enabled(),
                    account.realmRoles().stream().sorted().toList(), account.employeeId(), account.title(),
                    decision == null ? null : Decision.of(decision));
        }
    }

    record Decision(ReviewVerdict verdict, String reason, String decidedBy, Instant decidedAt) {

        static Decision of(AccessDecision decision) {
            return new Decision(decision.verdict(), decision.reason().text(), decision.decidedBy(),
                    decision.decidedAt());
        }
    }
}
