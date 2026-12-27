package io.github.egeozdemirr.corebank.e2e;

import static java.util.stream.Collectors.groupingBy;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * CI splits the end-to-end tests over jobs by tag. A tag left out of one job and not chosen by another would silently
 * drop its tests, so the workflow is checked here: every class runs in exactly one job. Needs no container.
 */
class EndToEndJobsTest {

    private static final Path WORKFLOW =
            Path.of(System.getProperty("corebank.repository.dir", ".."), ".github", "workflows", "ci.yml");
    private static final Path TEST_CLASSES = Path.of("src", "test", "java",
            EndToEndJobsTest.class.getPackageName().replace('.', '/'));
    private static final String TEST_CLASS_SUFFIX = "E2EIT.java";
    private static final Pattern SELECTION = Pattern.compile("selection: -D(groups|excludedGroups)=(\\S+)");

    @Test
    void whatTheFirstJobLeavesOut_eachHasAJobOfItsOwn() throws IOException {
        Map<String, List<String>> selections = SELECTION.matcher(Files.readString(WORKFLOW)).results()
                .collect(groupingBy(selection -> selection.group(1),
                        Collectors.mapping((MatchResult selection) -> selection.group(2), Collectors.toList())));

        assertThat(selections.get("excludedGroups")).as("one job runs everything without a tag").hasSize(1);
        assertThat(selections.get("groups")).doesNotHaveDuplicates()
                .containsExactlyInAnyOrder(selections.get("excludedGroups").getFirst().split(","));
    }

    /** Two tags would run a class twice, and one on a method alone would split its class. */
    @Test
    void noTestClassBelongsToTwoJobs() throws IOException {
        assertThat(testClasses()).isNotEmpty().allSatisfy(testClass -> {
            assertThat(testClass.getAnnotationsByType(Tag.class)).hasSizeLessThanOrEqualTo(1);
            assertThat(testClass.getDeclaredMethods())
                    .allSatisfy(method -> assertThat(method.getAnnotationsByType(Tag.class)).isEmpty());
        });
    }

    private static Set<Class<?>> testClasses() throws IOException {
        try (Stream<Path> files = Files.list(TEST_CLASSES)) {
            return files.map(file -> file.getFileName().toString())
                    .filter(name -> name.endsWith(TEST_CLASS_SUFFIX))
                    .map(EndToEndJobsTest::load)
                    .collect(Collectors.toSet());
        }
    }

    private static Class<?> load(String fileName) {
        String name = EndToEndJobsTest.class.getPackageName() + '.' + fileName.replace(".java", "");
        try {
            return Class.forName(name, false, EndToEndJobsTest.class.getClassLoader());
        } catch (ClassNotFoundException exception) {
            throw new IllegalStateException("No test class " + name, exception);
        }
    }
}
