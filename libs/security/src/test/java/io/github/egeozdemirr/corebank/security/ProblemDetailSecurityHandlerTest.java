package io.github.egeozdemirr.corebank.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 401 and 403 answer in the same problem details as every other error and keep RFC 6750's header. */
class ProblemDetailSecurityHandlerTest {

    /** As Spring Boot's mapper: properties of a problem are written at its top level. */
    private final JsonMapper jsonMapper = JsonMapper.builder()
            .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class).build();
    private final ProblemDetailSecurityHandler handler = new ProblemDetailSecurityHandler(jsonMapper);

    @Test
    void missingToken_isUnauthenticatedProblem() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.commence(new MockHttpServletRequest(), response, new InsufficientAuthenticationException("none"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
        assertProblem(response, ProblemDetailSecurityHandler.UNAUTHENTICATED);
    }

    @Test
    void missingRole_isForbiddenProblem() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        handler.handle(new MockHttpServletRequest(), response, new AccessDeniedException("no role"));

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getHeader(HttpHeaders.WWW_AUTHENTICATE)).startsWith("Bearer");
        assertProblem(response, ProblemDetailSecurityHandler.FORBIDDEN);
    }

    private void assertProblem(MockHttpServletResponse response, String errorCode) throws Exception {
        assertThat(response.getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        JsonNode body = jsonMapper.readTree(response.getContentAsString());
        assertThat(body.get(ProblemDetailSecurityHandler.ERROR_CODE_PROPERTY).asString()).isEqualTo(errorCode);
        assertThat(body.get("status").asInt()).isEqualTo(response.getStatus());
    }
}
