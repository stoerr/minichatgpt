package net.stoerr.minichatgpt.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DocumentChunkingServiceTest {

    private final DocumentChunkingService service = new DocumentChunkingService();

    @Test
    void chunkDocumentSplitsMarkdownSectionsAndCarriesHeadingContext() {
        String text = """
                # Overview
                Intro paragraph.

                ## Details
                More detail here. Another sentence.
                """;

        List<DocumentChunkingService.DocumentChunkData> chunks = service.chunkDocument(text);

        assertEquals(2, chunks.size());
        assertEquals("Overview", chunks.get(0).heading());
        assertTrue(chunks.get(0).content().startsWith("# Overview"));
        assertEquals("Overview / Details", chunks.get(1).heading());
        assertTrue(chunks.get(1).content().contains("# Overview"));
        assertTrue(chunks.get(1).content().contains("# Overview / Details"));
    }

    @Test
    void chunkDocumentFallsBackToSingleDocumentChunkForPlainText() {
        List<DocumentChunkingService.DocumentChunkData> chunks = service.chunkDocument("Just a plain text paragraph.");

        assertEquals(1, chunks.size());
        assertEquals("Document", chunks.get(0).heading());
        assertTrue(chunks.get(0).content().contains("Just a plain text paragraph."));
        assertTrue(chunks.get(0).content().startsWith("# Document"));
        assertEquals("Just a plain text paragraph.", chunks.get(0).summary());
    }

    @Test
    void chunkDocumentSplitsOversizedSectionsIntoMultipleChunks() {
        String paragraph = "A".repeat(900);
        String text = "# Heading\n" + paragraph + "\n\n" + paragraph + "\n\n" + paragraph;

        List<DocumentChunkingService.DocumentChunkData> chunks = service.chunkDocument(text);

        assertTrue(chunks.size() >= 2);
        assertEquals("Heading", chunks.get(0).heading());
        assertTrue(chunks.stream().allMatch(chunk -> chunk.content().startsWith("# Heading")));
    }

    @Test
    void chunkDocumentSummaryUsesFirstTwoSentences() {
        String text = """
                # Notes
                First sentence. Second sentence? Third sentence!
                """;

        List<DocumentChunkingService.DocumentChunkData> chunks = service.chunkDocument(text);

        assertEquals("First sentence. Second sentence?", chunks.get(0).summary());
    }
}
