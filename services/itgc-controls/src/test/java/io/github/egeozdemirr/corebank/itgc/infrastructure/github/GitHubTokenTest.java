package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;

/** What an answer of GitHub says about the token it was asked with. */
class GitHubTokenTest {

    private static final Instant NOW = Instant.parse("2027-03-20T12:00:00Z");
    private static final String EXPIRY = "2027-03-25 09:30:00 UTC";

    private final GitHubToken token = tokenOf(FakeGitHub.TOKEN);

    @ParameterizedTest
    @CsvSource({"2027-03-25 09:30:00 UTC, 2027-03-25T09:30:00Z", "2027-03-25 09:30:00 +0300, 2027-03-25T06:30:00Z",
        "2027-03-25 09:30:00 -0500, 2027-03-25T14:30:00Z"})
    void theAnswerSaysUntilWhenTheTokenWorks(String header, Instant expiresAt) {
        token.verify(answer("5000", header));

        assertThat(token.health().expiresAt()).hasValue(expiresAt);
    }

    @Test
    void aTokenWithoutAnExpiry_isTakenAsOne() {
        token.verify(answer("5000", null));

        assertThat(token.health().expiresAt()).isEmpty();
    }

    /** A replaced token's expiry must not stay on show. */
    @Test
    void theLatestAnswerCounts() {
        token.verify(answer("5000", EXPIRY));
        token.verify(answer("5000", "2028-01-01 00:00:00 UTC"));

        assertThat(token.health().expiresAt()).hasValue(Instant.parse("2028-01-01T00:00:00Z"));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"60", "0"})
    void anAnswerWithTheAnonymousLimit_didNotCountTheToken(String limit) {
        if ("".equals(limit)) {
            assertRefused(answer(limit, EXPIRY), UnavailableReason.UNEXPECTED_ANSWER);
        } else {
            assertRefused(answer(limit, EXPIRY), UnavailableReason.TOKEN_NOT_COUNTED);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"2027-03-20 12:00:00 UTC", "2027-03-19 00:00:00 UTC"})
    void anExpiredToken_isNoSource(String expiry) {
        assertRefused(answer("5000", expiry), UnavailableReason.TOKEN_EXPIRED);
        assertThat(token.expired()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"soon", "2027-03-25", "2027-03-25 09:30:00"})
    void anExpiryInAnotherForm_isNotGuessed(String expiry) {
        assertRefused(answer("5000", expiry), UnavailableReason.UNEXPECTED_ANSWER);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = " ")
    void withoutAToken_thereIsNothingToAskWith(String missing) {
        assertThatThrownBy(tokenOf(missing)::value).isInstanceOfSatisfying(SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason()).isEqualTo(UnavailableReason.NO_TOKEN));
        assertThatCode(token::value).doesNotThrowAnyException();
    }

    @Test
    void theSettingsNeverShowTheToken() {
        assertThat(TestGitHub.properties(TestGitHub.API, FakeGitHub.TOKEN)).asString()
                .doesNotContain(FakeGitHub.TOKEN).contains("***");
        assertThat(TestGitHub.properties(TestGitHub.API, "")).asString().contains("none");
    }

    private void assertRefused(HttpHeaders answer, UnavailableReason reason) {
        assertThatThrownBy(() -> token.verify(answer)).isInstanceOfSatisfying(SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason()).isEqualTo(reason));
    }

    private static GitHubToken tokenOf(String value) {
        return new GitHubToken(TestGitHub.properties(TestGitHub.API, value), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static HttpHeaders answer(String limit, String expiry) {
        HttpHeaders headers = new HttpHeaders();
        if (limit != null) {
            headers.set(GitHubToken.LIMIT_HEADER, limit);
        }
        if (expiry != null) {
            headers.set(GitHubToken.EXPIRY_HEADER, expiry);
        }
        return headers;
    }
}
