package io.github.egeozdemirr.corebank.account;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.account.support.GrpcReflectionProbe;
import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.account.support.ServiceAccountTokenConfiguration;
import io.github.egeozdemirr.corebank.account.support.TestTokenConfiguration;
import io.grpc.reflection.v1.ServerReflectionGrpc;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.grpc.client.ImportGrpcClients;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * On a developer machine (local profile) tools like grpcurl can discover the gRPC API and Swagger UI loads without a
 * token; elsewhere neither is reachable.
 */
@SpringBootTest
@ActiveProfiles("local")
@AutoConfigureTestGrpcTransport
@AutoConfigureMockMvc
@ImportGrpcClients(types = ServerReflectionGrpc.ServerReflectionStub.class)
@Import({PostgresContainerConfiguration.class, ServiceAccountTokenConfiguration.class,
    TestTokenConfiguration.class})
class LocalProfileIT {

    @Autowired
    private ServerReflectionGrpc.ServerReflectionStub reflection;

    @Autowired
    private MockMvcTester mvc;

    @Test
    void localProfile_servesTheApiDocumentWithoutToken_declaringBearerAuthentication() {
        MvcTestResult document = mvc.get().uri("/v3/api-docs").exchange();

        assertThat(document).hasStatus(HttpStatus.OK);
        assertThat(document).bodyJson().extractingPath("$.components.securitySchemes.bearerToken.scheme")
                .isEqualTo("bearer");
        assertThat(document).bodyJson().extractingPath("$.paths['/api/v1/accounts'].post.security[0]")
                .isNotNull();
    }

    @Test
    void localProfile_servesReflection() throws Exception {
        assertThat(GrpcReflectionProbe.listServices(reflection)).contains("corebank.ledger.v1.LedgerService");
    }
}
