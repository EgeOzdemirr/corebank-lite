package io.github.egeozdemirr.corebank.gateway.infrastructure.routing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.server.PathContainer;

class PathTemplatesTest {

    @ParameterizedTest
    @CsvSource({
            "/api/v1/accounts, /api/v1/accounts",
            "/api/v1/accounts/42/balance, /api/v1/accounts/**",
            "/api/v1/transfers/7/approve, /api/v1/transfers/**",
            "/api/v1/reversals, /api/v1/reversals",
            "/audit/records, /audit/**",
            "/api/v1/itgc/runs, /api/v1/itgc/**"})
    void aRoutedPath_isNamedByItsRoute(String path, String template) {
        assertThat(PathTemplates.templateOf(PathContainer.parsePath(path))).isEqualTo(template);
    }

    /** A path nobody routes may hold anything: a name, an IBAN, a password pasted into the wrong field. */
    @ParameterizedTest
    @ValueSource(strings = {"/", "/ops/jobs", "/api/v1/customers/Ay%C5%9Fe%20Sentetik", "/api/v1/accounts42"})
    void anyOtherPath_isUnrouted(String path) {
        assertThat(PathTemplates.templateOf(PathContainer.parsePath(path))).isEqualTo(PathTemplates.UNROUTED);
    }

    @Test
    void all_namesEveryRouteAndTheRest() {
        assertThat(PathTemplates.all()).containsAll(RoutesConfig.ROUTED_PATHS).contains(PathTemplates.UNROUTED)
                .doesNotHaveDuplicates();
    }
}
