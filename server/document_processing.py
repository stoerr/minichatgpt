from __future__ import annotations

import re
from typing import List, Dict


MAX_CHARS_PER_CHUNK = 1600
OVERLAP_PARAGRAPHS = 1
HEADING_PATTERN = re.compile(r"^(#{1,6})\s+(.*)$")
SENTENCE_BOUNDARY = re.compile(r"(?<=[.!?])\s+")


def _summarize_text(text: str, sentence_limit: int = 2) -> str:
    stripped = text.strip()
    if not stripped:
        return ""
    sentences = [segment.strip() for segment in SENTENCE_BOUNDARY.split(stripped) if segment.strip()]
    summary = " ".join(sentences[:sentence_limit]).strip()
    if summary:
        return summary
    return stripped[:200]


def _format_heading_path(path: List[str]) -> str:
    return " / ".join(filter(None, path)) or "Document"


def _flush_section(
    buffer: List[str],
    heading_stack: List[str | None],
    sections: List[Dict[str, str]],
) -> None:
    if not buffer:
        return
    content = "\n".join(buffer).strip()
    if not content:
        buffer.clear()
        return
    headings = [title for title in heading_stack if title]
    sections.append({"heading": _format_heading_path(headings), "content": content, "ancestors": headings[:-1]})
    buffer.clear()


def _split_sections(text: str) -> List[Dict[str, str]]:
    sections: List[Dict[str, str]] = []
    heading_stack: List[str | None] = []
    buffer: List[str] = []
    for line in text.splitlines():
        stripped = line.strip()
        match = HEADING_PATTERN.match(stripped)
        if match:
            _flush_section(buffer, heading_stack, sections)
            level = len(match.group(1))
            title = match.group(2).strip()
            while len(heading_stack) < level:
                heading_stack.append(None)
            heading_stack = heading_stack[: level - 1]
            heading_stack.append(title)
            continue
        buffer.append(line)
    _flush_section(buffer, heading_stack, sections)
    if not sections:
        sections.append({"heading": "Document", "content": text.strip(), "ancestors": []})
    return sections


def _build_heading_prefix(path: List[str]) -> str:
    if not path:
        return ""
    return "\n".join(f"# {title}" for title in path if title)


def _yield_chunks_for_section(section: Dict[str, str]) -> List[Dict[str, str]]:
    paragraphs = [para.strip() for para in re.split(r"\n{2,}", section["content"]) if para.strip()]
    if not paragraphs:
        return []
    chunks: List[Dict[str, str]] = []
    buffer: List[str] = []
    current_len = 0
    heading_prefix = _build_heading_prefix(section.get("ancestors", []) + [section["heading"]])

    for paragraph in paragraphs:
        paragraph_length = len(paragraph)
        if buffer and current_len + paragraph_length > MAX_CHARS_PER_CHUNK:
            chunk_text = "\n\n".join(buffer).strip()
            summary = _summarize_text(chunk_text)
            content_with_heading = f"{heading_prefix}\n\n{chunk_text}" if heading_prefix else chunk_text
            chunks.append({
                "heading": section["heading"],
                "content": content_with_heading.strip(),
                "summary": summary,
            })
            overlap = buffer[-OVERLAP_PARAGRAPHS:] if OVERLAP_PARAGRAPHS else []
            buffer = overlap.copy()
            current_len = sum(len(item) for item in buffer)
        buffer.append(paragraph)
        current_len += paragraph_length
    final_chunk = "\n\n".join(buffer).strip()
    if final_chunk:
        summary = _summarize_text(final_chunk)
        content_with_heading = f"{heading_prefix}\n\n{final_chunk}" if heading_prefix else final_chunk
        chunks.append({
            "heading": section["heading"],
            "content": content_with_heading.strip(),
            "summary": summary,
        })
    return chunks


def chunk_document(text: str) -> List[Dict[str, str]]:
    sections = _split_sections(text)
    chunks: List[Dict[str, str]] = []
    for section in sections:
        chunks.extend(_yield_chunks_for_section(section))
    if not chunks:
        fallback_text = text.strip()
        if fallback_text:
            chunks.append(
                {
                    "heading": "Document",
                    "content": fallback_text,
                    "summary": _summarize_text(fallback_text),
                }
            )
    return chunks
