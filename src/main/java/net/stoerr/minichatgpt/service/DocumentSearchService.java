package net.stoerr.minichatgpt.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.stoerr.minichatgpt.ai.EmbeddingService;
import net.stoerr.minichatgpt.model.DocumentChunkEntity;
import net.stoerr.minichatgpt.model.DocumentEntity;
import net.stoerr.minichatgpt.repository.DocumentChunkRepository;
import net.stoerr.minichatgpt.repository.DocumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DocumentSearchService {

    private final DocumentChunkRepository chunkRepository;
    private final DocumentRepository documentRepository;
    private final EmbeddingService embeddingService;

    public DocumentSearchService(
            DocumentChunkRepository chunkRepository,
            DocumentRepository documentRepository,
            EmbeddingService embeddingService
    ) {
        this.chunkRepository = chunkRepository;
        this.documentRepository = documentRepository;
        this.embeddingService = embeddingService;
    }

    @Transactional(readOnly = true)
    public boolean projectHasDocuments(String projectId) {
        return chunkRepository.existsByProject_Id(projectId) || documentRepository.existsByProject_Id(projectId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> searchProject(String projectId, String query, int topK) {
        List<Double> queryEmbedding = embeddingService.embed(query);
        List<Map<String, Object>> chunkResults = searchChunks(projectId, queryEmbedding, topK);
        if (!chunkResults.isEmpty()) {
            return Map.of("results", chunkResults);
        }
        return Map.of("results", searchDocuments(projectId, queryEmbedding, topK));
    }

    private List<Map<String, Object>> searchChunks(String projectId, List<Double> queryEmbedding, int topK) {
        double queryNorm = Support.norm(queryEmbedding);
        List<Map<String, Object>> results = new ArrayList<>();
        for (DocumentChunkEntity chunk : chunkRepository.findByProject_Id(projectId)) {
            double score = cosineSimilarity(queryEmbedding, queryNorm, chunk.getEmbedding(), chunk.getEmbeddingNorm());
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("document_id", chunk.getDocument().getId());
            payload.put("document_name", chunk.getDocument().getName());
            payload.put("heading", chunk.getHeading());
            payload.put("score", round(score));
            payload.put("summary", chunk.getSummary());
            payload.put("snippet", chunk.getContent());
            payload.put("updated_at", chunk.getUpdatedAt().toString());
            results.add(payload);
        }
        results.sort(Comparator.comparingDouble(item -> -((Number) item.get("score")).doubleValue()));
        return results.stream().limit(topK).toList();
    }

    private List<Map<String, Object>> searchDocuments(String projectId, List<Double> queryEmbedding, int topK) {
        double queryNorm = Support.norm(queryEmbedding);
        List<Map<String, Object>> results = new ArrayList<>();
        for (DocumentEntity document : documentRepository.findByProject_IdOrderByUpdatedAtDesc(projectId)) {
            double score = cosineSimilarity(queryEmbedding, queryNorm, document.getEmbedding(), document.getEmbeddingNorm());
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("document_id", document.getId());
            payload.put("document_name", document.getName());
            payload.put("heading", "Document");
            payload.put("score", round(score));
            payload.put("summary", document.getSummary());
            payload.put("snippet", document.getContent());
            payload.put("updated_at", document.getUpdatedAt().toString());
            results.add(payload);
        }
        results.sort(Comparator.comparingDouble(item -> -((Number) item.get("score")).doubleValue()));
        return results.stream().limit(topK).toList();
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
}
