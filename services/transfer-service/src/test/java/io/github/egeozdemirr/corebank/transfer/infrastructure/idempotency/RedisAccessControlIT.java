package io.github.egeozdemirr.corebank.transfer.infrastructure.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.github.egeozdemirr.corebank.transfer.support.RedisTestContainer;
import io.github.egeozdemirr.corebank.transfer.support.TestCertificates;
import io.github.egeozdemirr.corebank.transfer.support.TestKeys;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisCommandExecutionException;
import io.lettuce.core.RedisConnectionException;
import io.lettuce.core.RedisURI;
import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.ssl.SslAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Redis as docker-compose.yml runs it (infra/redis/start-redis.sh, ADR-0006): TLS only, the default user disabled,
 * and transfer-service's user confined to its own keys and the commands its Lua scripts need. A wrong password never
 * shows up in an error or a log line.
 */
@ExtendWith(OutputCaptureExtension.class)
class RedisAccessControlIT {

    private static final String OWN_KEY = IdempotencyInterceptor.KEY_PREFIX + "access-control";
    private static final String FOREIGN_KEY = "corebank:gateway:rate-limit:access-control";
    private static final String GET_SCRIPT = "return redis.call('GET', KEYS[1])";

    private static final RedisTestContainer REDIS = new RedisTestContainer();

    @BeforeAll
    static void startRedis() {
        REDIS.start();
    }

    @AfterAll
    static void stopRedis() {
        REDIS.stop();
    }

    @Test
    void transferServiceUser_usesItsOwnKeys() {
        asTransferService(redis -> {
            assertThat(redis.set(OWN_KEY, "value")).isEqualTo("OK");
            assertThat(redis.get(OWN_KEY)).isEqualTo("value");
            assertThat(redis.<String>eval(GET_SCRIPT, ScriptOutputType.VALUE, OWN_KEY)).isEqualTo("value");
            assertThat(redis.del(OWN_KEY)).isOne();
        });
    }

    @Test
    void transferServiceUser_cannotTouchAnotherKey() {
        asTransferService(redis -> {
            assertRefused(() -> redis.set(FOREIGN_KEY, "value"));
            assertRefused(() -> redis.get(FOREIGN_KEY));
            assertRefused(() -> redis.del(FOREIGN_KEY));
            // Commands inside a script are checked against the same rules.
            assertRefused(() -> redis.eval(GET_SCRIPT, ScriptOutputType.VALUE, FOREIGN_KEY));
        });
    }

    @Test
    void transferServiceUser_cannotRunDangerousCommands() {
        asTransferService(redis -> {
            assertRefused(redis::flushall);
            assertRefused(() -> redis.keys("*"));
            assertRefused(() -> redis.configGet("*"));
            assertRefused(() -> redis.info());
            assertRefused(() -> redis.aclList());
            assertRefused(() -> redis.scan());
            assertRefused(() -> redis.ttl(OWN_KEY));
        });
    }

    /** The client's first command on connecting already needs a login, so the connection is refused. */
    @Test
    void connectionWithoutAUser_isRefused() {
        RedisClient client = REDIS.anonymousClient();
        try {
            assertThatThrownBy(client::connect).isInstanceOf(RedisConnectionException.class)
                    .rootCause().hasMessageStartingWith("NOAUTH");
        } finally {
            client.shutdown();
        }
    }

    /** The default user is disabled: no password, however guessed, logs it in. */
    @Test
    void defaultUser_isDisabled() {
        assertLoginRefused("default", TestKeys.REDIS_PASSWORD);
        assertLoginRefused("default", "");
    }

    @Test
    void wrongPassword_isRefused() {
        assertLoginRefused(TestKeys.REDIS_USERNAME, TestKeys.newKey());
    }

    @Test
    void plaintextConnection_isRefused() {
        RedisClient client = RedisClient.create(RedisURI.builder().withHost(REDIS.getHost())
                .withPort(REDIS.getMappedPort(RedisTestContainer.REDIS_PORT))
                .withAuthentication(TestKeys.REDIS_USERNAME, TestKeys.REDIS_PASSWORD).build());
        try {
            assertThatThrownBy(client::connect).isInstanceOf(RedisConnectionException.class);
        } finally {
            client.shutdown();
        }
    }

    /**
     * Spring's Redis client as transfer-service configures it, with a wrong password: the request fails, and neither
     * the exception chain nor the log contains the password.
     */
    @Test
    void wrongPassword_neverAppearsInErrorsOrLogs(CapturedOutput output) {
        String wrongPassword = TestKeys.newKey();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(SslAutoConfiguration.class,
                        DataRedisAutoConfiguration.class))
                .withPropertyValues(
                        "spring.data.redis.host=" + REDIS.getHost(),
                        "spring.data.redis.port=" + REDIS.getMappedPort(RedisTestContainer.REDIS_PORT),
                        "spring.data.redis.username=" + TestKeys.REDIS_USERNAME,
                        "spring.data.redis.password=" + wrongPassword,
                        "spring.data.redis.ssl.enabled=true",
                        "spring.data.redis.ssl.bundle=redis",
                        "spring.ssl.bundle.pem.redis.truststore.certificate="
                                + TestCertificates.SERVICE.caCertificate())
                .run(context -> {
                    StringRedisTemplate redis = context.getBean(StringRedisTemplate.class);
                    Throwable failure = catchThrowable(() -> redis.opsForValue().get(OWN_KEY));
                    assertThat(failure).isNotNull();
                    assertThat(stackTraceOf(failure)).contains("WRONGPASS").doesNotContain(wrongPassword);
                });
        assertThat(output.getAll()).doesNotContain(wrongPassword);
    }

    /** A client that trusts another CA does not talk to this Redis: the certificate is checked, not just used. */
    @Test
    void certificateOfAnotherCa_isNotTrusted() {
        RedisClient client = REDIS.client(TestKeys.REDIS_USERNAME, TestKeys.REDIS_PASSWORD,
                TestCertificates.issue("another CA").caCertificate());
        try {
            assertThatThrownBy(client::connect).isInstanceOf(RedisConnectionException.class);
        } finally {
            client.shutdown();
        }
    }

    private static void asTransferService(Consumer<RedisCommands<String, String>> commands) {
        RedisClient client = REDIS.client(TestKeys.REDIS_USERNAME, TestKeys.REDIS_PASSWORD);
        try (StatefulRedisConnection<String, String> connection = client.connect()) {
            commands.accept(connection.sync());
        } finally {
            client.shutdown();
        }
    }

    private static void assertRefused(Runnable command) {
        assertThatThrownBy(command::run).isInstanceOf(RedisCommandExecutionException.class)
                .hasMessageStartingWith("NOPERM");
    }

    private static void assertLoginRefused(String username, String password) {
        RedisClient client = REDIS.client(username, password);
        try {
            assertThatThrownBy(client::connect).isInstanceOf(RedisConnectionException.class)
                    .rootCause().hasMessageContaining("WRONGPASS");
        } finally {
            client.shutdown();
        }
    }

    private static String stackTraceOf(Throwable failure) {
        StringWriter text = new StringWriter();
        failure.printStackTrace(new PrintWriter(text));
        return text.toString();
    }
}
