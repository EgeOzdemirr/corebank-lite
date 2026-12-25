package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.change.RequiredCheck;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** change-policy.yml as the service reads it, and against the workflow whose jobs it names. */
class ChangePolicyFileTest {

    private static final Path WORKFLOW = Path.of("../../.github/workflows/ci.yml");

    /** A renamed job would make every later change a finding. */
    @Test
    void everyRequiredCheckIsAJobOfTheWorkflow() throws IOException {
        String workflow = Files.readString(WORKFLOW);

        assertThat(TestGitHub.policy().toPolicy().requiredChecks()).hasSizeGreaterThan(1)
                .extracting(RequiredCheck::name).allSatisfy(check -> assertThat(workflow).contains(check));
    }

    @Test
    void aRepositoryWithoutItsOwner_stopsTheStart() {
        assertThatThrownBy(() -> new ChangePolicyProperties(1, "corebank-lite", "main", Set.of("deletion"),
                List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
