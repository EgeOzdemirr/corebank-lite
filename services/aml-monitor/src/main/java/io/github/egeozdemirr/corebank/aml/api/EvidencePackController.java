package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.ReadEvidencePackService;
import io.github.egeozdemirr.corebank.aml.application.RevealEvidenceKeyService;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import io.github.egeozdemirr.corebank.aml.domain.staff.DataReader;
import io.github.egeozdemirr.corebank.aml.domain.staff.RevealReason;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import jakarta.validation.Valid;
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
 * Hands out the evidence pack of a closed case as it was stored, and for a reason the key of one of its encrypted
 * parts (ADR-0034). A key is a POST, because it leaves a record. Log lines name ids and codes only.
 */
@RestController
public class EvidencePackController {

    /** For reading only: whoever checks a pack takes the digest from the audit trail, never from here. */
    static final String MANIFEST_DIGEST = "X-Evidence-Manifest-SHA256";

    private static final Logger LOG = LoggerFactory.getLogger(EvidencePackController.class);
    private static final MediaType ZIP = MediaType.parseMediaType("application/zip");

    private final ReadEvidencePackService evidence;
    private final RevealEvidenceKeyService keys;

    public EvidencePackController(ReadEvidencePackService evidence, RevealEvidenceKeyService keys) {
        this.evidence = evidence;
        this.keys = keys;
    }

    @GetMapping(CaseController.PATH + "/{caseId}/evidence-pack")
    public ResponseEntity<byte[]> pack(@PathVariable UUID caseId, Viewer viewer) {
        EvidencePack pack = evidence.packOf(new CaseId(caseId), viewer);
        LOG.info("Evidence pack of case {} read by {}", caseId, viewer.staff());
        return ResponseEntity.ok().contentType(ZIP)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("case-" + caseId + ".zip").build().toString())
                .header(MANIFEST_DIGEST, pack.manifestDigest().hex())
                .body(pack.content());
    }

    /** For everybody who may open the case's notes, auditors included. */
    @PostMapping(CaseController.PATH + "/{caseId}/evidence-notes-key-reveals")
    public EvidenceKeyResponse revealNotesKey(@PathVariable UUID caseId, @Valid @RequestBody RevealRequest body,
                                              Authentication caller) {
        return keyOf(EvidencePart.NOTES, caseId, body.reasonCode(), DataReaders.ofNotes(caller));
    }

    /** For whoever may open the case's parties, so never for auditors. */
    @PostMapping(CaseController.PATH + "/{caseId}/evidence-parties-key-reveals")
    public EvidenceKeyResponse revealPartiesKey(@PathVariable UUID caseId, @Valid @RequestBody RevealRequest body,
                                                Authentication caller) {
        return keyOf(EvidencePart.PARTIES, caseId, body.reasonCode(), DataReaders.ofParties(caller));
    }

    private EvidenceKeyResponse keyOf(EvidencePart part, UUID caseId, RevealReason reason, DataReader reader) {
        EvidenceKey opened = keys.reveal(new CaseId(caseId), part, reason, reader);
        LOG.info("Evidence key {} of case {} given to {} for {}", part, caseId, reader.staff(), reason);
        return EvidenceKeyResponse.from(caseId, part, opened);
    }
}
