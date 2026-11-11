package net.stoerr.minichatgpt.service;

import jakarta.annotation.PostConstruct;
import java.util.List;
import net.stoerr.minichatgpt.dto.AgentDto;
import net.stoerr.minichatgpt.model.AgentEntity;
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

    @PostConstruct
    public void initializeIfEmpty() {
        if (agentRepository.count() == 0) {
            resetToDefaults();
        }
    }

    public List<AgentDto> getAllAgents() {
        return agentRepository.findAll()
            .stream()
            .map(this::entityToDto)
            .toList();
    }

    public List<AgentDto> getDefaultAgents() {
        return DEFAULT_AGENTS;
    }

    public AgentDto getAgent(String id) {
        return agentRepository.findById(id)
            .map(this::entityToDto)
            .orElseThrow(() -> new IllegalArgumentException("Agent not found: " + id));
    }

    public AgentDto createAgent(AgentDto dto) {
        AgentEntity entity = new AgentEntity(dto.id(), dto.icon(), dto.name(), dto.systemPrompt());
        entity.setEnabled(dto.enabled());
        agentRepository.save(entity);
        return entityToDto(entity);
    }

    public AgentDto updateAgent(String id, AgentDto dto) {
        AgentEntity entity = agentRepository.findById(id)
            .orElseThrow(() -> new IllegalArgumentException("Agent not found: " + id));
        entity.setIcon(dto.icon());
        entity.setName(dto.name());
        entity.setSystemPrompt(dto.systemPrompt());
        entity.setEnabled(dto.enabled());
        agentRepository.save(entity);
        return entityToDto(entity);
    }

    public void deleteAgent(String id) {
        agentRepository.deleteById(id);
    }

    public void resetToDefaults() {
        agentRepository.deleteAll();
        for (AgentDto dto : DEFAULT_AGENTS) {
            createAgent(dto);
        }
    }

    private AgentDto entityToDto(AgentEntity entity) {
        return new AgentDto(entity.getId(), entity.getIcon(), entity.getName(), entity.getSystemPrompt(), entity.isEnabled());
    }
}
