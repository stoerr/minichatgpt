package net.stoerr.minichatgpt.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.stoerr.minichatgpt.ai.EmbeddingService;
import net.stoerr.minichatgpt.model.DocumentChunkEntity;
import net.stoerr.minichatgpt.model.DocumentEntity;
import net.stoerr.minichatgpt.repository.DocumentChunkRepository;
import net.stoerr.minichatgpt.repository.DocumentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Performs semantic search across stored documents and chunks.
 */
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
    public DocumentSearchResponse searchProject(String projectId, String query, int topK) {
        List<Double> queryEmbedding = embeddingService.embed(query);
        List<DocumentSearchResult> chunkResults = searchChunks(projectId, queryEmbedding, topK);
        if (!chunkResults.isEmpty()) {
            return new DocumentSearchResponse(chunkResults);
        }
        return new DocumentSearchResponse(searchDocuments(projectId, queryEmbedding, topK));
    }

    private List<DocumentSearchResult> searchChunks(String projectId, List<Double> queryEmbedding, int topK) {
        double queryNorm = Support.norm(queryEmbedding);
        List<DocumentSearchResult> results = new ArrayList<>();
        for (DocumentChunkEntity chunk : chunkRepository.findByProject_Id(projectId)) {
            double score = cosineSimilarity(queryEmbedding, queryNorm, chunk.getEmbedding(), chunk.getEmbeddingNorm());
            results.add(new DocumentSearchResult(
                    chunk.getDocument().getId(),
                    chunk.getDocument().getName(),
                    chunk.getHeading(),
                    round(score),
                    chunk.getSummary(),
                    chunk.getContent(),
                    chunk.getUpdatedAt().toString()
            ));
        }
        results.sort(Comparator.comparingDouble(item -> -item.score()));
        return results.stream().limit(topK).toList();
    }

    private List<DocumentSearchResult> searchDocuments(String projectId, List<Double> queryEmbedding, int topK) {
        double queryNorm = Support.norm(queryEmbedding);
        List<DocumentSearchResult> results = new ArrayList<>();
        for (DocumentEntity document : documentRepository.findByProject_IdOrderByUpdatedAtDesc(projectId)) {
            double score = cosineSimilarity(queryEmbedding, queryNorm, document.getEmbedding(), document.getEmbeddingNorm());
            results.add(new DocumentSearchResult(
                    document.getId(),
                    document.getName(),
                    "Document",
                    round(score),
                    document.getSummary(),
                    document.getContent(),
                    document.getUpdatedAt().toString()
            ));
        }
        results.sort(Comparator.comparingDouble(item -> -item.score()));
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
