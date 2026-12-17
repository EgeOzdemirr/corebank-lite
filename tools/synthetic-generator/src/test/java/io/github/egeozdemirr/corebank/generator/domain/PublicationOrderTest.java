package io.github.egeozdemirr.corebank.generator.domain;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.generator.support.FixedNames;
import io.github.egeozdemirr.corebank.generator.support.TestSettings;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class PublicationOrderTest {

    private static final Instant START = Instant.parse("2026-11-02T00:00:00Z");
    private static final Duration LONG_LAG = Duration.ofHours(1);
    private static final int TRANSFERS = 50;

    /** Events a second apart and a lag of up to an hour: only the per-account guard keeps them in order. */
    @Test
    void anAccountsEvents_keepTheirOrder_evenWhenTheLagWouldSwapThem() {
        Bank bank = new Bank(TestSettings.small().bank(), new Randomness(1), new FixedNames());
        SyntheticAccount source = bank.openAccount(START.minusSeconds(60));
        SyntheticAccount target = bank.openAccount(START.minusSeconds(60));
        List<SyntheticEvent> transfers = new ArrayList<>();
        IntStream.range(0, TRANSFERS).forEach(second -> transfers.add(bank.transfer(source, target,
                BigDecimal.TEN, START.plusSeconds(second))));

        List<SyntheticEvent> published = new PublicationOrder(LONG_LAG, new Randomness(2)).order(transfers);

        assertThat(published).containsExactlyElementsOf(transfers);
    }
}
