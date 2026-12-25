package io.github.egeozdemirr.corebank.itgc.infrastructure.access;

import io.github.egeozdemirr.corebank.itgc.domain.access.TitleRoles;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;

/**
 * What ITGC-AR-01 judges by.
 *
 * @param hrRoster      the human resources list, a CSV file
 * @param unusedAfter   how long an account may go without a login; shorter than the realm keeps its events (90 days),
 *                      or the test never has an answer
 * @param titles        which roles each title needs, from title-roles.yml
 * @param customerRoles which roles a customer has
 */
@ConfigurationProperties("corebank.itgc.access")
record AccessProperties(Resource hrRoster, Duration unusedAfter, List<Title> titles, Set<String> customerRoles) {

    AccessProperties {
        Objects.requireNonNull(hrRoster, "hrRoster");
        Objects.requireNonNull(unusedAfter, "unusedAfter");
        titles = List.copyOf(titles);
        customerRoles = Set.copyOf(customerRoles);
    }

    TitleRoles toTitleRoles() {
        Map<String, Set<String>> byTitle = titles.stream().collect(Collectors.toMap(Title::title, Title::roles));
        return new TitleRoles(byTitle, customerRoles);
    }

    record Title(String title, Set<String> roles) {

        Title {
            Objects.requireNonNull(title, "title");
            roles = Set.copyOf(roles);
        }
    }
}
