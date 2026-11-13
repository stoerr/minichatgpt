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

    @GetMapping("/api/projects/{projectId}/agents")
    public List<AgentDto> getAllAgents(@PathVariable String projectId) {
        return agentConfigService.getAllAgents(projectId);
    }

    @GetMapping("/api/projects/{projectId}/agents/defaults")
    public List<AgentDto> getDefaultAgents(@PathVariable String projectId) {
        return agentConfigService.getDefaultAgents();
    }

    @GetMapping("/api/projects/{projectId}/agents/{id}")
    public AgentDto getAgent(@PathVariable String projectId, @PathVariable String id) {
        return agentConfigService.getAgent(projectId, id);
    }

    @PostMapping("/api/projects/{projectId}/agents")
    public AgentDto createAgent(@PathVariable String projectId, @RequestBody AgentDto dto) {
        return agentConfigService.createAgent(projectId, dto);
    }

    @PutMapping("/api/projects/{projectId}/agents/{id}")
    public AgentDto updateAgent(@PathVariable String projectId, @PathVariable String id, @RequestBody AgentDto dto) {
        return agentConfigService.updateAgent(projectId, id, dto);
    }

    @DeleteMapping("/api/projects/{projectId}/agents/{id}")
    public ResponseEntity<Void> deleteAgent(@PathVariable String projectId, @PathVariable String id) {
        agentConfigService.deleteAgent(projectId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/projects/{projectId}/agents/reset-to-defaults")
    public List<AgentDto> resetAgents(@PathVariable String projectId) {
        agentConfigService.resetToDefaults(projectId);
        return agentConfigService.getAllAgents(projectId);
    }
}
