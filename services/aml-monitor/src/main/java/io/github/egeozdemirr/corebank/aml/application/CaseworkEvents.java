package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.CaseChange;
import io.github.egeozdemirr.corebank.aml.domain.casework.Dismissal;

/** Announces what is decided about alerts and cases, in the transaction of the change (ADR-0007). Never a note. */
public interface CaseworkEvents {

    void decided(Dismissal dismissal);

    void changed(CaseChange change);
}
