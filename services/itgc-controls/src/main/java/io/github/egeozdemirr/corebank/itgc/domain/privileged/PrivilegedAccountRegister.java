package io.github.egeozdemirr.corebank.itgc.domain.privileged;

import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Population;
import io.github.egeozdemirr.corebank.itgc.domain.control.Sha256;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The privileged accounts the bank has declared, and the test of ITGC-AR-02: every account that exists is declared and
 * holds nothing beyond its declaration, and every declared one exists. An account of a system nobody can look into
 * is shown as declared only, so the report never passes it off as tested.
 */
public final class PrivilegedAccountRegister {

    public static final String PRIVILEGED_ACCOUNT = "PRIVILEGED_ACCOUNT";
    public static final String UNDECLARED_ACCOUNT = "UNDECLARED_ACCOUNT";
    public static final String UNDECLARED_PRIVILEGE = "UNDECLARED_PRIVILEGE";
    public static final String DECLARED_ACCOUNT_MISSING = "DECLARED_ACCOUNT_MISSING";
    private static final int VERSION_LENGTH = 12;

    private final Map<Key, DeclaredAccount> declarations;

    public PrivilegedAccountRegister(List<DeclaredAccount> accounts) {
        this.declarations = accounts.stream().collect(Collectors.toMap(
                account -> new Key(account.system(), account.account()), Function.identity(),
                PrivilegedAccountRegister::refuseSecond, LinkedHashMap::new));
    }

    private static DeclaredAccount refuseSecond(DeclaredAccount first, DeclaredAccount second) {
        throw new IllegalArgumentException("declared twice: " + first.system() + " " + second.account());
    }

    /** The start of the SHA-256 of all declarations: it changes with any of them, whether or not anybody says so. */
    public String version() {
        return Sha256.hex(declarations.values().stream().map(DeclaredAccount::canonicalText).sorted()
                .collect(Collectors.joining("\n"))).substring(0, VERSION_LENGTH);
    }

    public Examination examine(List<PrivilegedAccount> observed) {
        List<ExaminedItem> tested = observed.stream().map(this::describe).toList();
        List<DeclaredAccount> notObserved = notObserved(observed);
        List<Finding> findings = Stream.concat(
                observed.stream().flatMap(this::breachesOf),
                notObserved.stream().filter(declared -> declared.system().isObservable())
                        .map(PrivilegedAccountRegister::missing)).toList();
        List<EvidenceLine> evidence = Stream.concat(tested.stream(),
                        notObserved.stream().map(PrivilegedAccountRegister::describeDeclaration))
                .map(item -> new EvidenceLine(PRIVILEGED_ACCOUNT, item)).toList();
        return new Examination(new Population(tested), findings, evidence);
    }

    private Stream<Finding> breachesOf(PrivilegedAccount account) {
        Optional<DeclaredAccount> declaration = declarationOf(account);
        if (declaration.isEmpty()) {
            return Stream.of(new Finding(UNDECLARED_ACCOUNT, account.subject(), account.system().name()));
        }
        Set<String> beyond = new TreeSet<>(account.privileges());
        beyond.removeAll(declaration.get().privileges());
        return beyond.stream().map(privilege -> new Finding(UNDECLARED_PRIVILEGE, account.subject(), privilege));
    }

    private Optional<DeclaredAccount> declarationOf(PrivilegedAccount account) {
        return Optional.ofNullable(declarations.get(new Key(account.system(), account.subject().name())));
    }

    private List<DeclaredAccount> notObserved(List<PrivilegedAccount> observed) {
        Set<Key> seen = observed.stream().map(account -> new Key(account.system(), account.subject().name()))
                .collect(Collectors.toSet());
        return declarations.entrySet().stream().filter(entry -> !seen.contains(entry.getKey()))
                .map(Map.Entry::getValue).toList();
    }

    private ExaminedItem describe(PrivilegedAccount account) {
        SortedMap<String, String> facts = new TreeMap<>(account.details());
        facts.put("system", account.system().name());
        facts.put("enabled", String.valueOf(account.enabled()));
        facts.put("privileges", inOneLine(account.privileges()));
        facts.put("observed", "true");
        declarationOf(account).ifPresent(declaration -> addOwner(facts, declaration));
        return new ExaminedItem(account.subject(), facts);
    }

    private static ExaminedItem describeDeclaration(DeclaredAccount declaration) {
        SortedMap<String, String> facts = new TreeMap<>();
        facts.put("system", declaration.system().name());
        facts.put("privileges", inOneLine(declaration.privileges()));
        facts.put("observed", "false");
        addOwner(facts, declaration);
        return new ExaminedItem(subjectOf(declaration), facts);
    }

    private static void addOwner(Map<String, String> facts, DeclaredAccount declaration) {
        facts.put("owner", declaration.owner());
        facts.put("justification", declaration.justification());
    }

    private static Finding missing(DeclaredAccount declaration) {
        return new Finding(DECLARED_ACCOUNT_MISSING, subjectOf(declaration), declaration.system().name());
    }

    /** An account nobody has seen has no id, so its declaration stands in for it. */
    private static Subject subjectOf(DeclaredAccount declaration) {
        return new Subject("declared:" + declaration.system() + ":" + declaration.account(), declaration.account());
    }

    private static String inOneLine(Set<String> privileges) {
        return String.join(" ", new TreeSet<>(privileges));
    }

    private record Key(AccountSystem system, String account) {
    }
}
