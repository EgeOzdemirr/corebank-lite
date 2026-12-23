package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.KeepEvidenceService;
import io.github.egeozdemirr.corebank.aml.application.RevealEvidenceKeyService;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Hands out the evidence pack of a closed case as it was stored, and for a reason the key of its encrypted part
 * (ADR-0034). The key is a POST, because it leaves a record. Log lines name ids and codes only.
 */
@RestController
public class EvidencePackController {

    /** For reading only: whoever checks a pack takes the digest from the audit trail, never from here. */
    static final String MANIFEST_DIGEST = "X-Evidence-Manifest-SHA256";

    private static final Logger LOG = LoggerFactory.getLogger(EvidencePackController.class);
    private static final MediaType ZIP = MediaType.parseMediaType("application/zip");

    private final KeepEvidenceService evidence;
    private final RevealEvidenceKeyService keys;

    public EvidencePackController(KeepEvidenceService evidence, RevealEvidenceKeyService keys) {
        this.evidence = evidence;
        this.keys = keys;
    }

    @GetMapping(CaseController.PATH + "/{caseId}/evidence-pack")
    public ResponseEntity<byte[]> pack(@PathVariable UUID caseId, Principal reader) {
        EvidencePack pack = evidence.packOf(new CaseId(caseId));
        LOG.info("Evidence pack of case {} read by {}", caseId, reader.getName());
        return ResponseEntity.ok().contentType(ZIP)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("case-" + caseId + ".zip").build().toString())
                .header(MANIFEST_DIGEST, pack.manifestDigest().hex())
                .body(pack.content());
    }

    @PostMapping(CaseController.PATH + "/{caseId}/evidence-key-reveals")
    public EvidenceKeyResponse revealKey(@PathVariable UUID caseId, @Valid @RequestBody RevealRequest body,
                                         Authentication caller) {
        EvidenceKey opened = keys.reveal(new CaseId(caseId), body.reasonCode(), CaseReaders.ofParties(caller));
        LOG.info("Evidence key of case {} given to {} for {}", caseId, caller.getName(), body.reasonCode());
        return EvidenceKeyResponse.from(caseId, opened);
    }
}
