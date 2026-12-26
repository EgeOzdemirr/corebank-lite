package io.github.egeozdemirr.corebank.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import io.github.egeozdemirr.corebank.audit.application.CollectIdentityEventsService;
import io.github.egeozdemirr.corebank.audit.application.VerifyAuditChainService;
import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailWriter;
import io.github.egeozdemirr.corebank.audit.application.port.CollectionPositions;
import io.github.egeozdemirr.corebank.audit.domain.identity.AdministrationEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.CollectionPosition;
import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEventSource;
import io.github.egeozdemirr.corebank.audit.domain.identity.UserEvent;
import io.github.egeozdemirr.corebank.audit.support.FakeIdentityProvider;
import io.github.egeozdemirr.corebank.audit.support.KafkaContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.audit.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.audit.support.TestTokens;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/** The identity provider's events in the real chain: records and position commit together or not at all (ADR-0035). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfiguration.class, KafkaContainerConfiguration.class, TestTokenConfiguration.class,
        IdentityEventsIT.IdentityProviderConfiguration.class})
class IdentityEventsIT {

    private static final String ACCOUNT = "a1000000-0000-4000-8000-000000000008";

    @Autowired
    private FakeIdentityProvider keycloak;

    @Autowired
    private CollectIdentityEventsService collection;

    @Autowired
    private CollectionPositions positions;

    @Autowired
    private VerifyAuditChainService verifyAuditChainService;

    @Autowired
    private MockMvcTester mvc;

    @MockitoSpyBean
    private AuditTrailWriter trailWriter;

    @Test
    void eventsAndTheirPosition_areStoredTogether_andAuditorsReadThem() {
        Instant at = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        UserEvent refused = new UserEvent(UUID.randomUUID(), at, "CLIENT_LOGIN_ERROR", "invalid_client_credentials",
                "itgc-controls", null);
        keycloak.has(refused);

        doThrow(new IllegalStateException("the database fails")).when(trailWriter).append(any());
        assertThatThrownBy(() -> collection.collect(IdentityEventSource.USERS))
                .isInstanceOf(IllegalStateException.class);
        assertThat(positions.find(IdentityEventSource.USERS)).as("nothing was recorded, so nothing was read").isEmpty();

        reset(trailWriter);
        collection.collect(IdentityEventSource.USERS);

        CollectionPosition reached = positions.find(IdentityEventSource.USERS).orElseThrow();
        assertThat(reached.lastSeen()).isEqualTo(new CollectionPosition.SeenEvent(refused.id(), at));
        assertThat(reached.completeAt()).isNotNull();
        assertThat(reached.recordingOff()).isFalse();
        assertThat(verifyAuditChainService.verify().isValid()).isTrue();
        assertThat(listed("correlationId=" + refused.id())).bodyJson()
                .extractingPath("$.records[0].message.payload.clientId").isEqualTo("itgc-controls");
    }

    @Test
    void aGrantedRole_isReadableInTheTrail() {
        UUID id = UUID.randomUUID();
        keycloak.has(new AdministrationEvent(id, Instant.now().truncatedTo(ChronoUnit.MILLIS), "CREATE",
                "REALM_ROLE_MAPPING", "users/" + ACCOUNT + "/role-mappings/realm", List.of("AUDIT_READ"), ACCOUNT,
                ACCOUNT));

        collection.collect(IdentityEventSource.ADMINISTRATION);

        assertThat(listed("correlationId=" + id)).bodyJson()
                .extractingPath("$.records[0].message.payload.roles[0]").isEqualTo("AUDIT_READ");
        assertThat(listed("correlationId=" + id)).bodyJson()
                .extractingPath("$.records[0].message.payload.resourcePath")
                .isEqualTo("users/" + ACCOUNT + "/role-mappings/realm");
    }

    private MvcTestResult listed(String filter) {
        return mvc.get().uri("/audit/records?reason=AUDIT_SAMPLING&" + filter)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.auditor())).exchange();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class IdentityProviderConfiguration {

        @Bean
        @Primary
        FakeIdentityProvider fakeIdentityProvider() {
            return new FakeIdentityProvider();
        }
    }
}
