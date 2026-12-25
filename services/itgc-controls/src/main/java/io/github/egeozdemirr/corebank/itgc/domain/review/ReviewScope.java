package io.github.egeozdemirr.corebank.itgc.domain.review;

import io.github.egeozdemirr.corebank.itgc.domain.access.HrRoster;
import io.github.egeozdemirr.corebank.itgc.domain.access.PersonAccount;
import io.github.egeozdemirr.corebank.itgc.domain.access.TitleRoles;
import java.util.List;

/**
 * Whose access is reviewed: everybody but customers who hold a customer's roles only. A customer with any other role is
 * in it, so the customers' group is no way around the review.
 */
public record ReviewScope(HrRoster roster, TitleRoles titleRoles) {

    public List<ReviewedAccount> accountsOf(List<PersonAccount> people) {
        return people.stream().filter(this::isReviewed).map(person -> ReviewedAccount.of(person, roster)).toList();
    }

    private boolean isReviewed(PersonAccount person) {
        return roster.isStaff(person)
                || !titleRoles.ofCustomers().containsAll(person.account().realmRoles());
    }
}
