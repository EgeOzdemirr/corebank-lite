package io.github.egeozdemirr.corebank.generator.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.egeozdemirr.corebank.generator.domain.scenario.DormantAccountSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.NewAccountSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.NormalTrafficSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.PassThroughSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.StructuringSettings;
import io.github.egeozdemirr.corebank.generator.support.TestSettings;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.Currency;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** A setting that is missing, not positive or on the wrong side of another stops the run before it starts. */
class SettingsTest {

    private static final BigDecimal ONE_HUNDRED = new BigDecimal("100.00");
    private static final BigDecimal TEN = BigDecimal.TEN;
    private static final BigDecimal NINETY_PER_CENT = new BigDecimal("0.9");
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofDays(1);
    private static final Currency TRY = Currency.getInstance("TRY");

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidSettings")
    void invalidSettings_areRefused(String setting, ThrowingCallable construction) {
        assertThatIllegalArgumentException().as(setting).isThrownBy(construction);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("validSettings")
    void validSettings_areKept(String setting, Object settings) {
        assertThat(settings).as(setting).isNotNull();
    }

    static Stream<Arguments> invalidSettings() {
        return Stream.of(
                invalid("bank code", () -> new BankSettings("9999", TRY, ONE_HUNDRED, 1)),
                invalid("approval threshold", () -> new BankSettings("99999", TRY, BigDecimal.ZERO, 1)),
                invalid("staff", () -> new BankSettings("99999", TRY, ONE_HUNDRED, 0)),
                invalid("days", () -> new SimulatedPeriod(TestSettings.START, 0)),
                invalid("publication lag", () -> new PublicationOrder(Duration.ZERO, new Randomness(1))),
                invalid("customers", () -> normal(0, TEN, ONE_HUNDRED)),
                invalid("amounts reversed", () -> normal(1, ONE_HUNDRED, TEN)),
                invalid("negative new customers", () -> new NormalTrafficSettings(1, DAY, -1, 1, TEN, ONE_HUNDRED,
                        0, ONE_HUNDRED)),
                invalid("band above one", () -> new StructuringSettings(1, 1, 2, HOUR, DAY, NINETY_PER_CENT,
                        new BigDecimal("1.01"))),
                invalid("negative instances", () -> new StructuringSettings(-1, 1, 2, HOUR, DAY,
                        NINETY_PER_CENT, BigDecimal.ONE)),
                invalid("pass-through near miss not later", () -> new PassThroughSettings(1, 1, TEN, ONE_HUNDRED,
                        NINETY_PER_CENT, BigDecimal.ONE, DAY, HOUR)),
                invalid("dormant near miss not shorter", () -> new DormantAccountSettings(1, 1, DAY, DAY, 1, TEN,
                        TEN, ONE_HUNDRED)),
                invalid("dormant quiet", () -> new DormantAccountSettings(1, 1, Duration.ZERO, DAY, 1, TEN, TEN,
                        ONE_HUNDRED)),
                invalid("new account near miss not later", () -> new NewAccountSettings(1, 1, DAY, DAY, TEN,
                        ONE_HUNDRED)),
                invalid("new account amounts", () -> new NewAccountSettings(1, 1, HOUR, DAY, BigDecimal.ZERO,
                        ONE_HUNDRED)));
    }

    static Stream<Arguments> validSettings() {
        return Stream.of(
                Arguments.of("generation", TestSettings.small()),
                Arguments.of("normal", normal(1, TEN, ONE_HUNDRED)),
                Arguments.of("dormant", new DormantAccountSettings(0, 0, DAY.multipliedBy(2), DAY, 1, TEN, TEN,
                        ONE_HUNDRED)));
    }

    private static NormalTrafficSettings normal(int customers, BigDecimal amountFrom, BigDecimal amountTo) {
        return new NormalTrafficSettings(customers, DAY, 0, 1, amountFrom, amountTo, 0, amountTo);
    }

    private static Arguments invalid(String setting, ThrowingCallable construction) {
        return Arguments.of(setting, construction);
    }
}
