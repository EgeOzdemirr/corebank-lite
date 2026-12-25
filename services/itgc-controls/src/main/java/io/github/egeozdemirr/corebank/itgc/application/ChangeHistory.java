package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.change.BranchProtection;
import io.github.egeozdemirr.corebank.itgc.domain.change.Change;
import java.util.List;

/** The protected branch: every change on it, and the rules that guard it now. */
public interface ChangeHistory {

    /** Every commit on the branch with the pull request that made it, newest first. */
    List<Change> changes();

    BranchProtection protection();
}
