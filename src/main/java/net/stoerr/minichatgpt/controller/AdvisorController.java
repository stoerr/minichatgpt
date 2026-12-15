package net.stoerr.minichatgpt.controller;

import java.util.List;
import net.stoerr.minichatgpt.dto.AdvisorAnalyzeRequestDto;
import net.stoerr.minichatgpt.dto.AdvisorAnalyzeResponseDto;
import net.stoerr.minichatgpt.dto.AdvisorDto;
import net.stoerr.minichatgpt.service.AdvisorConfigService;
import net.stoerr.minichatgpt.service.AdvisorService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AdvisorController {

    private final AdvisorService advisorService;
    private final AdvisorConfigService advisorConfigService;

    public AdvisorController(AdvisorService advisorService, AdvisorConfigService advisorConfigService) {
        this.advisorService = advisorService;
        this.advisorConfigService = advisorConfigService;
    }

    @PostMapping("/api/advisor")
    public AdvisorAnalyzeResponseDto analyze(@RequestBody AdvisorAnalyzeRequestDto request) {
        String reply = advisorService.analyze(request.messages(), request.systemPrompt(), request.projectSystemPrompt(),
                request.canvasMarkdown());
        return new AdvisorAnalyzeResponseDto(reply);
    }

    @GetMapping("/api/projects/{projectId}/advisors")
    public List<AdvisorDto> getAllAdvisors(@PathVariable String projectId) {
        return advisorConfigService.getAllAdvisors(projectId);
    }

    @GetMapping("/api/projects/{projectId}/advisors/defaults")
    public List<AdvisorDto> getDefaultAdvisors(@PathVariable String projectId) {
        return advisorConfigService.getDefaultAdvisors();
    }

    @GetMapping("/api/projects/{projectId}/advisors/{id}")
    public AdvisorDto getAdvisor(@PathVariable String projectId, @PathVariable String id) {
        return advisorConfigService.getAdvisor(projectId, id);
    }

    @PostMapping("/api/projects/{projectId}/advisors")
    public AdvisorDto createAdvisor(@PathVariable String projectId, @RequestBody AdvisorDto dto) {
        return advisorConfigService.createAdvisor(projectId, dto);
    }

    @PutMapping("/api/projects/{projectId}/advisors/{id}")
    public AdvisorDto updateAdvisor(@PathVariable String projectId, @PathVariable String id, @RequestBody AdvisorDto dto) {
        return advisorConfigService.updateAdvisor(projectId, id, dto);
    }

    @DeleteMapping("/api/projects/{projectId}/advisors/{id}")
    public ResponseEntity<Void> deleteAdvisor(@PathVariable String projectId, @PathVariable String id) {
        advisorConfigService.deleteAdvisor(projectId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/projects/{projectId}/advisors/reset-to-defaults")
    public List<AdvisorDto> resetAdvisors(@PathVariable String projectId) {
        advisorConfigService.resetToDefaults(projectId);
        return advisorConfigService.getAllAdvisors(projectId);
    }
}
