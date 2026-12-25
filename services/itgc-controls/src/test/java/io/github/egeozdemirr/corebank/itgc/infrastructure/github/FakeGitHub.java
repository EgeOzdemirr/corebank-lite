package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;

/** Answers over HTTP as GitHub would, from a file: only GET, only what the file has, and only the token counts. */
final class FakeGitHub implements AutoCloseable {

    static final String TOKEN = "synthetic-token";
    static final String REPOSITORY = "EgeOzdemirr/corebank-lite";
    private static final String REPOSITORY_PATH = "/repos/" + REPOSITORY;

    private final HttpServer server;
    private final JsonNode answers;

    FakeGitHub(JsonNode answers) throws IOException {
        this.answers = answers;
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext(REPOSITORY_PATH, this::answer);
        server.start();
    }

    URI uri() {
        return URI.create("http://localhost:" + server.getAddress().getPort());
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            String path = exchange.getRequestURI().getPath().substring(REPOSITORY_PATH.length());
            JsonNode answer = answers.path(path);
            boolean known = "GET".equals(exchange.getRequestMethod()) && !answer.isMissingNode();
            boolean counted = ("Bearer " + TOKEN).equals(
                    exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            byte[] body = answer.toString().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
            exchange.getResponseHeaders().set(GitHubToken.LIMIT_HEADER, counted ? "5000" : "60");
            exchange.sendResponseHeaders((known ? HttpStatus.OK : HttpStatus.NOT_FOUND).value(), body.length);
            exchange.getResponseBody().write(body);
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
