package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import static io.github.egeozdemirr.corebank.aml.support.TestRules.lira;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.support.ConfiguredNameMatching;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PartyScreeningTest {

    private static final Instant AT = Instant.parse("2026-11-02T08:00:00Z");
    private static final RuleDefinition RULE = TestRules.sanctionsScreening(1);
    private static final SanctionsListVersionId FIRST_VERSION = new SanctionsListVersionId(UUID.randomUUID());
    private static final SanctionsListVersionId SECOND_VERSION = new SanctionsListVersionId(UUID.randomUUID());

    private final ConfiguredNameMatching matching = new ConfiguredNameMatching();
    private final PartyScreening screening = new PartyScreening(RULE, new SanctionsScreening(matching.normaliser(),
            matching.matcher(), List.of(
                    inForce(FIRST_VERSION, SanctionsSource.OFAC_SDN, entry("SDN-1", "Kerem Ali YAPTIRIMOĞLU"),
                            entry("SDN-2", "Şehriban KARAÇALIKUŞ", "Sehriban KARACALIKUS"),
                            entry("SDN-3", "Kerem Ali YAPTIRIMCI")),
                    inForce(SECOND_VERSION, SanctionsSource.EU_FSF, entry("EU-7", "Kerem Ali Yaptırımoğlu")))));

    @Test
    void aListedName_isAnAlertOnItsAccount_namingItsEventTransferAndTheEntry() {
        AccountId account = new AccountId(UUID.randomUUID());
        EventId event = new EventId(UUID.randomUUID());
        TransferId transfer = new TransferId(UUID.randomUUID());

        SanctionsAlert alert = screening.screen(new ScreenedParty(event, AT, account, List.of(transfer),
                lira("12000.00"), new PartyName("Sehriban Karacalikus"))).getFirst();

        Alert raised = alert.alert();
        assertThat(raised.accountId()).isEqualTo(account);
        assertThat(raised.rule()).isEqualTo(RULE.reference());
        assertThat(raised.triggeringEvents()).containsExactly(event);
        assertThat(raised.transfers()).containsExactly(transfer);
        assertThat(raised.transferCount()).isOne();
        assertThat(raised.totalAmount()).isEqualTo(lira("12000.00"));
        assertThat(raised.thresholdAmount()).isEqualTo(lira("0.00"));
        assertThat(raised.window().from()).isEqualTo(AT).isEqualTo(raised.window().until());
        assertThat(alert.match().listVersion()).isEqualTo(FIRST_VERSION);
        assertThat(alert.match().entry()).isEqualTo(new ListEntryId("SDN-2"));
        assertThat(alert.match().similarity()).isEqualTo(Similarity.SAME);
    }

    @Test
    void everyMatchingNameIsAnAlertOfItsOwn_andThoseOnOneAccountAndEntryShareTheirGroupingKey() {
        AccountId account = new AccountId(UUID.randomUUID());
        ScreenedParty opening = party(account, "Sehriban Karacalikus");
        ScreenedParty payment = party(account, "Şehriban Karaçalıkuş");

        SanctionsAlert first = screening.screen(opening).getFirst();
        SanctionsAlert second = screening.screen(payment).getFirst();

        assertThat(first.alert().alertId()).isNotEqualTo(second.alert().alertId());
        assertThat(first.groupingKey()).isEqualTo(second.groupingKey())
                .hasToString(account + "/OFAC_SDN/SDN-2");
        assertThat(screen("Sehriban Karacalikus").getFirst().groupingKey()).isNotEqualTo(first.groupingKey());
    }

    /** A better match may be a namesake somebody whitelisted; the other entry must still be decided about. */
    @Test
    void aNameThatMatchesSeveralEntries_isAnAlertForEach_howeverAlikeTheyAre() {
        List<SanctionsAlert> alerts = screen("Kerem Ali Yaptırımoğlu");

        assertThat(alerts).extracting(alert -> alert.groupingKey().entry().value())
                .containsExactly("SDN-1", "SDN-3", "EU-7");
        assertThat(alerts).extracting(alert -> alert.alert().alertId()).doesNotHaveDuplicates();
        assertThat(alerts.get(0).match().similarity()).isEqualTo(Similarity.SAME);
        assertThat(alerts.get(1).match().similarity().value()).isLessThan(Similarity.SAME.value());
        assertThat(alerts).extracting(alert -> alert.alert().triggeringEvents()).containsOnly(
                alerts.getFirst().alert().triggeringEvents());
    }

    @Test
    void aNameBelowTheThreshold_isNoAlert_andTheSameEventGivesTheSameAlerts() {
        assertThat(screen("Kerem Kumtepeli")).isEmpty();
        ScreenedParty party = party(new AccountId(UUID.randomUUID()), "Kerem Ali Yaptırımoğlu");

        assertThat(screening.screen(party)).isEqualTo(screening.screen(party));
    }

    @Test
    void partyScreeningNeedsR05_andAScreenedNameComesFromOneEvent() {
        assertThatThrownBy(() -> new PartyScreening(TestRules.structuring(1, "1"),
                new SanctionsScreening(matching.normaliser(), matching.matcher(), List.of())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ScreenedParty(new EventId(UUID.randomUUID()), AT,
                new AccountId(UUID.randomUUID()), List.of(new TransferId(UUID.randomUUID()),
                new TransferId(UUID.randomUUID())), lira("1.00"), new PartyName("Ali Veli")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new ScreenedParty(new EventId(UUID.randomUUID()), AT, new AccountId(UUID.randomUUID()),
                List.of(), lira("0.00"), new PartyName("Ali Veli")).toString()).doesNotContain("Veli");
    }

    private List<SanctionsAlert> screen(String name) {
        return screening.screen(party(new AccountId(UUID.randomUUID()), name));
    }

    private static ScreenedParty party(AccountId account, String name) {
        return new ScreenedParty(new EventId(UUID.randomUUID()), AT, account, List.of(), lira("0.00"),
                new PartyName(name));
    }

    private static SanctionsListEntry entry(String id, String... names) {
        return new SanctionsListEntry(new ListEntryId(id), PartyType.INDIVIDUAL,
                Arrays.stream(names).map(ListedName::new).toList());
    }

    private static ListInForce inForce(SanctionsListVersionId versionId, SanctionsSource source,
                                       SanctionsListEntry... entries) {
        SanctionsList list = new SanctionsList(source, AT, List.of(entries));
        return new ListInForce(new SanctionsListVersion(versionId, source, AT, new ListDigest("a".repeat(64)),
                entries.length, "system:sanctions-list-load", AT), list);
    }
}
