package net.stoerr.minichatgpt.controller;

import java.io.IOException;
import java.util.List;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import net.stoerr.minichatgpt.dto.DocumentChunkDto;
import net.stoerr.minichatgpt.dto.DocumentDetailDto;
import net.stoerr.minichatgpt.dto.DocumentSummaryDto;
import net.stoerr.minichatgpt.mapper.DocumentMapper;
import net.stoerr.minichatgpt.service.DocumentService;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Exposes project document upload and retrieval endpoints.
 */
@RestController
@Validated
public class DocumentController {

    private final DocumentService documentService;
    private final DocumentMapper documentMapper;
    private final MiniChatGptProperties properties;

    public DocumentController(
            DocumentService documentService,
            DocumentMapper documentMapper,
            MiniChatGptProperties properties
    ) {
        this.documentService = documentService;
        this.documentMapper = documentMapper;
        this.properties = properties;
    }

    @GetMapping("/api/projects/{projectId}/documents")
    public List<DocumentSummaryDto> listDocuments(@PathVariable String projectId) {
        return documentService.listDocuments(projectId).stream().map(documentMapper::toSummary).toList();
    }

    @GetMapping("/api/projects/{projectId}/documents/{documentId}")
    public DocumentDetailDto documentDetail(@PathVariable String projectId, @PathVariable String documentId) {
        return documentMapper.toDetail(documentService.getDocumentOrThrow(projectId, documentId));
    }

    @GetMapping("/api/projects/{projectId}/documents/{documentId}/chunks")
    public List<DocumentChunkDto> documentChunks(@PathVariable String projectId, @PathVariable String documentId) {
        return documentService.listChunks(projectId, documentId).stream().map(documentMapper::toChunk).toList();
    }

    @PostMapping("/api/projects/{projectId}/documents")
    @ResponseStatus(HttpStatus.CREATED)
    public DocumentSummaryDto uploadDocument(@PathVariable String projectId, @RequestParam("file") MultipartFile file) throws IOException {
        return documentMapper.toSummary(documentService.uploadDocument(
                projectId,
                file.getOriginalFilename(),
                file.getBytes(),
                properties.getSync().getMaxFileBytes()
        ));
    }

    @DeleteMapping("/api/projects/{projectId}/documents/{documentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteDocument(@PathVariable String projectId, @PathVariable String documentId) {
        documentService.deleteDocument(projectId, documentId);
    }
}
