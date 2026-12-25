package io.github.egeozdemirr.corebank.itgc.domain.control;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What belongs to an audit period, and what is reported as happening before it. */
class AuditPeriodTest {

    private static final LocalDate FIRST_DAY = LocalDate.parse("2026-12-09");
    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");
    private static final AuditPeriod PERIOD = new AuditPeriod(1, FIRST_DAY, ISTANBUL, "why");
    private static final Subject EVENT = new Subject("event", "event");
    private static final Subject STATE = new Subject("state", "state");
    private static final Finding ABOUT_EVENT = new Finding("LATE", EVENT, "matter");
    private static final Finding ABOUT_STATE = new Finding("WRONG", STATE, "matter");
    private static final Finding ABOUT_NO_ITEM = new Finding("SETTING", new Subject("setting", "setting"), "matter");

    /** The day begins at midnight in Istanbul, three hours before it does in UTC. */
    @ParameterizedTest
    @CsvSource({"2026-12-08T20:59:59Z, true", "2026-12-08T21:00:00Z, false", "2026-12-20T00:00:00Z, false"})
    void anEventBelongsToThePeriodFromTheFirstMomentOfItsFirstDay(Instant time, boolean before) {
        Examination examination = examination(time);

        assertThat(examination.before(PERIOD).findings().contains(ABOUT_EVENT)).isEqualTo(before);
        assertThat(examination.within(PERIOD).findings().contains(ABOUT_EVENT)).isEqualTo(!before);
        assertThat(examination.before(PERIOD).populationSize()).isEqualTo(before ? 1 : 0);
        assertThat(examination.within(PERIOD).population().size()).isEqualTo(before ? 1 : 2);
    }

    /** An account with too many roles has them today, whoever gave them whenever; so has a wrong setting. */
    @Test
    void whatExistsNow_alwaysBelongsToThePeriod() {
        Examination judged = examination(Instant.EPOCH).within(PERIOD);

        assertThat(judged.findings()).containsExactly(ABOUT_STATE, ABOUT_NO_ITEM);
        assertThat(judged.population().items()).extracting(ExaminedItem::subject).containsExactly(STATE);
        assertThat(judged.population().sha256()).isEqualTo(new Population(List.of(item(STATE))).sha256());
    }

    @Test
    void anAcceptance_goesWithItsFinding_andTheRestStaysWithThePeriod() {
        AcceptedFinding early = new AcceptedFinding(ABOUT_EVENT, "RA-2026-001");
        AcceptedFinding current = new AcceptedFinding(ABOUT_STATE, "RA-2026-002");
        Examination examination = examination(Instant.EPOCH).accepting(List.of(early, current))
                .withEvidence(List.of(new EvidenceLine("NOTE", item(EVENT))));

        assertThat(examination.before(PERIOD).acceptedFindings()).containsExactly(early);
        assertThat(examination.within(PERIOD).acceptedFindings()).containsExactly(current);
        assertThat(examination.within(PERIOD).evidence()).isEqualTo(examination.evidence());
        assertThat(examination.within(PERIOD).unavailableTests()).isEqualTo(examination.unavailableTests());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = " ")
    void aPeriodNeedsAVersionAndAReasonForItsStart(String noRationale) {
        assertThatThrownBy(() -> new AuditPeriod(1, FIRST_DAY, ISTANBUL, noRationale))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuditPeriod(0, FIRST_DAY, ISTANBUL, "why"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Examination examination(Instant timeOfEvent) {
        return new Examination(new Population(List.of(item(EVENT), item(STATE)), Map.of(EVENT, timeOfEvent)),
                List.of(ABOUT_EVENT, ABOUT_STATE, ABOUT_NO_ITEM),
                List.of(new UnavailableTest("UNSEEN", UnavailableReason.NOT_RECORDED)), List.of());
    }

    private static ExaminedItem item(Subject subject) {
        return new ExaminedItem(subject, Map.of());
    }
}
