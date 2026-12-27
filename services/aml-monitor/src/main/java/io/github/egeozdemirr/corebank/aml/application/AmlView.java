package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import java.util.Objects;

/** A look at the monitoring's data that is to be recorded (ADR-0038). */
public record AmlView(ViewedItems items, ViewReason reason, StaffAction viewed) {

    public AmlView {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(viewed, "viewed");
    }
}
