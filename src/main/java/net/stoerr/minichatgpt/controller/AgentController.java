package net.stoerr.minichatgpt.controller;

import java.util.List;
import net.stoerr.minichatgpt.dto.AgentAnalyzeRequestDto;
import net.stoerr.minichatgpt.dto.AgentAnalyzeResponseDto;
import net.stoerr.minichatgpt.dto.AgentDto;
import net.stoerr.minichatgpt.service.AgentConfigService;
import net.stoerr.minichatgpt.service.AgentService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AgentController {

    private final AgentService agentService;
    private final AgentConfigService agentConfigService;

    public AgentController(AgentService agentService, AgentConfigService agentConfigService) {
        this.agentService = agentService;
        this.agentConfigService = agentConfigService;
    }

    @PostMapping("/api/agent")
    public AgentAnalyzeResponseDto analyze(@RequestBody AgentAnalyzeRequestDto request) {
        String reply = agentService.analyze(request.messages(), request.systemPrompt(), request.projectSystemPrompt(),
                request.canvasMarkdown());
        return new AgentAnalyzeResponseDto(reply);
    }

    @GetMapping("/api/agents")
    public List<AgentDto> getAllAgents() {
        return agentConfigService.getAllAgents();
    }

    @GetMapping("/api/agents/defaults")
    public List<AgentDto> getDefaultAgents() {
        return agentConfigService.getDefaultAgents();
    }

    @GetMapping("/api/agents/{id}")
    public AgentDto getAgent(@PathVariable String id) {
        return agentConfigService.getAgent(id);
    }

    @PostMapping("/api/agents")
    public AgentDto createAgent(@RequestBody AgentDto dto) {
        return agentConfigService.createAgent(dto);
    }

    @PutMapping("/api/agents/{id}")
    public AgentDto updateAgent(@PathVariable String id, @RequestBody AgentDto dto) {
        return agentConfigService.updateAgent(id, dto);
    }

    @DeleteMapping("/api/agents/{id}")
    public ResponseEntity<Void> deleteAgent(@PathVariable String id) {
        agentConfigService.deleteAgent(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/agents/reset-to-defaults")
    public List<AgentDto> resetAgents() {
        agentConfigService.resetToDefaults();
        return agentConfigService.getAllAgents();
    }
}
