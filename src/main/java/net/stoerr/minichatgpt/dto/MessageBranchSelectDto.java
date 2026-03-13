package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.Min;

/**
 * DTO for selecting a conversation branch message.
 */
public record MessageBranchSelectDto(@Min(1) long messageId) { }
