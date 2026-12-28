package io.github.egeozdemirr.corebank.kafkasetup;

/** A service's login. */
public record ServiceUser(String name, String password) {

    /** Without the password: this text may reach a log. */
    @Override
    public String toString() {
        return "ServiceUser[name=" + name + "]";
    }
}
