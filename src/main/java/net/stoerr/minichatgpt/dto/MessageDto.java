package net.stoerr.minichatgpt.dto;

import java.util.List;
import java.util.Map;

public record MessageDto(
        long id,
        String role,
        String content,
        String createdAt,
        Map<String, Object> metadata,
        List<Map<String, Object>> toolCalls,
        String toolCallId,
        String name,
        Integer branchIndex,
        Integer branchCount,
        Long branchPrevId,
        Long branchNextId
) { }
