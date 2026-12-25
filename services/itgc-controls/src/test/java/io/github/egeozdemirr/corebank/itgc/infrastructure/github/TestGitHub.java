package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import io.github.egeozdemirr.corebank.itgc.support.YamlSettings;
import java.net.URI;
import java.time.Duration;

/** Settings for a GitHub that only a test answers for. */
final class TestGitHub {

    static final URI API = URI.create("https://github.test");
    static final String REPOSITORY = API + "/repos/" + FakeGitHub.REPOSITORY;
    private static final int PAGE_SIZE = 100;
    private static final int ANONYMOUS_LIMIT = 60;
    private static final Duration WARN_BEFORE = Duration.ofDays(14);

    private TestGitHub() {
    }

    static GitHubProperties properties(URI api, String token) {
        return new GitHubProperties(api, token, Duration.ofSeconds(2), 1, Duration.ofMillis(1), PAGE_SIZE,
                ANONYMOUS_LIMIT, WARN_BEFORE);
    }

    /** change-policy.yml as the service reads it. */
    static ChangePolicyProperties policy() {
        return YamlSettings.bind("change-policy.yml", "corebank.itgc.change-policy", ChangePolicyProperties.class);
    }
}
