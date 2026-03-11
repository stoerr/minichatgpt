package net.stoerr.minichatgpt.service;

import static org.assertj.core.api.Assertions.assertThat;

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

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0))
                .returns("Overview", DocumentChunkingService.DocumentChunkData::heading)
                .extracting(DocumentChunkingService.DocumentChunkData::content)
                .asString()
                .startsWith("# Overview");
        assertThat(chunks.get(1))
                .returns("Overview / Details", DocumentChunkingService.DocumentChunkData::heading)
                .extracting(DocumentChunkingService.DocumentChunkData::content)
                .asString()
                .contains("# Overview")
                .contains("# Overview / Details");
    }

    @Test
    void chunkDocumentFallsBackToSingleDocumentChunkForPlainText() {
        List<DocumentChunkingService.DocumentChunkData> chunks = service.chunkDocument("Just a plain text paragraph.");

        assertThat(chunks).singleElement().satisfies(chunk -> {
            assertThat(chunk.heading()).isEqualTo("Document");
            assertThat(chunk.content()).contains("Just a plain text paragraph.").startsWith("# Document");
            assertThat(chunk.summary()).isEqualTo("Just a plain text paragraph.");
        });
    }

    @Test
    void chunkDocumentSplitsOversizedSectionsIntoMultipleChunks() {
        String paragraph = "A".repeat(900);
        String text = "# Heading\n" + paragraph + "\n\n" + paragraph + "\n\n" + paragraph;

        List<DocumentChunkingService.DocumentChunkData> chunks = service.chunkDocument(text);

        assertThat(chunks).hasSizeGreaterThanOrEqualTo(2);
        assertThat(chunks.get(0).heading()).isEqualTo("Heading");
        assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.content()).startsWith("# Heading"));
    }

    @Test
    void chunkDocumentSummaryUsesFirstTwoSentences() {
        String text = """
                # Notes
                First sentence. Second sentence? Third sentence!
                """;

        List<DocumentChunkingService.DocumentChunkData> chunks = service.chunkDocument(text);

        assertThat(chunks.get(0).summary()).isEqualTo("First sentence. Second sentence?");
    }
}
