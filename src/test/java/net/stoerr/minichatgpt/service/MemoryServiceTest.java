package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import net.stoerr.minichatgpt.ai.EmbeddingService;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MemoryEntity;
import net.stoerr.minichatgpt.model.MemoryScope;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.MemoryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class MemoryServiceTest {

    @Mock
    private MemoryRepository memoryRepository;

    @Mock
    private EmbeddingService embeddingService;

    @Mock
    private ProjectService projectService;

    private MemoryService service;

    @BeforeEach
    void setUp() {
        service = new MemoryService(memoryRepository, embeddingService, projectService);
    }

    @Test
    void automaticReadUsesConversationScopeAndReturnsRankedResults() {
        ConversationEntity conversation = conversation(MemoryScope.PROJECT, true, false);
        MemoryEntity stronger = memory("m-1", MemoryScope.PROJECT, project("default"), "Use du", "Tone");
        stronger.setEmbedding(List.of(1.0, 0.0));
        stronger.setEmbeddingNorm(1.0);
        MemoryEntity weaker = memory("m-2", MemoryScope.PROJECT, project("default"), "Lives in Berlin", "Profile");
        weaker.setEmbedding(List.of(0.0, 1.0));
        weaker.setEmbeddingNorm(1.0);
        when(embeddingService.embed("tone")).thenReturn(List.of(1.0, 0.0));
        when(memoryRepository.findByProject_IdAndScopeOrderByUpdatedAtDesc("default", MemoryScope.PROJECT))
                .thenReturn(List.of(weaker, stronger));

        List<MemorySearchResult> results = service.automaticRead(conversation, "tone");

        assertThat(results).hasSize(2);
        assertThat(results.get(0)).extracting(MemorySearchResult::id, MemorySearchResult::scope).containsExactly("m-1", "project");
        assertThat(results.get(1).id()).isEqualTo("m-2");
    }

    @Test
    void saveRejectsWritesWhenDisabled() {
        ConversationEntity conversation = conversation(MemoryScope.PROJECT, false, false);

        assertThatThrownBy(() -> service.save(conversation, "Remember this", "summary"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Memory write is disabled");
    }

    @Test
    void savePersistsGlobalMemoryWithoutProject() {
        ConversationEntity conversation = conversation(MemoryScope.GLOBAL, false, true);
        when(embeddingService.embed("summary\n\nRemember this")).thenReturn(List.of(1.0, 2.0));
        when(memoryRepository.save(org.mockito.ArgumentMatchers.any(MemoryEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        MemoryEntity saved = service.save(conversation, "Remember this", "summary");

        ArgumentCaptor<MemoryEntity> captor = ArgumentCaptor.forClass(MemoryEntity.class);
        verify(memoryRepository).save(captor.capture());
        assertThat(captor.getValue().getScope()).isEqualTo(MemoryScope.GLOBAL);
        assertThat(captor.getValue().getProject()).isNull();
        assertThat(saved.getEmbeddingNorm()).isGreaterThan(0.0);
    }

    @Test
    void updateRecomputesEmbeddingAndTimestamp() {
        MemoryEntity existing = memory("m-1", MemoryScope.GLOBAL, null, "Old content", "Old summary");
        when(memoryRepository.findWithProjectById("m-1")).thenReturn(java.util.Optional.of(existing));
        when(embeddingService.embed("New summary\n\nNew content")).thenReturn(List.of(3.0, 4.0));
        when(memoryRepository.save(org.mockito.ArgumentMatchers.any(MemoryEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        MemoryEntity updated = service.update("m-1", "New summary", "New content");

        assertThat(updated.getSummary()).isEqualTo("New summary");
        assertThat(updated.getContent()).isEqualTo("New content");
        assertThat(updated.getEmbeddingNorm()).isGreaterThan(0.0);
        verify(memoryRepository).save(existing);
    }

    @Test
    void createProjectMemoryAssignsProjectAndComputesEmbedding() {
        ProjectEntity project = project("default");
        when(projectService.getProjectOrThrow("default")).thenReturn(project);
        when(embeddingService.embed("new_key\n\nNew memory")).thenReturn(List.of(1.0, 1.0));
        when(memoryRepository.save(org.mockito.ArgumentMatchers.any(MemoryEntity.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        MemoryEntity created = service.create(MemoryScope.PROJECT, "default", "new_key", "New memory");

        assertThat(created.getScope()).isEqualTo(MemoryScope.PROJECT);
        assertThat(created.getProject()).isEqualTo(project);
        assertThat(created.getSummary()).isEqualTo("new_key");
        assertThat(created.getContent()).isEqualTo("New memory");
    }

    private ConversationEntity conversation(MemoryScope scope, boolean automaticRead, boolean writeEnabled) {
        ConversationEntity conversation = new ConversationEntity();
        conversation.setId("conversation-1");
        conversation.setProject(project("default"));
        conversation.setMemoryScope(scope);
        conversation.setAutomaticMemoryRead(automaticRead);
        conversation.setMemoryWriteEnabled(writeEnabled);
        return conversation;
    }

    private MemoryEntity memory(String id, MemoryScope scope, ProjectEntity project, String content, String summary) {
        MemoryEntity entity = new MemoryEntity();
        entity.setId(id);
        entity.setScope(scope);
        entity.setProject(project);
        entity.setContent(content);
        entity.setSummary(summary);
        entity.setCreatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        entity.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return entity;
    }

    private ProjectEntity project(String id) {
        ProjectEntity project = new ProjectEntity();
        project.setId(id);
        project.setName("Project");
        return project;
    }
}
