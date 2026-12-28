package io.github.egeozdemirr.corebank.kafkasetup;

import java.io.IOException;
import java.io.PrintStream;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;
import org.apache.kafka.clients.admin.Admin;

/**
 * Creates the topics, the services' users and their access control lists (ADR-0025), run by init-kafka.sh. One client
 * does all of it: Kafka's command-line tools start a JVM and log in for every topic, user and grant, which took two
 * minutes on a CI runner. Running it again changes nothing that is as it should be.
 *
 * <p>Usage: KafkaSetup &lt;settings of the admin client&gt; &lt;file with the grants&gt;; the rest is in the
 * environment.
 */
public final class KafkaSetup {

    private static final int ARGUMENTS = 2;

    private final Admin admin;
    private final LoginCheck login;

    KafkaSetup(Admin admin, LoginCheck login) {
        this.admin = admin;
        this.login = login;
    }

    public static void main(String[] arguments) {
        if (!run(arguments, System.getenv(), System.out, System.err)) {
            System.exit(1);
        }
    }

    /** Whether everything is in place; what is wrong goes to {@code errors}. */
    static boolean run(String[] arguments, Map<String, String> environment, PrintStream output, PrintStream errors) {
        if (arguments.length != ARGUMENTS) {
            errors.println("kafka-setup: needs the admin client's settings and the file with the grants");
            return false;
        }
        try {
            SetupPlan plan = SetupPlan.from(environment, Files.readAllLines(Path.of(arguments[1])));
            Properties settings = settingsIn(Path.of(arguments[0]));
            try (Admin admin = Admin.create(settings)) {
                new KafkaSetup(admin, new ScramLoginCheck(settings))
                        .apply(plan, summary -> output.println("kafka-setup: " + summary));
            }
            return true;
        } catch (SetupException | IOException exception) {
            exception.getMessage().lines().forEach(line -> errors.println("kafka-setup: " + line));
            return false;
        }
    }

    /** The grants come last, so that no user has a right before its topics are there. */
    void apply(SetupPlan plan, Consumer<Summary> report) {
        report.accept(new TopicSetup(admin).ensure(plan.topics()));
        report.accept(new UserSetup(admin, login).ensure(plan.users()));
        report.accept(new GrantSetup(admin).ensure(plan.grants()));
    }

    private static Properties settingsIn(Path file) throws IOException {
        Properties settings = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            settings.load(reader);
        }
        return settings;
    }
}
