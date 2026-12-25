package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import io.github.egeozdemirr.corebank.itgc.domain.change.Change;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

/** Reading GitHub whole or not at all. */
class GitHubReaderTest {

    private static final Instant NOW = Instant.parse("2027-03-20T12:00:00Z");
    private static final String COMMITS = "/commits?sha=main&per_page=100&page=";
    private static final String COMMIT = """
            [{"sha": "%s", "author": null, "commit": {"committer": {"date": "2026-10-06T17:17:23Z"}}}]""";
    private static final String NO_RUNS = "{\"total_count\": 0, \"workflow_runs\": []}";
    private static final String NOTHING = "[]";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer github = MockRestServiceServer.bindTo(builder).build();

    /** The oldest commit is on the last page: whoever stops at the first one calls a partial history clean. */
    @Test
    void everyPageIsRead_withTheToken() {
        expect(COMMITS + 1, page(COMMIT.formatted("bbbbbbbbbb"), COMMITS + 2));
        expect(COMMITS + 2, page(COMMIT.formatted("aaaaaaaaaa"), null));
        expect("/pulls?state=closed&base=main&sort=created&direction=asc&per_page=100&page=1", page(NOTHING, null));
        expect("/actions/runs?per_page=100&page=1", page(NO_RUNS, null));

        assertThat(history(FakeGitHub.TOKEN).changes()).extracting(Change::sha, Change::author)
                .containsExactlyInAnyOrder(tuple("aaaaaaaaaa", "(no GitHub account)"),
                        tuple("bbbbbbbbbb", "(no GitHub account)"));
        github.verify();
    }

    /** GitHub names more runs than it lists: a check could be missing from what was read. */
    @Test
    void fewerRunsThanGitHubCounts_areNoSource() {
        expect(COMMITS + 1, page(NOTHING, null));
        expect("/pulls?state=closed&base=main&sort=created&direction=asc&per_page=100&page=1", page(NOTHING, null));
        expect("/actions/runs?per_page=100&page=1", page("{\"total_count\": 1, \"workflow_runs\": []}", null));

        assertNoSource(history(FakeGitHub.TOKEN), UnavailableReason.UNEXPECTED_ANSWER);
    }

    @Test
    void oneFailedAnswer_isAskedForAgain() {
        expect(COMMITS + 1, withServerError());
        expect(COMMITS + 1, page(NOTHING, null));
        expect("/pulls?state=closed&base=main&sort=created&direction=asc&per_page=100&page=1", page(NOTHING, null));
        expect("/actions/runs?per_page=100&page=1", page(NO_RUNS, null));

        assertThat(history(FakeGitHub.TOKEN).changes()).isEmpty();
    }

    @Test
    void anUnreachableGitHub_isAskedTwiceAndThenNoSource() {
        expect(COMMITS + 1, withException(new IOException("no route")));
        expect(COMMITS + 1, withException(new IOException("no route")));

        assertNoSource(history(FakeGitHub.TOKEN), UnavailableReason.NO_ANSWER);
        github.verify();
    }

    @ParameterizedTest
    @CsvSource({"UNAUTHORIZED, ACCESS_REFUSED", "FORBIDDEN, ACCESS_REFUSED", "NOT_FOUND, ACCESS_REFUSED",
        "TOO_MANY_REQUESTS, UNEXPECTED_ANSWER"})
    void aRefusal_isNotAskedForAgain(HttpStatus status, UnavailableReason reason) {
        expect(COMMITS + 1, withStatus(status));

        assertNoSource(history(FakeGitHub.TOKEN), reason);
        github.verify();
    }

    /** GitHub refuses an expired token like an unknown one; the last answer it gave says which it is. */
    @Test
    void aRefusalOnceTheTokenHasExpired_saysSo() {
        GitHubToken token = token(FakeGitHub.TOKEN);
        HttpHeaders expired = new HttpHeaders();
        expired.set(GitHubToken.EXPIRY_HEADER, "2027-03-20 11:00:00 UTC");
        assertThatThrownBy(() -> token.verify(expired)).isInstanceOf(SourceUnavailableException.class);
        expect(COMMITS + 1, withStatus(HttpStatus.UNAUTHORIZED));

        assertNoSource(history(token), UnavailableReason.TOKEN_EXPIRED);
    }

    @Test
    void anAnswerThatIsNoJsonOfTheApi_isNoSource() {
        expect(COMMITS + 1, page("{\"message\": \"moved\"}", null));

        assertNoSource(history(FakeGitHub.TOKEN), UnavailableReason.UNEXPECTED_ANSWER);
    }

    @Test
    void withoutAToken_gitHubIsNotAskedAtAll() {
        assertNoSource(history(""), UnavailableReason.NO_TOKEN);
        github.verify();
    }

    private void expect(String path, ResponseCreator answer) {
        github.expect(requestTo(TestGitHub.REPOSITORY + path)).andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + FakeGitHub.TOKEN)).andRespond(answer);
    }

    private static ResponseCreator page(String json, String next) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(GitHubToken.LIMIT_HEADER, "5000");
        if (next != null) {
            headers.set(HttpHeaders.LINK, "<" + TestGitHub.REPOSITORY + next + ">; rel=\"next\"");
        }
        return withSuccess(json, MediaType.APPLICATION_JSON).headers(headers);
    }

    private static void assertNoSource(GitHubChangeHistory history, UnavailableReason reason) {
        assertThatThrownBy(history::changes).isInstanceOfSatisfying(SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason()).isEqualTo(reason));
    }

    private GitHubChangeHistory history(String token) {
        return history(token(token));
    }

    private GitHubChangeHistory history(GitHubToken token) {
        return GitHubConfig.changeHistory(builder, TestGitHub.properties(TestGitHub.API, FakeGitHub.TOKEN),
                TestGitHub.policy(), token);
    }

    private static GitHubToken token(String value) {
        return new GitHubToken(TestGitHub.properties(TestGitHub.API, value), Clock.fixed(NOW, ZoneOffset.UTC));
    }
}
