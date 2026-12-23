package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.DecideClosureService;
import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A supervisor's decisions on a proposed closure (ADR-0032): approve it, or send the case back. */
@RestController
@RequestMapping(CaseController.PATH + "/{caseId}")
public class CaseClosureController {

    private static final Logger LOG = LoggerFactory.getLogger(CaseClosureController.class);

    private final DecideClosureService decisions;

    public CaseClosureController(DecideClosureService decisions) {
        this.decisions = decisions;
    }

    @PostMapping("/closure-approval")
    public CaseResponse approve(@PathVariable UUID caseId, @Valid @RequestBody ApproveClosureRequest body,
                                Principal supervisor) {
        return answer(decisions.approve(new CaseId(caseId), body.version(), new StaffId(supervisor.getName())),
                supervisor);
    }

    @PostMapping("/closure-return")
    public CaseResponse sendBack(@PathVariable UUID caseId, @Valid @RequestBody ReturnClosureRequest body,
                                 Principal supervisor) {
        return answer(decisions.sendBack(new CaseId(caseId), body.version(), body.reasonCode(),
                JustificationNote.of(body.note()), new StaffId(supervisor.getName())), supervisor);
    }

    private static CaseResponse answer(AmlCase decided, Principal supervisor) {
        LOG.info("Closure of case {} decided by {}: {}", decided.id(), supervisor.getName(), decided.status());
        return CaseResponse.from(decided);
    }
}
