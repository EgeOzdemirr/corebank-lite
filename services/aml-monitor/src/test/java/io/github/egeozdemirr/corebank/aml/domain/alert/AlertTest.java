package io.github.egeozdemirr.corebank.aml.domain.alert;

import static io.github.egeozdemirr.corebank.aml.support.TestRules.lira;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.event.EventId;
import io.github.egeozdemirr.corebank.aml.domain.rule.Money;
import io.github.egeozdemirr.corebank.aml.domain.rule.ParameterDigest;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleWeight;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AlertTest {

    private static final Instant NOW = Instant.parse("2026-12-18T09:00:00Z");
    private static final EventId EVENT = new EventId(UUID.randomUUID());
    private static final TransferId TRANSFER = new TransferId(UUID.randomUUID());

    @Test
    void keepsItsEventsAndTransfersInOrder() {
        EventId later = new EventId(UUID.randomUUID());

        Alert alert = alert(List.of(EVENT, later), List.of(TRANSFER), 1, lira("1"));

        assertThat(alert.triggeringEvents()).containsExactly(EVENT, later);
        assertThat(alert.transfers()).containsExactly(TRANSFER);
    }

    @Test
    void keepsTheEventsThatTriggeredIt() {
        assertThatThrownBy(() -> alert(List.of(), List.of(), 0, lira("1"))).isInstanceOf(InvalidAlertException.class);
    }

    @Test
    void namesEachEventAndTransferOnce() {
        assertThatThrownBy(() -> alert(List.of(EVENT, EVENT), List.of(), 0, lira("1")))
                .isInstanceOf(InvalidAlertException.class);
        assertThatThrownBy(() -> alert(List.of(EVENT), List.of(TRANSFER, TRANSFER), 2, lira("1")))
                .isInstanceOf(InvalidAlertException.class);
    }

    @Test
    void countsNoNegativeNumberOfTransfers() {
        assertThatThrownBy(() -> alert(List.of(EVENT), List.of(), -1, lira("1")))
                .isInstanceOf(InvalidAlertException.class);
    }

    @Test
    void keepsItsAmountsInOneCurrency() {
        Money euros = new Money(BigDecimal.ONE, Currency.getInstance("EUR"));

        assertThatThrownBy(() -> alert(List.of(EVENT), List.of(), 0, euros)).isInstanceOf(InvalidAlertException.class);
    }

    @Test
    void aWindowNeverEndsBeforeItStarts() {
        assertThatThrownBy(() -> new DetectionWindow(NOW, NOW.minusSeconds(1)))
                .isInstanceOf(InvalidAlertException.class);
    }

    private static Alert alert(List<EventId> events, List<TransferId> transfers, int count, Money total) {
        return new Alert(new AlertId(UUID.randomUUID()), new RuleReference(new RuleId("R01"), new RuleVersion(1)),
                ParameterDigest.of("parameters"), new AccountId(UUID.randomUUID()), events, transfers,
                new DetectionWindow(NOW.minusSeconds(60), NOW), count, total, lira("50000"),
                new RuleWeight(BigDecimal.ONE), NOW);
    }
}
