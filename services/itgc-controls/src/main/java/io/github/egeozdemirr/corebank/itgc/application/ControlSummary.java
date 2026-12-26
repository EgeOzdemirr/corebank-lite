package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;

/** A control as it runs today, and in words what it holds. */
public record ControlSummary(ControlDefinition definition, String title) {
}
