package net.stoerr.minichatgpt.service;

import java.util.List;

public record DocumentSearchResponse(List<DocumentSearchResult> results) {
}
