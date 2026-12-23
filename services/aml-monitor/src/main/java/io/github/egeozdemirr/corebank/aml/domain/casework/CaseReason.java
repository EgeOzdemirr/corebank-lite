package io.github.egeozdemirr.corebank.aml.domain.casework;

/** Why someone decided something about a case, as the code that events and the case record carry. */
public sealed interface CaseReason permits ClosureReason, ReturnReason {

    /** The constant's name, stable once published. */
    String name();
}
