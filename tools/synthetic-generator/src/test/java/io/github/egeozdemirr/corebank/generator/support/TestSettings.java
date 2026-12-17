package io.github.egeozdemirr.corebank.generator.support;

import io.github.egeozdemirr.corebank.generator.domain.BankSettings;
import io.github.egeozdemirr.corebank.generator.domain.GenerationSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.DormantAccountSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.NewAccountSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.NormalTrafficSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.PassThroughSettings;
import io.github.egeozdemirr.corebank.generator.domain.scenario.StructuringSettings;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;

/** A small run, quick enough for every test, with each pattern and near miss a few times. */
public final class TestSettings {

    public static final long SEED = 42L;
    public static final Instant START = Instant.parse("2026-11-02T00:00:00Z");
    public static final int DAYS = 30;
    public static final int INSTANCES = 3;
    public static final int NEAR_MISSES = 2;
    public static final BigDecimal APPROVAL_THRESHOLD = new BigDecimal("50000.00");
    public static final Duration MAXIMUM_PUBLICATION_LAG = Duration.ofMinutes(5);
    public static final Duration STRUCTURING_WITHIN = Duration.ofHours(20);
    public static final Duration STRUCTURING_NEAR_MISS_INTERVAL = Duration.ofHours(30);
    public static final int STRUCTURING_TRANSFERS = 4;
    public static final BigDecimal BAND_FROM = new BigDecimal("0.900");
    public static final BigDecimal BAND_TO = new BigDecimal("0.999");
    public static final Duration PASS_THROUGH_DELAY = Duration.ofHours(6);
    public static final Duration PASS_THROUGH_NEAR_MISS_DELAY = Duration.ofHours(72);
    public static final BigDecimal OUTGOING_RATIO_FROM = new BigDecimal("0.900");
    public static final Duration QUIET = Duration.ofDays(180);
    public static final Duration NEAR_MISS_QUIET = Duration.ofDays(30);
    public static final Duration NEW_ACCOUNT_WITHIN = Duration.ofDays(3);
    public static final Duration NEW_ACCOUNT_NEAR_MISS_AFTER = Duration.ofDays(20);
    public static final BigDecimal LARGE_FROM = new BigDecimal("40000.00");
    public static final BigDecimal LARGE_TO = new BigDecimal("90000.00");

    private TestSettings() {
    }

    public static GenerationSettings small() {
        return withSeed(SEED);
    }

    public static GenerationSettings withSeed(long seed) {
        return new GenerationSettings(seed, START, DAYS, MAXIMUM_PUBLICATION_LAG,
                new BankSettings("99999", Currency.getInstance("TRY"), APPROVAL_THRESHOLD, 4),
                new NormalTrafficSettings(40, Duration.ofDays(720), 5, 250, new BigDecimal("20.00"),
                        new BigDecimal("7500.00"), 15, new BigDecimal("30000.00")),
                new StructuringSettings(INSTANCES, NEAR_MISSES, STRUCTURING_TRANSFERS, STRUCTURING_WITHIN,
                        STRUCTURING_NEAR_MISS_INTERVAL, BAND_FROM, BAND_TO),
                new PassThroughSettings(INSTANCES, NEAR_MISSES, new BigDecimal("30000.00"),
                        new BigDecimal("90000.00"), OUTGOING_RATIO_FROM, BigDecimal.ONE, PASS_THROUGH_DELAY,
                        PASS_THROUGH_NEAR_MISS_DELAY),
                new DormantAccountSettings(INSTANCES, NEAR_MISSES, QUIET, NEAR_MISS_QUIET, 3,
                        new BigDecimal("2000.00"), LARGE_FROM, LARGE_TO),
                new NewAccountSettings(INSTANCES, NEAR_MISSES, NEW_ACCOUNT_WITHIN, NEW_ACCOUNT_NEAR_MISS_AFTER,
                        LARGE_FROM, LARGE_TO));
    }
}
