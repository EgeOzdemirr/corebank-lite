package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.access.UserAccount;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlDefinition;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.PrivilegedAccountRegister;
import io.github.egeozdemirr.corebank.itgc.domain.privileged.RoleChange;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;

/**
 * ITGC-AR-02: every privileged account of the realm and of the database server is declared, with an owner and a reason,
 * and holds no more than declared (ADR-0033). The report also shows who gave whom which role lately.
 */
@Service
class PrivilegedAccountControl implements ItgcControl {

    private static final ControlId ID = new ControlId("ITGC-AR-02");
    private static final int VERSION = 1;

    private final PrivilegedAccountRegister register;
    private final List<PrivilegedAccountSource> sources;
    private final RoleChangeLog roleChanges;
    private final UserDirectory directory;

    PrivilegedAccountControl(PrivilegedAccountRegister register, List<PrivilegedAccountSource> sources,
                             RoleChangeLog roleChanges, UserDirectory directory) {
        this.register = register;
        this.sources = List.copyOf(sources);
        this.roleChanges = roleChanges;
        this.directory = directory;
    }

    @Override
    public ControlDefinition definition() {
        return new ControlDefinition(ID, VERSION, "privileged-accounts " + register.version());
    }

    @Override
    public String title() {
        return "Every privileged account has an owner and a reason";
    }

    @Override
    public Examination examine() {
        Examination accounts = register.examine(
                sources.stream().flatMap(source -> source.privilegedAccounts().stream()).toList());
        return new Examination(accounts.population(), accounts.findings(),
                Stream.concat(accounts.evidence().stream(), roleChangeLines()).toList());
    }

    private Stream<EvidenceLine> roleChangeLines() {
        List<RoleChange> changes = roleChanges.recent();
        if (changes.isEmpty()) {
            return Stream.empty();
        }
        Map<String, String> loginsById = directory.accounts().stream().map(UserAccount::subject)
                .collect(Collectors.toMap(Subject::id, Subject::name));
        return changes.stream().map(change -> change.asEvidence(loginsById));
    }
}
