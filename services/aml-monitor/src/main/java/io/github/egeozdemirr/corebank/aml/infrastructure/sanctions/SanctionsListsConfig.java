package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.application.LoadSanctionsListService;
import io.github.egeozdemirr.corebank.aml.application.LoadSanctionsListService.LoadedSanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.InvalidSanctionsListException;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListInForce;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersion;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

/**
 * Loads every configured sanctions list while the context starts (ADR-0031), as the system actor
 * {@code system:sanctions-list-load}: a list that cannot be read or is invalid stops the start before any event is
 * screened, as an invalid rule parameter does. Each file is read once; its SHA-256 is taken over the bytes parsed.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SanctionsListsProperties.class)
class SanctionsListsConfig {

    static final String ACTOR = "system:sanctions-list-load";
    private static final Logger LOG = LoggerFactory.getLogger(SanctionsListsConfig.class);
    private static final String SHA_256 = "SHA-256";

    @Bean
    SanctionsListsInForce sanctionsListsInForce(SanctionsListsProperties properties, ResourceLoader resources,
                                                List<SanctionsListSource> sources,
                                                LoadSanctionsListService loadService) {
        Map<SanctionsSource, SanctionsListSource> readers = sources.stream()
                .collect(Collectors.toUnmodifiableMap(SanctionsListSource::source, Function.identity()));
        return SanctionsListsInForce.of(Stream.of(SanctionsSource.values())
                .map(source -> load(readers.get(source), resources.getResource(properties.lists().get(source)),
                        loadService))
                .toList());
    }

    private static ListInForce load(SanctionsListSource reader, Resource location,
                                             LoadSanctionsListService loadService) {
        byte[] file = read(location, reader.source());
        SanctionsList list = reader.read(new ByteArrayInputStream(file));
        LoadedSanctionsList result = loadService.load(list, ListDigest.of(sha256(file)), ACTOR);
        log(result);
        return new ListInForce(result.version(), list);
    }

    private static byte[] read(Resource resource, SanctionsSource source) {
        try (InputStream file = resource.getInputStream()) {
            return file.readAllBytes();
        } catch (IOException unreadable) {
            throw new InvalidSanctionsListException(source + ": its configured file cannot be read", unreadable);
        }
    }

    private static byte[] sha256(byte[] file) {
        try {
            return MessageDigest.getInstance(SHA_256).digest(file);
        } catch (NoSuchAlgorithmException missing) {
            // Every Java platform has SHA-256 (java.security.MessageDigest's required algorithms).
            throw new IllegalStateException(SHA_256 + " is missing", missing);
        }
    }

    private static void log(LoadedSanctionsList result) {
        SanctionsListVersion version = result.version();
        LOG.info("Sanctions list {} in force: version {}, published {}, {} entries, SHA-256 {}, {}", version.source(),
                version.versionId(), version.publishedAt(), version.entryCount(), version.digest(),
                result.added() ? "loaded now" : "loaded before at " + version.loadedAt());
    }
}
