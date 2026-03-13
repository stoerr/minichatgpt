package net.stoerr.minichatgpt.service;

import java.util.List;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MessageEntity;

/**
 * View of a conversation together with its active message path.
 */
public record ConversationView(ConversationEntity conversation, List<MessageEntity> activeMessages) { }
