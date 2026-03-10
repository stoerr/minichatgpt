package net.stoerr.minichatgpt.dto;

import jakarta.validation.constraints.Min;

public record MessageBranchSelectDto(@Min(1) long messageId) { }
