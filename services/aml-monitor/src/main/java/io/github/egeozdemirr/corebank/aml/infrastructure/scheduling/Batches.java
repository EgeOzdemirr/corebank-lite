package io.github.egeozdemirr.corebank.aml.infrastructure.scheduling;

import java.util.function.IntUnaryOperator;

/** Work done a batch at a time, each in a transaction of its own. */
final class Batches {

    private Batches() {
    }

    /**
     * Repeats the work until a batch is not full; a full one means there may be more.
     *
     * @param work does at most as much as it is given and returns how much it did
     * @return how much was done in all
     */
    static int doAll(int batchSize, IntUnaryOperator work) {
        int total = 0;
        int done;
        do {
            done = work.applyAsInt(batchSize);
            total += done;
        } while (done == batchSize);
        return total;
    }
}
