package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.PageQuery;
import io.github.egeozdemirr.corebank.aml.application.ProposeWhitelistEntryCommand;
import io.github.egeozdemirr.corebank.aml.application.ProposeWhitelistEntryService;
import io.github.egeozdemirr.corebank.aml.application.ReadWhitelistService;
import io.github.egeozdemirr.corebank.aml.application.RevealWhitelistNoteService;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.staff.JustificationNote;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistValidity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.PositiveOrZero;
import java.net.URI;
import java.security.Principal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The sanctions whitelist for AML staff (ADR-0031): proposing an entry, reading entries and opening a note, which takes
 * a reason and is logged and audited (ADR-0030). Internal auditors may open a note too, and nothing else here.
 * Supervisors decide in {@link WhitelistDecisionController}. Log lines name ids and codes, never a note.
 */
@RestController
@RequestMapping(WhitelistController.PATH)
public class WhitelistController {

    static final String PATH = "/api/v1/aml/sanctions-whitelist";
    static final int MAX_PAGE_SIZE = 100;
    private static final String DEFAULT_PAGE_SIZE = "20";
    private static final Logger LOG = LoggerFactory.getLogger(WhitelistController.class);

    private final ProposeWhitelistEntryService proposals;
    private final ReadWhitelistService whitelist;
    private final RevealWhitelistNoteService notes;

    public WhitelistController(ProposeWhitelistEntryService proposals, ReadWhitelistService whitelist,
                               RevealWhitelistNoteService notes) {
        this.proposals = proposals;
        this.whitelist = whitelist;
        this.notes = notes;
    }

    @PostMapping
    public ResponseEntity<WhitelistEntryResponse> propose(@Valid @RequestBody ProposeWhitelistEntryRequest body,
                                                          Principal analyst) {
        WhitelistEntry proposed = proposals.propose(new ProposeWhitelistEntryCommand(new AlertId(body.alertId()),
                body.reasonCode(), JustificationNote.of(body.note()), new WhitelistValidity(body.validityDays()),
                new StaffId(analyst.getName())));
        LOG.info("Whitelist entry {} proposed for alert {} by {}", proposed.id(), body.alertId(), analyst.getName());
        return ResponseEntity.created(URI.create(PATH + "/" + proposed.id()))
                .body(WhitelistEntryResponse.from(proposed));
    }

    @GetMapping
    public WhitelistPageResponse entries(
            @RequestParam WhitelistStatus status,
            @RequestParam(defaultValue = "0") @PositiveOrZero int page,
            @RequestParam(defaultValue = DEFAULT_PAGE_SIZE) @Min(1) @Max(MAX_PAGE_SIZE) int size,
            Viewer viewer) {
        return WhitelistPageResponse.from(whitelist.withStatus(status, new PageQuery(page, size), viewer));
    }

    @GetMapping("/{entryId}")
    public WhitelistEntryResponse entry(@PathVariable UUID entryId, Viewer viewer) {
        return WhitelistEntryResponse.from(whitelist.entry(new WhitelistEntryId(entryId), viewer));
    }

    /** A POST, because it leaves a record: who opened the note, when and why. */
    @PostMapping("/{entryId}/note-reveals")
    public WhitelistNoteResponse revealNote(@PathVariable UUID entryId,
                                            @Valid @RequestBody RevealWhitelistNoteRequest body,
                                            Authentication reader) {
        JustificationNote note = notes.reveal(new WhitelistEntryId(entryId), body.reasonCode(),
                DataReaders.ofNotes(reader));
        LOG.info("Note of whitelist entry {} opened by {} for {}", entryId, reader.getName(), body.reasonCode());
        return new WhitelistNoteResponse(entryId, note.value());
    }
}
