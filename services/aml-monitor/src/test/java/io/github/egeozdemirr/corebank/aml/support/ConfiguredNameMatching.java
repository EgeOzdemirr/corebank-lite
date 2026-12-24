package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.application.CheckNoteService;
import io.github.egeozdemirr.corebank.aml.application.PartyNameRefusals;
import io.github.egeozdemirr.corebank.aml.application.PartyNames;
import io.github.egeozdemirr.corebank.aml.application.RecordPartyNameRefusalService;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.NameMatcher;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.NameNormaliser;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.Similarity;
import io.github.egeozdemirr.corebank.aml.domain.staff.PartyNameCheck;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.JaroWinklerTokenSimilarity;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.SanctionsListsProperties;

/** Name matching as the service configures it: application.yml's ignored words and Jaro-Winkler (ADR-0031). */
public final class ConfiguredNameMatching {

    private final NameNormaliser normaliser = new NameNormaliser(YamlSettings.bind("application.yml",
            "corebank.aml.sanctions", SanctionsListsProperties.class).ignoredWords());
    private final NameMatcher matcher = new NameMatcher(new JaroWinklerTokenSimilarity());

    public NameNormaliser normaliser() {
        return normaliser;
    }

    /** The check of notes against the names somebody knows (ADR-0034). */
    public static CheckNoteService noteCheck(PartyNames names) {
        return noteCheck(names, refusal -> { });
    }

    /** The same check, with where it announces the notes it refuses. */
    public static CheckNoteService noteCheck(PartyNames names, PartyNameRefusals refusals) {
        return new CheckNoteService(names, new PartyNameCheck(new ConfiguredNameMatching().normaliser()),
                new RecordPartyNameRefusalService(refusals, refusal -> { }));
    }

    public NameMatcher matcher() {
        return matcher;
    }

    public Similarity similarity(String name, String otherName) {
        return matcher.similarity(normaliser.normalise(name), normaliser.normalise(otherName));
    }
}
