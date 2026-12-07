package io.github.egeozdemirr.corebank.transfer.support;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.SslOptions;
import io.lettuce.core.api.StatefulRedisConnection;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Redis as docker-compose.yml runs it: the repository's infra/redis/start-redis.sh with TLS only, the default user
 * disabled, and the ACL users of {@link TestKeys}. The certificate comes from {@link TestCertificates#SERVICE}, the
 * CA the test applications trust.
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
                "REDIS_TRANSFER_SERVICE_USERNAME", TestKeys.REDIS_USERNAME,
                "REDIS_TRANSFER_SERVICE_PASSWORD", TestKeys.REDIS_PASSWORD,
                "REDIS_GATEWAY_USERNAME", TestKeys.REDIS_GATEWAY_USERNAME,
                "REDIS_GATEWAY_PASSWORD", TestKeys.REDIS_GATEWAY_PASSWORD,
                "REDIS_INSPECTOR_USERNAME", TestKeys.REDIS_INSPECTOR_USERNAME,
                "REDIS_INSPECTOR_PASSWORD", TestKeys.REDIS_INSPECTOR_PASSWORD));
        withCreateContainerCmdModifier(command -> command.withEntrypoint("/bin/sh", START_SCRIPT));
        waitingFor(Wait.forLogMessage(".*Ready to accept connections tls.*\\n", 1));
    }

    /** A TLS client that trusts only the test CA and checks the host name, as transfer-service does. */
    public RedisClient client(String username, String password) {
        return client(username, password, TestCertificates.SERVICE.caCertificate());
    }

    /** As {@link #client(String, String)}, trusting only {@code trustedCa} (PEM). */
    public RedisClient client(String username, String password, String trustedCa) {
        RedisClient client = RedisClient.create(uri().withAuthentication(username, password).build());
        client.setOptions(clientOptions(trustedCa));
        return client;
    }

    /** A TLS client that does not log in, as anyone who reaches the port could connect. */
    public RedisClient anonymousClient() {
        RedisClient client = RedisClient.create(uri().build());
        client.setOptions(clientOptions(TestCertificates.SERVICE.caCertificate()));
        return client;
    }

    /** The read-only inspector user: looks at keys, values and expiry times, changes nothing. */
    public StatefulRedisConnection<String, String> inspector() {
        return client(TestKeys.REDIS_INSPECTOR_USERNAME, TestKeys.REDIS_INSPECTOR_PASSWORD).connect();
    }

    private RedisURI.Builder uri() {
        return RedisURI.builder().withHost(getHost()).withPort(getMappedPort(REDIS_PORT)).withSsl(true);
    }

    private static ClientOptions clientOptions(String trustedCa) {
        byte[] ca = trustedCa.getBytes(StandardCharsets.US_ASCII);
        return ClientOptions.builder()
                .sslOptions(SslOptions.builder().trustManager(() -> new ByteArrayInputStream(ca)).build())
                .build();
    }
}
