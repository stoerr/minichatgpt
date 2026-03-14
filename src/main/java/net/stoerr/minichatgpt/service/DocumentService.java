package net.stoerr.minichatgpt.service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import net.stoerr.minichatgpt.ai.DocumentSummarizer;
import net.stoerr.minichatgpt.ai.EmbeddingService;
import net.stoerr.minichatgpt.model.DocumentChunkEntity;
import net.stoerr.minichatgpt.model.DocumentEntity;
import net.stoerr.minichatgpt.model.KnowledgeBaseFileEntity;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.DocumentChunkRepository;
import net.stoerr.minichatgpt.repository.DocumentRepository;
import net.stoerr.minichatgpt.repository.KnowledgeBaseFileRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Handles document ingestion, storage, and retrieval.
 */
@Service
public class DocumentService {

    private final ProjectService projectService;
    private final DocumentRepository documentRepository;
    private final DocumentChunkRepository chunkRepository;
    private final KnowledgeBaseFileRepository fileRepository;
    private final EmbeddingService embeddingService;
    private final DocumentSummarizer summarizer;
    private final DocumentChunkingService chunkingService;
    private final ConversationService conversationService;

    public DocumentService(
            ProjectService projectService,
            DocumentRepository documentRepository,
            DocumentChunkRepository chunkRepository,
            KnowledgeBaseFileRepository fileRepository,
            EmbeddingService embeddingService,
            DocumentSummarizer summarizer,
            DocumentChunkingService chunkingService,
            ConversationService conversationService
    ) {
        this.projectService = projectService;
        this.documentRepository = documentRepository;
        this.chunkRepository = chunkRepository;
        this.fileRepository = fileRepository;
        this.embeddingService = embeddingService;
        this.summarizer = summarizer;
        this.chunkingService = chunkingService;
        this.conversationService = conversationService;
    }

    @Transactional(readOnly = true)
    public List<DocumentEntity> listDocuments(String projectId) {
        projectService.getProjectOrThrow(projectId);
        return documentRepository.findByProject_IdOrderByUpdatedAtDesc(projectId);
    }

    @Transactional(readOnly = true)
    public DocumentEntity getDocumentOrThrow(String projectId, String documentId) {
        projectService.getProjectOrThrow(projectId);
        return documentRepository.findByIdAndProject_Id(documentId, projectId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found"));
    }

    @Transactional(readOnly = true)
    public DocumentEntity findDocument(String projectId, String documentId) {
        if (documentId == null || documentId.isBlank()) {
            return null;
        }
        projectService.getProjectOrThrow(projectId);
        return documentRepository.findByIdAndProject_Id(documentId, projectId).orElse(null);
    }

    @Transactional(readOnly = true)
    public List<DocumentChunkEntity> listChunks(String projectId, String documentId) {
        getDocumentOrThrow(projectId, documentId);
        return chunkRepository.findByDocument_IdOrderByChunkIndexAsc(documentId);
    }

    @Transactional
    public DocumentEntity uploadDocument(String projectId, String filename, byte[] payload, long maxFileBytes) {
        projectService.getProjectOrThrow(projectId);
        if (payload.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Document is empty");
        }
        if (payload.length > maxFileBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "File too large");
        }
        String safeName = sanitizeFilename(filename == null ? "Document" : filename);
        String kbPath = ensureUniqueKbPath(projectId, safeName);
        String md5 = Support.md5Hex(payload);
        KnowledgeBaseFileEntity fileEntity = createKbFile(projectId, kbPath, md5, payload);
        return upsertSyncedDocument(projectId, fileEntity.getId(), kbPath, payload);
    }

    @Transactional
    public void deleteDocument(String projectId, String documentId) {
        DocumentEntity document = getDocumentOrThrow(projectId, documentId);
        String kbFileId = document.getKbFileId();
        conversationService.clearLinkedDocumentReferences(document.getId());
        documentRepository.delete(document);
        if (kbFileId != null) {
            fileRepository.findByIdAndProject_Id(kbFileId, projectId).ifPresent(fileRepository::delete);
        }
    }

    @Transactional
    public DocumentEntity saveCanvasDocument(String projectId, String documentId, String newDocumentName, String markdown, long maxFileBytes) {
        byte[] payload = encodeTextPayload(markdown);
        if (documentId != null && !documentId.isBlank()) {
            return overwriteDocument(projectId, getDocumentOrThrow(projectId, documentId), payload, maxFileBytes);
        }
        String path = normalizeDocumentPath(newDocumentName);
        if (fileRepository.findByProject_IdAndPath(projectId, path).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Document with this name already exists");
        }
        String md5 = Support.md5Hex(payload);
        KnowledgeBaseFileEntity fileEntity = createKbFile(projectId, path, md5, payload);
        return upsertSyncedDocument(projectId, fileEntity.getId(), path, payload);
    }

    @Transactional
    public DocumentEntity upsertSyncedDocument(String projectId, String kbFileId, String path, byte[] contentBytes) {
        String textContent = decodeBytesToText(contentBytes);
        String normalized = textContent.strip();
        if (normalized.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Document must contain readable text");
        }
        List<DocumentChunkingService.DocumentChunkData> chunks = chunkingService.chunkDocument(textContent);
        String documentSummary = chunks.isEmpty() ? normalized.substring(0, Math.min(200, normalized.length())) : chunks.get(0).summary();
        List<Double> embedding = embeddingService.embed(normalized);
        ProjectEntity project = projectService.getProjectOrThrow(projectId);
        DocumentEntity document = documentRepository.findByKbFileId(kbFileId).orElseGet(DocumentEntity::new);
        Instant now = Support.now();
        boolean isNew = document.getId() == null;
        if (isNew) {
            document.setId(Support.uuid());
            document.setCreatedAt(now);
        } else {
            chunkRepository.deleteByDocument_Id(document.getId());
        }
        document.setProject(project);
        document.setKbFileId(kbFileId);
        document.setName(path.substring(0, Math.min(120, path.length())));
        document.setOriginalFilename(path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path);
        document.setMimeType("text/plain");
        document.setSize(contentBytes.length);
        document.setContent(textContent);
        document.setSummary(documentSummary);
        document.setEmbedding(embedding);
        document.setEmbeddingNorm(Support.norm(embedding));
        document.setUpdatedAt(now);
        DocumentEntity saved = documentRepository.save(document);

        for (int index = 0; index < chunks.size(); index++) {
            DocumentChunkingService.DocumentChunkData chunk = chunks.get(index);
            List<Double> chunkEmbedding = embeddingService.embed(chunk.content());
            DocumentChunkEntity entity = new DocumentChunkEntity();
            entity.setId(Support.uuid());
            entity.setDocument(saved);
            entity.setProject(project);
            entity.setChunkIndex(index);
            entity.setHeading(chunk.heading());
            entity.setContent(chunk.content());
            entity.setSummary(chunk.summary());
            entity.setEmbedding(chunkEmbedding);
            entity.setEmbeddingNorm(Support.norm(chunkEmbedding));
            entity.setCreatedAt(now);
            entity.setUpdatedAt(now);
            chunkRepository.save(entity);
        }

        String detailedSummary = summarizer.summarize(textContent);
        if (detailedSummary != null && !detailedSummary.isBlank()) {
            saved.setSummary(detailedSummary);
            saved.setUpdatedAt(Support.now());
            saved = documentRepository.save(saved);
        }
        return saved;
    }

    @Transactional
    public void renameLinkedDocument(String kbFileId, String path) {
        documentRepository.findByKbFileId(kbFileId).ifPresent(document -> {
            document.setName(path.substring(0, Math.min(120, path.length())));
            document.setOriginalFilename(path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path);
            document.setUpdatedAt(Support.now());
            documentRepository.save(document);
        });
    }

    @Transactional(readOnly = true)
    public DocumentEntity findByKbFileId(String kbFileId) {
        return documentRepository.findByKbFileId(kbFileId).orElse(null);
    }

    @Transactional(readOnly = true)
    public KnowledgeBaseFileEntity getKbFileByPath(String projectId, String path) {
        return fileRepository.findByProject_IdAndPath(projectId, path).orElse(null);
    }

    @Transactional
    public KnowledgeBaseFileEntity createKbFile(String projectId, String path, String md5, byte[] content) {
        ProjectEntity project = projectService.getProjectOrThrow(projectId);
        Instant now = Support.now();
        KnowledgeBaseFileEntity entity = new KnowledgeBaseFileEntity();
        entity.setId(Support.uuid());
        entity.setProject(project);
        entity.setPath(path);
        entity.setMd5(md5);
        entity.setSize(content.length);
        entity.setContent(content);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        return fileRepository.save(entity);
    }

    @Transactional
    public DocumentEntity overwriteDocument(String projectId, DocumentEntity document, byte[] contentBytes, long maxFileBytes) {
        projectService.getProjectOrThrow(projectId);
        if (!projectId.equals(document.getProject().getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Document not found");
        }
        enforcePayload(contentBytes, maxFileBytes);
        String path = normalizeDocumentPath(document.getName());
        String kbFileId = document.getKbFileId();
        String md5 = Support.md5Hex(contentBytes);
        KnowledgeBaseFileEntity fileEntity = kbFileId == null || kbFileId.isBlank()
                ? null
                : fileRepository.findByIdAndProject_Id(kbFileId, projectId).orElse(null);
        if (fileEntity == null) {
            fileEntity = createKbFile(projectId, path, md5, contentBytes);
        } else {
            fileEntity.setPath(path);
            fileEntity.setMd5(md5);
            fileEntity.setSize(contentBytes.length);
            fileEntity.setContent(contentBytes);
            fileEntity.setUpdatedAt(Support.now());
            fileEntity = fileRepository.save(fileEntity);
        }
        return upsertSyncedDocument(projectId, fileEntity.getId(), path, contentBytes);
    }

    private String ensureUniqueKbPath(String projectId, String desired) {
        String candidate = desired;
        int counter = 1;
        while (fileRepository.findByProject_IdAndPath(projectId, candidate).isPresent()) {
            int dot = desired.lastIndexOf('.');
            String stem = dot >= 0 ? desired.substring(0, dot) : desired;
            String suffix = dot >= 0 ? desired.substring(dot) : "";
            candidate = stem + "-" + counter + suffix;
            counter++;
        }
        return candidate;
    }

    private String sanitizeFilename(String filename) {
        String cleaned = filename.trim().replace("\\", "/");
        int slash = cleaned.lastIndexOf('/');
        cleaned = slash >= 0 ? cleaned.substring(slash + 1) : cleaned;
        return cleaned.isBlank() ? "file" : cleaned;
    }

    private String normalizeDocumentPath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Document name is required");
        }
        Path path = Path.of(rawPath.trim()).normalize();
        String normalized = path.toString().replace('\\', '/');
        if (normalized.startsWith("/") || normalized.startsWith("..") || normalized.contains("/../") || ".".equals(normalized) || normalized.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Document name must be a relative path");
        }
        return normalized;
    }

    private byte[] encodeTextPayload(String markdown) {
        return (markdown == null ? "" : markdown).getBytes(StandardCharsets.UTF_8);
    }

    private void enforcePayload(byte[] payload, long maxFileBytes) {
        if (payload.length == 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Document is empty");
        }
        if (payload.length > maxFileBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "File too large");
        }
    }

    private String decodeBytesToText(byte[] payload) {
        return new String(payload, StandardCharsets.UTF_8);
    }
}
