package io.github.egeozdemirr.corebank.aml.domain.staff;

import java.util.Objects;

/** Who changed something: a member of the staff, or this service itself as {@code system:<job>} (ADR-0008). */
public record ActorId(String value) {

    /** Puts a repeated sanctions alert into the case its match already has (ADR-0032). */
    public static final ActorId CASE_COLLECTION = new ActorId("system:aml-case-collection");

    /** Destroys the keys of evidence packs and deletes the records whose time has come (ADR-0034). */
    public static final ActorId CASE_RETENTION = new ActorId("system:aml-case-retention");

    public ActorId {
        Objects.requireNonNull(value, "value");
    }

    public static ActorId of(StaffId staff) {
        return new ActorId(staff.value());
    }

    @Override
    public String toString() {
        return value;
    }
}
