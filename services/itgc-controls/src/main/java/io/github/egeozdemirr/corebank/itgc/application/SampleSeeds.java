package io.github.egeozdemirr.corebank.itgc.application;

/** Gives each run a seed nobody chose; it is kept with the run, so its sample can be drawn again. */
@FunctionalInterface
public interface SampleSeeds {

    String next();
}
