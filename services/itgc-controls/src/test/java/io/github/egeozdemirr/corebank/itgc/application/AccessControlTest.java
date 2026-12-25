package io.github.egeozdemirr.corebank.itgc.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.access.AccountKind;
import io.github.egeozdemirr.corebank.itgc.domain.access.Employee;
import io.github.egeozdemirr.corebank.itgc.domain.access.EmploymentStatus;
import io.github.egeozdemirr.corebank.itgc.domain.access.HrRoster;
import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import io.github.egeozdemirr.corebank.itgc.domain.access.TitleRoles;
import io.github.egeozdemirr.corebank.itgc.domain.access.UnusedAfter;
import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Whether the logins on record can answer who uses an account at all. */
class AccessControlTest {

    private static final Instant NOW = Instant.parse("2026-12-25T06:00:00Z");
    private static final Duration PERIOD = Duration.ofDays(60);
    private static final HrRoster ROSTER = new HrRoster(List.of(
            new Employee("E1", "checker1", "Payments approver", EmploymentStatus.ACTIVE)));
    private static final TitleRoles TITLES = new TitleRoles(Map.of(), Set.of());
    private static final PersonAccount CHECKER = new PersonAccount(new UserAccount(new Subject("id-1", "checker1"),
            AccountKind.PERSON, true, Set.of()), NOW.minus(Duration.ofDays(400)), false);

    @Test
    void theRecordGoesBackFarEnough_theTestAnswers() {
        assertThat(examine(records(NOW.minus(PERIOD), false)).findings()).extracting(Finding::code)
                .containsExactly("UNUSED_ACCOUNT");
        assertThat(examine(records(NOW.minus(PERIOD), true)).findings()).isEmpty();
    }

    /** One second short of the period: whoever logged in before the record began would look unused, or used. */
    @Test
    void aShorterRecord_isNoAnswer() {
        assertNoAnswer(records(NOW.minus(PERIOD).plusSeconds(1), false), UnavailableReason.OBSERVED_TOO_SHORT);
    }

    @Test
    void noRecord_isNoAnswer() {
        assertNoAnswer(failing(UnavailableReason.NOT_RECORDED), UnavailableReason.NOT_RECORDED);
        assertNoAnswer(failing(UnavailableReason.ACCESS_REFUSED), UnavailableReason.ACCESS_REFUSED);
    }

    @Test
    void theBasisNamesTheListTheTitlesAndThePeriod() {
        assertThat(control(records(NOW, true)).definition().basis()).isEqualTo("hr-roster " + ROSTER.version()
                + " title-roles " + TITLES.version() + " unused-after 60d").matches("[a-z0-9 .-]{1,100}");
        assertThat(new UnusedAfter(Duration.ofSeconds(90)).inWords()).isEqualTo("pt1m30s");
        assertThatThrownBy(() -> new UnusedAfter(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    private static void assertNoAnswer(LoginRecords logins, UnavailableReason reason) {
        Examination examination = examine(logins);
        assertThat(examination.findings()).isEmpty();
        assertThat(examination.unavailableTests()).containsExactly(new UnavailableTest("UNUSED_ACCOUNT", reason));
    }

    private static Examination examine(LoginRecords logins) {
        return control(logins).examine();
    }

    private static AccessControl control(LoginRecords logins) {
        return new AccessControl(ROSTER, TITLES, () -> List.of(CHECKER), logins, new UnusedAfter(PERIOD),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static LoginRecords records(Instant observedSince, boolean loggedIn) {
        return new LoginRecords() {
            @Override
            public Instant observedSince() {
                return observedSince;
            }

            @Override
            public boolean loggedInSince(String accountId, Instant since) {
                return loggedIn;
            }
        };
    }

    private static LoginRecords failing(UnavailableReason reason) {
        return new LoginRecords() {
            @Override
            public Instant observedSince() {
                throw new SourceUnavailableException(reason);
            }

            @Override
            public boolean loggedInSince(String accountId, Instant since) {
                throw new IllegalStateException("nobody asks without a record");
            }
        };
    }
}
