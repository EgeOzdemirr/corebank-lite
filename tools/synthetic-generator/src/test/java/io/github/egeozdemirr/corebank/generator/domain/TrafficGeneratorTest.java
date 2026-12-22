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
    @EnumSource(names = {"STRUCTURING", "PASS_THROUGH", "DORMANT_ACCOUNT", "NEW_ACCOUNT", "ROUND_TRIP",
            "SANCTIONED_PARTY"})
    void eachPattern_isLabelledAsOftenAsConfigured(SuspiciousPattern pattern) {
        assertThat(labels(pattern, Expectation.SUSPICIOUS)).hasSize(TestSettings.INSTANCES);
        assertThat(labels(pattern, Expectation.NEAR_MISS)).hasSize(TestSettings.NEAR_MISSES);
        assertThat(labels(pattern, Expectation.EXPECTED_MISS)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(names = {"STRUCTURING", "PASS_THROUGH", "DORMANT_ACCOUNT", "NEW_ACCOUNT", "ROUND_TRIP",
            "SANCTIONED_PARTY"}, mode = EnumSource.Mode.EXCLUDE)
    void eachBlindSpot_isLabelledAsAnExpectedMissAsOftenAsConfigured(SuspiciousPattern blindSpot) {
        assertThat(TRAFFIC.labels()).filteredOn(label -> label.pattern() == blindSpot)
                .hasSize(TestSettings.BLIND_SPOTS)
                .allSatisfy(label -> assertThat(label.expectation()).isEqualTo(Expectation.EXPECTED_MISS));
    }

    @Test
    void labels_nameTransfersOfTheirSubjectsCustomer_orItsOpening_andEachSubjectOnce() {
        for (Label label : TRAFFIC.labels()) {
            AccountOpening subjectsOpening = opening(label.subject());
            CustomerId customer = subjectsOpening.account().customerId();
            assertThat(label.eventIds()).allSatisfy(eventId -> assertThat(
                    BY_ID.get(eventId) instanceof TransferPosting posting ? involves(posting, customer)
                            : BY_ID.get(eventId).equals(subjectsOpening))
                    .as(label.pattern().name()).isTrue());
        }
        assertThat(TRAFFIC.labels()).extracting(Label::subject).doesNotHaveDuplicates();
    }

    @Test
    void structuring_staysJustUnderTheThresholdWithinADay_andANearMissMakesFewerTransfers() {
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
            assertThat(postings(label)).hasSize(TestSettings.STRUCTURING_NEAR_MISS_TRANSFERS).allSatisfy(posting ->
                    assertThat(posting.amount().amount()).isBetween(lowest, TestSettings.APPROVAL_THRESHOLD));
            assertThat(Duration.between(label.from(), label.until())).isLessThan(TestSettings.STRUCTURING_WITHIN);
        }
    }

    @Test
    void structuringsBlindSpots_spreadTheTransfers_splitThem_orStayBelowTheBand() {
        for (Label label : labels(SuspiciousPattern.STRUCTURING_OVER_A_LONGER_WINDOW, Expectation.EXPECTED_MISS)) {
            List<TransferPosting> postings = postings(label);
            assertThat(postings).hasSize(TestSettings.STRUCTURING_TRANSFERS);
            for (int index = 1; index < postings.size(); index++) {
                assertThat(Duration.between(postings.get(index - 1).occurredAt(), postings.get(index).occurredAt()))
                        .isEqualTo(TestSettings.STRUCTURING_SPREAD_INTERVAL);
            }
        }
        for (Label label : labels(SuspiciousPattern.STRUCTURING_ACROSS_ACCOUNTS, Expectation.EXPECTED_MISS)) {
            Map<AccountId, Long> perAccount = postings(label).stream()
                    .collect(Collectors.groupingBy(posting -> posting.source().accountId(), Collectors.counting()));
            assertThat(perAccount).hasSize(TestSettings.SPLIT_ACCOUNTS).containsKey(label.subject());
            assertThat(perAccount.values()).allSatisfy(count -> assertThat(count).isLessThan(
                    (long) TestSettings.STRUCTURING_TRANSFERS));
            assertThat(Duration.between(label.from(), label.until())).isLessThan(TestSettings.STRUCTURING_WITHIN);
            assertThat(postings(label)).extracting(posting -> posting.source().customerId()).containsOnly(
                    opening(label.subject()).account().customerId());
        }
        BigDecimal belowFrom = TestSettings.APPROVAL_THRESHOLD.multiply(TestSettings.BELOW_BAND_FROM);
        BigDecimal belowTo = TestSettings.APPROVAL_THRESHOLD.multiply(TestSettings.BELOW_BAND_TO);
        for (Label label : labels(SuspiciousPattern.STRUCTURING_BELOW_THE_BAND, Expectation.EXPECTED_MISS)) {
            assertThat(postings(label)).hasSize(TestSettings.STRUCTURING_TRANSFERS).allSatisfy(posting ->
                    assertThat(posting.amount().amount()).isBetween(belowFrom, belowTo));
        }
    }

    @Test
    void passThrough_sendsMostOfWhatArrivedWithinHours_aNearMissLittleOfIt_andABlindSpotDaysLater() {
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
            BigDecimal incoming = postings(label).getFirst().amount().amount();
            assertThat(postings(label).getLast().amount().amount())
                    .isLessThanOrEqualTo(incoming.multiply(TestSettings.NEAR_MISS_RATIO_TO));
            assertThat(Duration.between(label.from(), label.until()))
                    .isLessThanOrEqualTo(TestSettings.PASS_THROUGH_DELAY);
        }
        for (Label label : labels(SuspiciousPattern.SLOW_PASS_THROUGH, Expectation.EXPECTED_MISS)) {
            assertThat(Duration.between(label.from(), label.until()))
                    .isBetween(TestSettings.SLOW_DELAY_FROM, TestSettings.SLOW_DELAY_TO);
        }
    }

    @Test
    void roundTrip_bringsMostOfItBackFromWhereItWent_aNearMissLittle_andBlindSpotsThroughAThirdAccountOrLate() {
        for (Label label : labels(SuspiciousPattern.ROUND_TRIP, Expectation.SUSPICIOUS)) {
            TransferPosting sent = postings(label).getFirst();
            TransferPosting back = postings(label).getLast();
            assertThat(sent.source().accountId()).isEqualTo(label.subject());
            assertThat(back.source().accountId()).isEqualTo(sent.target().accountId());
            assertThat(back.target().accountId()).isEqualTo(label.subject());
            assertThat(Duration.between(sent.occurredAt(), back.occurredAt()))
                    .isBetween(TestSettings.RETURN_DELAY_FROM, TestSettings.RETURN_DELAY_TO);
            assertThat(back.amount().amount())
                    .isGreaterThanOrEqualTo(sent.amount().amount().multiply(TestSettings.RETURNED_RATIO_FROM)
                            .setScale(2, RoundingMode.HALF_EVEN))
                    .isLessThanOrEqualTo(sent.amount().amount());
        }
        for (Label label : labels(SuspiciousPattern.ROUND_TRIP, Expectation.NEAR_MISS)) {
            BigDecimal sent = postings(label).getFirst().amount().amount();
            assertThat(postings(label).getLast().amount().amount())
                    .isLessThanOrEqualTo(sent.multiply(TestSettings.NEAR_MISS_RATIO_TO));
        }
        for (Label label : labels(SuspiciousPattern.ROUND_TRIP_THROUGH_A_THIRD_ACCOUNT, Expectation.EXPECTED_MISS)) {
            TransferPosting sent = postings(label).getFirst();
            TransferPosting back = postings(label).getLast();
            assertThat(postings(label)).hasSize(2);
            assertThat(sent.source().accountId()).isEqualTo(label.subject());
            assertThat(back.target().accountId()).isEqualTo(label.subject());
            assertThat(back.source().accountId()).isNotEqualTo(sent.target().accountId())
                    .isNotEqualTo(label.subject());
            assertThat(TRAFFIC.events()).anySatisfy(event -> assertThat(event).isInstanceOfSatisfying(
                    TransferPosting.class, hop -> {
                        assertThat(hop.source().accountId()).isEqualTo(sent.target().accountId());
                        assertThat(hop.target().accountId()).isEqualTo(back.source().accountId());
                    }));
        }
        for (Label label : labels(SuspiciousPattern.SLOW_ROUND_TRIP, Expectation.EXPECTED_MISS)) {
            TransferPosting sent = postings(label).getFirst();
            TransferPosting back = postings(label).getLast();
            assertThat(back.source().accountId()).isEqualTo(sent.target().accountId());
            assertThat(Duration.between(sent.occurredAt(), back.occurredAt()))
                    .isBetween(TestSettings.SLOW_RETURN_DELAY_FROM, TestSettings.SLOW_RETURN_DELAY_TO);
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
        for (Label label : labels(SuspiciousPattern.LARGE_INTO_A_DORMANT_ACCOUNT, Expectation.EXPECTED_MISS)) {
            assertThat(quietBefore(label)).isGreaterThanOrEqualTo(TestSettings.QUIET);
            assertThat(postings(label).getFirst().target().accountId()).isEqualTo(label.subject());
            assertLarge(postings(label).getFirst());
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
        for (Label label : labels(SuspiciousPattern.LARGE_INTO_A_NEW_ACCOUNT, Expectation.EXPECTED_MISS)) {
            TransferPosting large = postings(label).getFirst();
            assertThat(large.target().accountId()).isEqualTo(label.subject());
            assertThat(Duration.between(large.target().openedAt(), large.occurredAt()))
                    .isPositive().isLessThanOrEqualTo(TestSettings.NEW_ACCOUNT_WITHIN);
            assertLarge(large);
        }
    }

    @Test
    void normalTraffic_startsWithTheWarmUp_whilePatternsHappenWithinThePeriod() {
        Instant warmUpStart = TestSettings.START.minus(TestSettings.WARM_UP);
        assertThat(TRAFFIC.events()).filteredOn(TransferPosting.class::isInstance)
                .anySatisfy(event -> assertThat(event.occurredAt()).isBetween(warmUpStart, TestSettings.START));
        assertThat(TRAFFIC.labels()).allSatisfy(label -> assertThat(label.from()).isAfterOrEqualTo(TestSettings.START));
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

    @Test
    void aSanctionedParty_opensAnAccountUnderAListedName_andIsPaidIntoItSoonAfter_aNearMissUnderAnotherName() {
        assertSanctionedParties(Expectation.SUSPICIOUS, "Kerem Ali Yaptırımoğlu");
        assertSanctionedParties(Expectation.NEAR_MISS, "Kerem Kumtepeli");
    }

    private static void assertSanctionedParties(Expectation expectation, String holderName) {
        for (Label label : labels(SuspiciousPattern.SANCTIONED_PARTY, expectation)) {
            AccountOpening opening = opening(label.subject());
            assertThat(opening.account().holderName()).isEqualTo(holderName);
            assertThat(label.eventIds()).hasSize(2).first().isEqualTo(opening.eventId());
            TransferPosting payment = posting(label.eventIds().getLast());
            assertThat(payment.target().accountId()).isEqualTo(label.subject());
            assertThat(Duration.between(opening.account().openedAt(), payment.occurredAt()))
                    .isPositive().isLessThanOrEqualTo(TestSettings.NEW_ACCOUNT_WITHIN);
        }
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

    private static boolean involves(TransferPosting posting, CustomerId customer) {
        return posting.source().customerId().equals(customer) || posting.target().customerId().equals(customer);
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
