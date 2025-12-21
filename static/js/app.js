import { setToken, setTokenChangeHandler, promptForToken } from "./api-client.js";
import { bindGlobalErrorLogging, registerActivityLogEvents, updateActivityLogUi } from "./activity-log.js";
import {
  appendLocalMessage,
  interruptConversation,
  loadConversations,
  registerChatEvents,
  renderMessages,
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
import { initializeSidebarLayout } from "./layout.js";
import { initializeCanvasUi, resetCanvasForNewConversation } from "./canvas.js";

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
  initializeSidebarLayout();
  initializeCanvasUi();
  bindGlobalErrorLogging();
  updateActivityLogUi();
  registerActivityLogEvents();
  registerProjectEvents();
  registerChatEvents();
  registerVoiceEvents();
  registerSettingsEvents();
  updateSearchAgentToggleUi();

  selectors.changeTokenBtn.addEventListener("click", () => {
    setToken("");
    promptForToken(true);
  });

  if (state.token) {
    refreshWorkspace();
  } else {
    promptForToken(true);
  }
}

bootstrap();
