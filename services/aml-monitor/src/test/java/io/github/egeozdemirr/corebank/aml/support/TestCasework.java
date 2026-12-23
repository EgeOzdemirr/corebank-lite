package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.DetectionWindow;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.party.AlertedParties;
import io.github.egeozdemirr.corebank.aml.domain.party.Iban;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyDetails;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsMatch;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.Similarity;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Alerts, people and notes for the tests of triage and cases (ADR-0032). */
public final class TestCasework {

    public static final StaffId ANALYST = new StaffId("aml-analyst-1");
    public static final StaffId COLLEAGUE = new StaffId("aml-analyst-2");
    public static final StaffId SUPERVISOR = new StaffId("aml-supervisor-1");
    public static final Instant NOW = Instant.parse("2026-12-23T08:00:00Z");
    public static final String TEXT = "The customer showed the sale contract of a flat for this amount.";
    public static final JustificationNote NOTE = JustificationNote.of(TEXT);

    public static final PartyDetails PARTIES = new PartyDetails(new Iban(TestMessages.SOURCE_IBAN),
            new Iban(TestMessages.TARGET_IBAN), new PartyName(TestMessages.BENEFICIARY_NAME));

    private static final RuleDefinition STRUCTURING = TestRules.structuring(1, "1.00");
    private static final RuleDefinition SCREENING = TestRules.sanctionsScreening(1);

    private TestCasework() {
    }

    /** The versions of the rules behind the alerts here, as the service registers them when it starts. */
    public static List<RegisteredRuleVersion> registeredRules() {
        return List.of(RegisteredRuleVersion.of(STRUCTURING, NOW), RegisteredRuleVersion.of(SCREENING, NOW));
    }

    public static StaffAction by(StaffId staff) {
        return new StaffAction(staff, NOW);
    }

    /** A new alert of R01, which one analyst may dismiss. */
    public static TriagedAlert alertOn(AccountId account) {
        return triaged(STRUCTURING, account, Optional.empty());
    }

    /** A new alert of R05 on the account and the listed entry; two of them are repeats of one match. */
    public static TriagedAlert sanctionsAlertOn(AccountId account, String listEntry) {
        return triaged(SCREENING, account, Optional.of(new SanctionsMatch(SanctionsSource.OFAC_SDN,
                new SanctionsListVersionId(new UUID(0, 1)), new ListEntryId(listEntry),
                new Similarity(new BigDecimal("0.9312")))));
    }

    /** The parties of the alert's first transfer, as the hold job keeps them. */
    public static AlertedParties keptPartiesOf(TriagedAlert alert) {
        return AlertedParties.kept(alert.alert().transfers().getFirst(), PARTIES);
    }

    public static AccountId account() {
        return new AccountId(UUID.randomUUID());
    }

    /** The alert as it is read once the opening of its account has named the customer. */
    public static TriagedAlert heldBy(CustomerId customer, TriagedAlert alert) {
        return new TriagedAlert(alert.alert(), Optional.of(customer), alert.match(), alert.dismissal(),
                alert.inCase());
    }

    private static TriagedAlert triaged(RuleDefinition rule, AccountId account, Optional<SanctionsMatch> match) {
        Alert alert = new Alert(new AlertId(UUID.randomUUID()), rule.reference(), rule.digest(), account,
                List.of(new EventId(UUID.randomUUID())), List.of(new TransferId(UUID.randomUUID())),
                new DetectionWindow(NOW, NOW), 1, TestRules.lira("98000"), TestRules.lira("50000"), rule.weight(),
                NOW);
        return new TriagedAlert(alert, Optional.empty(), match, Optional.empty(), Optional.empty());
    }
}
