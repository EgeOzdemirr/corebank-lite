package io.github.egeozdemirr.corebank.gateway.infrastructure.routing;

import java.util.List;
import java.util.stream.Stream;
import org.springframework.http.server.PathContainer;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Names a request's path by the route it belongs to (ADR-0036), so that what is recorded or counted holds no id and
 * nothing a caller typed, and takes only a handful of values.
 */
public final class PathTemplates {

    /** Every path the gateway does not route; such a path may say anything. */
    public static final String UNROUTED = "UNROUTED";

    private static final List<PathPattern> ROUTED = RoutesConfig.ROUTED_PATHS.stream()
            .map(PathPatternParser.defaultInstance::parse).toList();

    private PathTemplates() {
    }

    /** Every name {@link #templateOf} can give. */
    public static List<String> all() {
        return Stream.concat(RoutesConfig.ROUTED_PATHS.stream(), Stream.of(UNROUTED)).toList();
    }

    public static String templateOf(PathContainer path) {
        return ROUTED.stream()
                .filter(pattern -> pattern.matches(path))
                .map(PathPattern::getPatternString)
                .findFirst()
                .orElse(UNROUTED);
    }
}
