package io.github.egeozdemirr.corebank.transfer.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Keycloak's token endpoint as transfer-service's service account sees it (ADR-0013): every request is counted and
 * answered with a new opaque token, or with 503 while the endpoint is switched off. Plain HTTP on a free local port.
 */
public final class FakeTokenEndpoint implements AutoCloseable {

    public static final String CLIENT_ID = "transfer-service";
    public static final String CLIENT_SECRET = "not-a-secret";

    private static final String PATH = "/realms/corebank/protocol/openid-connect/token";
    private static final int OK = 200;
    private static final int SERVICE_UNAVAILABLE = 503;
    private static final int ANY_FREE_PORT = 0;
    private static final int NO_BACKLOG_LIMIT = 0;
    private static final int STOP_AT_ONCE = 0;

    private final HttpServer server;
    private final AtomicInteger issuedTokens = new AtomicInteger();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile boolean available = true;
    private volatile Duration lifetime = Duration.ofMinutes(5);

    private FakeTokenEndpoint(HttpServer server) {
        this.server = server;
    }

    public static FakeTokenEndpoint start() {
        try {
            HttpServer server = HttpServer.create(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), ANY_FREE_PORT), NO_BACKLOG_LIMIT);
            FakeTokenEndpoint endpoint = new FakeTokenEndpoint(server);
            server.createContext(PATH, endpoint::answer);
            server.start();
            return endpoint;
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start the fake token endpoint", exception);
        }
    }

    public String tokenUri() {
        return "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + PATH;
    }

    /** How many token requests arrived, answered or not. */
    public int requestCount() {
        return requests.size();
    }

    /** The {@code Authorization} header of each request: the client's id and secret (client_secret_basic). */
    public List<String> requestAuthorizations() {
        return List.copyOf(requests);
    }

    /** The token the endpoint issued last, as the client must send it. */
    public String lastIssuedToken() {
        return tokenNumber(issuedTokens.get());
    }

    public void lifetime(Duration tokenLifetime) {
        this.lifetime = tokenLifetime;
    }

    public void switchOff() {
        available = false;
    }

    public void switchOn() {
        available = true;
    }

    public void reset() {
        requests.clear();
        available = true;
        lifetime = Duration.ofMinutes(5);
    }

    @Override
    public void close() {
        server.stop(STOP_AT_ONCE);
    }

    private void answer(HttpExchange exchange) throws IOException {
        exchange.getRequestBody().readAllBytes();
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        requests.add(authorization == null ? "" : authorization);
        if (!available) {
            send(exchange, SERVICE_UNAVAILABLE, "{\"error\":\"temporarily_unavailable\"}");
            return;
        }
        String token = tokenNumber(issuedTokens.incrementAndGet());
        send(exchange, OK, """
                {"access_token":"%s","token_type":"Bearer","expires_in":%d}""".formatted(token, lifetime.toSeconds()));
    }

    private static String tokenNumber(int number) {
        return "service-token-" + number;
    }

    private static void send(HttpExchange exchange, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }
}
