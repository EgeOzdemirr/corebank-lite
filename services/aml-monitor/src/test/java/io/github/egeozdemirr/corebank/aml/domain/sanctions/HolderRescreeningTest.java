package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class HolderRescreeningTest {

    private static final Instant PUBLISHED = Instant.parse("2026-11-02T08:00:00Z");
    private static final Instant AT = Instant.parse("2026-12-23T08:00:00Z");
    private static final RuleDefinition RULE = TestRules.sanctionsScreening(1);
    private static final SanctionsListEntry PERSON = entry("SDN-1", "Kerem Ali YAPTIRIMOĞLU");
    private static final SanctionsListEntry SAME_NAME = entry("SDN-2", "Kerem Yaptırımoğlu", "Kerem Ali Yaptirimoglu");

    private final ConfiguredNameMatching matching = new ConfiguredNameMatching();
    private final ListInForce list = version("a", PERSON, SAME_NAME, entry("SDN-3", "Şehriban KARAÇALIKUŞ"));
    private final HolderRescreening rescreening = screeningWith(list);
    private final AccountHolder holder = holder("Kerem Ali Yaptırımoğlu");

    /** The best match alone would hide the second entry behind a match somebody may have decided about already. */
    @Test
    void everyEntryTheNameMatches_isAnAlertOfItsOwn_triggeredByTheOpening() {
        HolderRescreening.Result result = rescreening.screen(holder, match -> List.of(), AT);

        assertThat(result.knownMatches()).isZero();
        assertThat(result.newMatches()).extracting(alert -> alert.match().entry().value())
                .containsExactly("SDN-1", "SDN-2");
        assertThat(result.newMatches()).allSatisfy(alert -> {
            assertThat(alert.alert().accountId()).isEqualTo(holder.account());
            assertThat(alert.alert().triggeringEvents()).containsExactly(holder.opening());
            assertThat(alert.alert().transfers()).isEmpty();
            assertThat(alert.alert().detectedAt()).isEqualTo(AT);
        }).extracting(alert -> alert.alert().alertId()).doesNotHaveDuplicates();
    }

    @Test
    void aMatchAlertedOnWhileTheEntryWasTheSame_isKnown_andTheOtherOneIsRaised() {
        HolderRescreening.Result result = rescreening.screen(holder, alerted(PERSON, PERSON), AT);

        assertThat(result.knownMatches()).isOne();
        assertThat(result.newMatches()).extracting(alert -> alert.match().entry().value()).containsExactly("SDN-2");
    }

    @Test
    void anEntryDescribedDifferentlyThanWhenItWasAlertedOn_isRaisedAgain() {
        SanctionsListEntry before = entry("SDN-1", "Kerem Ali YAPTIRIMOĞLU", "Kerem Bey");

        HolderRescreening.Result result = rescreening.screen(holder, alerted(PERSON, before), AT);

        assertThat(result.knownMatches()).isZero();
        assertThat(result.newMatches()).hasSize(2);
    }

    @Test
    void anUnlistedHolder_isNoMatch() {
        HolderRescreening.Result result = rescreening.screen(holder("Deniz Kumtepeli"), match -> List.of(), AT);

        assertThat(result.newMatches()).isEmpty();
        assertThat(result.knownMatches()).isZero();
    }

    @Test
    void aRepeatedScreeningGivesTheSameAlerts_andAnotherListVersionGivesOthers() {
        List<SanctionsAlert> first = rescreening.screen(holder, match -> List.of(), AT).newMatches();
        List<SanctionsAlert> repeated = rescreening.screen(holder, match -> List.of(), AT.plusSeconds(1))
                .newMatches();
        List<SanctionsAlert> changed = screeningWith(version("b", PERSON, SAME_NAME))
                .screen(holder, match -> List.of(), AT).newMatches();

        assertThat(repeated).extracting(alert -> alert.alert().alertId())
                .containsExactlyElementsOf(first.stream().map(alert -> alert.alert().alertId()).toList());
        assertThat(changed).extracting(alert -> alert.alert().alertId())
                .doesNotContainAnyElementsOf(first.stream().map(alert -> alert.alert().alertId()).toList());
    }

    /** Whichever stores it first, detection behind by more than the settle time adds no second alert. */
    @Test
    void theOpeningsAlertsAreTheSame_whetherDetectionOrTheRescreeningFindsThem() {
        List<SanctionsAlert> detected = screeningOf(list).screen(holder.screenedAt(PUBLISHED));

        assertThat(rescreening.screen(holder, match -> List.of(), AT).newMatches())
                .extracting(alert -> alert.alert().alertId())
                .containsExactlyElementsOf(detected.stream().map(alert -> alert.alert().alertId()).toList());
    }

    @Test
    void theBasisChangesWithAListVersionOrTheRuleVersion_andWithNothingElse() {
        ScreeningBasis basis = ScreeningBasis.of(RULE, List.of(list));

        assertThat(rescreening.basis()).isEqualTo(basis);
        assertThat(ScreeningBasis.of(RULE, List.of(version("b", PERSON)))).isNotEqualTo(basis);
        assertThat(ScreeningBasis.of(TestRules.sanctionsScreening(2), List.of(list))).isNotEqualTo(basis);
    }

    @Test
    void aHolderNeverShowsTheName() {
        assertThat(holder.toString()).doesNotContain("Yaptırımoğlu", "Kerem");
    }

    private HolderRescreening screeningWith(ListInForce inForce) {
        return new HolderRescreening(screeningOf(inForce), new ListedEntries(List.of(inForce)),
                ScreeningBasis.of(RULE, List.of(inForce)));
    }

    private PartyScreening screeningOf(ListInForce inForce) {
        return new PartyScreening(RULE, new SanctionsScreening(matching.normaliser(), matching.matcher(),
                List.of(inForce)));
    }

    /** One earlier alert, raised while the list described the entry as given. */
    private Function<MatchGroupingKey, Collection<ListEntryDigest>> alerted(
            SanctionsListEntry entry, SanctionsListEntry asItWas) {
        MatchGroupingKey alerted = new MatchGroupingKey(holder.account(), SanctionsSource.OFAC_SDN, entry.entryId());
        return match -> Map.of(alerted, List.of(ListEntryDigest.of(asItWas))).getOrDefault(match, List.of());
    }

    private static AccountHolder holder(String name) {
        return new AccountHolder(new AccountId(UUID.randomUUID()), new EventId(UUID.randomUUID()),
                Currency.getInstance("TRY"), new PartyName(name));
    }

    private static SanctionsListEntry entry(String id, String... names) {
        return new SanctionsListEntry(new ListEntryId(id), PartyType.INDIVIDUAL,
                Arrays.stream(names).map(ListedName::new).toList());
    }

    private static ListInForce version(String digestCharacter, SanctionsListEntry... entries) {
        SanctionsList content = new SanctionsList(SanctionsSource.OFAC_SDN, PUBLISHED, List.of(entries));
        return new ListInForce(SanctionsListVersion.of(content, new ListDigest(digestCharacter.repeat(64)),
                "system:sanctions-list-load", PUBLISHED), content);
    }
}
