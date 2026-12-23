package io.github.egeozdemirr.corebank.aml.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.application.RescreenHoldersService.Batch;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.AccountHolder;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.HolderRescreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListInForce;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedEntries;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsAlert;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsScreening;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ScreeningBasis;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.ShippedLists;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.InMemoryAccountHolders;
import io.github.egeozdemirr.corebank.aml.support.MutableClock;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import io.github.egeozdemirr.corebank.aml.support.TestWhitelist;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Storing account holders and screening them again, with the ports in memory (ADR-0031, K7). */
class RescreeningServicesTest {

    private static final Instant NOW = Instant.parse("2026-12-23T08:00:00Z");
    private static final String LISTED = TestWhitelist.listedEntry().primaryName().value();
    private static final String UNLISTED = "Deniz Kumtepeli";

    private final MutableClock clock = new MutableClock(NOW);
    private final InMemoryAccountHolders holders = new InMemoryAccountHolders();
    private final List<SanctionsAlert> raised = new ArrayList<>();
    private final RecordAccountHolderService recording = new RecordAccountHolderService(holders, clock);

    @Test
    void aRedeliveredOpening_isStoredOnce() {
        AccountHolder holder = holder(LISTED);

        assertThat(recording.record(holder)).isTrue();
        assertThat(recording.record(holder)).isFalse();
        assertThat(holders.count()).isOne();
    }

    @Test
    void everyHolderIsScreenedOnce_inBatches_andAListedOneIsAnAlert() {
        AccountHolder listed = holder(LISTED);
        List.of(holder(UNLISTED), listed, holder(UNLISTED)).forEach(recording::record);
        RescreenHoldersService rescreening = rescreening(match -> List.of());
        Instant later = NOW.plusSeconds(1);

        assertThat(rescreening.rescreen(later, 2)).isEqualTo(new Batch(2, 1, 0));
        assertThat(rescreening.rescreen(later, 2)).isEqualTo(new Batch(1, 0, 0));
        assertThat(rescreening.rescreen(later, 2)).isEqualTo(Batch.NONE);
        assertThat(raised).singleElement().satisfies(alert -> {
            assertThat(alert.alert().accountId()).isEqualTo(listed.account());
            assertThat(alert.alert().detectedAt()).isEqualTo(NOW);
        });
    }

    @Test
    void aKnownMatch_isCountedAndNotRaised() {
        recording.record(holder(LISTED));

        Batch batch = rescreening(match -> List.of(ListEntryDigest.of(TestWhitelist.listedEntry())))
                .rescreen(NOW.plusSeconds(1), 10);

        assertThat(batch).isEqualTo(new Batch(1, 0, 1));
        assertThat(raised).isEmpty();
    }

    @Test
    void aHolderStoredJustNow_waits() {
        recording.record(holder(LISTED));

        assertThat(rescreening(match -> List.of()).rescreen(NOW, 10)).isEqualTo(Batch.NONE);
        clock.advance(Duration.ofMinutes(1));
        assertThat(rescreening(match -> List.of()).rescreen(clock.instant(), 10).raised()).isOne();
    }

    private RescreenHoldersService rescreening(AlertedEntries alerted) {
        ConfiguredNameMatching matching = new ConfiguredNameMatching();
        RuleDefinition rule = TestRules.sanctionsScreening(1);
        List<ListInForce> lists = ShippedLists.inForce();
        return new RescreenHoldersService(holders, alerted, raised::add, new HolderRescreening(
                new PartyScreening(rule, new SanctionsScreening(matching.normaliser(), matching.matcher(), lists)),
                new ListedEntries(lists), ScreeningBasis.of(rule, lists)), clock);
    }

    private static AccountHolder holder(String name) {
        return new AccountHolder(new AccountId(UUID.randomUUID()), new EventId(UUID.randomUUID()),
                Currency.getInstance("TRY"), new PartyName(name));
    }
}
