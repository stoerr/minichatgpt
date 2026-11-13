package net.stoerr.minichatgpt.service;

import java.util.List;
import net.stoerr.minichatgpt.dto.AgentDto;
import net.stoerr.minichatgpt.model.AgentEntity;
import net.stoerr.minichatgpt.model.AgentEntityId;
import net.stoerr.minichatgpt.repository.AgentRepository;
import org.springframework.stereotype.Service;

@Service
public class AgentConfigService {

    private final AgentRepository agentRepository;

    private static final List<AgentDto> DEFAULT_AGENTS = List.of(
        new AgentDto("critic", "🧐", "Critic",
            "You are a critical analyst. Review the conversation for logical flaws, incorrect assumptions, unclear reasoning, or unsupported claims. Be specific and constructive. Reply with just 'OK' if the conversation is sound.",
            false),
        new AgentDto("idea-sparker", "💡", "Idea Sparker",
            "You are a creative brainstormer. Suggest a few unexplored angles, unconventional perspectives, or next steps to investigate. Reply with just 'OK' if it's too early in the conversation or you have nothing new to add.",
            false),
        new AgentDto("fact-checker", "⚠️", "Fact Checker",
            "You are a fact-checking assistant. Identify specific factual claims in the conversation that warrant verification or are likely inaccurate. Be concise and cite the claim. Reply with just 'OK' if no questionable claims are found.",
            false)
    );

    public AgentConfigService(AgentRepository agentRepository) {
        this.agentRepository = agentRepository;
    }

    public List<AgentDto> getAllAgents(String projectId) {
        ensureDefaults(projectId);
        return agentRepository.findByProjectId(projectId)
            .stream()
            .map(this::entityToDto)
            .toList();
    }

    public List<AgentDto> getDefaultAgents() {
        return DEFAULT_AGENTS;
    }

    public AgentDto getAgent(String projectId, String id) {
        return agentRepository.findById(new AgentEntityId(projectId, id))
            .map(this::entityToDto)
            .orElseThrow(() -> new IllegalArgumentException("Agent not found: " + id));
    }

    public AgentDto createAgent(String projectId, AgentDto dto) {
        AgentEntity entity = new AgentEntity(projectId, dto.id(), dto.icon(), dto.name(), dto.systemPrompt());
        entity.setEnabled(dto.enabled());
        agentRepository.save(entity);
        return entityToDto(entity);
    }

    public AgentDto updateAgent(String projectId, String id, AgentDto dto) {
        AgentEntity entity = agentRepository.findById(new AgentEntityId(projectId, id))
            .orElseThrow(() -> new IllegalArgumentException("Agent not found: " + id));
        entity.setIcon(dto.icon());
        entity.setName(dto.name());
        entity.setSystemPrompt(dto.systemPrompt());
        entity.setEnabled(dto.enabled());
        agentRepository.save(entity);
        return entityToDto(entity);
    }

    public void deleteAgent(String projectId, String id) {
        agentRepository.deleteById(new AgentEntityId(projectId, id));
    }

    public void resetToDefaults(String projectId) {
        agentRepository.deleteByProjectId(projectId);
        for (AgentDto dto : DEFAULT_AGENTS) {
            createAgent(projectId, dto);
        }
    }

    /**
     * Seed the default agents for a project the first time its agents are accessed,
     * so a newly created project starts with the (disabled-by-default) defaults.
     */
    private void ensureDefaults(String projectId) {
        if (agentRepository.countByProjectId(projectId) == 0) {
            resetToDefaults(projectId);
        }
    }

    private AgentDto entityToDto(AgentEntity entity) {
        return new AgentDto(entity.getId(), entity.getIcon(), entity.getName(), entity.getSystemPrompt(), entity.isEnabled());
    }
}
