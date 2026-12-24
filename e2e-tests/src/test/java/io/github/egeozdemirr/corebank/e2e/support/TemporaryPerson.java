package io.github.egeozdemirr.corebank.e2e.support;

import java.util.Map;
import java.util.UUID;

/** A person's account in the realm with the roles a test gives it, which cannot log in; {@link #close} deletes it. */
public final class TemporaryPerson implements AutoCloseable {

    private final RealmAdministrator realm;
    private final String login = "e2e-person-" + UUID.randomUUID();
    private final String id;

    private TemporaryPerson(CorebankEnvironment environment) {
        this.realm = new RealmAdministrator(environment);
        realm.administer("POST", "/users", Map.of("username", login, "enabled", true));
        this.id = realm.administer("GET", "/users?exact=true&username=" + login, null).path(0).path("id").asString();
    }

    public static TemporaryPerson holding(CorebankEnvironment environment, String... roles) {
        TemporaryPerson person = new TemporaryPerson(environment);
        for (String role : roles) {
            person.realm.grant(person.id, role);
        }
        return person;
    }

    public String login() {
        return login;
    }

    public String id() {
        return id;
    }

    @Override
    public void close() {
        realm.administer("DELETE", "/users/" + id, null);
    }
}
