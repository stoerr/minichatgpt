package net.stoerr.minichatgpt.controller;

import java.util.List;
import net.stoerr.minichatgpt.dto.SearchResultDto;
import net.stoerr.minichatgpt.service.SearchService;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes full-text search across all projects and conversations.
 */
@RestController
@Validated
public class SearchController {

    private final SearchService searchService;

    public SearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/api/search")
    public List<SearchResultDto> search(@RequestParam("q") String query,
                                        @RequestParam(value = "project_id", required = false) String projectId) {
        return searchService.searchContent(query, projectId, SearchService.DEFAULT_LIMIT);
    }
}
