package io.github.egeozdemirr.corebank.gateway.support;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SslOptions;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.api.sync.RedisCommands;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Consumer;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Redis as docker-compose.yml runs it: the repository's infra/redis/start-redis.sh with TLS only, the default user
 * disabled, and the ACL users of {@link TestKeys}. The certificate comes from {@link TestCertificates#SERVICE}, the
 * CA the test application trusts.
 */
public final class RedisTestContainer extends GenericContainer<RedisTestContainer> {

    public static final String REDIS_IMAGE = "redis:8-alpine";
    public static final int REDIS_PORT = 6379;
    private static final String START_SCRIPT = "/usr/local/bin/start-redis.sh";
    private static final Path START_SCRIPT_IN_REPOSITORY = Path.of("../../infra/redis/start-redis.sh");
    private static final int READABLE_BY_OWNER = 0600;

    public RedisTestContainer() {
        super(DockerImageName.parse(REDIS_IMAGE));
        withExposedPorts(REDIS_PORT);
        withCopyFileToContainer(MountableFile.forHostPath(START_SCRIPT_IN_REPOSITORY), START_SCRIPT);
        withCopyToContainer(Transferable.of(TestCertificates.SERVICE.caCertificate()), "/tls/ca.crt");
        withCopyToContainer(Transferable.of(TestCertificates.SERVICE.serverCertificate()), "/tls/redis.crt");
        withCopyToContainer(Transferable.of(TestCertificates.SERVICE.serverPrivateKey(), READABLE_BY_OWNER),
                "/tls/redis.key");
        withEnv(Map.of(
                "REDIS_TRANSFER_SERVICE_USERNAME", TestKeys.REDIS_TRANSFER_SERVICE_USERNAME,
                "REDIS_TRANSFER_SERVICE_PASSWORD", TestKeys.REDIS_TRANSFER_SERVICE_PASSWORD,
                "REDIS_GATEWAY_USERNAME", TestKeys.REDIS_GATEWAY_USERNAME,
                "REDIS_GATEWAY_PASSWORD", TestKeys.REDIS_GATEWAY_PASSWORD));
        withCreateContainerCmdModifier(command -> command.withEntrypoint("/bin/sh", START_SCRIPT));
        waitingFor(Wait.forLogMessage(".*Ready to accept connections tls.*\\n", 1));
    }

    /** Runs {@code commands} as the gateway's Redis user over TLS, trusting only the test CA. */
    public void asGateway(Consumer<RedisCommands<String, String>> commands) {
        as(TestKeys.REDIS_GATEWAY_USERNAME, TestKeys.REDIS_GATEWAY_PASSWORD, commands);
    }

    /** Runs {@code commands} as transfer-service's Redis user over TLS, trusting only the test CA. */
    public void asTransferService(Consumer<RedisCommands<String, String>> commands) {
        as(TestKeys.REDIS_TRANSFER_SERVICE_USERNAME, TestKeys.REDIS_TRANSFER_SERVICE_PASSWORD, commands);
    }

    private void as(String username, String password, Consumer<RedisCommands<String, String>> commands) {
        RedisClient client = RedisClient.create(RedisURI.builder().withHost(getHost())
                .withPort(getMappedPort(REDIS_PORT)).withSsl(true).withAuthentication(username, password).build());
        byte[] ca = TestCertificates.SERVICE.caCertificate().getBytes(StandardCharsets.US_ASCII);
        client.setOptions(ClientOptions.builder()
                .sslOptions(SslOptions.builder().trustManager(() -> new ByteArrayInputStream(ca)).build())
                .build());
        try (StatefulRedisConnection<String, String> connection = client.connect()) {
            commands.accept(connection.sync());
        } finally {
            client.shutdown();
        }
    }
}
