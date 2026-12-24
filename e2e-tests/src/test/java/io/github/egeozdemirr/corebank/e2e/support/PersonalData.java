package io.github.egeozdemirr.corebank.e2e.support;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

/**
 * Every name, TCKN and IBAN a test class sends; none of them may appear in the log of any service or of the gateway
 * (KVKK; the services and the gateway mask or leave out personal data).
 */
public final class PersonalData {

    private static final List<String> LOGGING_CONTAINERS = List.of(CorebankEnvironment.ACCOUNT_SERVICE,
            CorebankEnvironment.TRANSFER_SERVICE, CorebankEnvironment.AUDIT_SERVICE,
            CorebankEnvironment.NOTIFICATION_SERVICE, CorebankEnvironment.AML_MONITOR,
            CorebankEnvironment.ITGC_CONTROLS, CorebankEnvironment.GATEWAY);

    private final List<String> values = new ArrayList<>();

    /** Returns the value, so a test can remember it where it uses it. */
    public String remember(String value) {
        values.add(value);
        return value;
    }

    public List<String> values() {
        return List.copyOf(values);
    }

    public void assertNotLogged(CorebankEnvironment environment) {
        assertThat(values).isNotEmpty();
        for (String container : LOGGING_CONTAINERS) {
            String logs = environment.logs(container);
            assertThat(logs).as(container + " log").isNotBlank();
            values.forEach(value -> assertThat(logs).as(container + " log").doesNotContain(value));
        }
    }
}
