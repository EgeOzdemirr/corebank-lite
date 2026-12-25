package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import io.github.egeozdemirr.corebank.itgc.application.TokenWarning;
import io.github.egeozdemirr.corebank.itgc.domain.change.ChangePolicy;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** The read-only client of the repository on GitHub and the policy its changes are judged by (ADR-0033). */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({GitHubProperties.class, ChangePolicyProperties.class})
class GitHubConfig {

    /** When the token expires, in seconds since 1970; feeds the alarm CorebankItgcTokenExpiring. */
    static final String TOKEN_EXPIRY_METER = "corebank.itgc.source.token.expiry";
    private static final String MEDIA_TYPE = "application/vnd.github+json";
    private static final String API_VERSION_HEADER = "X-GitHub-Api-Version";
    private static final String API_VERSION = "2022-11-28";

    @Bean
    ChangePolicy changePolicy(ChangePolicyProperties properties) {
        return properties.toPolicy();
    }

    @Bean
    TokenWarning tokenWarning(GitHubProperties properties) {
        return new TokenWarning(properties.warnBefore());
    }

    @Bean
    GitHubToken gitHubToken(GitHubProperties properties, Clock clock, MeterRegistry meters) {
        GitHubToken token = new GitHubToken(properties, clock);
        Gauge.builder(TOKEN_EXPIRY_METER, () -> expiryEpochSecond(token)).baseUnit("seconds")
                .description("When the token a control reads its source with expires, as seconds since 1970")
                .tag("source", token.health().source().id()).register(meters);
        return token;
    }

    /** Nothing, which the gauge shows as not a number, while no answer has named the expiry. */
    private static Long expiryEpochSecond(GitHubToken token) {
        return token.health().expiresAt().map(Instant::getEpochSecond).orElse(null);
    }

    @Bean
    GitHubChangeHistory gitHubChangeHistory(GitHubProperties properties, ChangePolicyProperties policy,
                                            GitHubToken token) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.requestTimeout());
        requestFactory.setReadTimeout(properties.requestTimeout());
        return changeHistory(RestClient.builder().requestFactory(requestFactory), properties, policy, token);
    }

    static GitHubChangeHistory changeHistory(RestClient.Builder http, GitHubProperties properties,
                                             ChangePolicyProperties policy, GitHubToken token) {
        RestClient repository = http.baseUrl(properties.apiUri() + "/repos/" + policy.repository())
                .defaultHeader(HttpHeaders.ACCEPT, MEDIA_TYPE)
                .defaultHeader(API_VERSION_HEADER, API_VERSION).build();
        GitHubReader reader = new GitHubReader(repository, retries(properties), token, properties.pageSize());
        return new GitHubChangeHistory(reader, new GitHubBranchRules(reader), new GitHubCheckResults(reader),
                policy.branch());
    }

    /** A run asks some hundred times; one failed answer must not cost it its verdict. */
    private static RetryTemplate retries(GitHubProperties properties) {
        return new RetryTemplate(RetryPolicy.builder().maxRetries(properties.maxRetries())
                .delay(properties.retryDelay())
                .includes(ResourceAccessException.class, HttpServerErrorException.class).build());
    }
}
