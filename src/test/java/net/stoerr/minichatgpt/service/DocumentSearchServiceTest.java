package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import net.stoerr.minichatgpt.ai.EmbeddingService;
import net.stoerr.minichatgpt.model.DocumentChunkEntity;
import net.stoerr.minichatgpt.model.DocumentEntity;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.DocumentChunkRepository;
import net.stoerr.minichatgpt.repository.DocumentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DocumentSearchServiceTest {

    @Mock
    private DocumentChunkRepository chunkRepository;

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private EmbeddingService embeddingService;

    @Test
    void searchProjectPrefersChunkResultsRankedBySimilarity() {
        DocumentSearchService service = new DocumentSearchService(chunkRepository, documentRepository, embeddingService);
        when(embeddingService.embed("query")).thenReturn(List.of(1.0, 0.0));
        when(chunkRepository.findByProject_Id("project-1")).thenReturn(List.of(
                chunk("doc-1", "Lower", List.of(0.5, 0.5), 0.70710678),
                chunk("doc-2", "Higher", List.of(1.0, 0.0), 1.0)
        ));

        DocumentSearchResponse response = service.searchProject("project-1", "query", 5);

        assertThat(response.results()).extracting(DocumentSearchResult::documentId).containsExactly("doc-2", "doc-1");
        assertThat(response.results()).extracting(DocumentSearchResult::score).containsExactly(1.0, 0.707107);
    }

    @Test
    void searchProjectFallsBackToDocumentResultsWhenNoChunksExist() {
        DocumentSearchService service = new DocumentSearchService(chunkRepository, documentRepository, embeddingService);
        when(embeddingService.embed("query")).thenReturn(List.of(0.0, 1.0));
        when(chunkRepository.findByProject_Id("project-1")).thenReturn(List.of());
        when(documentRepository.findByProject_IdOrderByUpdatedAtDesc("project-1")).thenReturn(List.of(
                document("doc-1", "Doc one", List.of(0.0, 1.0), 1.0),
                document("doc-2", "Doc two", List.of(1.0, 0.0), 1.0)
        ));

        DocumentSearchResponse response = service.searchProject("project-1", "query", 1);

        assertThat(response.results()).singleElement().satisfies(result -> {
            assertThat(result.documentId()).isEqualTo("doc-1");
            assertThat(result.heading()).isEqualTo("Document");
        });
    }

    @Test
    void projectHasDocumentsChecksChunksAndDocuments() {
        DocumentSearchService service = new DocumentSearchService(chunkRepository, documentRepository, embeddingService);
        when(chunkRepository.existsByProject_Id("project-1")).thenReturn(false);
        when(documentRepository.existsByProject_Id("project-1")).thenReturn(true);

        boolean hasDocuments = service.projectHasDocuments("project-1");

        assertThat(hasDocuments).isTrue();
    }

    private DocumentChunkEntity chunk(String documentId, String heading, List<Double> embedding, double norm) {
        DocumentEntity document = document(documentId, "Document " + documentId, embedding, norm);
        DocumentChunkEntity chunk = new DocumentChunkEntity();
        chunk.setId("chunk-" + documentId);
        chunk.setDocument(document);
        chunk.setProject(document.getProject());
        chunk.setHeading(heading);
        chunk.setSummary("summary-" + heading);
        chunk.setContent("content-" + heading);
        chunk.setEmbedding(embedding);
        chunk.setEmbeddingNorm(norm);
        chunk.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return chunk;
    }

    private DocumentEntity document(String id, String name, List<Double> embedding, double norm) {
        ProjectEntity project = new ProjectEntity();
        project.setId("project-1");
        project.setName("Project");
        DocumentEntity document = new DocumentEntity();
        document.setId(id);
        document.setProject(project);
        document.setName(name);
        document.setSummary("summary-" + id);
        document.setContent("content-" + id);
        document.setEmbedding(embedding);
        document.setEmbeddingNorm(norm);
        document.setUpdatedAt(Instant.parse("2026-01-01T00:00:00Z"));
        return document;
    }
}
