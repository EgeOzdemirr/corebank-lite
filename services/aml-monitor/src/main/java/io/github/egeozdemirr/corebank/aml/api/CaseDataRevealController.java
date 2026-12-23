package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.CaseworkNotes.StepNote;
import io.github.egeozdemirr.corebank.aml.application.RevealCaseDataService;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.alert.TransferId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.party.PartyDetails;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Opens parties and notes in full (ADR-0030, ADR-0032). Each is a POST, because it leaves a record: who opened what,
 * when and why. Log lines name ids and codes only.
 */
@RestController
public class CaseDataRevealController {

    private static final Logger LOG = LoggerFactory.getLogger(CaseDataRevealController.class);

    private final RevealCaseDataService reveals;

    public CaseDataRevealController(RevealCaseDataService reveals) {
        this.reveals = reveals;
    }

    @PostMapping(CaseController.PATH + "/{caseId}/party-reveals")
    public TransferPartiesResponse revealParties(@PathVariable UUID caseId,
                                                 @Valid @RequestBody RevealPartiesRequest body,
                                                 Authentication caller) {
        PartyDetails opened = reveals.revealParties(new CaseId(caseId), new TransferId(body.transferId()),
                body.reasonCode(), CaseReaders.ofParties(caller));
        LOG.info("Parties of transfer {} in case {} opened by {} for {}", body.transferId(), caseId, caller.getName(),
                body.reasonCode());
        return TransferPartiesResponse.opened(body.transferId(), opened);
    }

    @PostMapping(CaseController.PATH + "/{caseId}/note-reveals")
    public CaseNotesResponse revealNotes(@PathVariable UUID caseId, @Valid @RequestBody RevealRequest body,
                                         Authentication caller) {
        List<StepNote> opened = reveals.revealCaseNotes(new CaseId(caseId), body.reasonCode(),
                CaseReaders.ofNotes(caller));
        LOG.info("Notes of case {} opened by {} for {}", caseId, caller.getName(), body.reasonCode());
        return CaseNotesResponse.from(caseId, opened);
    }

    @PostMapping(AlertController.PATH + "/{alertId}/dismissal-note-reveals")
    public DismissalNoteResponse revealDismissalNote(@PathVariable UUID alertId, @Valid @RequestBody RevealRequest body,
                                                     Authentication caller) {
        JustificationNote opened = reveals.revealDismissalNote(new AlertId(alertId), body.reasonCode(),
                new StaffId(caller.getName()));
        LOG.info("Note of alert {}'s dismissal opened by {} for {}", alertId, caller.getName(), body.reasonCode());
        return new DismissalNoteResponse(alertId, opened.value());
    }
}
