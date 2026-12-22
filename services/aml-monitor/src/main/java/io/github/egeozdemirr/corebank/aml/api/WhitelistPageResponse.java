package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.application.ReadWhitelistService.WhitelistPage;
import java.util.List;

/** One page of whitelist entries, the one proposed first at the top. */
public record WhitelistPageResponse(List<WhitelistEntryResponse> entries, int page, int size, long totalEntries) {

    public WhitelistPageResponse {
        entries = List.copyOf(entries);
    }

    static WhitelistPageResponse from(WhitelistPage result) {
        return new WhitelistPageResponse(result.entries().stream().map(WhitelistEntryResponse::from).toList(),
                result.page().page(), result.page().size(), result.totalEntries());
    }
}
