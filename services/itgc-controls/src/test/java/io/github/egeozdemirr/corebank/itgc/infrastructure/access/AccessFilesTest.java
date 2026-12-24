package io.github.egeozdemirr.corebank.itgc.infrastructure.access;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.itgc.domain.access.Employee;
import io.github.egeozdemirr.corebank.itgc.domain.access.EmploymentStatus;
import io.github.egeozdemirr.corebank.itgc.domain.access.HrRoster;
import io.github.egeozdemirr.corebank.itgc.support.YamlSettings;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;

/** hr-roster.csv and title-roles.yml as the service reads them, and against the other data they must fit. */
class AccessFilesTest {

    private final HrRoster roster = HrRosterFile.read(new ClassPathResource("hr-roster.csv"));
    private final Map<String, Set<String>> rolesByTitle = Map.copyOf(Arrays.stream(YamlSettings.bind(
            "title-roles.yml", "corebank.itgc.access.titles", AccessProperties.Title[].class))
            .collect(Collectors.toMap(AccessProperties.Title::title, AccessProperties.Title::roles)));

    @Test
    void everyEmployeesTitleHasItsRoles() {
        assertThat(roster.employees()).hasSizeGreaterThan(10)
                .allSatisfy(employee -> assertThat(rolesByTitle).containsKey(employee.title()));
        assertThat(roster.withLogin("seeded-leaver")).map(Employee::status).hasValue(EmploymentStatus.LEFT);
        assertThat(roster.withLogin("customer1")).isEmpty();
    }

    /** No title needs two roles, so none can need two that the matrix keeps apart. */
    @Test
    void noTitleNeedsMoreThanOneRole() {
        assertThat(rolesByTitle.values()).allSatisfy(roles -> assertThat(roles).hasSize(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "login,title\n", "employee_id,login,title,status\n",
        "employee_id,login,title,status\nE1,checker1,Approver\n",
        "employee_id,login,title,status\nE1,checker1,Approver,ACTIVE,extra\n",
        "employee_id,login,title,status\nE1,checker1,Approver,RETIRED\n",
        "employee_id,login,title,status\nE1,,Approver,ACTIVE\n"})
    void aListThatCannotBeReadWhole_stopsTheStart(String content) {
        ByteArrayResource file = new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> HrRosterFile.read(file)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aMissingList_stopsTheStart() {
        ClassPathResource missing = new ClassPathResource("no-such-roster.csv");

        assertThatThrownBy(() -> HrRosterFile.read(missing)).isInstanceOf(UncheckedIOException.class);
    }
}
