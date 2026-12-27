package io.github.egeozdemirr.corebank.gateway.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.LinkedBlockingDeque;

/**
 * Stand-ins for account-service, transfer-service, audit-service, open-banking-service, aml-monitor and itgc-controls:
 * each answers 200 (or the status a test asks for) with its own name and records what it received, so a test sees where
 * the gateway routed a request and which headers arrived.
 * They know nothing about tokens; the real services' checks are tested in their own modules.
 */
public final class FakeServices implements AutoCloseable {

    public static final String ACCOUNT_SERVICE = "account-service";
    public static final String TRANSFER_SERVICE = "transfer-service";
    public static final String AUDIT_SERVICE = "audit-service";
    public static final String OPEN_BANKING_SERVICE = "open-banking-service";
    public static final String AML_MONITOR = "aml-monitor";
    public static final String ITGC_CONTROLS = "itgc-controls";
    /** The fakes answer with this header naming themselves. */
    public static final String SERVED_BY = "X-Served-By";

    /** A request with this header is answered with its value as the status, as a service that refuses it would. */
    public static final String ANSWER_WITH = "X-Test-Answer-With";

    private static final int ANY_PORT = 0;
    private static final int OK = 200;
    private static final int NO_BACKLOG_LIMIT = 0;
    private static final int STOP_IMMEDIATELY = 0;

    private final Map<String, HttpServer> servers;
    private final BlockingDeque<ReceivedRequest> received = new LinkedBlockingDeque<>();

    public FakeServices() {
        servers = Map.of(
                ACCOUNT_SERVICE, start(ACCOUNT_SERVICE),
                TRANSFER_SERVICE, start(TRANSFER_SERVICE),
                AUDIT_SERVICE, start(AUDIT_SERVICE),
                OPEN_BANKING_SERVICE, start(OPEN_BANKING_SERVICE),
                AML_MONITOR, start(AML_MONITOR),
                ITGC_CONTROLS, start(ITGC_CONTROLS));
    }

    public URI uri(String service) {
        InetSocketAddress address = servers.get(service).getAddress();
        return URI.create("http://localhost:" + address.getPort());
    }

    /** Requests the fakes received since the last {@link #clear()}, oldest first. */
    public List<ReceivedRequest> received() {
        return List.copyOf(received);
    }

    public ReceivedRequest lastReceived() {
        return received.getLast();
    }

    public void clear() {
        received.clear();
    }

    @Override
    public void close() {
        servers.values().forEach(server -> server.stop(STOP_IMMEDIATELY));
    }

    private HttpServer start(String service) {
        try {
            HttpServer server = HttpServer.create(
                    new InetSocketAddress(InetAddress.getLoopbackAddress(), ANY_PORT), NO_BACKLOG_LIMIT);
            server.createContext("/", exchange -> answer(service, exchange));
            server.start();
            return server;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private void answer(String service, HttpExchange exchange) throws IOException {
        try (InputStream body = exchange.getRequestBody()) {
            URI requested = exchange.getRequestURI();
            received.add(new ReceivedRequest(service, exchange.getRequestMethod(),
                    requested.getPath(), requested.getRawQuery(), Map.copyOf(exchange.getRequestHeaders()),
                    new String(body.readAllBytes(), StandardCharsets.UTF_8)));
        }
        byte[] response = ("{\"service\":\"" + service + "\"}").getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.getResponseHeaders().set(SERVED_BY, service);
        exchange.sendResponseHeaders(statusFor(exchange), response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }

    private static int statusFor(HttpExchange exchange) {
        String wanted = exchange.getRequestHeaders().getFirst(ANSWER_WITH);
        return wanted == null ? OK : Integer.parseInt(wanted);
    }

    /**
     * One request as a fake received it. Header names are as the JDK server normalises them: first letter upper
     * case, the rest lower case.
     */
    public record ReceivedRequest(String service, String method, String path, String query,
                                  Map<String, List<String>> headers, String body) {

        public String header(String name) {
            return headers.entrySet().stream()
                    .filter(header -> header.getKey().equalsIgnoreCase(name))
                    .map(header -> header.getValue().getFirst())
                    .findFirst()
                    .orElse(null);
        }
    }
}
