package io.github.egeozdemirr.corebank.kafkasetup;

import java.util.Properties;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.common.config.SaslConfigs;
import org.apache.kafka.common.errors.SaslAuthenticationException;

/** Logs in as the user, over the same listener as admin. Kafka shows nobody a password or what it keeps of one. */
final class ScramLoginCheck implements LoginCheck {

    private static final String LOGIN =
            "org.apache.kafka.common.security.scram.ScramLoginModule required username=\"%s\" password=\"%s\";";

    private final Properties adminSettings;

    ScramLoginCheck(Properties adminSettings) {
        this.adminSettings = (Properties) adminSettings.clone();
    }

    @Override
    public boolean accepts(ServiceUser user) {
        Properties settings = (Properties) adminSettings.clone();
        settings.setProperty(SaslConfigs.SASL_JAAS_CONFIG, LOGIN.formatted(user.name(), user.password()));
        try (Admin client = Admin.create(settings)) {
            Calls.answerOf("logging in as " + user.name(), client.describeCluster().clusterId());
            return true;
        } catch (SetupException exception) {
            if (exception.isCausedBy(SaslAuthenticationException.class)) {
                return false;
            }
            throw exception;
        }
    }
}
