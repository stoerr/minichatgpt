package net.stoerr.minichatgpt.model;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import net.stoerr.minichatgpt.service.MessageMetadata;
import net.stoerr.minichatgpt.service.ToolCallSpec;

/**
 * JPA entity for conversation messages.
 */
@Entity
@Table(name = "messages")
public class MessageEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "conversation_id", nullable = false)
    private ConversationEntity conversation;

    @Column(name = "parent_id")
    private Long parentId;

    @Column(name = "active_child_id")
    private Long activeChildId;

    @Column(nullable = false)
    private String role;

    @Column(nullable = false, columnDefinition = "clob")
    private String content;

    @Convert(converter = MessageMetadataConverter.class)
    @Column(name = "metadata", nullable = false, columnDefinition = "clob")
    private MessageMetadata metadata = MessageMetadata.empty();

    /** Raw Responses API output items of the final generation round (JSON array), replayed to keep reasoning state. */
    @Column(name = "reasoning_items", columnDefinition = "clob")
    private String reasoningItems;

    @Convert(converter = ToolCallSpecListConverter.class)
    @Column(name = "tool_calls", columnDefinition = "clob")
    private List<ToolCallSpec> toolCalls = List.of();

    @Column(name = "tool_call_id")
    private String toolCallId;

    @Column(name = "tool_name")
    private String toolName;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public ConversationEntity getConversation() { return conversation; }
    public void setConversation(ConversationEntity conversation) { this.conversation = conversation; }
    public Long getParentId() { return parentId; }
    public void setParentId(Long parentId) { this.parentId = parentId; }
    public Long getActiveChildId() { return activeChildId; }
    public void setActiveChildId(Long activeChildId) { this.activeChildId = activeChildId; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public MessageMetadata getMetadata() { return metadata; }
    public void setMetadata(MessageMetadata metadata) { this.metadata = metadata == null ? MessageMetadata.empty() : metadata; }
    public String getReasoningItems() { return reasoningItems; }
    public void setReasoningItems(String reasoningItems) { this.reasoningItems = reasoningItems; }
    public List<ToolCallSpec> getToolCalls() { return toolCalls; }
    public void setToolCalls(List<ToolCallSpec> toolCalls) { this.toolCalls = toolCalls == null ? List.of() : toolCalls; }
    public String getToolCallId() { return toolCallId; }
    public void setToolCallId(String toolCallId) { this.toolCallId = toolCallId; }
    public String getToolName() { return toolName; }
    public void setToolName(String toolName) { this.toolName = toolName; }
    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
