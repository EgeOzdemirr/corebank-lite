package io.github.egeozdemirr.corebank.audit.domain.subject;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class IndexRequirementsTest {

    private static final IndexRequirements REQUIRED = new IndexRequirements(2, 1);

    @Test
    void aGenerationAsRequired_stays() {
        assertThat(REQUIRED.reasonToReplace(generation(2, true, 1))).isEmpty();
    }

    @Test
    void whateverDiffers_isTheReason_theKeyFirst() {
        assertThat(REQUIRED.reasonToReplace(generation(1, false, 0))).contains(GenerationReason.KEY_CHANGED);
        assertThat(REQUIRED.reasonToReplace(generation(1, true, 0))).contains(GenerationReason.RULES_CHANGED);
        assertThat(REQUIRED.reasonToReplace(generation(2, true, 0))).contains(GenerationReason.REBUILD_REQUESTED);
    }

    /** A setting that went back, for example an older .env, asks for nothing. */
    @Test
    void aLowerRebuildNumber_isNoRequest() {
        assertThat(REQUIRED.reasonToReplace(generation(2, true, 5))).isEmpty();
    }

    @Test
    void impossibleNumbers_areRefused() {
        assertThatThrownBy(() -> new IndexRequirements(0, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new IndexRequirements(1, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    private static IndexGeneration generation(int rulesVersion, boolean currentKey, int rebuildRequest) {
        return new IndexGeneration(1, GenerationReason.INITIAL, rulesVersion, currentKey, rebuildRequest, 10, 10, true);
    }
}
