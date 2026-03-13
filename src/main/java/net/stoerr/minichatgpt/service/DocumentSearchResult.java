package net.stoerr.minichatgpt.service;

/**
 * Single ranked result from document search.
 */
public record DocumentSearchResult(
        String documentId,
        String documentName,
        String heading,
        double score,
        String summary,
        String snippet,
        String updatedAt
) {
}
