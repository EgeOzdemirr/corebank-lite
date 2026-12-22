package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListInForce;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersion;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.List;

/** The synthetic lists in the image (ADR-0031), read as the service reads them, without a database. */
public final class ShippedLists {

    private static final Instant LOADED_AT = Instant.parse("2026-12-19T00:00:00Z");
    private static final String LOADER = "system:sanctions-list-load";

    private ShippedLists() {
    }

    /** Every shipped list in the sources' order, each as the version its file's SHA-256 names. */
    public static List<ListInForce> inForce() {
        return List.of(inForce(new OfacSdnSource(), "ofac-sdn.xml"),
                inForce(new UnConsolidatedSource(), "un-consolidated.xml"), inForce(new EuFsfSource(), "eu-fsf.xml"));
    }

    /** Every shipped list's entries. */
    public static List<SanctionsList> lists() {
        return inForce().stream().map(ListInForce::list).toList();
    }

    private static ListInForce inForce(SanctionsListSource reader, String file) {
        byte[] content = read(file);
        SanctionsList list = reader.read(new ByteArrayInputStream(content));
        return new ListInForce(SanctionsListVersion.of(list, ListDigest.of(sha256(content)), LOADER, LOADED_AT),
                list);
    }

    private static byte[] read(String file) {
        try (InputStream xml = ShippedLists.class.getResourceAsStream("/sanctions/" + file)) {
            if (xml == null) {
                throw new IllegalStateException(file + " is not on the class path");
            }
            return xml.readAllBytes();
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    private static byte[] sha256(byte[] content) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(content);
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }
}
