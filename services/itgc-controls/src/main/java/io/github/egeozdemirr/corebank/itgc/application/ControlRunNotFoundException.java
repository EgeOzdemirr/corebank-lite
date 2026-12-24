package io.github.egeozdemirr.corebank.itgc.application;

import java.util.UUID;

/** No run has this id. */
public class ControlRunNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ControlRunNotFoundException(UUID id) {
        super("control run " + id + " not found");
    }
}
