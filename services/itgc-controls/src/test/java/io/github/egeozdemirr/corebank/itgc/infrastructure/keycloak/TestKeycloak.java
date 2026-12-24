package io.github.egeozdemirr.corebank.itgc.infrastructure.keycloak;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Set;

/** Settings of a realm that only a mock server answers for. */
final class TestKeycloak {

    static final String REALM = "http://keycloak.test/admin/realms/corebank";
    private static final Duration WINDOW = Duration.ofDays(30);
    private static final Duration OWN_LOGIN_WITHIN = Duration.ofMinutes(15);

    private TestKeycloak() {
    }

    static KeycloakProperties properties(int pageSize, String... serviceClients) {
        return new KeycloakProperties(URI.create(REALM), Duration.ofSeconds(1), pageSize, "itgc-controls",
                List.of(serviceClients), Set.of("USER_ADMIN"), Set.of("default-roles-corebank"), WINDOW, "customers",
                OWN_LOGIN_WITHIN);
    }
}
