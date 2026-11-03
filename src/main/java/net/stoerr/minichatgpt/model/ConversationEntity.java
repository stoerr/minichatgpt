package net.stoerr.minichatgpt.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * JPA entity for stored conversations.
 */
@Entity
@Table(name = "conversations")
public class ConversationEntity {

    @Id
    private String id;

    @Column(nullable = false)
    private String title;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "project_id", nullable = false)
    private ProjectEntity project;

    @Column(name = "search_agent_enabled", nullable = false)
    private boolean searchAgentEnabled;

    @Column(name = "favorite", nullable = false)
    private boolean favorite;

    @Convert(converter = MemoryScopeConverter.class)
    @Column(name = "memory_scope", nullable = false, length = 32)
    private MemoryScope memoryScope = MemoryScope.NONE;

    @Column(name = "automatic_memory_read", nullable = false)
    private boolean automaticMemoryRead;

    @Column(name = "memory_write_enabled", nullable = false)
    private boolean memoryWriteEnabled;

    @Column(name = "canvas_markdown", nullable = false, columnDefinition = "clob")
    private String canvasMarkdown = "";

    @Column(name = "canvas_updated_at")
    private Instant canvasUpdatedAt;

    @Column(name = "canvas_updated_by")
    private String canvasUpdatedBy;

    @Column(name = "linked_document_id")
    private String linkedDocumentId;

    @Column(name = "provider", length = 20)
    private String provider;

    @Column(name = "root_message_id")
    private Long rootMessageId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public ProjectEntity getProject() { return project; }
    public void setProject(ProjectEntity project) { this.project = project; }
    public boolean isSearchAgentEnabled() { return searchAgentEnabled; }
    public void setSearchAgentEnabled(boolean searchAgentEnabled) { this.searchAgentEnabled = searchAgentEnabled; }
    public boolean isFavorite() { return favorite; }
    public void setFavorite(boolean favorite) { this.favorite = favorite; }
    public MemoryScope getMemoryScope() { return memoryScope; }
    public void setMemoryScope(MemoryScope memoryScope) { this.memoryScope = memoryScope == null ? MemoryScope.NONE : memoryScope; }
    public boolean isAutomaticMemoryRead() { return automaticMemoryRead; }
    public void setAutomaticMemoryRead(boolean automaticMemoryRead) { this.automaticMemoryRead = automaticMemoryRead; }
    public boolean isMemoryWriteEnabled() { return memoryWriteEnabled; }
    public void setMemoryWriteEnabled(boolean memoryWriteEnabled) { this.memoryWriteEnabled = memoryWriteEnabled; }
    public String getCanvasMarkdown() { return canvasMarkdown; }
    public void setCanvasMarkdown(String canvasMarkdown) { this.canvasMarkdown = canvasMarkdown; }
    public Instant getCanvasUpdatedAt() { return canvasUpdatedAt; }
    public void setCanvasUpdatedAt(Instant canvasUpdatedAt) { this.canvasUpdatedAt = canvasUpdatedAt; }
    public String getCanvasUpdatedBy() { return canvasUpdatedBy; }
    public void setCanvasUpdatedBy(String canvasUpdatedBy) { this.canvasUpdatedBy = canvasUpdatedBy; }
    public String getLinkedDocumentId() { return linkedDocumentId; }
    public void setLinkedDocumentId(String linkedDocumentId) { this.linkedDocumentId = linkedDocumentId; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) {
        this.provider = (provider == null || provider.isBlank()) ? null : provider.trim();
    }
    public Long getRootMessageId() { return rootMessageId; }
    public void setRootMessageId(Long rootMessageId) { this.rootMessageId = rootMessageId; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(Instant updatedAt) { this.updatedAt = updatedAt; }
}
