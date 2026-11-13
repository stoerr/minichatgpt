package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import net.stoerr.minichatgpt.dto.AgentDto;
import net.stoerr.minichatgpt.model.AgentEntity;
import net.stoerr.minichatgpt.model.AgentEntityId;
import net.stoerr.minichatgpt.repository.AgentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AgentConfigServiceTest {

    @Mock
    private AgentRepository agentRepository;

    private AgentConfigService agentConfigService;

    private static final String PROJECT = "project-1";

    @BeforeEach
    void setUp() {
        agentConfigService = new AgentConfigService(agentRepository);
    }

    @Test
    void defaultsAreSeededTheFirstTimeAProjectIsAccessed() {
        when(agentRepository.countByProjectId(PROJECT)).thenReturn(0L);

        agentConfigService.getAllAgents(PROJECT);

        ArgumentCaptor<AgentEntity> captor = ArgumentCaptor.forClass(AgentEntity.class);
        verify(agentRepository, times(3)).save(captor.capture());
        // The three defaults are created via createAgent, each disabled by default.
        assertThat(captor.getAllValues()).allMatch(entity -> !entity.isEnabled());
        assertThat(captor.getAllValues()).allMatch(entity -> PROJECT.equals(entity.getProjectId()));
    }

    @Test
    void defaultsAreNotSeededWhenProjectAlreadyHasAgents() {
        when(agentRepository.countByProjectId(PROJECT)).thenReturn(1L);
        when(agentRepository.findByProjectId(PROJECT)).thenReturn(List.of());

        agentConfigService.getAllAgents(PROJECT);

        verify(agentRepository, org.mockito.Mockito.never()).save(any(AgentEntity.class));
    }

    @Test
    void createAgentPersistsEnabledFlag() {
        AgentDto dto = new AgentDto("idea-sparker", "💡", "Idea Sparker", "Prompt", true);
        when(agentRepository.save(any(AgentEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AgentDto saved = agentConfigService.createAgent(PROJECT, dto);

        assertThat(saved.enabled()).isTrue();
        ArgumentCaptor<AgentEntity> captor = ArgumentCaptor.forClass(AgentEntity.class);
        verify(agentRepository).save(captor.capture());
        assertThat(captor.getValue().isEnabled()).isTrue();
        assertThat(captor.getValue().getProjectId()).isEqualTo(PROJECT);
    }

    @Test
    void entityToDtoMapsEnabledFlag() {
        AgentEntity entity = new AgentEntity(PROJECT, "critic", "🧐", "Critic", "Prompt");
        entity.setEnabled(true);
        when(agentRepository.findById(new AgentEntityId(PROJECT, "critic"))).thenReturn(java.util.Optional.of(entity));

        AgentDto dto = agentConfigService.getAgent(PROJECT, "critic");

        assertThat(dto.enabled()).isTrue();
    }

    @Test
    void getAllAgentsMapsEnabledFlag() {
        AgentEntity disabled = new AgentEntity(PROJECT, "critic", "🧐", "Critic", "Prompt");
        AgentEntity enabled = new AgentEntity(PROJECT, "idea-sparker", "💡", "Idea Sparker", "Prompt");
        enabled.setEnabled(true);
        when(agentRepository.countByProjectId(PROJECT)).thenReturn(2L);
        when(agentRepository.findByProjectId(PROJECT)).thenReturn(List.of(disabled, enabled));

        List<AgentDto> dtos = agentConfigService.getAllAgents(PROJECT);

        assertThat(dtos).extracting(AgentDto::id).containsExactlyInAnyOrder("critic", "idea-sparker");
        assertThat(dtos).filteredOn(dto -> dto.id().equals("critic")).singleElement().extracting(AgentDto::enabled).isEqualTo(false);
        assertThat(dtos).filteredOn(dto -> dto.id().equals("idea-sparker")).singleElement().extracting(AgentDto::enabled).isEqualTo(true);
    }
}
