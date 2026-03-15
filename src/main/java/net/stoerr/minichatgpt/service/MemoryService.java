package net.stoerr.minichatgpt.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.stoerr.minichatgpt.ai.EmbeddingService;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MemoryEntity;
import net.stoerr.minichatgpt.model.MemoryScope;
import net.stoerr.minichatgpt.model.ProjectEntity;
import net.stoerr.minichatgpt.repository.MemoryRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Stores and retrieves persistent memories by semantic similarity.
 */
@Service
public class MemoryService {

    private static final int DEFAULT_TOP_K = 5;

    private final MemoryRepository memoryRepository;
    private final EmbeddingService embeddingService;

    public MemoryService(MemoryRepository memoryRepository, EmbeddingService embeddingService) {
        this.memoryRepository = memoryRepository;
        this.embeddingService = embeddingService;
    }

    public boolean memoryEnabled(ConversationEntity conversation) {
        return conversation != null && conversation.getMemoryScope() != null && conversation.getMemoryScope() != MemoryScope.NONE;
    }

    @Transactional(readOnly = true)
    public MemorySearchResponse search(ConversationEntity conversation, String query, Integer topK) {
        return new MemorySearchResponse(searchResults(conversation, query, topK == null ? DEFAULT_TOP_K : topK));
    }

    @Transactional(readOnly = true)
    public List<MemorySearchResult> automaticRead(ConversationEntity conversation, String query) {
        if (!memoryEnabled(conversation) || !conversation.isAutomaticMemoryRead()) {
            return List.of();
        }
        return searchResults(conversation, query, DEFAULT_TOP_K);
    }

    @Transactional
    public MemoryEntity save(ConversationEntity conversation, String content, String summary) {
        if (!memoryEnabled(conversation)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Memory is disabled for this conversation");
        }
        if (!conversation.isMemoryWriteEnabled()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Memory write is disabled for this conversation");
        }
        String normalizedContent = content == null ? "" : content.strip();
        if (normalizedContent.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Memory content must not be empty");
        }
        String normalizedSummary = summary == null ? "" : summary.strip();
        List<Double> embedding = embeddingService.embed(normalizedSummary.isBlank() ? normalizedContent : normalizedSummary + "\n\n" + normalizedContent);
        Instant now = Support.now();
        MemoryEntity memory = new MemoryEntity();
        memory.setId(Support.uuid());
        memory.setScope(conversation.getMemoryScope());
        memory.setProject(resolveProject(conversation));
        memory.setContent(normalizedContent);
        memory.setSummary(normalizedSummary);
        memory.setEmbedding(embedding);
        memory.setEmbeddingNorm(Support.norm(embedding));
        memory.setCreatedAt(now);
        memory.setUpdatedAt(now);
        return memoryRepository.save(memory);
    }

    public String formatTemporarySystemMessage(List<MemorySearchResult> memories) {
        if (memories == null || memories.isEmpty()) {
            return null;
        }
        String separator = "----------------------------------------";
        StringBuilder builder = new StringBuilder();
        builder.append("Possibly relevant system memories\n");
        builder.append(separator).append('\n');
        for (MemorySearchResult memory : memories) {
            builder.append("- [").append(memory.scope()).append("] ");
            String summary = memory.summary() == null ? "" : memory.summary().strip();
            String content = memory.content() == null ? "" : memory.content().strip();
            if (!summary.isBlank()) {
                builder.append(summary);
                if (!content.isBlank()) {
                    builder.append(": ");
                }
            }
            if (!content.isBlank()) {
                builder.append(truncate(content, 400));
            }
            builder.append('\n');
        }
        builder.append(separator);
        return builder.toString();
    }

    private List<MemorySearchResult> searchResults(ConversationEntity conversation, String query, int topK) {
        if (!memoryEnabled(conversation)) {
            return List.of();
        }
        int clampedTopK = Math.max(1, Math.min(10, topK));
        List<Double> queryEmbedding = embeddingService.embed(query == null ? "" : query.trim());
        double queryNorm = Support.norm(queryEmbedding);
        List<MemorySearchResult> results = new ArrayList<>();
        for (MemoryEntity memory : candidates(conversation)) {
            double score = cosineSimilarity(queryEmbedding, queryNorm, memory.getEmbedding(), memory.getEmbeddingNorm());
            results.add(new MemorySearchResult(
                    memory.getId(),
                    memory.getScope().apiValue(),
                    memory.getProject() == null ? null : memory.getProject().getId(),
                    round(score),
                    memory.getSummary(),
                    memory.getContent(),
                    memory.getUpdatedAt().toString()
            ));
        }
        results.sort(Comparator.comparingDouble(item -> -item.score()));
        return results.stream().limit(clampedTopK).toList();
    }

    private List<MemoryEntity> candidates(ConversationEntity conversation) {
        return switch (conversation.getMemoryScope()) {
            case PROJECT -> memoryRepository.findByProject_IdAndScopeOrderByUpdatedAtDesc(
                    conversation.getProject().getId(),
                    MemoryScope.PROJECT
            );
            case GLOBAL -> memoryRepository.findByScopeOrderByUpdatedAtDesc(MemoryScope.GLOBAL);
            case NONE -> List.of();
        };
    }

    private ProjectEntity resolveProject(ConversationEntity conversation) {
        return conversation.getMemoryScope() == MemoryScope.PROJECT ? conversation.getProject() : null;
    }

    private double cosineSimilarity(List<Double> query, double queryNorm, List<Double> candidate, double candidateNorm) {
        double numerator = 0.0;
        for (int i = 0; i < Math.min(query.size(), candidate.size()); i++) {
            numerator += query.get(i) * candidate.get(i);
        }
        return numerator / (queryNorm * (candidateNorm == 0.0 ? 1e-8 : candidateNorm));
    }

    private double round(double value) {
        return Math.round(value * 1_000_000d) / 1_000_000d;
    }

    private String truncate(String value, int maxLength) {
        if (value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength - 3) + "...";
    }
}
