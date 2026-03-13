package net.stoerr.minichatgpt.controller;

import jakarta.validation.Valid;
import java.util.List;
import net.stoerr.minichatgpt.config.MiniChatGptProperties;
import net.stoerr.minichatgpt.dto.SyncFileCreateRequestDto;
import net.stoerr.minichatgpt.dto.SyncFileDetailDto;
import net.stoerr.minichatgpt.dto.SyncFileMetaDto;
import net.stoerr.minichatgpt.dto.SyncFileUpdateRequestDto;
import net.stoerr.minichatgpt.mapper.SyncFileMapper;
import net.stoerr.minichatgpt.service.KnowledgeBaseFileService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes sync file endpoints for the knowledge base.
 */
@RestController
public class SyncFileController {

    private final KnowledgeBaseFileService fileService;
    private final SyncFileMapper syncFileMapper;
    private final MiniChatGptProperties properties;

    public SyncFileController(
            KnowledgeBaseFileService fileService,
            SyncFileMapper syncFileMapper,
            MiniChatGptProperties properties
    ) {
        this.fileService = fileService;
        this.syncFileMapper = syncFileMapper;
        this.properties = properties;
    }

    @GetMapping("/api/projects/{projectId}/files")
    public List<SyncFileMetaDto> listFiles(@PathVariable String projectId) {
        return fileService.listFiles(projectId).stream().map(syncFileMapper::toMeta).toList();
    }

    @GetMapping("/api/projects/{projectId}/files/{fileId}")
    public SyncFileDetailDto getFile(
            @PathVariable String projectId,
            @PathVariable String fileId,
            @RequestParam(name = "content", defaultValue = "true") boolean includeContent
    ) {
        return syncFileMapper.toDetail(fileService.getFileOrThrow(projectId, fileId), includeContent);
    }

    @PostMapping("/api/projects/{projectId}/files")
    @ResponseStatus(HttpStatus.CREATED)
    public SyncFileMetaDto createFile(@PathVariable String projectId, @Valid @RequestBody SyncFileCreateRequestDto payload) {
        return syncFileMapper.toMeta(fileService.createFile(projectId, payload, properties.getSync().getMaxFileBytes()));
    }

    @PutMapping("/api/projects/{projectId}/files/{fileId}")
    public SyncFileMetaDto updateFile(
            @PathVariable String projectId,
            @PathVariable String fileId,
            @RequestBody SyncFileUpdateRequestDto payload
    ) {
        return syncFileMapper.toMeta(fileService.updateFile(projectId, fileId, payload, properties.getSync().getMaxFileBytes()));
    }

    @DeleteMapping("/api/projects/{projectId}/files/{fileId}")
    public ResponseEntity<Void> deleteFile(@PathVariable String projectId, @PathVariable String fileId) {
        fileService.deleteFile(projectId, fileId);
        return ResponseEntity.noContent().build();
    }
}
