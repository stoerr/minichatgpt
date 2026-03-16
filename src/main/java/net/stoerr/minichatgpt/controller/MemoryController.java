package net.stoerr.minichatgpt.controller;

import jakarta.validation.Valid;
import java.util.List;
import net.stoerr.minichatgpt.dto.MemoryAdminDto;
import net.stoerr.minichatgpt.dto.MemoryCreateRequestDto;
import net.stoerr.minichatgpt.dto.MemoryUpdateRequestDto;
import net.stoerr.minichatgpt.model.MemoryEntity;
import net.stoerr.minichatgpt.model.MemoryScope;
import net.stoerr.minichatgpt.service.MemoryService;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes memory management endpoints.
 */
@RestController
@Validated
public class MemoryController {

    private final MemoryService memoryService;

    public MemoryController(MemoryService memoryService) {
        this.memoryService = memoryService;
    }

    @GetMapping("/api/memories")
    public List<MemoryAdminDto> listMemories(
            @RequestParam String scope,
            @RequestParam(required = false) String projectId
    ) {
        return memoryService.list(MemoryScope.fromApiValue(scope), projectId).stream().map(this::toDto).toList();
    }

    @PostMapping("/api/memories")
    @org.springframework.web.bind.annotation.ResponseStatus(HttpStatus.CREATED)
    public MemoryAdminDto createMemory(@Valid @RequestBody MemoryCreateRequestDto payload) {
        return toDto(memoryService.create(payload.scope(), payload.projectId(), payload.summary(), payload.content()));
    }

    @PutMapping("/api/memories/{memoryId}")
    public MemoryAdminDto updateMemory(@PathVariable String memoryId, @Valid @RequestBody MemoryUpdateRequestDto payload) {
        return toDto(memoryService.update(memoryId, payload.summary(), payload.content()));
    }

    @DeleteMapping("/api/memories/{memoryId}")
    public ResponseEntity<Void> deleteMemory(@PathVariable String memoryId) {
        memoryService.delete(memoryId);
        return ResponseEntity.noContent().build();
    }

    private MemoryAdminDto toDto(MemoryEntity memory) {
        return new MemoryAdminDto(
                memory.getId(),
                memory.getScope().apiValue(),
                memory.getProject() == null ? null : memory.getProject().getId(),
                memory.getProject() == null ? null : memory.getProject().getName(),
                memory.getSummary(),
                memory.getContent(),
                memory.getUpdatedAt().toString()
        );
    }
}
