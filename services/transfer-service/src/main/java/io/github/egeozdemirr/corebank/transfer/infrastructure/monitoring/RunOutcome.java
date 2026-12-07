package io.github.egeozdemirr.corebank.transfer.infrastructure.monitoring;

/**
 * How a scheduled job's run ended, for jobs that handle their own errors and would otherwise always look successful
 * (ADR-0018). An exception thrown by a run is a failure as well.
 */
public enum RunOutcome {
    SUCCEEDED,
    /** The run finished without doing all of its work; what is left is retried by a later run. */
    FAILED
}
