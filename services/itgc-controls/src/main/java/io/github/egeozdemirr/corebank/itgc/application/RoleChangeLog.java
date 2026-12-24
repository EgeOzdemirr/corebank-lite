package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.privileged.RoleChange;
import java.util.List;

/** Who gave whom which role. */
public interface RoleChangeLog {

    /** The changes within the configured window, newest first. */
    List<RoleChange> recent();
}
