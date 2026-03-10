package net.stoerr.minichatgpt.service;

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
