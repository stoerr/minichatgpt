import { setTokenChangeHandler, promptForToken } from "./api-client.js";
import { bindGlobalErrorLogging, registerActivityLogEvents, updateActivityLogUi } from "./activity-log.js";
import {
  appendLocalMessage,
  interruptConversation,
  loadConversations,
  registerChatEvents,
  renderMessages,
  restoreFromUrl,
  sendChatMessage,
  updateSearchAgentToggleUi,
} from "./chat.js";
import { selectors } from "./selectors.js";
import { state } from "./state.js";
import {
  loadDocumentsForProject,
  loadProjects,
  registerProjectEvents,
  setConversationClearedHandler,
  setProjectSelectionHandler,
  setWorkspaceRefreshHandler,
} from "./projects.js";
import { initializeVoiceUi, registerVoiceEvents, setVoiceChatHandlers } from "./voice-controls.js";
import { initializeSettingsUi, registerSettingsEvents } from "./settings.js";
import { initializeMemoriesUi, registerMemoriesEvents } from "./memories.js";
import { initializeSidebarLayout } from "./layout.js";
import { initializeCanvasUi, resetCanvasForNewConversation } from "./canvas.js";
import { initializeAgentsUi, resetAgents } from "./agents.js";

async function refreshWorkspace() {
  state.documentsByProject.clear();
  state.documentChunksByDocument.clear();
  await loadProjects();
  if (state.selectedProjectId) {
    await loadDocumentsForProject(state.selectedProjectId);
  }
  await loadConversations();
}

function bootstrap() {
  setTokenChangeHandler((token) => {
    if (token) {
      refreshWorkspace();
    }
  });

  setWorkspaceRefreshHandler(refreshWorkspace);
  setConversationClearedHandler(() => {
    renderMessages([]);
    resetCanvasForNewConversation();
    resetAgents();
  });
  setProjectSelectionHandler(() => {
    updateSearchAgentToggleUi();
    loadConversations();
  });
  setVoiceChatHandlers({
    onSendMessage: async (transcript) => {
      selectors.messageInput.value = "";
      appendLocalMessage("user", transcript);
      await sendChatMessage(transcript);
    },
    onInterruptConversation: interruptConversation,
  });

  initializeVoiceUi();
  initializeSettingsUi();
  initializeMemoriesUi();
  initializeSidebarLayout();
  initializeCanvasUi();
  initializeAgentsUi();
  bindGlobalErrorLogging();
  updateActivityLogUi();
  registerActivityLogEvents();
  registerProjectEvents();
  registerChatEvents();
  registerVoiceEvents();
  registerSettingsEvents();
  registerMemoriesEvents();
  updateSearchAgentToggleUi();

  if (state.token) {
    refreshWorkspace().then(() => restoreFromUrl());
  } else {
    promptForToken(true);
  }

  // Auto night mode: enable between local 21:00 and 08:00
  function isNightNow() {
    try {
      const now = new Date();
      const h = now.getHours();
      return h >= 21 || h < 8;
    } catch (e) {
      return false;
    }
  }

  function applyNightMode(enabled) {
    try {
      if (enabled) document.documentElement.classList.add("night-mode");
      else document.documentElement.classList.remove("night-mode");
    } catch (e) {
      /* noop */
    }
  }

  function scheduleNextToggle() {
    const now = new Date();
    const h = now.getHours();
    // Determine next boundary: either today at 21:00 or tomorrow/next day at 08:00
    let next = new Date(now.getTime());
    if (h >= 21) {
      // currently night, next toggle at next day's 08:00
      next.setDate(next.getDate() + 1);
      next.setHours(8, 0, 0, 0);
    } else if (h < 8) {
      // currently night, next toggle today at 08:00
      next.setHours(8, 0, 0, 0);
    } else {
      // currently day, next toggle today at 21:00
      next.setHours(21, 0, 0, 0);
    }
    const ms = Math.max(1000, next.getTime() - now.getTime());
    setTimeout(() => {
      applyNightMode(isNightNow());
      // reschedule
      scheduleNextToggle();
    }, ms + 50);
  }

  // apply initially
  applyNightMode(isNightNow());
  // schedule precise toggle
  scheduleNextToggle();

}

bootstrap();
