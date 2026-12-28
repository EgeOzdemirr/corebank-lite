package io.github.egeozdemirr.corebank.e2e.support;

import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.e2e.probe.AccessProbe;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.testcontainers.containers.ContainerLaunchException;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.output.ToStringConsumer;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * The whole system as containers, started once per test run and shared by all end-to-end tests: PostgreSQL with one
 * database per service, Redis, Kafka with the versioned topics, Keycloak with the repository's realm, and the
 * services and the gateway built from their jars with their own Dockerfiles. Images and versions are those of
 * docker-compose.yml. account-service serves its gRPC API over TLS with certificates from the repository's development
 * script, and transfer-service calls it with its service account token from Keycloak (ADR-0013). Redis runs the
 * repository's start script: TLS with a certificate from the same CA, the default user disabled, and the ACL users of
 * transfer-service and the gateway (ADR-0015). Kafka runs the repository's start and set-up scripts: SASL_SSL with a
 * certificate from the same CA and one SCRAM user per service, no plaintext listener (ADR-0025). Every service sends
 * its spans to Jaeger, as in compose (ADR-0019).
 *
 * <p>The services only talk to each other over the container network, under the names docker-compose.yml uses. The
 * tests reach the HTTP APIs, the management ports and the databases through mapped ports.
 *
 * <p>The gateway runs the application's own rate limits, so a 429 in a scenario is a finding, never retried. One
 * test needs small buckets to reach the limit: a second gateway with its own Redis has them.
 */
public final class CorebankEnvironment {

    public static final String ACCOUNT_SERVICE = "account-service";
    public static final String TRANSFER_SERVICE = "transfer-service";
    public static final String AUDIT_SERVICE = "audit-service";
    public static final String NOTIFICATION_SERVICE = "notification-service";
    public static final String OPEN_BANKING_SERVICE = "open-banking-service";
    /** P4's transaction monitoring (ADR-0028): a Kafka Streams application with only its management port so far. */
    public static final String AML_MONITOR = "aml-monitor";
    /** P4's IT general controls (ADR-0033), which change nothing they test. */
    public static final String ITGC_CONTROLS = "itgc-controls";
    public static final String GATEWAY = "gateway";
    /**
     * The management panel as its browser reaches it; the realm's panel client sends a login back only to this address
     * (ADR-0020). The login tests stop at the redirect and read the code from it. The browser test's browser shares the
     * panel container's network, so the panel is on localhost there: a secure context, which PKCE in keycloak-js needs.
     */
    public static final String PANEL_URL = "http://localhost:8080";
    /**
     * A second gateway with small buckets, for the test that reaches the limit; everything else goes through
     * {@link #GATEWAY}, which runs the application's own limits (ADR-0015).
     */
    public static final String GATEWAY_SMALL_LIMITS = "gateway-small-limits";

    static final String ACCOUNT_DATABASE = "corebank_account";
    static final String TRANSFER_DATABASE = "corebank_transfer";
    static final String AUDIT_DATABASE = "corebank_audit";
    static final String NOTIFICATION_DATABASE = "corebank_notification";
    static final String OPEN_BANKING_DATABASE = "corebank_open_banking";
    static final String AML_DATABASE = "corebank_aml";
    static final String ITGC_DATABASE = "corebank_itgc";

    private static final String POSTGRES_IMAGE = "postgres:18-alpine";
    private static final String REDIS_IMAGE = "redis:8-alpine";
    private static final String KAFKA_IMAGE = "apache/kafka:4.3.1";
    private static final String KEYCLOAK_IMAGE = "quay.io/keycloak/keycloak:26.8.2";
    private static final String PANEL = "panel";
    /** The panel's nginx port, which is also {@link #PANEL_URL}'s port. */
    private static final int PANEL_PORT = 8080;
    /** The panel's browser tests: Playwright with the browsers of its version (e2e-tests/browser). */
    private static final String BROWSER_TESTS_DOCKERFILE = "e2e-tests/browser/Dockerfile";
    private static final Duration BROWSER_TESTS_TIMEOUT = Duration.ofMinutes(3);
    private static final String JAEGER_IMAGE = "jaegertracing/jaeger:2.23.0";
    private static final String JAEGER = "jaeger";
    private static final String KEYCLOAK = "keycloak";
    private static final int JAEGER_QUERY_PORT = 16686;
    /** Where every service sends its spans over OTLP/HTTP inside the network (ADR-0019). */
    private static final String OTLP_TRACES_ENDPOINT = "http://" + JAEGER + ":4318/v1/traces";
    private static final int KEYCLOAK_HTTP_PORT = 8080;
    private static final int KEYCLOAK_MANAGEMENT_PORT = 9000;
    private static final String REALM_PATH = "/realms/corebank";
    /** Keycloak's address inside the network; its pages and redirects name it (KC_HOSTNAME). */
    private static final String KEYCLOAK_IN_NETWORK = "http://keycloak:" + KEYCLOAK_HTTP_PORT;
    /** Tokens name this issuer however they were requested; it is the address the services reach Keycloak at. */
    private static final String KEYCLOAK_ISSUER = KEYCLOAK_IN_NETWORK + REALM_PATH;
    /** PostgreSQL's administrator: it creates the databases and roles, and no service uses it (ADR-0029). */
    private static final String DATABASE_ADMIN = "corebank";
    private static final String KEYCLOAK_ADMIN = "e2e-admin";
    private static final String MAINTENANCE_DATABASE = "postgres";
    private static final String KAFKA = "kafka";
    /** The listener the services use inside the network: SASL_SSL with SCRAM-SHA-512 (ADR-0025). */
    private static final String KAFKA_INTERNAL_LISTENER = KAFKA + ":19093";
    private static final String KAFKA_SCRIPTS_DIRECTORY = "/opt/corebank/";
    /** Where infra/kafka's scripts look for the certificates, as docker-compose.yml mounts them. */
    private static final String KAFKA_TLS_DIRECTORY = "/etc/kafka/tls/";
    /** Keeps each key's latest state for good (ADR-0031). */
    private static final EventCatalog COMPACTED = EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1;
    /** As docker-compose.yml: a week by default, and 14 days for the dead-letter topics (ADR-0010). */
    private static final String TOPIC_RETENTION_MS = "604800000";
    private static final String DEAD_LETTER_RETENTION_MS = "1209600000";
    /**
     * Many times what kafka-init needs since one process does all of it (ADR-0025, 2026-12-28), so a slow runner
     * passes, and a set-up that grows slow again fails instead of hiding behind the limit.
     */
    private static final Duration KAFKA_INIT_TIMEOUT = Duration.ofMinutes(1);
    /** The log the Kafka image's own configuration sends refused requests to. */
    private static final String KAFKA_REFUSALS = "/opt/kafka/logs/kafka-authorizer.log";
    /** Reads the log in which the broker keeps topics, settings, users and ACLs. */
    private static final String KAFKA_METADATA_RECORDS = "KAFKA_HEAP_OPTS=-Xmx128m "
            + "/opt/kafka/bin/kafka-dump-log.sh --cluster-metadata-decoder "
            + "--files \"$(ls /var/lib/kafka/data/__cluster_metadata-0/*.log | paste -sd,)\"";
    private static final List<String> KAFKA_SECURITY_RECORDS =
            List.of("USER_SCRAM_CREDENTIAL_RECORD", "ACCESS_CONTROL_ENTRY_RECORD");
    private static final String PROBE_CLASSES = "/opt/probe/";
    private static final String PROBE_PACKAGE = AccessProbe.class.getPackageName().replace('.', '/');
    private static final Duration KAFKA_CLIENT_LIFETIME = Duration.ofMinutes(10);
    /** The variable that holds each Kafka user's password, as in docker-compose.yml and init-kafka.sh. */
    private static final Map<String, String> KAFKA_PASSWORD_VARIABLES = Map.of(
            ACCOUNT_SERVICE, "KAFKA_ACCOUNT_SERVICE_PASSWORD",
            TRANSFER_SERVICE, "KAFKA_TRANSFER_SERVICE_PASSWORD",
            AUDIT_SERVICE, "KAFKA_AUDIT_SERVICE_PASSWORD",
            NOTIFICATION_SERVICE, "KAFKA_NOTIFICATION_SERVICE_PASSWORD",
            OPEN_BANKING_SERVICE, "KAFKA_OPEN_BANKING_SERVICE_PASSWORD",
            AML_MONITOR, "KAFKA_AML_MONITOR_PASSWORD",
            ITGC_CONTROLS, "KAFKA_ITGC_CONTROLS_PASSWORD",
            GATEWAY, "KAFKA_GATEWAY_PASSWORD");
    /** The hold job every few seconds instead of every minute, so an alert's parties are kept within the test. */
    private static final String FAST_PARTY_HOLD =
            "{\"corebank\":{\"aml\":{\"parties\":{\"interval\":\"5s\",\"initial-delay\":\"5s\"}}}}";
    /**
     * The IT general controls every ten seconds instead of every six hours, so a test sees a finding come and go, and
     * an account unused after a minute instead of 60 days: longer than that Keycloak has not recorded logins here.
     */
    private static final String FAST_CONTROLS = "{\"corebank\":{\"itgc\":{\"controls\":{\"interval\":\"10s\","
            + "\"initial-delay\":\"10s\"},\"access\":{\"unused-after\":\"1m\"}}}}";
    private static final String DEMO_DIRECTORY = "/opt/demo/";
    private static final Duration DEMO_SCRIPT_TIMEOUT = Duration.ofMinutes(1);
    private static final int ACCOUNT_HTTP_PORT = 8080;
    private static final String RECONCILIATION_EVERY_TEN_SECONDS = "*/10 * * * * *";
    private static final String RECONCILIATION_LOCK_AT_LEAST_FOR = "5s";
    private static final int TRANSFER_HTTP_PORT = 8081;
    private static final int AUDIT_HTTP_PORT = 8082;
    private static final int GATEWAY_HTTP_PORT = 8083;
    private static final int OPEN_BANKING_HTTP_PORT = 8084;
    private static final int AML_MONITOR_HTTP_PORT = 8085;
    private static final int ITGC_CONTROLS_HTTP_PORT = 8086;
    /** The realm's AML staff (amlanalyst1, amlsupervisor1, ...) have a password of their own. */
    private static final String AML_STAFF_PREFIX = "aml";
    /** So has the reviewer of the IT general controls (itgcreviewer1, ADR-0033). */
    private static final String ITGC_STAFF_PREFIX = "itgc";
    /** And the information security officers, who decide on the reviewers' access (infosecofficer1, ADR-0033). */
    private static final String INFOSEC_STAFF_PREFIX = "infosec";
    /**
     * Consents unanswered for 15 seconds expire, and the expiry job looks every second, so a test sees an expiry
     * (ADR-0026). Still far longer than a test takes to authorise a consent it just requested.
     */
    private static final String FAST_CONSENT_EXPIRY = """
            {"corebank":{"consents":{"authorisation-window":"15s","expiry":{"interval":"1s","initial-delay":"1s"}}}}""";
    /** Keycloak's events every two seconds instead of every minute, so a test sees them recorded (ADR-0035). */
    private static final String FAST_IDENTITY_EVENTS = """
            {"corebank":{"audit":{"identity-events":{"interval":"2s","initial-delay":"1s"}}}}""";
    /** Requests without a valid token are counted every two seconds instead of every minute (ADR-0036). */
    private static final String FAST_REFUSAL_SUMMARY = """
            {"corebank":{"gateway":{"refusals":{"summary-interval":"2s"}}}}""";
    /** Health and Prometheus metrics of each service, on a port of its own (ADR-0018). */
    private static final Map<String, Integer> MANAGEMENT_PORTS = Map.of(
            ACCOUNT_SERVICE, 8090,
            TRANSFER_SERVICE, 8091,
            AUDIT_SERVICE, 8092,
            GATEWAY, 8093,
            GATEWAY_SMALL_LIMITS, 8093,
            NOTIFICATION_SERVICE, 8094,
            OPEN_BANKING_SERVICE, 8095,
            AML_MONITOR, 8096,
            ITGC_CONTROLS, 8097);
    private static final int REDIS_PORT = 6379;
    private static final String REDIS = "redis";
    /**
     * The small-limit gateway's own Redis. Sharing one would share the buckets: the key prefix is fixed and the ACL
     * forbids SELECT, so the limit test would drain a user's bucket for the scenario gateway too.
     */
    private static final String REDIS_SMALL_LIMITS = "redis-small-limits";
    private static final String REDIS_START_SCRIPT = "/usr/local/bin/start-redis.sh";
    /** Where infra/redis/start-redis.sh looks for the certificates, as docker-compose.yml mounts them. */
    private static final String REDIS_TLS_DIRECTORY = "/tls/";
    private static final String REDIS_USERNAME = "transfer-service";
    private static final String REDIS_GATEWAY_USERNAME = "gateway";
    /** Only root reads it in the Redis container; the start script hands Redis its own copy. */
    private static final int OWNER_READ = 0400;
    private static final int PARTITIONS = 3;
    private static final List<String> DEAD_LETTER_TOPICS = List.of("banking.dlt.audit-service",
            "banking.dlt.notification-service", "banking.dlt.aml-monitor", "banking.dlt.itgc-controls");
    private static final Duration SERVICE_STARTUP_TIMEOUT = Duration.ofMinutes(3);
    /** Where the services find the development PKI (ADR-0013) inside their containers. */
    private static final String TLS_DIRECTORY = "/etc/corebank/tls/";
    /**
     * Readable by the services' non-root user, whose group is root; certificates may be read by anyone. The files are
     * copied as root:root: a host file would keep its owner, a group the service user is not in.
     */
    private static final int OWNER_AND_GROUP_READ = 0440;
    private static final int EVERYONE_READ = 0444;
    private static final int KEY_BYTES = 32;
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Posting recovery within seconds instead of minutes, so a recovery is seen in a test. The startup checks still
     * hold: grace (6 s) exceeds the posting budget (5 s), and the lock (25 s) a full run of budgets: a batch of
     * transfers and a batch of reversals (2 x 2 x 5 s, ADR-0016).
     */
    private static final String FAST_POSTING_RECOVERY = """
            {"corebank":{"transfer":{"jobs":{"posting-recovery":{"initial-delay":"1s","fixed-delay":"2s",\
            "grace":"6s","batch-size":2,"initial-backoff":"2s","max-backoff":"4s","lock-at-most-for":"25s"}}}}}""";
    /**
     * Small buckets refilling one request per second, so a test reaches the limit in a few requests (ADR-0015). Only
     * {@link #GATEWAY_SMALL_LIMITS} runs them.
     */
    private static final String SMALL_RATE_LIMITS = """
            {"corebank":{"gateway":{"rate-limit":{"standard":{"replenish-rate":1,"burst-capacity":5},\
            "transfer-write":{"replenish-rate":1,"burst-capacity":2}}}}}""";

    private final Path repository = Path.of(System.getProperty("corebank.repository.dir", ".."));
    private final String version = System.getProperty("corebank.version", "0.1.0-SNAPSHOT");
    /** Generated per run: the databases live only as long as the test run. */
    private final String databaseAdminPassword = UUID.randomUUID().toString();
    /** Each service's own role and password (ADR-0029), generated per run like the administrator's password. */
    private final List<DatabaseLogin> databaseLogins = List.of(
            DatabaseLogin.generated("ACCOUNT", ACCOUNT_DATABASE, "account_service"),
            DatabaseLogin.generated("TRANSFER", TRANSFER_DATABASE, "transfer_service"),
            DatabaseLogin.generated("AUDIT", AUDIT_DATABASE, "audit_service"),
            DatabaseLogin.generated("NOTIFICATION", NOTIFICATION_DATABASE, "notification_service"),
            DatabaseLogin.generated("OPEN_BANKING", OPEN_BANKING_DATABASE, "open_banking_service"),
            DatabaseLogin.generated("AML", AML_DATABASE, "aml_monitor"),
            DatabaseLogin.generated("ITGC", ITGC_DATABASE, "itgc_controls"));
    /** Generated per run like the database password: the realm's placeholders, never a committed value. */
    private final String demoUserPassword = "e2e-" + UUID.randomUUID();
    /** The AML staff's own password (ADR-0028), so that the demo password does not open transaction monitoring. */
    private final String amlUserPassword = "e2e-aml-" + UUID.randomUUID();
    private final String itgcUserPassword = "e2e-itgc-" + UUID.randomUUID();
    private final String infosecUserPassword = "e2e-infosec-" + UUID.randomUUID();
    private final String keycloakAdminPassword = UUID.randomUUID().toString();
    private final String transferServiceClientSecret = UUID.randomUUID().toString();
    private final String openBankingServiceClientSecret = UUID.randomUUID().toString();
    private final String demoTppClientSecret = UUID.randomUUID().toString();
    private final String itgcControlsClientSecret = UUID.randomUUID().toString();
    private final String auditServiceClientSecret = UUID.randomUUID().toString();
    /** account-service's field encryption and TCKN index keys (ADR-0014), new every run. */
    private final String accountPiiKeys = "1:" + newKey();
    private final String accountTcknIndexKey = newKey();
    /** transfer-service's field encryption and idempotency HMAC keys, and its Redis password, new every run. */
    private final String transferPiiKeys = "1:" + newKey();
    private final String auditPiiKeys = "1:" + newKey();
    private final String auditSubjectIndexKey = newKey();
    private final String openBankingPiiKeys = "1:" + newKey();
    /** aml-monitor's field encryption and IBAN index keys (ADR-0030), new every run. */
    private final String amlPiiKeys = "1:" + newKey();
    private final String itgcPiiKeys = "1:" + newKey();
    private final String amlIbanIndexKey = newKey();
    private final String transferIdempotencyHmacKey = newKey();
    private final String redisPassword = newKey();
    private final String redisGatewayPassword = newKey();
    /** Kafka's admin and one password per service user (ADR-0025), new every run. */
    private final String kafkaAdminPassword = newKey();
    /** The output of containers that were killed, by the name of the file it is kept in. */
    private final Map<String, String> logsOfKilled = new LinkedHashMap<>();
    private final Map<String, String> kafkaPasswords = KAFKA_PASSWORD_VARIABLES.keySet().stream()
            .collect(Collectors.toUnmodifiableMap(service -> service, service -> newKey()));
    private final Path certificates;
    private final Network network = Network.newNetwork();
    private final PostgreSQLContainer postgres;
    private final GenericContainer<?> redis;
    private final GenericContainer<?> redisSmallLimits;
    private final GenericContainer<?> kafka;
    private final ImageFromDockerfile kafkaInitImage = new ImageFromDockerfile("corebank-e2e/kafka-init")
            .withDockerfile(repository.resolve("infra/kafka/Dockerfile"));
    private final GenericContainer<?> kafkaInit;
    private final GenericContainer<?> keycloak;
    private final GenericContainer<?> jaeger;
    /** Built and started by the first browser test only, so the other tests do not wait for the panel's build. */
    private final GenericContainer<?> panel;
    private final ImageFromDockerfile browserTestsImage = new ImageFromDockerfile("corebank-e2e/browser-tests")
            .withDockerfile(repository.resolve(BROWSER_TESTS_DOCKERFILE));
    private final ImageFromDockerfile demoImage = new ImageFromDockerfile("corebank-e2e/demo")
            .withDockerfile(repository.resolve("infra/demo/Dockerfile"));
    private final GenericContainer<?> accountService;
    private final GenericContainer<?> transferService;
    private final GenericContainer<?> auditService;
    private final GenericContainer<?> notificationService;
    private final GenericContainer<?> openBankingService;
    private final GenericContainer<?> amlMonitor;
    private final GenericContainer<?> itgcControls;
    private final GenericContainer<?> gateway;
    private final GenericContainer<?> gatewaySmallLimits;

    private CorebankEnvironment() {
        postgres = new PostgreSQLContainer(DockerImageName.parse(POSTGRES_IMAGE))
                .withNetwork(network).withNetworkAliases("postgres")
                .withDatabaseName(MAINTENANCE_DATABASE).withUsername(DATABASE_ADMIN)
                .withPassword(databaseAdminPassword)
                .withEnv(databaseRolesEnvironment())
                // docker compose runs the same script on every start (postgres-databases); here, from the init
                // directory of a fresh database, over the local socket.
                .withCopyFileToContainer(MountableFile.forHostPath(
                                repository.resolve("infra/postgres/create-databases.sh")),
                        "/docker-entrypoint-initdb.d/10-create-databases.sh");
        certificates = DevelopmentCertificates.generate(repository, KAFKA_IMAGE,
                List.of(REDIS, REDIS_SMALL_LIMITS));
        redis = redis(REDIS);
        redisSmallLimits = redis(REDIS_SMALL_LIMITS);
        kafka = kafka();
        kafkaInit = kafkaInit();

        keycloak = new GenericContainer<>(DockerImageName.parse(KEYCLOAK_IMAGE))
                .withNetwork(network).withNetworkAliases(KEYCLOAK)
                .withCommand("start-dev", "--import-realm")
                .withEnv(Map.of(
                        "KC_BOOTSTRAP_ADMIN_USERNAME", KEYCLOAK_ADMIN,
                        "KC_BOOTSTRAP_ADMIN_PASSWORD", keycloakAdminPassword,
                        "KC_HOSTNAME", KEYCLOAK_IN_NETWORK,
                        "KC_HEALTH_ENABLED", "true",
                        "COREBANK_DEMO_USER_PASSWORD", demoUserPassword,
                        "COREBANK_AML_USER_PASSWORD", amlUserPassword,
                        "TRANSFER_SERVICE_CLIENT_SECRET", transferServiceClientSecret,
                        "OPEN_BANKING_SERVICE_CLIENT_SECRET", openBankingServiceClientSecret,
                        "DEMO_TPP_CLIENT_SECRET", demoTppClientSecret,
                        "COREBANK_PANEL_URL", PANEL_URL))
                .withEnv("COREBANK_ITGC_USER_PASSWORD", itgcUserPassword)
                .withEnv("COREBANK_INFOSEC_USER_PASSWORD", infosecUserPassword)
                .withEnv("ITGC_CONTROLS_CLIENT_SECRET", itgcControlsClientSecret)
                .withEnv("AUDIT_SERVICE_CLIENT_SECRET", auditServiceClientSecret)
                .withCopyFileToContainer(MountableFile.forHostPath(
                        repository.resolve("infra/keycloak/realm-export.json")),
                        "/opt/keycloak/data/import/realm-export.json")
                .withExposedPorts(KEYCLOAK_HTTP_PORT, KEYCLOAK_MANAGEMENT_PORT)
                .waitingFor(Wait.forHttp("/health/ready").forPort(KEYCLOAK_MANAGEMENT_PORT)
                        .withStartupTimeout(SERVICE_STARTUP_TIMEOUT));

        jaeger = new GenericContainer<>(DockerImageName.parse(JAEGER_IMAGE))
                .withNetwork(network).withNetworkAliases(JAEGER)
                .withExposedPorts(JAEGER_QUERY_PORT)
                .waitingFor(Wait.forHttp("/").forPort(JAEGER_QUERY_PORT));

        accountService = service(ACCOUNT_SERVICE, ACCOUNT_HTTP_PORT, Map.of(
                "ACCOUNT_DB_URL", jdbcUrlInNetwork(ACCOUNT_DATABASE),
                "ACCOUNT_DB_USERNAME", login(ACCOUNT_DATABASE).role(),
                "ACCOUNT_DB_PASSWORD", login(ACCOUNT_DATABASE).password(),
                "KEYCLOAK_ISSUER_URI", KEYCLOAK_ISSUER,
                "GRPC_TLS_CERTIFICATE", "file:" + TLS_DIRECTORY + DevelopmentCertificates.SERVER_CERTIFICATE,
                "GRPC_TLS_PRIVATE_KEY", "file:" + TLS_DIRECTORY + DevelopmentCertificates.SERVER_PRIVATE_KEY,
                "ACCOUNT_PII_KEYS", accountPiiKeys,
                "ACCOUNT_TCKN_INDEX_KEY", accountTcknIndexKey,
                // The nightly reconciliation (ADR-0023) every ten seconds, so the tests can read its runs.
                "RECONCILIATION_CRON", RECONCILIATION_EVERY_TEN_SECONDS,
                "RECONCILIATION_LOCK_AT_LEAST_FOR", RECONCILIATION_LOCK_AT_LEAST_FOR))
                .withCopyToContainer(readable(certificates, DevelopmentCertificates.SERVER_CERTIFICATE,
                        EVERYONE_READ), TLS_DIRECTORY + DevelopmentCertificates.SERVER_CERTIFICATE)
                .withCopyToContainer(readable(certificates, DevelopmentCertificates.SERVER_PRIVATE_KEY,
                        OWNER_AND_GROUP_READ), TLS_DIRECTORY + DevelopmentCertificates.SERVER_PRIVATE_KEY);
        transferService = service(TRANSFER_SERVICE, TRANSFER_HTTP_PORT, Map.ofEntries(
                Map.entry("TRANSFER_DB_URL", jdbcUrlInNetwork(TRANSFER_DATABASE)),
                Map.entry("TRANSFER_DB_USERNAME", login(TRANSFER_DATABASE).role()),
                Map.entry("TRANSFER_DB_PASSWORD", login(TRANSFER_DATABASE).password()),
                Map.entry("REDIS_HOST", REDIS),
                Map.entry("REDIS_TRANSFER_SERVICE_USERNAME", REDIS_USERNAME),
                Map.entry("REDIS_TRANSFER_SERVICE_PASSWORD", redisPassword),
                Map.entry("REDIS_TLS_CA", "file:" + TLS_DIRECTORY + DevelopmentCertificates.CA_CERTIFICATE),
                Map.entry("ACCOUNT_SERVICE_GRPC_TARGET", "static://" + ACCOUNT_SERVICE + ":9090"),
                Map.entry("SPRING_APPLICATION_JSON", FAST_POSTING_RECOVERY),
                Map.entry("KEYCLOAK_ISSUER_URI", KEYCLOAK_ISSUER),
                Map.entry("TRANSFER_SERVICE_CLIENT_SECRET", transferServiceClientSecret),
                Map.entry("GRPC_TLS_CA", "file:" + TLS_DIRECTORY + DevelopmentCertificates.CA_CERTIFICATE),
                Map.entry("TRANSFER_PII_KEYS", transferPiiKeys),
                Map.entry("TRANSFER_IDEMPOTENCY_HMAC_KEY", transferIdempotencyHmacKey),
                Map.entry("GRPC_SERVER_TLS_CERTIFICATE",
                        "file:" + TLS_DIRECTORY + DevelopmentCertificates.TRANSFER_SERVICE_CERTIFICATE),
                Map.entry("GRPC_SERVER_TLS_PRIVATE_KEY",
                        "file:" + TLS_DIRECTORY + DevelopmentCertificates.TRANSFER_SERVICE_PRIVATE_KEY)))
                .withCopyToContainer(readable(certificates, DevelopmentCertificates.TRANSFER_SERVICE_CERTIFICATE,
                        EVERYONE_READ), TLS_DIRECTORY + DevelopmentCertificates.TRANSFER_SERVICE_CERTIFICATE)
                .withCopyToContainer(readable(certificates, DevelopmentCertificates.TRANSFER_SERVICE_PRIVATE_KEY,
                        OWNER_AND_GROUP_READ), TLS_DIRECTORY + DevelopmentCertificates.TRANSFER_SERVICE_PRIVATE_KEY);
        auditService = service(AUDIT_SERVICE, AUDIT_HTTP_PORT, Map.of(
                "AUDIT_DB_URL", jdbcUrlInNetwork(AUDIT_DATABASE),
                "AUDIT_DB_USERNAME", login(AUDIT_DATABASE).role(),
                "AUDIT_DB_PASSWORD", login(AUDIT_DATABASE).password(),
                "KEYCLOAK_ISSUER_URI", KEYCLOAK_ISSUER,
                "KEYCLOAK_ADMIN_URI", KEYCLOAK_IN_NETWORK + "/admin/realms/corebank",
                "AUDIT_SERVICE_CLIENT_SECRET", auditServiceClientSecret,
                "AUDIT_PII_KEYS", auditPiiKeys,
                "AUDIT_SUBJECT_INDEX_KEY", auditSubjectIndexKey,
                "SPRING_APPLICATION_JSON", FAST_IDENTITY_EVENTS));
        notificationService = service(NOTIFICATION_SERVICE, 0, Map.of(
                "NOTIFICATION_DB_URL", jdbcUrlInNetwork(NOTIFICATION_DATABASE),
                "NOTIFICATION_DB_USERNAME", login(NOTIFICATION_DATABASE).role(),
                "NOTIFICATION_DB_PASSWORD", login(NOTIFICATION_DATABASE).password()));
        openBankingService = service(OPEN_BANKING_SERVICE, OPEN_BANKING_HTTP_PORT, Map.of(
                "OPEN_BANKING_DB_URL", jdbcUrlInNetwork(OPEN_BANKING_DATABASE),
                "OPEN_BANKING_DB_USERNAME", login(OPEN_BANKING_DATABASE).role(),
                "OPEN_BANKING_DB_PASSWORD", login(OPEN_BANKING_DATABASE).password(),
                "KEYCLOAK_ISSUER_URI", KEYCLOAK_ISSUER,
                "ACCOUNT_SERVICE_GRPC_TARGET", "static://" + ACCOUNT_SERVICE + ":9090",
                "TRANSFER_SERVICE_GRPC_TARGET", "static://" + TRANSFER_SERVICE + ":9091",
                "GRPC_TLS_CA", "file:" + TLS_DIRECTORY + DevelopmentCertificates.CA_CERTIFICATE,
                "OPEN_BANKING_SERVICE_CLIENT_SECRET", openBankingServiceClientSecret,
                "OPEN_BANKING_PII_KEYS", openBankingPiiKeys,
                "SPRING_APPLICATION_JSON", FAST_CONSENT_EXPIRY));
        amlMonitor = service(AML_MONITOR, AML_MONITOR_HTTP_PORT, Map.of(
                "KEYCLOAK_ISSUER_URI", KEYCLOAK_ISSUER,
                "AML_DB_URL", jdbcUrlInNetwork(AML_DATABASE),
                "AML_DB_USERNAME", login(AML_DATABASE).role(),
                "AML_DB_PASSWORD", login(AML_DATABASE).password(),
                "AML_PII_KEYS", amlPiiKeys,
                "AML_IBAN_INDEX_KEY", amlIbanIndexKey,
                "SPRING_APPLICATION_JSON", FAST_PARTY_HOLD));
        itgcControls = service(ITGC_CONTROLS, ITGC_CONTROLS_HTTP_PORT, Map.of(
                "KEYCLOAK_ISSUER_URI", KEYCLOAK_ISSUER,
                "ITGC_DB_URL", jdbcUrlInNetwork(ITGC_DATABASE),
                "ITGC_DB_USERNAME", login(ITGC_DATABASE).role(),
                "ITGC_DB_PASSWORD", login(ITGC_DATABASE).password(),
                "ITGC_CONTROLS_CLIENT_SECRET", itgcControlsClientSecret,
                "ITGC_PII_KEYS", itgcPiiKeys,
                "KEYCLOAK_ADMIN_URI", KEYCLOAK_IN_NETWORK + "/admin/realms/corebank",
                "GATEWAY_URI", "http://" + GATEWAY + ":" + GATEWAY_HTTP_PORT,
                "SPRING_APPLICATION_JSON", FAST_CONTROLS));
        ImageFromDockerfile gatewayImage = image(GATEWAY);
        // As in docker-compose.yml: the panel's nginx names the browser, and only it is believed (ADR-0015).
        gateway = gateway(GATEWAY, gatewayImage, REDIS, Map.of("GATEWAY_TRUSTED_PROXIES", PANEL,
                "SPRING_APPLICATION_JSON", FAST_REFUSAL_SUMMARY));
        panel = new GenericContainer<>(new ImageFromDockerfile("corebank-e2e/" + PANEL)
                .withDockerfile(repository.resolve("frontend/panel/Dockerfile")))
                .withNetwork(network).withNetworkAliases(PANEL)
                .withEnv(Map.of(
                        "PANEL_KEYCLOAK_URL", KEYCLOAK_IN_NETWORK,
                        "PANEL_GATEWAY_URL", "http://" + GATEWAY + ":" + GATEWAY_HTTP_PORT))
                .withExposedPorts(PANEL_PORT)
                .waitingFor(Wait.forHttp("/").forPort(PANEL_PORT));
        gatewaySmallLimits = gateway(GATEWAY_SMALL_LIMITS, gatewayImage, REDIS_SMALL_LIMITS,
                Map.of("SPRING_APPLICATION_JSON", SMALL_RATE_LIMITS))
                .dependsOn(redisSmallLimits);

        Stream.of(postgres, redis, redisSmallLimits, kafka, keycloak, jaeger).parallel()
                .forEach(GenericContainer::start);
        kafkaInit.start();
        Stream.of(accountService, transferService, auditService, notificationService, openBankingService, amlMonitor,
                        itgcControls, gateway, gatewaySmallLimits)
                .parallel().forEach(GenericContainer::start);
    }

    public static CorebankEnvironment get() {
        return Holder.INSTANCE;
    }

    /**
     * Builds the environment only after this class is fully initialised. The constructor starts containers on other
     * threads, and a lambda of this class run there waits for this class's initialisation: built in this class's own
     * static initialiser, the run deadlocked (docs/ai-workflow.md, week 4 step 6).
     */
    private static final class Holder {

        private static final CorebankEnvironment INSTANCE = new CorebankEnvironment();

        private Holder() {
        }
    }

    public String baseUrl(String service) {
        GenericContainer<?> container = container(service);
        return "http://" + container.getHost() + ":" + container.getFirstMappedPort();
    }

    /** The service's management port (health and metrics, ADR-0018) as the tests reach it. */
    public String managementUrl(String service) {
        GenericContainer<?> container = container(service);
        return "http://" + container.getHost() + ":" + container.getMappedPort(MANAGEMENT_PORTS.get(service));
    }

    /** A file or directory of the repository, such as the Prometheus rules the tests compare with the services. */
    public Path repositoryPath(String relativePath) {
        return repository.resolve(relativePath);
    }

    /** Jaeger's query API and UI as the tests reach it; every service sends its spans there. */
    public String jaegerUrl() {
        return "http://" + jaeger.getHost() + ":" + jaeger.getMappedPort(JAEGER_QUERY_PORT);
    }

    /**
     * Builds the panel's and the browser tests' images and starts the panel, once per run. Called before a test
     * creates what the browser works on, so that the builds do not count towards the business day it needs.
     */
    public synchronized void prepareBrowserTests() {
        if (!panel.isRunning()) {
            panel.start();
        }
        browserTestsImage.get();
    }

    /**
     * Runs one of the panel's browser tests (e2e-tests/browser/tests, named without its ending) in the Playwright
     * image, against the panel built from frontend/panel, the gateway and Keycloak. The browser shares the panel
     * container's network (see {@link #PANEL_URL}) and reaches Keycloak under its name there. The settings name the
     * staff and what to look for; the run's output is returned whether it passed or not.
     */
    public synchronized BrowserTestRun runBrowserTests(String test, Map<String, String> settings) {
        prepareBrowserTests();
        ToStringConsumer output = new ToStringConsumer();
        try (GenericContainer<?> browser = new GenericContainer<>(browserTestsImage)
                .withNetworkMode("container:" + panel.getContainerId())
                .withCommand("npx", "playwright", "test", test)
                .withEnv(settings)
                .withEnv("PANEL_URL", PANEL_URL)
                .withLogConsumer(output)
                .withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(BROWSER_TESTS_TIMEOUT))) {
            browser.start();
            return new BrowserTestRun(true, output.toUtf8String());
        } catch (ContainerLaunchException exception) {
            return new BrowserTestRun(false, output.toUtf8String());
        }
    }

    /**
     * Runs one of the demo scripts (scripts/) as docker-compose.yml does, in the demo image on the services' network.
     * Returns its output; a failed script fails the test with it.
     */
    String runDemoScript(String script, List<String> files, String argument, Map<String, String> settings) {
        ToStringConsumer output = new ToStringConsumer();
        try (GenericContainer<?> demo = new GenericContainer<>(demoImage)
                .withNetwork(network)
                .withCreateContainerCmdModifier(command -> command.withEntrypoint("bash", DEMO_DIRECTORY + script))
                .withCommand(argument)
                .withEnv(settings)
                .withEnv(Map.of("KEYCLOAK_URL", KEYCLOAK_IN_NETWORK,
                        "GATEWAY_URL", "http://" + GATEWAY + ":" + GATEWAY_HTTP_PORT))
                .withLogConsumer(output)
                .withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(DEMO_SCRIPT_TIMEOUT))) {
            Stream.concat(Stream.of(script), files.stream()).forEach(file -> demo.withCopyFileToContainer(
                    MountableFile.forHostPath(repository.resolve("scripts").resolve(file)), DEMO_DIRECTORY + file));
            demo.start();
            return output.toUtf8String();
        } catch (ContainerLaunchException exception) {
            throw new IllegalStateException(script + " " + argument + " failed: " + output.toUtf8String(), exception);
        }
    }

    /** The realm's token endpoint as the tests reach it; the tokens still name {@link #KEYCLOAK_ISSUER}. */
    public String tokenEndpoint() {
        return openIdConnectEndpoint("token");
    }

    /** An OpenID Connect endpoint of the realm ({@code auth}, {@code token}, ...) as the tests reach it. */
    public String openIdConnectEndpoint(String name) {
        return keycloakAsReachedByTests() + REALM_PATH + "/protocol/openid-connect/" + name;
    }

    /**
     * A URL taken from one of Keycloak's pages, such as a login form's action. Keycloak names itself by its address
     * inside the network; the tests reach it through the mapped port instead.
     */
    public String reachableFromTests(String keycloakUrl) {
        return keycloakUrl.replace(KEYCLOAK_IN_NETWORK, keycloakAsReachedByTests());
    }

    private String keycloakAsReachedByTests() {
        return "http://" + keycloak.getHost() + ":" + keycloak.getMappedPort(KEYCLOAK_HTTP_PORT);
    }

    /** The secret of the realm's synthetic third party provider, demo-tpp, in this run (ADR-0026). */
    public String demoTppClientSecret() {
        return demoTppClientSecret;
    }

    /** The secret of itgc-controls' read-only client in this run (ADR-0033). */
    public String itgcControlsClientSecret() {
        return itgcControlsClientSecret;
    }

    /** The secret of audit-service's client, which reads the realm's events, in this run (ADR-0035). */
    String auditServiceClientSecret() {
        return auditServiceClientSecret;
    }

    /** A path of Keycloak's admin API for the realm, such as {@code /users}, as the tests reach it. */
    public String realmAdministrationUrl(String path) {
        return keycloakAsReachedByTests() + "/admin" + REALM_PATH + path;
    }

    /** Where Keycloak's own administrator, whom no service knows, asks for a token. */
    String administratorTokenEndpoint() {
        return keycloakAsReachedByTests() + "/realms/master/protocol/openid-connect/token";
    }

    String keycloakAdministrator() {
        return KEYCLOAK_ADMIN;
    }

    String keycloakAdministratorPassword() {
        return keycloakAdminPassword;
    }

    /** The password every synthetic realm user but the AML staff and the control reviewer got in this run. */
    public String demoUserPassword() {
        return demoUserPassword;
    }

    /** The named synthetic realm user's password in this run: that of their group of staff, or the demo password. */
    public String passwordOf(String username) {
        if (username.startsWith(ITGC_STAFF_PREFIX)) {
            return itgcUserPassword;
        }
        if (username.startsWith(INFOSEC_STAFF_PREFIX)) {
            return infosecUserPassword;
        }
        return username.startsWith(AML_STAFF_PREFIX) ? amlUserPassword : demoUserPassword;
    }

    /** The services' databases as PostgreSQL's administrator, the way an operator would look into them. */
    public Databases databases() {
        return new Databases(this::jdbcUrlOnHost, DATABASE_ADMIN, databaseAdminPassword);
    }

    /** Every service's own login to PostgreSQL in this run (ADR-0029). */
    public List<DatabaseLogin> databaseLogins() {
        return databaseLogins;
    }

    /** The address of one of PostgreSQL's databases from the host running the tests. */
    public String jdbcUrlOnHost(String database) {
        return "jdbc:postgresql://" + postgres.getHost() + ":"
                + postgres.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT) + "/" + database;
    }

    /** PostgreSQL's own database, which no service's role may connect to either. */
    public static String maintenanceDatabase() {
        return MAINTENANCE_DATABASE;
    }

    private DatabaseLogin login(String database) {
        return databaseLogins.stream().filter(login -> login.database().equals(database)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("no login for " + database));
    }

    /** What create-databases.sh needs to create every service's role and database (ADR-0029). */
    private Map<String, String> databaseRolesEnvironment() {
        Map<String, String> environment = new HashMap<>();
        environment.put("SERVICE_DATABASES", databaseLogins.stream().map(DatabaseLogin::serviceDatabasesEntry)
                .collect(Collectors.joining(" ")));
        databaseLogins.forEach(login -> {
            environment.put(login.roleVariable(), login.role());
            environment.put(login.passwordVariable(), login.password());
        });
        return environment;
    }

    /** Everything the service has written to standard output and error since its container started. */
    public String logs(String service) {
        return container(service).getLogs();
    }

    /** Freezes every process of the service: requests to it neither fail nor get an answer until it is resumed. */
    public void pause(String service) {
        GenericContainer<?> container = container(service);
        container.getDockerClient().pauseContainerCmd(container.getContainerId()).exec();
    }

    public void resume(String service) {
        GenericContainer<?> container = container(service);
        container.getDockerClient().unpauseContainerCmd(container.getContainerId()).exec();
    }

    /** Removes the container without letting the service shut down (as a crash would), keeping its logs. */
    public String kill(String service) {
        GenericContainer<?> container = container(service);
        String logs = container.getLogs();
        logsOfKilled.put("%s-killed-%d.log".formatted(service, logsOfKilled.size() + 1), logs);
        container.stop();
        return logs;
    }

    /** Starts a new container of the service and waits until it is ready. */
    public void start(String service) {
        container(service).start();
    }

    /**
     * Keeps every service's output under target/e2e-logs for a failed CI run (synthetic data only), with the panel's,
     * Keycloak's and Jaeger's: when logins or trace queries fail, their side of the story is needed too. A service
     * that a test killed has a file for each of its containers, so an earlier test's failure can still be explained.
     */
    public void saveLogs(Path directory) {
        try {
            Files.createDirectories(directory);
            for (String service : List.of(ACCOUNT_SERVICE, TRANSFER_SERVICE, AUDIT_SERVICE, NOTIFICATION_SERVICE,
                    OPEN_BANKING_SERVICE, AML_MONITOR, ITGC_CONTROLS, GATEWAY, GATEWAY_SMALL_LIMITS)) {
                if (container(service).isRunning()) {
                    Files.writeString(directory.resolve(service + ".log"), logs(service), StandardCharsets.UTF_8);
                }
            }
            for (Map.Entry<String, String> killed : logsOfKilled.entrySet()) {
                Files.writeString(directory.resolve(killed.getKey()), killed.getValue(), StandardCharsets.UTF_8);
            }
            for (Map.Entry<String, GenericContainer<?>> infrastructure : Map.of(PANEL, panel, KEYCLOAK, keycloak,
                    JAEGER, jaeger).entrySet()) {
                if (infrastructure.getValue().isRunning()) {
                    Files.writeString(directory.resolve(infrastructure.getKey() + ".log"),
                            infrastructure.getValue().getLogs(), StandardCharsets.UTF_8);
                }
            }
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private GenericContainer<?> container(String service) {
        GenericContainer<?> container = Map.of(ACCOUNT_SERVICE, accountService, TRANSFER_SERVICE, transferService,
                AUDIT_SERVICE, auditService, NOTIFICATION_SERVICE, notificationService,
                OPEN_BANKING_SERVICE, openBankingService, AML_MONITOR, amlMonitor, ITGC_CONTROLS, itgcControls,
                GATEWAY, gateway,
                GATEWAY_SMALL_LIMITS, gatewaySmallLimits).get(service);
        if (container == null) {
            throw new IllegalArgumentException("Unknown service " + service);
        }
        return container;
    }

    private GenericContainer<?> service(String name, int httpPort, Map<String, String> environment) {
        return service(name, image(name), httpPort, environment);
    }

    /**
     * A container of the image under the given network alias, which is also the name tests and logs use. Every
     * service gets the development CA; a service with a Kafka user gets its password.
     */
    private GenericContainer<?> service(String alias, ImageFromDockerfile image, int httpPort,
                                        Map<String, String> environment) {
        GenericContainer<?> container = new GenericContainer<>(image)
                .withNetwork(network).withNetworkAliases(alias)
                .withEnv(environment)
                .withEnv("KAFKA_BOOTSTRAP_SERVERS", KAFKA_INTERNAL_LISTENER)
                .withEnv("KAFKA_TLS_CA", TLS_DIRECTORY + DevelopmentCertificates.CA_CERTIFICATE)
                .withEnv("OTLP_TRACES_ENDPOINT", OTLP_TRACES_ENDPOINT)
                .withCopyToContainer(readable(certificates, DevelopmentCertificates.CA_CERTIFICATE, EVERYONE_READ),
                        TLS_DIRECTORY + DevelopmentCertificates.CA_CERTIFICATE)
                .dependsOn(postgres, redis, kafka, jaeger)
                .waitingFor(Wait.forLogMessage(".*Started \\w+Application in .*\\n", 1)
                        .withStartupTimeout(SERVICE_STARTUP_TIMEOUT));
        if (kafkaPasswords.containsKey(alias)) {
            container.withEnv(KAFKA_PASSWORD_VARIABLES.get(alias), kafkaPasswords.get(alias));
        }
        // The HTTP port first: baseUrl reads the first mapped port.
        if (httpPort > 0) {
            container.withExposedPorts(httpPort, MANAGEMENT_PORTS.get(alias));
        } else {
            container.withExposedPorts(MANAGEMENT_PORTS.get(alias));
        }
        return container;
    }

    /** The service's image, built from its jar with its own Dockerfile; one image may run in several containers. */
    private ImageFromDockerfile image(String name) {
        Path serviceDirectory = repository.resolve("services").resolve(name);
        Path jar = serviceDirectory.resolve("target").resolve(name + "-" + version + ".jar");
        if (!Files.isRegularFile(jar)) {
            throw new IllegalStateException("Missing " + jar + ": build with ./mvnw -Pe2e -pl e2e-tests -am verify");
        }
        return new ImageFromDockerfile("corebank-e2e/" + name)
                .withFileFromPath("Dockerfile", serviceDirectory.resolve("Dockerfile"))
                .withFileFromPath("target/" + jar.getFileName(), jar);
    }

    /** A gateway in front of the services with an API, keeping its buckets in the named Redis. */
    private GenericContainer<?> gateway(String alias, ImageFromDockerfile image, String redisHost,
                                        Map<String, String> settings) {
        Map<String, String> environment = new HashMap<>(Map.of(
                "REDIS_HOST", redisHost,
                "REDIS_GATEWAY_USERNAME", REDIS_GATEWAY_USERNAME,
                "REDIS_GATEWAY_PASSWORD", redisGatewayPassword,
                "REDIS_TLS_CA", "file:" + TLS_DIRECTORY + DevelopmentCertificates.CA_CERTIFICATE,
                "KEYCLOAK_ISSUER_URI", KEYCLOAK_ISSUER,
                "ACCOUNT_SERVICE_URI", "http://" + ACCOUNT_SERVICE + ":" + ACCOUNT_HTTP_PORT,
                "TRANSFER_SERVICE_URI", "http://" + TRANSFER_SERVICE + ":" + TRANSFER_HTTP_PORT,
                "AUDIT_SERVICE_URI", "http://" + AUDIT_SERVICE + ":" + AUDIT_HTTP_PORT,
                "OPEN_BANKING_SERVICE_URI", "http://" + OPEN_BANKING_SERVICE + ":" + OPEN_BANKING_HTTP_PORT,
                "AML_MONITOR_URI", "http://" + AML_MONITOR + ":" + AML_MONITOR_HTTP_PORT));
        environment.put("ITGC_CONTROLS_URI", "http://" + ITGC_CONTROLS + ":" + ITGC_CONTROLS_HTTP_PORT);
        // Both gateways are the same Kafka user, whatever their network alias.
        environment.put(KAFKA_PASSWORD_VARIABLES.get(GATEWAY), kafkaPasswords.get(GATEWAY));
        environment.putAll(settings);
        return service(alias, image, GATEWAY_HTTP_PORT, environment);
    }

    /**
     * Redis with the repository's start script: TLS with a certificate from the development CA, the default user
     * disabled, and the ACL users of transfer-service and the gateway.
     */
    private GenericContainer<?> redis(String alias) {
        return new GenericContainer<>(DockerImageName.parse(REDIS_IMAGE))
                .withNetwork(network).withNetworkAliases(alias).withExposedPorts(REDIS_PORT)
                .withEnv(Map.of(
                        "REDIS_TRANSFER_SERVICE_USERNAME", REDIS_USERNAME,
                        "REDIS_TRANSFER_SERVICE_PASSWORD", redisPassword,
                        "REDIS_GATEWAY_USERNAME", REDIS_GATEWAY_USERNAME,
                        "REDIS_GATEWAY_PASSWORD", redisGatewayPassword))
                .withCopyFileToContainer(MountableFile.forHostPath(repository.resolve("infra/redis/start-redis.sh")),
                        REDIS_START_SCRIPT)
                .withCopyToContainer(readable(certificates, DevelopmentCertificates.CA_CERTIFICATE, EVERYONE_READ),
                        REDIS_TLS_DIRECTORY + DevelopmentCertificates.CA_CERTIFICATE)
                .withCopyToContainer(readable(certificates, DevelopmentCertificates.REDIS_CERTIFICATE, EVERYONE_READ),
                        REDIS_TLS_DIRECTORY + DevelopmentCertificates.REDIS_CERTIFICATE)
                .withCopyToContainer(readable(certificates, DevelopmentCertificates.REDIS_PRIVATE_KEY, OWNER_READ),
                        REDIS_TLS_DIRECTORY + DevelopmentCertificates.REDIS_PRIVATE_KEY)
                .withCreateContainerCmdModifier(command -> command.withEntrypoint("/bin/sh", REDIS_START_SCRIPT))
                .waitingFor(Wait.forLogMessage(".*Ready to accept connections tls.*\\n", 1));
    }

    /** A base64 256-bit key, as `openssl rand -base64 32` makes one. */
    private static String newKey() {
        byte[] key = new byte[KEY_BYTES];
        RANDOM.nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    private static Transferable readable(Path directory, String file, int mode) {
        try {
            return Transferable.of(Files.readAllBytes(directory.resolve(file)), mode);
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the development certificate " + file, exception);
        }
    }

    private static String jdbcUrlInNetwork(String database) {
        return "jdbc:postgresql://postgres:5432/" + database;
    }

    /**
     * Kafka with the repository's start script (ADR-0025). The image's user reads the key: this run's own key in a
     * container that lives only as long as the run, so it is readable by anyone there.
     */
    private GenericContainer<?> kafka() {
        return new GenericContainer<>(DockerImageName.parse(KAFKA_IMAGE))
                .withNetwork(network).withNetworkAliases(KAFKA)
                .withEnv("KAFKA_ADMIN_PASSWORD", kafkaAdminPassword)
                .withCopyFileToContainer(MountableFile.forHostPath(repository.resolve("infra/kafka/start-kafka.sh")),
                        KAFKA_SCRIPTS_DIRECTORY + "start-kafka.sh")
                .withCopyToContainer(kafkaTlsFile(DevelopmentCertificates.CA_CERTIFICATE),
                        KAFKA_TLS_DIRECTORY + DevelopmentCertificates.CA_CERTIFICATE)
                .withCopyToContainer(kafkaTlsFile(DevelopmentCertificates.KAFKA_CERTIFICATE),
                        KAFKA_TLS_DIRECTORY + DevelopmentCertificates.KAFKA_CERTIFICATE)
                .withCopyToContainer(kafkaTlsFile(DevelopmentCertificates.KAFKA_PRIVATE_KEY),
                        KAFKA_TLS_DIRECTORY + DevelopmentCertificates.KAFKA_PRIVATE_KEY)
                .withCreateContainerCmdModifier(command -> command.withEntrypoint("bash",
                        KAFKA_SCRIPTS_DIRECTORY + "start-kafka.sh"))
                .waitingFor(Wait.forLogMessage(".*Kafka Server started.*\\n", 1)
                        .withStartupTimeout(SERVICE_STARTUP_TIMEOUT));
    }

    /** As kafka-init in docker-compose.yml, and from the same image: topics, users and ACLs (infra/kafka). */
    private GenericContainer<?> kafkaInit() {
        Map<String, String> environment = new HashMap<>(Map.of(
                "KAFKA_ADMIN_PASSWORD", kafkaAdminPassword,
                "TOPICS", Stream.of(EventCatalog.values()).filter(event -> event != COMPACTED)
                        .map(EventCatalog::topic).collect(Collectors.joining(" ")),
                "COMPACTED_TOPICS", COMPACTED.topic(),
                "DEAD_LETTER_TOPICS", String.join(" ", DEAD_LETTER_TOPICS),
                "PARTITIONS", String.valueOf(PARTITIONS),
                "RETENTION_MS", TOPIC_RETENTION_MS,
                "DEAD_LETTER_RETENTION_MS", DEAD_LETTER_RETENTION_MS));
        kafkaPasswords.forEach((service, password) -> environment.put(KAFKA_PASSWORD_VARIABLES.get(service), password));
        return onTheNetwork(new GenericContainer<>(kafkaInitImage))
                .withEnv(environment)
                .withCreateContainerCmdModifier(command -> command.withEntrypoint("bash",
                        KAFKA_SCRIPTS_DIRECTORY + "init-kafka.sh"))
                .withStartupCheckStrategy(new OneShotStartupCheckStrategy().withTimeout(KAFKA_INIT_TIMEOUT))
                .dependsOn(kafka);
    }

    /**
     * A container of the Kafka image on the network, with Kafka's command-line tools and the development CA at
     * {@code /etc/kafka/tls/ca.crt}, not started: the end-to-end tests run clients in it (ADR-0025). Its default
     * command keeps it running for them.
     */
    public GenericContainer<?> newKafkaClient() {
        return kafkaTools()
                .withCreateContainerCmdModifier(command -> command.withEntrypoint("sleep"))
                .withCommand(String.valueOf(KAFKA_CLIENT_LIFETIME.toSeconds()));
    }

    /** A container that runs {@link AccessProbe} with the Kafka image's libraries, not started. */
    GenericContainer<?> newKafkaAccessProbe() {
        return kafkaTools()
                .withCopyFileToContainer(MountableFile.forClasspathResource(PROBE_PACKAGE),
                        PROBE_CLASSES + PROBE_PACKAGE)
                .withCreateContainerCmdModifier(command -> command.withEntrypoint("java"))
                .withCommand("-cp", PROBE_CLASSES + ":/opt/kafka/libs/*", AccessProbe.class.getName())
                .withExposedPorts(AccessProbe.PORT);
    }

    /** Runs kafka-init once more, as every start of the stack does, and returns what it printed. */
    public String runKafkaInitAgain() {
        try (GenericContainer<?> again = kafkaInit()) {
            again.start();
            return again.getLogs();
        }
    }

    /**
     * The users and access control lists as the broker recorded them, one record a line. Every write is a record, also
     * one that sets what was there: a password that is written again gets a new salt.
     */
    public List<String> kafkaSecurityRecords() {
        try {
            Container.ExecResult result = kafka.execInContainer("bash", "-c", KAFKA_METADATA_RECORDS);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException("Kafka's metadata cannot be read: " + result.getStderr());
            }
            return result.getStdout().lines().filter(line -> KAFKA_SECURITY_RECORDS.stream().anyMatch(line::contains))
                    .toList();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading Kafka's metadata", exception);
        }
    }

    /** The Kafka image on the network with the development CA, for the tests' clients. */
    private GenericContainer<?> kafkaTools() {
        return onTheNetwork(new GenericContainer<>(DockerImageName.parse(KAFKA_IMAGE)));
    }

    private GenericContainer<?> onTheNetwork(GenericContainer<?> kafkaImage) {
        return kafkaImage.withNetwork(network)
                .withCopyToContainer(kafkaTlsFile(DevelopmentCertificates.CA_CERTIFICATE),
                        KAFKA_TLS_DIRECTORY + DevelopmentCertificates.CA_CERTIFICATE);
    }

    /** The Kafka password of the broker's own user, admin, which may change the other users (ADR-0025). */
    public String kafkaAdminPassword() {
        return kafkaAdminPassword;
    }

    /** The Kafka password of a service's user, made for this run. */
    public String kafkaPassword(String service) {
        String password = kafkaPasswords.get(service);
        if (password == null) {
            throw new IllegalArgumentException(service + " has no Kafka user");
        }
        return password;
    }

    /** The services with a Kafka user of their own (ADR-0025). */
    public Set<String> kafkaUsers() {
        return kafkaPasswords.keySet();
    }

    /** What the broker refused so far, one line each with the user it knew the client as. */
    public List<String> kafkaRefusals() {
        try {
            return kafka.execInContainer("cat", KAFKA_REFUSALS).getStdout().lines()
                    .filter(line -> line.contains(" is Denied ")).toList();
        } catch (IOException exception) {
            throw new UncheckedIOException("Cannot read the broker's log of refusals", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading the broker's log of refusals", exception);
        }
    }

    private Transferable kafkaTlsFile(String file) {
        return readable(certificates, file, EVERYONE_READ);
    }
}
