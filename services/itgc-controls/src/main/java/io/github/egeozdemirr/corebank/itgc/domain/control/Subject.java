package io.github.egeozdemirr.corebank.itgc.domain.control;

import java.util.Objects;

/** What was tested, such as an account: its id in the system it comes from, and the name people know it by. */
public record Subject(String id, String name) {

    public Subject {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        if (id.isBlank()) {
            throw new IllegalArgumentException("a subject needs an id");
        }
    }
}
