package io.github.egeozdemirr.corebank.e2e.support;

import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The bank's business day as transfer-service counts it. A transfer must be approved on the day of its request, and
 * daily limits count per day, so a test that depends on either calls {@link #awaitRoomForOneTest()} right before its
 * first request. It waits for the next day instead of retrying a refused approval: a retry could hide a real 409.
 */
public final class BusinessDay {

    /**
     * Longer than any test needs between its first request and its last approval or limit check. The longest is the
     * browser test, which {@link CorebankEnvironment} stops after three minutes.
     */
    static final Duration ROOM_FOR_ONE_TEST = Duration.ofMinutes(4);
    /** The containers' clock may be slightly behind this one, so a day that has just begun is not used yet. */
    static final Duration CLOCK_DIFFERENCE = Duration.ofSeconds(5);

    private static final Logger LOGGER = LoggerFactory.getLogger(BusinessDay.class);
    private static final String TRANSFER_SERVICE_SETTINGS =
            "services/transfer-service/src/main/resources/application.yml";
    private static final Pattern BUSINESS_ZONE = Pattern.compile("^ +business-zone: *(\\S+) *$", Pattern.MULTILINE);
    private static final Duration LONGEST_WAIT = ROOM_FOR_ONE_TEST.plus(CLOCK_DIFFERENCE).plusSeconds(30);
    private static final Duration POLL_INTERVAL = Duration.ofSeconds(1);

    private final ZoneId zone;
    private final Clock clock;

    BusinessDay(ZoneId zone, Clock clock) {
        this.zone = zone;
        this.clock = clock;
    }

    /** The business day of the time zone in transfer-service's own settings, which the environment does not change. */
    public static BusinessDay of(CorebankEnvironment environment) {
        return new BusinessDay(zoneIn(environment.repositoryPath(TRANSFER_SERVICE_SETTINGS)), Clock.systemUTC());
    }

    /** Returns at once, except in the last minutes of a business day: then only when the next one has begun. */
    public void awaitRoomForOneTest() {
        if (hasRoomForOneTest()) {
            return;
        }
        LOGGER.info("The business day in {} is about to change; waiting for the new one", zone);
        await("the next business day in " + zone).atMost(LONGEST_WAIT).pollInterval(POLL_INTERVAL)
                .until(this::hasRoomForOneTest);
    }

    boolean hasRoomForOneTest() {
        Instant now = clock.instant();
        ZonedDateTime dayStart = now.atZone(zone).toLocalDate().atStartOfDay(zone);
        Instant firstUsable = dayStart.toInstant().plus(CLOCK_DIFFERENCE);
        Instant lastUsable = dayStart.plusDays(1).toInstant().minus(ROOM_FOR_ONE_TEST);
        return !now.isBefore(firstUsable) && !now.isAfter(lastUsable);
    }

    /** Fails if the setting is missing or ambiguous, so renaming it cannot switch the wait off unnoticed. */
    static ZoneId zoneIn(Path settings) {
        List<String> zones = BUSINESS_ZONE.matcher(read(settings)).results().map(BusinessDay::value).toList();
        if (zones.size() != 1) {
            throw new IllegalStateException("Expected one business-zone in " + settings + ", found " + zones);
        }
        return ZoneId.of(zones.getFirst());
    }

    private static String value(MatchResult setting) {
        return setting.group(1);
    }

    private static String read(Path settings) {
        try {
            return Files.readString(settings);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
