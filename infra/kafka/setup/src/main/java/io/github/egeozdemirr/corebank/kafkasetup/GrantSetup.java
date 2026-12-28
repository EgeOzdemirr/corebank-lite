package io.github.egeozdemirr.corebank.kafkasetup;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.common.acl.AclBinding;
import org.apache.kafka.common.acl.AclBindingFilter;
import org.apache.kafka.common.errors.SecurityDisabledException;

/** Adds the access control lists that are missing. One that is not listed any more is not taken away. */
final class GrantSetup {

    private static final String NO_AUTHORIZER = """
            this broker has no authorizer, so it was started from an older infra/kafka/start-kafka.sh. \
            Stop aml-monitor and recreate it: \
            docker compose stop aml-monitor && docker compose up -d --force-recreate kafka""";

    private final Admin admin;

    GrantSetup(Admin admin) {
        this.admin = admin;
    }

    Summary ensure(List<AclBinding> grants) {
        Set<AclBinding> existing = new HashSet<>(existingGrants());
        List<AclBinding> missing = grants.stream().filter(grant -> !existing.contains(grant)).toList();
        Calls.waitForAll(grant -> "adding the grant " + grant, admin.createAcls(missing).values());
        return new Summary("grants", missing.size(), 0, grants.size() - missing.size());
    }

    private Collection<AclBinding> existingGrants() {
        try {
            return Calls.answerOf("reading the access control lists",
                    admin.describeAcls(AclBindingFilter.ANY).values());
        } catch (SetupException exception) {
            if (exception.isCausedBy(SecurityDisabledException.class)) {
                throw new SetupException(NO_AUTHORIZER, exception);
            }
            throw exception;
        }
    }
}
