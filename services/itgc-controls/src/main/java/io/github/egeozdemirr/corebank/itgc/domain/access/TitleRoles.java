package io.github.egeozdemirr.corebank.itgc.domain.access;

import io.github.egeozdemirr.corebank.itgc.domain.control.Sha256;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Which realm roles each title's work needs, and which a customer has. A title that is not here needs none. */
public final class TitleRoles {

    private static final int VERSION_LENGTH = 12;

    private final Map<String, Set<String>> rolesByTitle;
    private final Set<String> customerRoles;

    public TitleRoles(Map<String, Set<String>> rolesByTitle, Set<String> customerRoles) {
        this.rolesByTitle = rolesByTitle.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
        this.customerRoles = Set.copyOf(customerRoles);
    }

    public Set<String> of(String title) {
        return rolesByTitle.getOrDefault(title, Set.of());
    }

    public Set<String> ofCustomers() {
        return customerRoles;
    }

    /** The start of the SHA-256 of all titles with their roles, in any order. */
    public String version() {
        String titles = new TreeMap<>(rolesByTitle).entrySet().stream()
                .map(entry -> entry.getKey() + "|" + inOrder(entry.getValue())).collect(Collectors.joining("\n"));
        return Sha256.hex(titles + "\ncustomers|" + inOrder(customerRoles)).substring(0, VERSION_LENGTH);
    }

    private static String inOrder(Set<String> roles) {
        return String.join(",", new TreeSet<>(roles));
    }
}
