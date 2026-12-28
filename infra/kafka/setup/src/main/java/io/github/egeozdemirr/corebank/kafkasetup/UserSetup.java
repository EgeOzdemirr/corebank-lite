package io.github.egeozdemirr.corebank.kafkasetup;

import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.ScramCredentialInfo;
import org.apache.kafka.clients.admin.ScramMechanism;
import org.apache.kafka.clients.admin.UserScramCredentialAlteration;
import org.apache.kafka.clients.admin.UserScramCredentialUpsertion;
import org.apache.kafka.clients.admin.UserScramCredentialsDescription;

/**
 * Gives every user its password. One that can log in with it already is left alone: writing the same password again
 * would store it with a new salt, a change on every start.
 */
final class UserSetup {

    /** The number of iterations of kafka-configs.sh, and the least that SCRAM-SHA-512 allows. */
    private static final ScramCredentialInfo CREDENTIAL = new ScramCredentialInfo(ScramMechanism.SCRAM_SHA_512, 4096);

    private final Admin admin;
    private final LoginCheck login;

    UserSetup(Admin admin, LoginCheck login) {
        this.admin = admin;
        this.login = login;
    }

    Summary ensure(List<ServiceUser> users) {
        Map<String, UserScramCredentialsDescription> existing =
                Calls.answerOf("reading the users", admin.describeUserScramCredentials().all());
        List<ServiceUser> toWrite = users.stream()
                .filter(user -> !hasCredential(existing.get(user.name())) || !login.accepts(user)).toList();
        List<UserScramCredentialAlteration> credentials = toWrite.stream()
                .<UserScramCredentialAlteration>map(user ->
                        new UserScramCredentialUpsertion(user.name(), CREDENTIAL, user.password())).toList();
        Calls.waitForAll(name -> "setting the password of user " + name,
                admin.alterUserScramCredentials(credentials).values());
        int changed = (int) toWrite.stream().filter(user -> existing.containsKey(user.name())).count();
        return new Summary("users", toWrite.size() - changed, changed, users.size() - toWrite.size());
    }

    private static boolean hasCredential(UserScramCredentialsDescription user) {
        return user != null && user.credentialInfos().contains(CREDENTIAL);
    }
}
