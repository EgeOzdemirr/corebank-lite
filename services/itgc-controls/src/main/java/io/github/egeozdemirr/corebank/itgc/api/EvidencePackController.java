package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.application.EvidenceKeyService;
import io.github.egeozdemirr.corebank.itgc.application.EvidencePackService;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidenceKey;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.security.Principal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Evidence packs of the audit period (ADR-0034): made on request, handed out as they were stored, and for a reason the
 * key of the encrypted file. Both POSTs leave a record. Log lines name ids and codes only.
 */
@RestController
@RequestMapping("/api/v1/itgc/evidence-packs")
class EvidencePackController {

    /** For reading only: whoever checks a pack takes the digest from the audit trail, never from here. */
    static final String MANIFEST_DIGEST = "X-Evidence-Manifest-SHA256";
    private static final Logger LOG = LoggerFactory.getLogger(EvidencePackController.class);
    private static final MediaType ZIP = MediaType.parseMediaType("application/zip");
    private static final String DEFAULT_LIMIT = "20";
    private static final int MAX_LIMIT = 100;

    private final EvidencePackService packs;
    private final EvidenceKeyService keys;

    EvidencePackController(EvidencePackService packs, EvidenceKeyService keys) {
        this.packs = packs;
        this.keys = keys;
    }

    /** Makes a pack of the audit period up to now. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    EvidencePackListResponse.Pack make(Principal caller) {
        EvidencePackListResponse.Pack made = EvidencePackListResponse.Pack.from(packs.make(caller.getName()));
        LOG.info("Evidence pack {} made by {}", made.id(), caller.getName());
        return made;
    }

    @GetMapping
    EvidencePackListResponse latest(@RequestParam(defaultValue = DEFAULT_LIMIT) @Min(1) @Max(MAX_LIMIT) int limit) {
        return EvidencePackListResponse.from(packs.latest(limit));
    }

    @GetMapping("/{id}")
    ResponseEntity<byte[]> content(@PathVariable UUID id, Principal caller) {
        EvidencePack pack = packs.get(id);
        LOG.info("Evidence pack {} read by {}", id, caller.getName());
        return ResponseEntity.ok().contentType(ZIP)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("itgc-" + id + ".zip").build().toString())
                .header(MANIFEST_DIGEST, pack.summary().manifestSha256())
                .body(pack.content());
    }

    @PostMapping("/{id}/key-reveals")
    EvidenceKeyResponse revealKey(@PathVariable UUID id, @Valid @RequestBody KeyRevealRequest request,
                                  Principal auditor) {
        EvidenceKey key = keys.reveal(id, request.reasonCode(), auditor.getName());
        LOG.info("Key of evidence pack {} given to {} for {}", id, auditor.getName(), request.reasonCode());
        return new EvidenceKeyResponse(id, key.hex());
    }
}
