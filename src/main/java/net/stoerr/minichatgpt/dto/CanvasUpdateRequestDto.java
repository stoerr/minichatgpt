package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.Size;

/**
 * DTO for canvas update requests.
 *
 * @param canvasMarkdown     the new canvas content
 * @param baseCanvasUpdatedAt ISO-8601 timestamp of the canvas state the client's edit is based on
 *                            (as returned by the conversation detail or previous save). When present
 *                            and the server's canvas is newer, the save is rejected with 409 so a
 *                            concurrent edit in another session is not silently overwritten.
 */
public record CanvasUpdateRequestDto(
        @Size(max = 200000) String canvasMarkdown,
        String baseCanvasUpdatedAt
) { }
