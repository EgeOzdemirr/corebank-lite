package io.github.egeozdemirr.corebank.generator.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.egeozdemirr.corebank.generator.domain.scenario.DormantAccountSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.NewAccountSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.NormalTrafficSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.PassThroughSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.RoundTripSettings;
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
    private static final BigDecimal EIGHTY_PER_CENT = new BigDecimal("0.8");
    private static final Duration HOUR = Duration.ofHours(1);
    private static final Duration DAY = Duration.ofDays(1);
    private static final Duration TWO_DAYS = Duration.ofDays(2);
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
                        0, ONE_HUNDRED, Duration.ZERO)),
                invalid("warm-up longer than history", () -> new NormalTrafficSettings(1, DAY, 0, 1, TEN,
                        ONE_HUNDRED, 0, ONE_HUNDRED, DAY.multipliedBy(2))),
                invalid("band above one", () -> structuring(1, 1, NINETY_PER_CENT, new BigDecimal("1.01"),
                        EIGHTY_PER_CENT)),
                invalid("negative instances", () -> structuring(-1, 1, NINETY_PER_CENT, BigDecimal.ONE,
                        EIGHTY_PER_CENT)),
                invalid("structuring near miss not fewer", () -> structuring(1, 2, NINETY_PER_CENT, BigDecimal.ONE,
                        EIGHTY_PER_CENT)),
                invalid("below the band not below", () -> structuring(1, 1, NINETY_PER_CENT, BigDecimal.ONE,
                        NINETY_PER_CENT)),
                invalid("pass-through near miss share not smaller", () -> passThrough(NINETY_PER_CENT, DAY)),
                invalid("slow pass-through not later", () -> passThrough(EIGHTY_PER_CENT, HOUR)),
                invalid("dormant near miss not shorter", () -> new DormantAccountSettings(1, 1, DAY, DAY, 1, TEN,
                        TEN, ONE_HUNDRED, 1)),
                invalid("dormant quiet", () -> new DormantAccountSettings(1, 1, Duration.ZERO, DAY, 1, TEN, TEN,
                        ONE_HUNDRED, 1)),
                invalid("negative dormant blind spots", () -> new DormantAccountSettings(1, 1, DAY.multipliedBy(2),
                        DAY, 1, TEN, TEN, ONE_HUNDRED, -1)),
                invalid("new account near miss not later", () -> new NewAccountSettings(1, 1, DAY, DAY, TEN,
                        ONE_HUNDRED, 1)),
                invalid("new account amounts", () -> new NewAccountSettings(1, 1, HOUR, DAY, BigDecimal.ZERO,
                        ONE_HUNDRED, 1)),
                invalid("round trip near miss share not smaller",
                        () -> roundTrip(NINETY_PER_CENT, HOUR, DAY, TWO_DAYS)),
                invalid("round trip back before it can be", () -> roundTrip(EIGHTY_PER_CENT, DAY, HOUR, TWO_DAYS)),
                invalid("round trip without a delay", () -> roundTrip(EIGHTY_PER_CENT, Duration.ZERO, DAY, TWO_DAYS)),
                invalid("slow round trip not slower", () -> roundTrip(EIGHTY_PER_CENT, HOUR, DAY, DAY)));
    }

    static Stream<Arguments> validSettings() {
        return Stream.of(
                Arguments.of("generation", TestSettings.small()),
                Arguments.of("normal", normal(1, TEN, ONE_HUNDRED)),
                Arguments.of("dormant", new DormantAccountSettings(0, 0, DAY.multipliedBy(2), DAY, 1, TEN, TEN,
                        ONE_HUNDRED, 0)),
                Arguments.of("structuring", structuring(1, 1, NINETY_PER_CENT, BigDecimal.ONE, EIGHTY_PER_CENT)),
                Arguments.of("pass-through", passThrough(EIGHTY_PER_CENT, DAY)),
                Arguments.of("round trip", roundTrip(EIGHTY_PER_CENT, HOUR, DAY, TWO_DAYS)));
    }

    private static StructuringSettings structuring(int instances, int nearMissTransfers, BigDecimal bandFrom,
                                                   BigDecimal bandTo, BigDecimal belowBandTo) {
        return new StructuringSettings(instances, 1, 2, HOUR, nearMissTransfers, bandFrom, bandTo, 1, DAY, 2, DAY,
                new BigDecimal("0.5"), belowBandTo);
    }

    /** A pass-through with a near miss's share up to the given one and slow money leaving from the given delay. */
    private static PassThroughSettings passThrough(BigDecimal nearMissRatioTo, Duration slowDelayFrom) {
        return new PassThroughSettings(1, 1, TEN, ONE_HUNDRED, NINETY_PER_CENT, BigDecimal.ONE, HOUR,
                new BigDecimal("0.1"), nearMissRatioTo, 1, slowDelayFrom, DAY.multipliedBy(2));
    }

    /**
     * A round trip with a near miss's share up to the given one, back between the given delays, and slowly from the
     * given one.
     */
    private static RoundTripSettings roundTrip(BigDecimal nearMissRatioTo, Duration returnDelayFrom,
                                               Duration returnDelayTo, Duration slowDelayFrom) {
        return new RoundTripSettings(1, 1, TEN, ONE_HUNDRED, NINETY_PER_CENT, BigDecimal.ONE, returnDelayFrom,
                returnDelayTo, new BigDecimal("0.1"), nearMissRatioTo, 1, HOUR, DAY, 1, slowDelayFrom,
                DAY.multipliedBy(3));
    }

    private static NormalTrafficSettings normal(int customers, BigDecimal amountFrom, BigDecimal amountTo) {
        return new NormalTrafficSettings(customers, DAY, 0, 1, amountFrom, amountTo, 0, amountTo, Duration.ZERO);
    }

    private static Arguments invalid(String setting, ThrowingCallable construction) {
        return Arguments.of(setting, construction);
    }
}
