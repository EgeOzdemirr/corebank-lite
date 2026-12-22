package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.DecideWhitelistEntryService;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import java.security.Principal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A supervisor's decisions on the sanctions whitelist (ADR-0031, K15): approve, reject, revoke. */
@RestController
@RequestMapping(WhitelistController.PATH + "/{entryId}")
public class WhitelistDecisionController {

    private static final Logger LOG = LoggerFactory.getLogger(WhitelistDecisionController.class);

    private final DecideWhitelistEntryService decisions;

    public WhitelistDecisionController(DecideWhitelistEntryService decisions) {
        this.decisions = decisions;
    }

    @PostMapping("/approval")
    public WhitelistEntryResponse approve(@PathVariable UUID entryId, Principal supervisor) {
        return answer(decisions.approve(new WhitelistEntryId(entryId), new StaffId(supervisor.getName())));
    }

    @PostMapping("/rejection")
    public WhitelistEntryResponse reject(@PathVariable UUID entryId, Principal supervisor) {
        return answer(decisions.reject(new WhitelistEntryId(entryId), new StaffId(supervisor.getName())));
    }

    @PostMapping("/revocation")
    public WhitelistEntryResponse revoke(@PathVariable UUID entryId, Principal supervisor) {
        return answer(decisions.revoke(new WhitelistEntryId(entryId), new StaffId(supervisor.getName())));
    }

    private static WhitelistEntryResponse answer(WhitelistEntry decided) {
        LOG.info("Whitelist entry {} is {} by {}", decided.id(), decided.status(), decided.latestAction().by());
        return WhitelistEntryResponse.from(decided);
    }
}
