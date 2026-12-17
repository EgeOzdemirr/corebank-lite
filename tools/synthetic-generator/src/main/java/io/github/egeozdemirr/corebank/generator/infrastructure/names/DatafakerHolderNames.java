package io.github.egeozdemirr.corebank.generator.infrastructure.names;

import io.github.egeozdemirr.corebank.generator.application.HolderNameSource;
import io.github.egeozdemirr.corebank.generator.domain.HolderNames;
import java.util.Locale;
import java.util.Random;
import net.datafaker.Faker;

/** Names from Datafaker's Turkish locale: synthetic, and the same sequence for the same seed. */
public final class DatafakerHolderNames implements HolderNameSource {

    private static final Locale TURKISH = Locale.forLanguageTag("tr");

    @Override
    public HolderNames forSeed(long seed) {
        Faker faker = new Faker(TURKISH, new Random(seed));
        return () -> faker.name().fullName();
    }
}
