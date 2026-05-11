package net.stoerr.minichatgpt.controller;

import net.stoerr.minichatgpt.dto.AgentAnalyzeRequestDto;
import net.stoerr.minichatgpt.dto.AgentAnalyzeResponseDto;
import net.stoerr.minichatgpt.service.AgentService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes the agent analysis endpoint.
 */
@RestController
public class AgentController {

    private final AgentService agentService;

    public AgentController(AgentService agentService) {
        this.agentService = agentService;
    }

    @PostMapping("/api/agent")
    public AgentAnalyzeResponseDto analyze(@RequestBody AgentAnalyzeRequestDto request) {
        String reply = agentService.analyze(request.messages(), request.systemPrompt());
        return new AgentAnalyzeResponseDto(reply);
    }
}
