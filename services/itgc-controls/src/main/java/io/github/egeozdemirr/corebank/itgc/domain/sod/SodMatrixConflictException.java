package io.github.egeozdemirr.corebank.itgc.domain.sod;

/** A version of the matrix is configured with another content than the one it was registered with. */
public class SodMatrixConflictException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public SodMatrixConflictException(int version) {
        super("the segregation of duties matrix v" + version + " was registered with another content;"
                + " a changed matrix needs a new version");
    }
}
