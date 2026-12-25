package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.TokenHealth;

/** The token a control reads its source with, as the source's latest answer described it. */
public interface SourceToken {

    TokenHealth health();
}
