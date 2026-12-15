package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import net.stoerr.minichatgpt.dto.AdvisorDto;
import net.stoerr.minichatgpt.model.AdvisorEntity;
import net.stoerr.minichatgpt.model.AdvisorEntityId;
import net.stoerr.minichatgpt.repository.AdvisorRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AdvisorConfigServiceTest {

    @Mock
    private AdvisorRepository advisorRepository;

    private AdvisorConfigService advisorConfigService;

    private static final String PROJECT = "project-1";

    @BeforeEach
    void setUp() {
        advisorConfigService = new AdvisorConfigService(advisorRepository);
    }

    @Test
    void defaultsAreSeededTheFirstTimeAProjectIsAccessed() {
        when(advisorRepository.countByProjectId(PROJECT)).thenReturn(0L);

        advisorConfigService.getAllAdvisors(PROJECT);

        ArgumentCaptor<AdvisorEntity> captor = ArgumentCaptor.forClass(AdvisorEntity.class);
        verify(advisorRepository, times(3)).save(captor.capture());
        // The three defaults are created via createAdvisor, each disabled by default.
        assertThat(captor.getAllValues()).allMatch(entity -> !entity.isEnabled());
        assertThat(captor.getAllValues()).allMatch(entity -> PROJECT.equals(entity.getProjectId()));
    }

    @Test
    void defaultsAreNotSeededWhenProjectAlreadyHasAdvisors() {
        when(advisorRepository.countByProjectId(PROJECT)).thenReturn(1L);
        when(advisorRepository.findByProjectId(PROJECT)).thenReturn(List.of());

        advisorConfigService.getAllAdvisors(PROJECT);

        verify(advisorRepository, org.mockito.Mockito.never()).save(any(AdvisorEntity.class));
    }

    @Test
    void createAdvisorPersistsEnabledFlag() {
        AdvisorDto dto = new AdvisorDto("idea-sparker", "💡", "Idea Sparker", "Prompt", true);
        when(advisorRepository.save(any(AdvisorEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AdvisorDto saved = advisorConfigService.createAdvisor(PROJECT, dto);

        assertThat(saved.enabled()).isTrue();
        ArgumentCaptor<AdvisorEntity> captor = ArgumentCaptor.forClass(AdvisorEntity.class);
        verify(advisorRepository).save(captor.capture());
        assertThat(captor.getValue().isEnabled()).isTrue();
        assertThat(captor.getValue().getProjectId()).isEqualTo(PROJECT);
    }

    @Test
    void entityToDtoMapsEnabledFlag() {
        AdvisorEntity entity = new AdvisorEntity(PROJECT, "critic", "🧐", "Critic", "Prompt");
        entity.setEnabled(true);
        when(advisorRepository.findById(new AdvisorEntityId(PROJECT, "critic"))).thenReturn(java.util.Optional.of(entity));

        AdvisorDto dto = advisorConfigService.getAdvisor(PROJECT, "critic");

        assertThat(dto.enabled()).isTrue();
    }

    @Test
    void getAllAdvisorsMapsEnabledFlag() {
        AdvisorEntity disabled = new AdvisorEntity(PROJECT, "critic", "🧐", "Critic", "Prompt");
        AdvisorEntity enabled = new AdvisorEntity(PROJECT, "idea-sparker", "💡", "Idea Sparker", "Prompt");
        enabled.setEnabled(true);
        when(advisorRepository.countByProjectId(PROJECT)).thenReturn(2L);
        when(advisorRepository.findByProjectId(PROJECT)).thenReturn(List.of(disabled, enabled));

        List<AdvisorDto> dtos = advisorConfigService.getAllAdvisors(PROJECT);

        assertThat(dtos).extracting(AdvisorDto::id).containsExactlyInAnyOrder("critic", "idea-sparker");
        assertThat(dtos).filteredOn(dto -> dto.id().equals("critic")).singleElement().extracting(AdvisorDto::enabled).isEqualTo(false);
        assertThat(dtos).filteredOn(dto -> dto.id().equals("idea-sparker")).singleElement().extracting(AdvisorDto::enabled).isEqualTo(true);
    }
}
