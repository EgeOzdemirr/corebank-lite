package io.github.egeozdemirr.corebank.itgc.domain.access;

import io.github.egeozdemirr.corebank.itgc.domain.access.UseOfAccounts.Known;
import io.github.egeozdemirr.corebank.itgc.domain.access.UseOfAccounts.Unknown;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Finding;
import io.github.egeozdemirr.corebank.itgc.domain.control.Population;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableTest;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * The tests of ITGC-AR-01. Every person's account is somebody's who works here, was used lately and holds no role
 * their title does not need. Customers are not in the human resources list and may stay away as long as they like, but
 * hold a customer's roles only: a group is no way around the review.
 */
public final class AccessEvaluation {

    public static final String ACCOUNT_NOT_IN_HR = "ACCOUNT_NOT_IN_HR";
    public static final String LEAVER_STILL_ENABLED = "LEAVER_STILL_ENABLED";
    public static final String ROLE_BEYOND_TITLE = "ROLE_BEYOND_TITLE";
    public static final String UNUSED_ACCOUNT = "UNUSED_ACCOUNT";
    private static final String CUSTOMER = "CUSTOMER";
    private static final String UNKNOWN = "UNKNOWN";

    private final HrRoster roster;
    private final TitleRoles titleRoles;

    public AccessEvaluation(HrRoster roster, TitleRoles titleRoles) {
        this.roster = roster;
        this.titleRoles = titleRoles;
    }

    public Examination examine(List<PersonAccount> people, UseOfAccounts use) {
        List<Finding> findings = Stream.concat(
                people.stream().flatMap(this::breachesOf),
                people.stream().filter(person -> isUnused(person, use)).map(person -> unused(person, use))).toList();
        List<UnavailableTest> unavailable = use instanceof Unknown unknown
                ? List.of(new UnavailableTest(UNUSED_ACCOUNT, unknown.reason())) : List.of();
        return new Examination(new Population(people.stream().map(person -> describe(person, use)).toList()),
                findings, unavailable, List.of());
    }

    private Stream<Finding> breachesOf(PersonAccount person) {
        Optional<Employee> employee = roster.withLogin(person.login());
        if (employee.isPresent()) {
            return Stream.concat(leaver(person, employee.get()),
                    beyond(person, employee.get().title(), titleRoles.of(employee.get().title())));
        }
        if (person.customer()) {
            return beyond(person, CUSTOMER, titleRoles.ofCustomers());
        }
        return Stream.of(new Finding(ACCOUNT_NOT_IN_HR, person.account().subject(), "no employee has this login"));
    }

    private static Stream<Finding> leaver(PersonAccount person, Employee employee) {
        return employee.status() == EmploymentStatus.LEFT && person.account().enabled()
                ? Stream.of(new Finding(LEAVER_STILL_ENABLED, person.account().subject(), employee.employeeId()))
                : Stream.empty();
    }

    private static Stream<Finding> beyond(PersonAccount person, String title, Set<String> needed) {
        Set<String> beyond = new TreeSet<>(person.account().realmRoles());
        beyond.removeAll(needed);
        return beyond.stream().map(role -> new Finding(ROLE_BEYOND_TITLE, person.account().subject(),
                role + " as " + title));
    }

    /** An account younger than the period has had no time to go unused, and a disabled one is no way in. */
    private boolean isUnused(PersonAccount person, UseOfAccounts use) {
        return use instanceof Known known && isStaff(person) && person.account().enabled()
                && person.createdAt().isBefore(known.since()) && !known.usedAccounts().contains(person.id());
    }

    private boolean isStaff(PersonAccount person) {
        return !person.customer() || roster.withLogin(person.login()).isPresent();
    }

    private static Finding unused(PersonAccount person, UseOfAccounts use) {
        return new Finding(UNUSED_ACCOUNT, person.account().subject(),
                "no login for " + ((Known) use).unusedAfter().inWords());
    }

    private ExaminedItem describe(PersonAccount person, UseOfAccounts use) {
        SortedMap<String, String> facts = new TreeMap<>(person.account().asExaminedItem().facts());
        facts.put("createdAt", person.createdAt().toString());
        facts.put("customer", String.valueOf(person.customer()));
        facts.put("usedLately", use instanceof Known known
                ? String.valueOf(known.usedAccounts().contains(person.id())) : UNKNOWN);
        roster.withLogin(person.login()).ifPresent(employee -> {
            facts.put("employee", employee.employeeId());
            facts.put("title", employee.title());
            facts.put("employment", employee.status().name());
        });
        return new ExaminedItem(person.account().subject(), facts);
    }
}
