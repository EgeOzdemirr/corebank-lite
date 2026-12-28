package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * kafka-init runs on every start of the stack and with every update, against a broker that keeps its data (ADR-0025).
 * It must then change nothing, not even the salt of a password. That it creates what is missing, every other end-to-end
 * test shows: without it no service could log in.
 */
@Tag("controls")
class KafkaSetupE2EIT {

    private static final CorebankEnvironment ENVIRONMENT = CorebankEnvironment.get();

    @Test
    void aSecondRun_changesNothing() {
        List<String> before = ENVIRONMENT.kafkaSecurityRecords();

        String output = ENVIRONMENT.runKafkaInitAgain();

        assertThat(output).contains("topics: 0 created, 0 changed", "users: 0 created, 0 changed",
                "grants: 0 created, 0 changed", "topics, users and access control lists are in place");
        assertThat(before).as("the broker's records of users and grants").isNotEmpty();
        assertThat(ENVIRONMENT.kafkaSecurityRecords()).isEqualTo(before);
    }
}
