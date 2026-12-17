package io.github.egeozdemirr.corebank.generator.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;

/**
 * The generator's only source of chance: one seed gives the same ids, times and amounts every time, so a run can be
 * repeated and an evaluation compared (ADR-0028).
 */
public final class Randomness {

    private static final int PER_MILLE = 1000;
    private static final int THOUSANDTHS_SCALE = 3;
    private static final long VERSION_MASK = 0xffffffffffff0fffL;
    private static final long VERSION_4 = 0x0000000000004000L;
    private static final long VARIANT_MASK = 0x3fffffffffffffffL;
    private static final long VARIANT_IETF = 0x8000000000000000L;
    private static final int CENTS_SCALE = 2;
    private static final BigDecimal CENTS_PER_UNIT = BigDecimal.valueOf(100);

    private final SplittableRandom random;

    public Randomness(long seed) {
        this(new SplittableRandom(seed));
    }

    private Randomness(SplittableRandom random) {
        this.random = random;
    }

    /** An independent source for one part of the run, so that one part's draws never shift another's. */
    public Randomness split() {
        return new Randomness(random.split());
    }

    /** A version 4 UUID built from the seeded source, so ids repeat with the seed. */
    public UUID uuid() {
        long mostSignificant = random.nextLong() & VERSION_MASK | VERSION_4;
        long leastSignificant = random.nextLong() & VARIANT_MASK | VARIANT_IETF;
        return new UUID(mostSignificant, leastSignificant);
    }

    /** True in about {@code perMille} of a thousand draws. */
    public boolean chance(int perMille) {
        return random.nextInt(PER_MILLE) < perMille;
    }

    /** A whole number from {@code from} up to and including {@code to}. */
    public int between(int from, int to) {
        return random.nextInt(from, to + 1);
    }

    /** An amount between the two, both included, to the cent. */
    public BigDecimal amountBetween(BigDecimal from, BigDecimal to) {
        long fromCents = from.multiply(CENTS_PER_UNIT).longValueExact();
        long toCents = to.multiply(CENTS_PER_UNIT).longValueExact();
        return BigDecimal.valueOf(random.nextLong(fromCents, toCents + 1), CENTS_SCALE);
    }

    /** A ratio between the two, both included, to a thousandth. */
    public BigDecimal ratioBetween(BigDecimal from, BigDecimal to) {
        BigDecimal thousand = BigDecimal.valueOf(PER_MILLE);
        long fromThousandths = from.multiply(thousand).longValueExact();
        long toThousandths = to.multiply(thousand).longValueExact();
        return BigDecimal.valueOf(random.nextLong(fromThousandths, toThousandths + 1), THOUSANDTHS_SCALE);
    }

    /** A duration from zero up to {@code longest}, to the second. */
    public Duration upTo(Duration longest) {
        return Duration.ofSeconds(random.nextLong(longest.toSeconds() + 1));
    }

    /** An instant in {@code [from, from + length)}, to the second. */
    public Instant within(Instant from, Duration length) {
        return from.plusSeconds(random.nextLong(Math.max(1, length.toSeconds())));
    }

    public <T> T pick(List<T> choices) {
        return choices.get(random.nextInt(choices.size()));
    }
}
