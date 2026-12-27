package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.application.ViewedItems.Resource;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistNotFoundException;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Whitelist entries for AML staff: ids, codes and times, and every look is recorded with its reason (ADR-0038).
 * {@link RevealWhitelistNoteService} alone opens a note.
 */
@Service
public class ReadWhitelistService {

    private final WhitelistEntries entries;
    private final RecordViewService views;

    public ReadWhitelistService(WhitelistEntries entries, RecordViewService views) {
        this.entries = entries;
        this.views = views;
    }

    @Transactional
    public WhitelistEntry entry(WhitelistEntryId id, Viewer viewer) {
        ViewReason reason = viewer.statedReason();
        WhitelistEntry found = entries.find(id).orElseThrow(() -> WhitelistNotFoundException.entry(id));
        views.shown(viewer, reason, ViewedItems.ofWhitelist(Resource.WHITELIST_ENTRY, List.of(found)));
        return found;
    }

    @Transactional
    public WhitelistPage withStatus(WhitelistStatus status, PageQuery page, Viewer viewer) {
        ViewReason reason = viewer.statedReason();
        WhitelistPage found = new WhitelistPage(entries.withStatus(status, page), page,
                entries.countWithStatus(status));
        views.shown(viewer, reason, ViewedItems.ofWhitelist(Resource.WHITELIST, found.entries()));
        return found;
    }

    /** One page of entries and how many there are in all. */
    public record WhitelistPage(List<WhitelistEntry> entries, PageQuery page, long totalEntries) {

        public WhitelistPage {
            entries = List.copyOf(entries);
        }
    }
}
