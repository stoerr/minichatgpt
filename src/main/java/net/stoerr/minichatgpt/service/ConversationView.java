package net.stoerr.minichatgpt.service;

import java.util.List;
import net.stoerr.minichatgpt.model.ConversationEntity;
import net.stoerr.minichatgpt.model.MessageEntity;

public record ConversationView(ConversationEntity conversation, List<MessageEntity> activeMessages) { }
