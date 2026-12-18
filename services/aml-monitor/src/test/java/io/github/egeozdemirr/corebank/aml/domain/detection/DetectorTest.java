package io.github.egeozdemirr.corebank.aml.domain.detection;

import static io.github.egeozdemirr.corebank.aml.support.TestActivities.days;
import static io.github.egeozdemirr.corebank.aml.support.TestActivities.hours;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.aml.domain.alert.Alert;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleDefinition;
import io.github.egeozdemirr.corebank.aml.domain.rule.StructuringParameters;
import io.github.egeozdemirr.corebank.aml.support.TestActivities;
import io.github.egeozdemirr.corebank.aml.support.TestRules;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DetectorTest {

    private final RuleDefinition structuring = TestRules.structuring(1, "1.00");
    private final Detector detector = new Detector(TransactionRules.inForce(TestRules.firstVersions()));
    private final TestActivities account = new TestActivities();

    @Test
    void alert_carriesTheRuleVersionItsDigestAndWeight_detectedWhenTheWindowEnds() {
        List<Movement> transfers = List.of(account.out("46000", hours(0)), account.out("46000", hours(1)),
                account.out("46000", hours(2)));

        Alert alert = run(transfers).getFirst();

        assertThat(alert.rule()).isEqualTo(structuring.reference());
        assertThat(alert.parameterDigest()).isEqualTo(structuring.digest());
        assertThat(alert.score()).isEqualTo(structuring.weight());
        assertThat(alert.accountId()).isEqualTo(account.account());
        assertThat(alert.triggeringEvents()).containsExactlyElementsOf(
                transfers.stream().map(Movement::eventId).toList());
        assertThat(alert.transfers()).containsExactlyElementsOf(transfers.stream().map(Movement::transferId).toList());
        assertThat(alert.transferCount()).isEqualTo(3);
        assertThat(alert.totalAmount()).isEqualTo(TestRules.lira("138000.00"));
        assertThat(alert.thresholdAmount()).isEqualTo(TestRules.lira("50000.00"));
        assertThat(alert.detectedAt()).isEqualTo(transfers.getLast().at());
        assertThat(alert.alertId()).isEqualTo(AlertId.of(structuring.reference(), account.account(), alert.window()));
    }

    /** Each transfer counts towards one alert of a rule: a fourth transfer does not raise a second one. */
    @Test
    void transfersOfAnAlert_doNotCountAgain() {
        List<Alert> alerts = run(List.of(account.out("46000", hours(0)), account.out("46000", hours(1)),
                account.out("46000", hours(2)), account.out("46000", hours(3)), account.out("46000", hours(4)),
                account.out("46000", hours(5))));

        assertThat(alerts).hasSize(2);
        assertThat(alerts.get(0).detectedAt()).isEqualTo(TestActivities.START.plus(hours(2)));
        assertThat(alerts.get(1).detectedAt()).isEqualTo(TestActivities.START.plus(hours(5)));
    }

    @Test
    void anActivityAtOrBeforeTheRulesLatestAlert_isNotEvaluatedByIt() {
        AccountHistory alerted = account.empty().alerted(StructuringParameters.RULE,
                TestActivities.START.plus(hours(10)));
        Movement late = account.out("46000", hours(9));

        Detection detection = detector.detect(alerted.with(account.out("46000", hours(7)), TestActivities.MEMORY)
                .with(account.out("46000", hours(8)), TestActivities.MEMORY), late);

        assertThat(detection.alerts()).isEmpty();
        assertThat(detection.history().movements()).contains(late);
    }

    @Test
    void oneActivity_canRaiseAlertsOfSeveralRules() {
        AccountOpening opening = account.opened(hours(0));

        List<Alert> alerts = run(List.of(opening, account.out("46000", hours(1)), account.out("46000", hours(2)),
                account.out("46000", hours(3))));

        assertThat(alerts).extracting(alert -> alert.rule().ruleId().value()).containsExactly("R04", "R04", "R01",
                "R04");
    }

    @Test
    void transfersAreRememberedForTheLongestWindow() {
        assertThat(detector.memory()).as("R06's window").isEqualTo(hours(32));
        assertThat(new Detector(List.of()).memory()).isZero();

        Detection detection = detector.detect(account.history(account.out("10", hours(0))),
                account.out("10", days(2)));

        assertThat(detection.history().movements()).hasSize(1);
        assertThat(detection.history().latestMovementAt()).contains(TestActivities.START.plus(days(2)));
    }

    /** The opening arrives after the transfers: the same alerts as in time, the late ones reported with it. */
    @Test
    void lateOpening_raisesTheAlertsOfAnOpeningInTime() {
        AccountOpening opening = account.opened(hours(0));
        List<Movement> transfers = List.of(account.out("46000", hours(1)), account.out("46000", hours(2)),
                account.out("46000", hours(3)));
        List<AccountActivity> inTime = new ArrayList<>(List.of(opening));
        inTime.addAll(transfers);
        List<AccountActivity> late = new ArrayList<>(transfers);
        late.add(opening);

        assertThat(run(late)).extracting(Alert::alertId)
                .containsExactlyInAnyOrderElementsOf(run(inTime).stream().map(Alert::alertId).toList());
        Detection atOpening = detector.detect(account.history(transfers.toArray(AccountActivity[]::new)), opening);
        assertThat(atOpening.lateOpening()).hasValueSatisfying(lateOpening -> {
            assertThat(lateOpening.transfersEvaluatedAgain()).isEqualTo(3);
            assertThat(lateOpening.alerts()).extracting(alert -> alert.rule().ruleId().value())
                    .containsExactly("R04", "R04", "R04");
        });
        assertThat(atOpening.alerts()).containsExactlyElementsOf(atOpening.lateOpening().orElseThrow().alerts());
    }

    @Test
    void openingInTime_isNotLate() {
        Detection detection = detector.detect(account.empty(), account.opened(hours(0)));

        assertThat(detection.lateOpening()).isEmpty();
        assertThat(detection.alerts()).isEmpty();
    }

    /** A transfer in does not make a new account suspicious, late opening or not. */
    @Test
    void lateOpening_evaluatesIncomingTransfersWithoutAlert() {
        Detection detection = detector.detect(account.history(account.in("60000", hours(1))),
                account.opened(hours(0)));

        assertThat(detection.lateOpening()).hasValueSatisfying(lateOpening -> {
            assertThat(lateOpening.transfersEvaluatedAgain()).isOne();
            assertThat(lateOpening.alerts()).isEmpty();
        });
    }

    /** A second opening of a known account is not news: nothing is evaluated again, so nothing is alerted twice. */
    @Test
    void anotherOpeningOfAKnownAccount_isNotLate() {
        List<Alert> alerts = run(List.of(account.out("60000", hours(1)), account.opened(hours(0)),
                account.opened(hours(0))));

        assertThat(alerts).hasSize(1);
        assertThat(detector.rulesNeedingOpening()).extracting(rule -> rule.value()).containsExactly("R04");
    }

    private List<Alert> run(List<? extends AccountActivity> activities) {
        AccountHistory history = account.empty();
        List<Alert> alerts = new ArrayList<>();
        for (AccountActivity activity : activities) {
            Detection detection = detector.detect(history, activity);
            alerts.addAll(detection.alerts());
            history = detection.history();
        }
        return alerts;
    }
}
