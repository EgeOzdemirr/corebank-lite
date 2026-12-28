package io.github.egeozdemirr.corebank.kafkasetup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import org.apache.kafka.common.acl.AccessControlEntry;
import org.apache.kafka.common.acl.AclBinding;
import org.apache.kafka.common.acl.AclOperation;
import org.apache.kafka.common.acl.AclPermissionType;
import org.apache.kafka.common.resource.PatternType;
import org.apache.kafka.common.resource.ResourcePattern;
import org.apache.kafka.common.resource.ResourceType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GrantsTest {

    @Test
    void everyUser_getsEveryOperationOnEveryResource() {
        assertThat(Grants.parse("one,two --operation Read --operation DescribeConfigs --topic a. --topic b. "
                + "--resource-pattern-type prefixed"))
                .hasSize(8)
                .contains(grant("two", ResourceType.TOPIC, "b.", PatternType.PREFIXED, AclOperation.DESCRIBE_CONFIGS));
    }

    @Test
    void aResource_isNamedExactly_unlessThePatternTypeSaysOtherwise() {
        assertThat(Grants.parse("one --operation Read --group corebank.one."))
                .containsExactly(grant("one", ResourceType.GROUP, "corebank.one.", PatternType.LITERAL,
                        AclOperation.READ));
        assertThat(Grants.parse("one --operation Write --transactional-id corebank.one."))
                .containsExactly(grant("one", ResourceType.TRANSACTIONAL_ID, "corebank.one.", PatternType.LITERAL,
                        AclOperation.WRITE));
    }

    @Test
    void theCluster_hasNoNameToGive() {
        assertThat(Grants.parse("one --operation IdempotentWrite --cluster"))
                .containsExactly(grant("one", ResourceType.CLUSTER, "kafka-cluster", PatternType.LITERAL,
                        AclOperation.IDEMPOTENT_WRITE));
    }

    /** A right that is left out quietly would show as a service that cannot work. */
    @ParameterizedTest
    @ValueSource(strings = {
        "one",
        "one --operation Read",
        "one --topic a",
        "one --operation Read --topic",
        "one --operation Reed --topic a",
        "one --operation Read --topic a --resource-pattern-type any",
        "one --operation Read --topic a --deny-host b"
    })
    void whatIsNotUnderstood_stopsTheSetUp_andIsShown(String line) {
        assertThatExceptionOfType(SetupException.class).isThrownBy(() -> Grants.parse(line))
                .withMessageStartingWith("acls.sh lists a grant that is not understood").withMessageEndingWith(line);
    }

    private static AclBinding grant(String user, ResourceType type, String name, PatternType pattern,
                                    AclOperation operation) {
        return new AclBinding(new ResourcePattern(type, name, pattern),
                new AccessControlEntry("User:" + user, "*", operation, AclPermissionType.ALLOW));
    }
}
