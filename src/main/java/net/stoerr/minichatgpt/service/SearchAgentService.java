package net.stoerr.minichatgpt.service;

import net.stoerr.minichatgpt.ai.SearchAgentClient;
import org.springframework.stereotype.Service;

@Service
public class SearchAgentService {

    private final SearchAgentClient searchAgentClient;

    public SearchAgentService(SearchAgentClient searchAgentClient) {
        this.searchAgentClient = searchAgentClient;
    }

    public boolean isConfigured() {
        return searchAgentClient.isConfigured();
    }

    public String search(String task) {
        return searchAgentClient.search(task);
    }
}
