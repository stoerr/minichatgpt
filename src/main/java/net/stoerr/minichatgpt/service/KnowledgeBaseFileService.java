package net.stoerr.minichatgpt.service;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import net.stoerr.minichatgpt.dto.SyncFileCreateRequestDto;
import net.stoerr.minichatgpt.dto.SyncFileUpdateRequestDto;
import net.stoerr.minichatgpt.model.KnowledgeBaseFileEntity;
import net.stoerr.minichatgpt.repository.KnowledgeBaseFileRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Manages synced knowledge base files and their document linkage.
 */
@Service
public class KnowledgeBaseFileService {

    private final KnowledgeBaseFileRepository fileRepository;
    private final ProjectService projectService;
    private final DocumentService documentService;

    public KnowledgeBaseFileService(
            KnowledgeBaseFileRepository fileRepository,
            ProjectService projectService,
            DocumentService documentService
    ) {
        this.fileRepository = fileRepository;
        this.projectService = projectService;
        this.documentService = documentService;
    }

    @Transactional(readOnly = true)
    public List<KnowledgeBaseFileEntity> listFiles(String projectId) {
        projectService.getProjectOrThrow(projectId);
        return fileRepository.findByProject_IdOrderByPathAsc(projectId);
    }

    @Transactional(readOnly = true)
    public KnowledgeBaseFileEntity getFileOrThrow(String projectId, String fileId) {
        projectService.getProjectOrThrow(projectId);
        return fileRepository.findByIdAndProject_Id(fileId, projectId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "File not found"));
    }

    @Transactional
    public KnowledgeBaseFileEntity createFile(String projectId, SyncFileCreateRequestDto payload, long maxFileBytes) {
        projectService.getProjectOrThrow(projectId);
        String path = normalizePath(payload.path());
        if (fileRepository.findByProject_IdAndPath(projectId, path).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "File with this path already exists");
        }
        byte[] content = decodeBase64(payload.contentBase64());
        enforceSizeLimit(content, maxFileBytes);
        String digest = verifyMd5(content, payload.md5());
        KnowledgeBaseFileEntity entity = documentService.createKbFile(projectId, path, digest, content);
        documentService.upsertSyncedDocument(projectId, entity.getId(), path, content);
        return entity;
    }

    @Transactional
    public KnowledgeBaseFileEntity updateFile(String projectId, String fileId, SyncFileUpdateRequestDto payload, long maxFileBytes) {
        KnowledgeBaseFileEntity existing = getFileOrThrow(projectId, fileId);
        if (payload.path() == null && payload.contentBase64() == null && payload.md5() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "No changes supplied");
        }
        String newPath = payload.path() == null ? null : normalizePath(payload.path());
        if (newPath != null) {
            fileRepository.findByProject_IdAndPath(projectId, newPath)
                    .filter(other -> !other.getId().equals(fileId))
                    .ifPresent(other -> {
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "File with this path already exists");
                    });
        }
        if (payload.contentBase64() != null) {
            byte[] content = decodeBase64(payload.contentBase64());
            enforceSizeLimit(content, maxFileBytes);
            String digest = verifyMd5(content, payload.md5() == null ? "" : payload.md5());
            existing.setContent(content);
            existing.setMd5(digest);
            existing.setSize(content.length);
            if (newPath != null) {
                existing.setPath(newPath);
            }
            existing.setUpdatedAt(Instant.now());
            KnowledgeBaseFileEntity saved = fileRepository.save(existing);
            documentService.upsertSyncedDocument(projectId, fileId, saved.getPath(), content);
            return saved;
        }
        String digest = Support.md5Hex(existing.getContent());
        if (payload.md5() != null && !Support.constantEquals(payload.md5(), digest)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MD5 hash does not match existing content");
        }
        if (newPath != null) {
            existing.setPath(newPath);
            documentService.renameLinkedDocument(fileId, newPath);
        }
        existing.setMd5(digest);
        existing.setUpdatedAt(Instant.now());
        return fileRepository.save(existing);
    }

    @Transactional
    public void deleteFile(String projectId, String fileId) {
        KnowledgeBaseFileEntity existing = getFileOrThrow(projectId, fileId);
        var linkedDocument = documentService.findByKbFileId(fileId);
        if (linkedDocument != null) {
            documentService.deleteDocument(projectId, linkedDocument.getId());
            return;
        }
        fileRepository.delete(existing);
    }

    public String normalizePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Path is required");
        }
        Path path = Path.of(rawPath.trim()).normalize();
        String normalized = path.toString().replace('\\', '/');
        if (normalized.startsWith("/") || normalized.startsWith("..") || normalized.contains("/../") || ".".equals(normalized) || normalized.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Path must be relative and must not traverse directories");
        }
        return normalized;
    }

    public byte[] decodeBase64(String contentBase64) {
        try {
            return Base64.getDecoder().decode(contentBase64);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid base64 content");
        }
    }

    public void enforceSizeLimit(byte[] content, long maxFileBytes) {
        if (content.length > maxFileBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "File too large");
        }
    }

    public String verifyMd5(byte[] content, String provided) {
        String digest = Support.md5Hex(content);
        if (provided != null && !provided.isBlank() && !Support.constantEquals(digest, provided)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "MD5 hash does not match content");
        }
        return digest;
    }
}
