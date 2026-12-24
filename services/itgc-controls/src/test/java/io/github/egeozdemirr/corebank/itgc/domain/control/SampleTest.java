package io.github.egeozdemirr.corebank.itgc.domain.control;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** The population's digest and the sample, both of which an auditor must get again with other tools. */
class SampleTest {

    private static final int ITEMS = 50;
    private static final int SAMPLE_SIZE = 5;
    private static final String SEED = "5eed";

    /** {@code printf 'id-1\nid-2' | sha256sum}. */
    @Test
    void theDigestIsThatOfTheSortedIds() {
        Population population = new Population(List.of(item("id-2"), item("id-1")));

        assertThat(population.sha256()).isEqualTo(
                "7fb538d399056ef16c0744935c7db21b2b43465c32e820853d015960aad1115e");
        assertThat(population.size()).isEqualTo(2);
    }

    /** {@code printf '5eed:id-1' | sha256sum} and so on: the order of these digests, computed outside Java. */
    @Test
    void theSampleHoldsTheItemsWithTheLowestDigests() {
        Population population = new Population(IntStream.rangeClosed(1, 5).mapToObj(number -> item("id-" + number))
                .toList());

        assertThat(Sample.draw(population, SEED, 3).items()).extracting(item -> item.subject().id())
                .containsExactly("id-4", "id-1", "id-3");
    }

    @Test
    void theSameSeedDrawsTheSameSample_whateverTheOrder() {
        List<ExaminedItem> items = IntStream.range(0, ITEMS).mapToObj(number -> item("id-" + number)).toList();

        Sample drawn = Sample.draw(new Population(items), SEED, SAMPLE_SIZE);

        assertThat(drawn.items()).hasSize(SAMPLE_SIZE).isSubsetOf(items);
        assertThat(Sample.draw(new Population(items.reversed()), SEED, SAMPLE_SIZE)).isEqualTo(drawn);
        assertThat(Sample.draw(new Population(items), "another seed", SAMPLE_SIZE).items())
                .isNotEqualTo(drawn.items());
    }

    @Test
    void aSmallPopulationIsItsOwnSample() {
        assertThat(Sample.draw(new Population(List.of(item("only"))), SEED, SAMPLE_SIZE).items()).hasSize(1);
    }

    @Test
    void anEmptySampleSizeAndASubjectListedTwice_areRefused() {
        Population population = new Population(List.of(item("id")));
        List<ExaminedItem> twice = List.of(item("id"), item("id"));

        assertThatThrownBy(() -> Sample.draw(population, SEED, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Population(twice)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Subject(" ", "name")).isInstanceOf(IllegalArgumentException.class);
    }

    private static ExaminedItem item(String id) {
        return new ExaminedItem(new Subject(id, "login of " + id), Map.of());
    }
}
