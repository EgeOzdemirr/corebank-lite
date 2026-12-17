package io.github.egeozdemirr.corebank.generator.domain;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.AccountOpening;
import io.github.egeozdemirr.corebank.generator.domain.SyntheticEvent.TransferPosting;
import io.github.egeozdemirr.corebank.generator.support.FixedNames;
import io.github.egeozdemirr.corebank.generator.support.TestSettings;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class TrafficGeneratorTest {

    private static final GeneratedTraffic TRAFFIC = generate(TestSettings.SEED);
    private static final Map<EventId, SyntheticEvent> BY_ID = TRAFFIC.events().stream()
            .collect(Collectors.toMap(SyntheticEvent::eventId, Function.identity()));

    @Test
    void theSameSeed_givesTheSameTraffic() {
        assertThat(generate(TestSettings.SEED)).isEqualTo(TRAFFIC);
    }

    @Test
    void anotherSeed_givesOtherTraffic() {
        assertThat(generate(TestSettings.SEED + 1).events().getFirst().eventId())
                .isNotEqualTo(TRAFFIC.events().getFirst().eventId());
    }

    @ParameterizedTest
    @EnumSource(SuspiciousPattern.class)
    void eachPattern_isLabelledAsOftenAsConfigured(SuspiciousPattern pattern) {
        assertThat(labels(pattern, Expectation.SUSPICIOUS)).hasSize(TestSettings.INSTANCES);
        assertThat(labels(pattern, Expectation.NEAR_MISS)).hasSize(TestSettings.NEAR_MISSES);
    }

    @Test
    void labels_nameTransfersOfTheirSubject_andEachSubjectOnce() {
        for (Label label : TRAFFIC.labels()) {
            assertThat(label.eventIds()).allSatisfy(eventId -> assertThat(involves(posting(eventId),
                    label.subject())).as(label.pattern().name()).isTrue());
        }
        assertThat(TRAFFIC.labels()).extracting(Label::subject).doesNotHaveDuplicates();
    }

    @Test
    void structuring_staysJustUnderTheThresholdWithinADay_andANearMissSpreadsOut() {
        BigDecimal lowest = TestSettings.APPROVAL_THRESHOLD.multiply(TestSettings.BAND_FROM);
        for (Label label : labels(SuspiciousPattern.STRUCTURING, Expectation.SUSPICIOUS)) {
            List<TransferPosting> postings = postings(label);
            assertThat(postings).hasSize(TestSettings.STRUCTURING_TRANSFERS).allSatisfy(posting -> {
                assertThat(posting.source().accountId()).isEqualTo(label.subject());
                assertThat(posting.amount().amount()).isBetween(lowest, TestSettings.APPROVAL_THRESHOLD);
                assertThat(posting.checker()).isEmpty();
            });
            assertThat(Duration.between(label.from(), label.until())).isLessThan(TestSettings.STRUCTURING_WITHIN);
        }
        for (Label label : labels(SuspiciousPattern.STRUCTURING, Expectation.NEAR_MISS)) {
            List<TransferPosting> postings = postings(label);
            for (int index = 1; index < postings.size(); index++) {
                assertThat(Duration.between(postings.get(index - 1).occurredAt(), postings.get(index).occurredAt()))
                        .isEqualTo(TestSettings.STRUCTURING_NEAR_MISS_INTERVAL);
            }
        }
    }

    @Test
    void passThrough_sendsMostOfWhatArrivedWithinHours_andANearMissDaysLater() {
        for (Label label : labels(SuspiciousPattern.PASS_THROUGH, Expectation.SUSPICIOUS)) {
            TransferPosting in = postings(label).getFirst();
            TransferPosting out = postings(label).getLast();
            assertThat(in.target().accountId()).isEqualTo(label.subject());
            assertThat(out.source().accountId()).isEqualTo(label.subject());
            assertThat(Duration.between(in.occurredAt(), out.occurredAt()))
                    .isPositive().isLessThanOrEqualTo(TestSettings.PASS_THROUGH_DELAY);
            assertThat(out.amount().amount())
                    .isGreaterThanOrEqualTo(in.amount().amount().multiply(TestSettings.OUTGOING_RATIO_FROM)
                            .setScale(2, RoundingMode.HALF_EVEN))
                    .isLessThanOrEqualTo(in.amount().amount());
        }
        for (Label label : labels(SuspiciousPattern.PASS_THROUGH, Expectation.NEAR_MISS)) {
            assertThat(Duration.between(label.from(), label.until()))
                    .isEqualTo(TestSettings.PASS_THROUGH_NEAR_MISS_DELAY);
        }
    }

    @Test
    void dormantAccount_wasQuietLongEnough_andANearMissNot() {
        for (Label label : labels(SuspiciousPattern.DORMANT_ACCOUNT, Expectation.SUSPICIOUS)) {
            assertThat(quietBefore(label)).isGreaterThanOrEqualTo(TestSettings.QUIET);
            assertLarge(postings(label).getFirst());
        }
        for (Label label : labels(SuspiciousPattern.DORMANT_ACCOUNT, Expectation.NEAR_MISS)) {
            assertThat(quietBefore(label)).isLessThanOrEqualTo(TestSettings.NEAR_MISS_QUIET).isPositive();
        }
    }

    @Test
    void newAccount_sendsALargeAmountWithinDaysOfOpening_andANearMissLater() {
        for (Label label : labels(SuspiciousPattern.NEW_ACCOUNT, Expectation.SUSPICIOUS)) {
            TransferPosting large = postings(label).getFirst();
            assertThat(Duration.between(large.source().openedAt(), large.occurredAt()))
                    .isPositive().isLessThanOrEqualTo(TestSettings.NEW_ACCOUNT_WITHIN);
            assertLarge(large);
            assertThat(opening(label.subject()).occurredAt()).isAfterOrEqualTo(TestSettings.START);
        }
        for (Label label : labels(SuspiciousPattern.NEW_ACCOUNT, Expectation.NEAR_MISS)) {
            TransferPosting large = postings(label).getFirst();
            assertThat(Duration.between(large.source().openedAt(), large.occurredAt()))
                    .isEqualTo(TestSettings.NEW_ACCOUNT_NEAR_MISS_AFTER);
        }
    }

    @Test
    void eachAccountsEvents_arePublishedInTheOrderTheyOccurred_whileTheTopicsInterleave() {
        Map<AccountId, Instant> lastOccurrence = new HashMap<>();
        boolean outOfOrderAcrossAccounts = false;
        Instant latest = Instant.MIN;
        for (SyntheticEvent event : TRAFFIC.events()) {
            Instant previous = lastOccurrence.put(event.partitionKey(), event.occurredAt());
            assertThat(previous == null || !event.occurredAt().isBefore(previous)).isTrue();
            outOfOrderAcrossAccounts |= event.occurredAt().isBefore(latest);
            latest = latest.isAfter(event.occurredAt()) ? latest : event.occurredAt();
        }
        assertThat(outOfOrderAcrossAccounts).isTrue();
    }

    @Test
    void eachAccount_isOpenedBeforeItsTransfers_andTransfersAboveTheThresholdNameAnotherChecker() {
        Map<AccountId, Instant> openedAt = new HashMap<>();
        for (SyntheticEvent event : TRAFFIC.events()) {
            assertThat(event.actor().value()).doesNotStartWith("system:");
            switch (event) {
                case AccountOpening opening -> openedAt.put(opening.account().accountId(), opening.occurredAt());
                case TransferPosting posting -> {
                    assertThat(posting.occurredAt()).isAfter(posting.source().openedAt());
                    assertThat(posting.checker().isPresent())
                            .isEqualTo(posting.amount().isGreaterThan(TestSettings.APPROVAL_THRESHOLD));
                    assertThat(posting.checker()).isNotEqualTo(Optional.of(posting.maker()));
                }
            }
        }
        assertThat(openedAt).hasSize((int) TRAFFIC.events().stream().filter(AccountOpening.class::isInstance)
                .count());
    }

    private static GeneratedTraffic generate(long seed) {
        return new TrafficGenerator().generate(TestSettings.withSeed(seed), new FixedNames());
    }

    private static List<Label> labels(SuspiciousPattern pattern, Expectation expectation) {
        return TRAFFIC.labels().stream()
                .filter(label -> label.pattern() == pattern && label.expectation() == expectation).toList();
    }

    private static List<TransferPosting> postings(Label label) {
        return label.eventIds().stream().map(TrafficGeneratorTest::posting).toList();
    }

    private static TransferPosting posting(EventId eventId) {
        return (TransferPosting) BY_ID.get(eventId);
    }

    private static AccountOpening opening(AccountId accountId) {
        return TRAFFIC.events().stream().filter(AccountOpening.class::isInstance).map(AccountOpening.class::cast)
                .filter(opening -> opening.account().accountId().equals(accountId)).findFirst().orElseThrow();
    }

    private static boolean involves(TransferPosting posting, AccountId account) {
        return posting.source().accountId().equals(account) || posting.target().accountId().equals(account);
    }

    /** How long the subject had no transfer at all before the labelled one. */
    private static Duration quietBefore(Label label) {
        TransferPosting large = postings(label).getFirst();
        List<TransferPosting> earlier = new ArrayList<>();
        TRAFFIC.events().stream().filter(TransferPosting.class::isInstance).map(TransferPosting.class::cast)
                .filter(posting -> involves(posting, label.subject()) && posting.occurredAt()
                        .isBefore(large.occurredAt()))
                .forEach(earlier::add);
        Instant lastActivity = earlier.stream().map(TransferPosting::occurredAt).max(Comparator.naturalOrder())
                .orElseThrow();
        return Duration.between(lastActivity, large.occurredAt());
    }

    private static void assertLarge(TransferPosting posting) {
        assertThat(posting.amount().amount()).isBetween(TestSettings.LARGE_FROM, TestSettings.LARGE_TO);
    }
}
