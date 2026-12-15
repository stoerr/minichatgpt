package net.stoerr.minichatgpt.service;

import java.util.List;
import net.stoerr.minichatgpt.dto.AdvisorDto;
import net.stoerr.minichatgpt.model.AdvisorEntity;
import net.stoerr.minichatgpt.model.AdvisorEntityId;
import net.stoerr.minichatgpt.repository.AdvisorRepository;
import org.springframework.stereotype.Service;

@Service
public class AdvisorConfigService {

    private final AdvisorRepository advisorRepository;

    private static final List<AdvisorDto> DEFAULT_ADVISORS = List.of(
        new AdvisorDto("critic", "🧐", "Critic",
            "You are a critical analyst. Review the conversation for logical flaws, incorrect assumptions, unclear reasoning, or unsupported claims. Be specific and constructive. Reply with just 'OK' if the conversation is sound.",
            false),
        new AdvisorDto("idea-sparker", "💡", "Idea Sparker",
            "You are a creative brainstormer. Suggest a few unexplored angles, unconventional perspectives, or next steps to investigate. Reply with just 'OK' if it's too early in the conversation or you have nothing new to add.",
            false),
        new AdvisorDto("fact-checker", "⚠️", "Fact Checker",
            "You are a fact-checking assistant. Identify specific factual claims in the conversation that warrant verification or are likely inaccurate. Be concise and cite the claim. Reply with just 'OK' if no questionable claims are found.",
            false)
    );

    public AdvisorConfigService(AdvisorRepository advisorRepository) {
        this.advisorRepository = advisorRepository;
    }

    public List<AdvisorDto> getAllAdvisors(String projectId) {
        ensureDefaults(projectId);
        return advisorRepository.findByProjectId(projectId)
            .stream()
            .map(this::entityToDto)
            .toList();
    }

    public List<AdvisorDto> getDefaultAdvisors() {
        return DEFAULT_ADVISORS;
    }

    public AdvisorDto getAdvisor(String projectId, String id) {
        return advisorRepository.findById(new AdvisorEntityId(projectId, id))
            .map(this::entityToDto)
            .orElseThrow(() -> new IllegalArgumentException("Advisor not found: " + id));
    }

    public AdvisorDto createAdvisor(String projectId, AdvisorDto dto) {
        AdvisorEntity entity = new AdvisorEntity(projectId, dto.id(), dto.icon(), dto.name(), dto.systemPrompt());
        entity.setEnabled(dto.enabled());
        advisorRepository.save(entity);
        return entityToDto(entity);
    }

    public AdvisorDto updateAdvisor(String projectId, String id, AdvisorDto dto) {
        AdvisorEntity entity = advisorRepository.findById(new AdvisorEntityId(projectId, id))
            .orElseThrow(() -> new IllegalArgumentException("Advisor not found: " + id));
        entity.setIcon(dto.icon());
        entity.setName(dto.name());
        entity.setSystemPrompt(dto.systemPrompt());
        entity.setEnabled(dto.enabled());
        advisorRepository.save(entity);
        return entityToDto(entity);
    }

    public void deleteAdvisor(String projectId, String id) {
        advisorRepository.deleteById(new AdvisorEntityId(projectId, id));
    }

    public void resetToDefaults(String projectId) {
        advisorRepository.deleteByProjectId(projectId);
        for (AdvisorDto dto : DEFAULT_ADVISORS) {
            createAdvisor(projectId, dto);
        }
    }

    /**
     * Seed the default advisors for a project the first time its advisors are accessed,
     * so a newly created project starts with the (disabled-by-default) defaults.
     */
    private void ensureDefaults(String projectId) {
        if (advisorRepository.countByProjectId(projectId) == 0) {
            resetToDefaults(projectId);
        }
    }

    private AdvisorDto entityToDto(AdvisorEntity entity) {
        return new AdvisorDto(entity.getId(), entity.getIcon(), entity.getName(), entity.getSystemPrompt(), entity.isEnabled());
    }
}
