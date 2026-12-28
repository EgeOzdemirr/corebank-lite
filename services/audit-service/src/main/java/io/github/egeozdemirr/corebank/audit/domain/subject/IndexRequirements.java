package io.github.egeozdemirr.corebank.audit.domain.subject;

import java.util.Optional;

/**
 * What the subject index has to be built with.
 *
 * @param rulesVersion   the version of the rules that say which fields name a subject
 * @param rebuildRequest the number of the last rebuild somebody asked for; 0 if nobody did
 */
public record IndexRequirements(int rulesVersion, int rebuildRequest) {

    public IndexRequirements {
        if (rulesVersion <= 0) {
            throw new IllegalArgumentException("The rules are numbered from 1");
        }
        if (rebuildRequest < 0) {
            throw new IllegalArgumentException("A rebuild's number cannot be negative");
        }
    }

    /**
     * Whether the generation can be compared with the chain, and so be searched. Only its own key and rules give the
     * same entries, and with other rules it may find less than there is.
     */
    public boolean fits(IndexGeneration generation) {
        return generation.currentKey() && generation.rulesVersion() == rulesVersion;
    }

    /**
     * Why this generation has to be replaced; empty if it is as required. The key comes first: without it nothing can
     * be found, whatever else changed.
     */
    public Optional<GenerationReason> reasonToReplace(IndexGeneration generation) {
        if (!generation.currentKey()) {
            return Optional.of(GenerationReason.KEY_CHANGED);
        }
        if (generation.rulesVersion() != rulesVersion) {
            return Optional.of(GenerationReason.RULES_CHANGED);
        }
        return generation.rebuildRequest() < rebuildRequest
                ? Optional.of(GenerationReason.REBUILD_REQUESTED)
                : Optional.empty();
    }
}
