package net.stoerr.minichatgpt.service;

import net.stoerr.minichatgpt.model.ConversationEntity;

/**
 * Thrown when a canvas save targets a stale base (another session saved in the meantime).
 * Carries the current server-side conversation so the controller can surface the latest canvas
 * to the client for conflict resolution.
 */
public class CanvasConflictException extends RuntimeException {

    private final ConversationEntity current;

    public CanvasConflictException(ConversationEntity current) {
        super("Canvas changed concurrently in another session");
        this.current = current;
    }

    public ConversationEntity getCurrent() {
        return current;
    }
}
