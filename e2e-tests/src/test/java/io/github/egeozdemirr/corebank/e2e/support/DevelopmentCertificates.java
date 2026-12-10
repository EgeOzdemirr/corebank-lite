package io.github.egeozdemirr.corebank.e2e.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Runs infra/tls/generate-dev-certs.sh in the Kafka image, as docker compose's certs-init does, so the run uses the
 * repository's own development PKI (ADR-0013): the CA for the clients, the certificates and keys for account-service,
 * transfer-service's payment initiation API (ADR-0026), Redis and Kafka (ADR-0025). The CA key never leaves the
 * throwaway container; the other files go to a temporary directory. The Redis certificate names every Redis host of
 * the run, since clients check the host name.
 */
final class DevelopmentCertificates {

    static final String CA_CERTIFICATE = "ca.crt";
    static final String SERVER_CERTIFICATE = "server.crt";
    static final String SERVER_PRIVATE_KEY = "server.key";
    static final String TRANSFER_SERVICE_CERTIFICATE = "transfer-service.crt";
    static final String TRANSFER_SERVICE_PRIVATE_KEY = "transfer-service.key";
    static final String REDIS_CERTIFICATE = "redis.crt";
    static final String REDIS_PRIVATE_KEY = "redis.key";
    static final String KAFKA_CERTIFICATE = "kafka.crt";
    static final String KAFKA_PRIVATE_KEY = "kafka.key";

    private static final String SCRIPT = "infra/tls/generate-dev-certs.sh";
    private static final String SCRIPT_IN_CONTAINER = "/opt/generate-dev-certs.sh";
    private static final String OUTPUT_IN_CONTAINER = "/tmp/tls";
    private static final String KEEP_RUNNING_SECONDS = "600";
    private static final String LOCALHOST = "localhost";
    private static final String LOOPBACK = "IP:127.0.0.1";

    private DevelopmentCertificates() {
    }

    static Path generate(Path repository, String opensslImage, List<String> redisHosts) {
        try (GenericContainer<?> openssl = new GenericContainer<>(DockerImageName.parse(opensslImage))
                .withCreateContainerCmdModifier(command -> command.withEntrypoint("sleep"))
                .withCommand(KEEP_RUNNING_SECONDS)
                .withCopyFileToContainer(MountableFile.forHostPath(repository.resolve(SCRIPT)), SCRIPT_IN_CONTAINER)) {
            openssl.start();
            Container.ExecResult result = openssl.execInContainer("env", "REDIS_NAMES=" + subjectNames(redisHosts),
                    "sh", SCRIPT_IN_CONTAINER, OUTPUT_IN_CONTAINER);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException("generate-dev-certs.sh failed: " + result.getStderr());
            }
            Path directory = Files.createTempDirectory("corebank-e2e-tls");
            for (String file : List.of(CA_CERTIFICATE, SERVER_CERTIFICATE, SERVER_PRIVATE_KEY,
                    TRANSFER_SERVICE_CERTIFICATE, TRANSFER_SERVICE_PRIVATE_KEY, REDIS_CERTIFICATE, REDIS_PRIVATE_KEY,
                    KAFKA_CERTIFICATE, KAFKA_PRIVATE_KEY)) {
                openssl.copyFileFromContainer(OUTPUT_IN_CONTAINER + "/" + file, directory.resolve(file).toString());
            }
            return directory;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while generating certificates", exception);
        }
    }

    /** As the script's default, with each host as a DNS name: {@code DNS:redis,DNS:localhost,IP:127.0.0.1}. */
    private static String subjectNames(List<String> hosts) {
        return Stream.concat(hosts.stream(), Stream.of(LOCALHOST)).map(host -> "DNS:" + host)
                .collect(Collectors.joining(",", "", "," + LOOPBACK));
    }
}
