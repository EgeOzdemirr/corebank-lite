package io.github.egeozdemirr.corebank.aml.infrastructure.rule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.aml.domain.rule.ParameterDigest;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

class RulesLockFileTest {

    private static final String DIGEST = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    @Test
    void readsOneVersionPerLineAndSkipsComments() {
        var lock = RulesLockFile.read(file("# a comment\n\nR01 1 " + DIGEST + "\n  R01   2   " + DIGEST + "  \n"));

        assertThat(lock.digests()).containsOnlyKeys(reference(1), reference(2))
                .containsEntry(reference(2), new ParameterDigest(DIGEST));
    }

    @Test
    void refusesALineWithoutThreeFields() {
        assertThatThrownBy(() -> RulesLockFile.read(file("R01 1\n")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("rule version digest");
    }

    @Test
    void refusesAVersionNamedTwice() {
        assertThatThrownBy(() -> RulesLockFile.read(file("R01 1 " + DIGEST + "\nR01 1 " + DIGEST + "\n")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("twice");
    }

    private static RuleReference reference(int version) {
        return new RuleReference(new RuleId("R01"), new RuleVersion(version));
    }

    private static ByteArrayResource file(String content) {
        return new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8));
    }
}
