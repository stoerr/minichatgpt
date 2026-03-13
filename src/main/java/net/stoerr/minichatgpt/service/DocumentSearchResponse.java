package net.stoerr.minichatgpt.service;

import java.util.List;

/**
 * Search response containing ranked document search results.
 */
public record DocumentSearchResponse(List<DocumentSearchResult> results) {
}
