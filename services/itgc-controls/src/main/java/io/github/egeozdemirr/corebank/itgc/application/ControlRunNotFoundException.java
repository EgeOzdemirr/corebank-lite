package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.itgc.domain.exception.ErrorCategory;
import java.util.UUID;

/** No run has this id. */
public class ControlRunNotFoundException extends DomainException {

    private static final long serialVersionUID = 1L;

    public ControlRunNotFoundException(UUID id) {
        super(ErrorCategory.NOT_FOUND, "NOT_FOUND", "control run " + id + " not found");
    }
}
