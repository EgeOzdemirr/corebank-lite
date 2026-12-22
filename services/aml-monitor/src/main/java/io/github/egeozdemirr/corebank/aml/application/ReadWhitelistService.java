package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistNotFoundException;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Whitelist entries for AML staff: ids, codes and times; {@link RevealWhitelistNoteService} alone opens a note. */
@Service
public class ReadWhitelistService {

    private final WhitelistEntries entries;

    public ReadWhitelistService(WhitelistEntries entries) {
        this.entries = entries;
    }

    @Transactional(readOnly = true)
    public WhitelistEntry entry(WhitelistEntryId id) {
        return entries.find(id).orElseThrow(() -> WhitelistNotFoundException.entry(id));
    }

    @Transactional(readOnly = true)
    public WhitelistPage withStatus(WhitelistStatus status, PageQuery page) {
        return new WhitelistPage(entries.withStatus(status, page), page, entries.countWithStatus(status));
    }

    /** One page of entries and how many there are in all. */
    public record WhitelistPage(List<WhitelistEntry> entries, PageQuery page, long totalEntries) {

        public WhitelistPage {
            entries = List.copyOf(entries);
        }
    }
}
