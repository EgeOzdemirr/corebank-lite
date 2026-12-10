package io.github.egeozdemirr.corebank.openbanking.application;

/** Which page of ledger lines to read: from 0, at most {@link #MAX_SIZE} lines, as account-service allows. */
public record PageRequest(int page, int size) {

    public static final int MAX_SIZE = 100;

    public PageRequest {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new IllegalArgumentException("page must be 0 or more and size between 1 and " + MAX_SIZE);
        }
    }
}
