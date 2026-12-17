package io.github.egeozdemirr.corebank.generator.infrastructure.names;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.generator.domain.HolderNames;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class DatafakerHolderNamesTest {

    private static final int NAMES = 20;

    @Test
    void theSameSeed_givesTheSameNames_andAnotherSeedOthers() {
        DatafakerHolderNames source = new DatafakerHolderNames();

        assertThat(names(source.forSeed(1))).isEqualTo(names(source.forSeed(1)))
                .isNotEqualTo(names(source.forSeed(2))).allSatisfy(name -> assertThat(name).isNotBlank());
    }

    private static List<String> names(HolderNames names) {
        return Stream.generate(names::next).limit(NAMES).toList();
    }
}
