package net.stoerr.minichatgpt.service;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Splits document text into searchable chunks and summaries.
 */
@Service
public class DocumentChunkingService {

    private static final int MAX_CHARS_PER_CHUNK = 1600;
    private static final int OVERLAP_PARAGRAPHS = 1;
    private static final Pattern HEADING_PATTERN = Pattern.compile("^(#{1,6})\\s+(.*)$");
    private static final Pattern SENTENCE_BOUNDARY = Pattern.compile("(?<=[.!?])\\s+");

    public List<DocumentChunkData> chunkDocument(String text) {
        List<Section> sections = splitSections(text);
        List<DocumentChunkData> chunks = new ArrayList<>();
        for (Section section : sections) {
            chunks.addAll(yieldChunksForSection(section));
        }
        if (chunks.isEmpty()) {
            String fallback = text == null ? "" : text.strip();
            if (!fallback.isEmpty()) {
                chunks.add(new DocumentChunkData("Document", fallback, summarizeText(fallback)));
            }
        }
        return chunks;
    }

    private List<Section> splitSections(String text) {
        List<Section> sections = new ArrayList<>();
        List<String> headingStack = new ArrayList<>();
        List<String> buffer = new ArrayList<>();
        for (String line : text.split("\\R", -1)) {
            String stripped = line.strip();
            var matcher = HEADING_PATTERN.matcher(stripped);
            if (matcher.matches()) {
                flushSection(buffer, headingStack, sections);
                int level = matcher.group(1).length();
                String title = matcher.group(2).strip();
                while (headingStack.size() < level) {
                    headingStack.add(null);
                }
                while (headingStack.size() >= level) {
                    headingStack.remove(headingStack.size() - 1);
                }
                headingStack.add(title);
            } else {
                buffer.add(line);
            }
        }
        flushSection(buffer, headingStack, sections);
        if (sections.isEmpty()) {
            sections.add(new Section("Document", text.strip(), List.of()));
        }
        return sections;
    }

    private void flushSection(List<String> buffer, List<String> headingStack, List<Section> sections) {
        if (buffer.isEmpty()) {
            return;
        }
        String content = String.join("\n", buffer).strip();
        buffer.clear();
        if (content.isEmpty()) {
            return;
        }
        List<String> headings = headingStack.stream().filter(value -> value != null && !value.isBlank()).toList();
        String heading = headings.isEmpty() ? "Document" : String.join(" / ", headings);
        List<String> ancestors = headings.isEmpty() ? List.of() : headings.subList(0, Math.max(0, headings.size() - 1));
        sections.add(new Section(heading, content, ancestors));
    }

    private List<DocumentChunkData> yieldChunksForSection(Section section) {
        String[] paragraphs = section.content().split("\\n\\n+");
        List<String> cleaned = new ArrayList<>();
        for (String paragraph : paragraphs) {
            if (!paragraph.isBlank()) {
                cleaned.add(paragraph.strip());
            }
        }
        List<DocumentChunkData> chunks = new ArrayList<>();
        List<String> buffer = new ArrayList<>();
        int currentLen = 0;
        String headingPrefix = buildHeadingPrefix(section.ancestors(), section.heading());
        for (String paragraph : cleaned) {
            if (!buffer.isEmpty() && currentLen + paragraph.length() > MAX_CHARS_PER_CHUNK) {
                chunks.add(buildChunk(section.heading(), headingPrefix, buffer));
                List<String> overlap = buffer.subList(Math.max(0, buffer.size() - OVERLAP_PARAGRAPHS), buffer.size());
                buffer = new ArrayList<>(overlap);
                currentLen = buffer.stream().mapToInt(String::length).sum();
            }
            buffer.add(paragraph);
            currentLen += paragraph.length();
        }
        if (!buffer.isEmpty()) {
            chunks.add(buildChunk(section.heading(), headingPrefix, buffer));
        }
        return chunks;
    }

    private DocumentChunkData buildChunk(String heading, String headingPrefix, List<String> paragraphs) {
        String chunkText = String.join("\n\n", paragraphs).strip();
        String content = headingPrefix.isBlank() ? chunkText : headingPrefix + "\n\n" + chunkText;
        return new DocumentChunkData(heading, content.strip(), summarizeText(chunkText));
    }

    private String summarizeText(String text) {
        String stripped = text == null ? "" : text.strip();
        if (stripped.isEmpty()) {
            return "";
        }
        String[] sentences = SENTENCE_BOUNDARY.split(stripped);
        if (sentences.length == 0) {
            return stripped.substring(0, Math.min(200, stripped.length()));
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < Math.min(2, sentences.length); i++) {
            if (builder.length() > 0) {
                builder.append(' ');
            }
            builder.append(sentences[i].strip());
        }
        return builder.toString().strip();
    }

    private String buildHeadingPrefix(List<String> ancestors, String heading) {
        List<String> items = new ArrayList<>(ancestors);
        items.add(heading);
        StringBuilder builder = new StringBuilder();
        for (String title : items) {
            if (title != null && !title.isBlank()) {
                if (builder.length() > 0) {
                    builder.append('\n');
                }
                builder.append("# ").append(title);
            }
        }
        return builder.toString();
    }

    public record DocumentChunkData(String heading, String content, String summary) { }

    private record Section(String heading, String content, List<String> ancestors) { }
}
