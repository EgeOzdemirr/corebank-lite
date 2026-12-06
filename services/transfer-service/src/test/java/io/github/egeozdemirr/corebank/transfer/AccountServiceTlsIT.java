package io.github.egeozdemirr.corebank.transfer;

import static io.github.egeozdemirr.corebank.transfer.support.TestTransfers.SOURCE_IBAN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.application.AccountServiceUnavailableException;
import io.github.egeozdemirr.corebank.transfer.application.port.AccountDirectory;
import io.github.egeozdemirr.corebank.transfer.domain.account.AccountId;
import io.github.egeozdemirr.corebank.transfer.support.FakeAccountServiceConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.FakeLedgerService;
import io.github.egeozdemirr.corebank.transfer.support.FakeTokenEndpoint;
import io.github.egeozdemirr.corebank.transfer.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.transfer.support.TestSecretsEnvironmentPostProcessor;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * The account-service channel over a real network port with TLS (ADR-0013): the fake account-service presents a
 * server certificate, and transfer-service trusts only the CA of its {@code grpc-account-service} bundle. The
 * in-process transport of the other tests has no TLS at all, so only this test shows the channel's TLS settings work.
 */
class AccountServiceTlsIT {

    /** The client's target names the port in its properties, so the port is chosen before the context starts. */
    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void serveFakeOverTls(DynamicPropertyRegistry registry, String serverBundle) {
        int port = freePort();
        registry.add("spring.grpc.server.port", () -> port);
        registry.add("spring.grpc.server.ssl.enabled", () -> true);
        registry.add("spring.grpc.server.ssl.bundle", () -> serverBundle);
        registry.add("spring.grpc.client.channel.account-service.target", () -> "static://localhost:" + port);
    }

    @Nested
    @SpringBootTest
    @Import({PostgresContainerConfiguration.class, FakeAccountServiceConfiguration.class})
    class CertificateFromTheTrustedCa {

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry registry) {
            serveFakeOverTls(registry, TestSecretsEnvironmentPostProcessor.FAKE_SERVER_BUNDLE);
        }

        @Autowired
        private FakeLedgerService accountService;

        @Autowired
        private FakeTokenEndpoint tokenEndpoint;

        @Autowired
        private AccountDirectory accountDirectory;

        @BeforeEach
        void resetFake() {
            accountService.reset();
        }

        @Test
        void lookupOverTls_carriesTheServiceAccountToken() {
            String accountId = UUID.randomUUID().toString();
            accountService.addAccount(accountId, SOURCE_IBAN, "TRY", true);

            assertThat(accountDirectory.findById(new AccountId(UUID.fromString(accountId))).active()).isTrue();
            assertThat(accountService.authorizations())
                    .containsExactly("Bearer " + tokenEndpoint.lastIssuedToken());
        }
    }

    @Nested
    @SpringBootTest
    @Import({PostgresContainerConfiguration.class, FakeAccountServiceConfiguration.class})
    class CertificateFromAnotherCa {

        @DynamicPropertySource
        static void properties(DynamicPropertyRegistry registry) {
            serveFakeOverTls(registry, TestSecretsEnvironmentPostProcessor.UNTRUSTED_FAKE_SERVER_BUNDLE);
        }

        @Autowired
        private FakeLedgerService accountService;

        @Autowired
        private AccountDirectory accountDirectory;

        /** The handshake fails before anything is sent, so the token never leaves transfer-service. */
        @Test
        void lookup_failsAsUnavailableAndSendsNothing() {
            accountService.reset();

            assertThatThrownBy(() -> accountDirectory.findById(new AccountId(UUID.randomUUID())))
                    .isInstanceOf(AccountServiceUnavailableException.class);
            assertThat(accountService.authorizations()).isEmpty();
        }
    }
}
