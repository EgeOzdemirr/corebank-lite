package io.github.egeozdemirr.corebank.generator.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RandomnessTest {

    private static final int DRAWS = 500;
    private static final BigDecimal FROM = new BigDecimal("10.00");
    private static final BigDecimal TO = new BigDecimal("10.05");

    @Test
    void theSameSeed_drawsTheSameSequence_andASplitItsOwn() {
        Randomness first = new Randomness(7);
        Randomness second = new Randomness(7);

        assertThat(IntStream.range(0, DRAWS).mapToObj(index -> first.uuid()).toList())
                .isEqualTo(IntStream.range(0, DRAWS).mapToObj(index -> second.uuid()).toList());
        assertThat(first.split().uuid()).isEqualTo(second.split().uuid()).isNotEqualTo(first.uuid());
    }

    @Test
    void uuids_areVersionFourWithTheIetfVariant() {
        UUID uuid = new Randomness(1).uuid();

        assertThat(uuid.version()).isEqualTo(4);
        assertThat(uuid.variant()).isEqualTo(2);
    }

    @Test
    void draws_stayWithinTheirBounds() {
        Randomness randomness = new Randomness(3);
        Instant start = Instant.parse("2026-11-02T00:00:00Z");
        for (int draw = 0; draw < DRAWS; draw++) {
            assertThat(randomness.between(2, 4)).isBetween(2, 4);
            assertThat(randomness.amountBetween(FROM, TO)).isBetween(FROM, TO).hasScaleOf(2);
            assertThat(randomness.ratioBetween(new BigDecimal("0.9"), BigDecimal.ONE))
                    .isBetween(new BigDecimal("0.9"), BigDecimal.ONE).hasScaleOf(3);
            assertThat(randomness.upTo(Duration.ofHours(1))).isBetween(Duration.ZERO, Duration.ofHours(1));
            assertThat(randomness.within(start, Duration.ofDays(1)))
                    .isBetween(start, start.plus(Duration.ofDays(1)).minusSeconds(1));
            assertThat(randomness.pick(List.of("a", "b"))).isIn("a", "b");
        }
    }

    @Test
    void chance_isNeverForNoneAndAlwaysForAThousand() {
        Randomness randomness = new Randomness(5);

        assertThat(IntStream.range(0, DRAWS).noneMatch(draw -> randomness.chance(0))).isTrue();
        assertThat(IntStream.range(0, DRAWS).allMatch(draw -> randomness.chance(1000))).isTrue();
    }
}
