package io.github.egeozdemirr.corebank.itgc.infrastructure.access;

import io.github.egeozdemirr.corebank.itgc.domain.access.Employee;
import io.github.egeozdemirr.corebank.itgc.domain.access.EmploymentStatus;
import io.github.egeozdemirr.corebank.itgc.domain.access.HrRoster;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.Resource;

/**
 * Reads the human resources list: a header, then one line per login, separated by commas; lines that start with # are
 * comments. Anything else stops the start: a line that is skipped would be an employee nobody misses.
 */
final class HrRosterFile {

    private static final String HEADER = "employee_id,login,title,status";
    private static final int COLUMNS = 4;
    private static final int LOGIN = 1;
    private static final int TITLE = 2;
    private static final int STATUS = 3;

    private HrRosterFile() {
    }

    static HrRoster read(Resource file) {
        List<String> lines;
        try {
            lines = file.getContentAsString(StandardCharsets.UTF_8).lines()
                    .filter(line -> !line.isBlank() && !line.startsWith("#")).toList();
        } catch (IOException unreadable) {
            throw new UncheckedIOException("the human resources list cannot be read", unreadable);
        }
        if (lines.isEmpty() || !HEADER.equals(lines.getFirst())) {
            throw new IllegalArgumentException("the human resources list must start with " + HEADER);
        }
        return new HrRoster(lines.stream().skip(1).map(HrRosterFile::employee).toList());
    }

    private static Employee employee(String line) {
        String[] columns = line.split(",", -1);
        if (columns.length != COLUMNS) {
            throw new IllegalArgumentException("a line of the human resources list has " + columns.length
                    + " columns, not " + COLUMNS);
        }
        return new Employee(columns[0], columns[LOGIN], columns[TITLE], EmploymentStatus.valueOf(columns[STATUS]));
    }
}
