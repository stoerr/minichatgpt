package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import net.stoerr.minichatgpt.ai.DocumentSummarizer;
import net.stoerr.minichatgpt.ai.EmbeddingService;
import net.stoerr.minichatgpt.model.DocumentEntity;
import net.stoerr.minichatgpt.model.KnowledgeBaseFileEntity;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.DocumentChunkRepository;
import net.stoerr.minichatgpt.repository.DocumentRepository;
import net.stoerr.minichatgpt.repository.KnowledgeBaseFileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@ExtendWith(MockitoExtension.class)
class DocumentServiceTest {

    @Mock
    private ProjectService projectService;

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private DocumentChunkRepository chunkRepository;

    @Mock
    private KnowledgeBaseFileRepository fileRepository;

    @Mock
    private EmbeddingService embeddingService;

    @Mock
    private DocumentSummarizer summarizer;

    @Mock
    private DocumentChunkingService chunkingService;

    @Mock
    private ConversationService conversationService;

    private DocumentService documentService;

    @BeforeEach
    void setUp() {
        documentService = new DocumentService(
                projectService,
                documentRepository,
                chunkRepository,
                fileRepository,
                embeddingService,
                summarizer,
                chunkingService,
                conversationService
        );
    }

    @Test
    void uploadDocumentRejectsEmptyPayload() {
        when(projectService.getProjectOrThrow("project-1")).thenReturn(project("project-1"));

        assertThatThrownBy(() -> documentService.uploadDocument("project-1", "file.txt", new byte[0], 10))
                .isInstanceOfSatisfying(ResponseStatusException.class, exception -> {
                    assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(exception.getReason()).isEqualTo("Document is empty");
                });
    }

    @Test
    void uploadDocumentRejectsPayloadLargerThanLimit() {
        when(projectService.getProjectOrThrow("project-1")).thenReturn(project("project-1"));

        assertThatThrownBy(() -> documentService.uploadDocument("project-1", "file.txt", "too-large".getBytes(), 3))
                .isInstanceOfSatisfying(ResponseStatusException.class, exception -> {
                    assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
                    assertThat(exception.getReason()).isEqualTo("File too large");
                });
    }

    @Test
    void uploadDocumentSanitizesFilenameAndAvoidsPathCollisions() {
        DocumentService spyService = spy(documentService);
        KnowledgeBaseFileEntity kbFile = new KnowledgeBaseFileEntity();
        kbFile.setId("kb-1");
        DocumentEntity storedDocument = new DocumentEntity();
        storedDocument.setId("doc-1");
        when(projectService.getProjectOrThrow("project-1")).thenReturn(project("project-1"));
        when(fileRepository.findByProject_IdAndPath("project-1", "report.md")).thenReturn(Optional.of(new KnowledgeBaseFileEntity()));
        when(fileRepository.findByProject_IdAndPath("project-1", "report-1.md")).thenReturn(Optional.empty());
        doReturn(kbFile).when(spyService).createKbFile(eq("project-1"), eq("report-1.md"), anyString(), any(byte[].class));
        doReturn(storedDocument).when(spyService)
                .upsertSyncedDocument(eq("project-1"), eq("kb-1"), eq("report-1.md"), any(byte[].class));

        DocumentEntity result = spyService.uploadDocument("project-1", "folder\\\\report.md", "hello".getBytes(), 100);

        assertThat(result).isSameAs(storedDocument);
        verify(spyService).createKbFile(eq("project-1"), eq("report-1.md"), anyString(), any(byte[].class));
        verify(spyService).upsertSyncedDocument(eq("project-1"), eq("kb-1"), eq("report-1.md"), any(byte[].class));
    }

    @Test
    void renameLinkedDocumentUpdatesNameAndOriginalFilenameFromPath() {
        DocumentEntity document = new DocumentEntity();
        document.setId("doc-1");
        when(documentRepository.findByKbFileId("kb-1")).thenReturn(Optional.of(document));
        when(documentRepository.save(any(DocumentEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        documentService.renameLinkedDocument("kb-1", "folder/sub/file.txt");

        assertThat(document.getName()).isEqualTo("folder/sub/file.txt");
        assertThat(document.getOriginalFilename()).isEqualTo("file.txt");
        verify(documentRepository).save(document);
    }

    private ProjectEntity project(String id) {
        ProjectEntity project = new ProjectEntity();
        project.setId(id);
        project.setName("Project");
        return project;
    }
}
