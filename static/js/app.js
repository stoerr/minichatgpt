import { setTokenChangeHandler, promptForToken } from "./api-client.js";
import { bindGlobalErrorLogging, registerActivityLogEvents, updateActivityLogUi } from "./activity-log.js";
import {
  appendLocalMessage,
  interruptConversation,
  loadConversations,
  navigateFromUrlState,
  registerChatEvents,
  renderMessages,
  restoreFromUrl,
  sendChatMessage,
  updateSearchAgentToggleUi,
} from "./chat.js";
import { installHistoryListener } from "./router.js";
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
import { registerSearchEvents } from "./search.js";
import { initializeSidebarLayout } from "./layout.js";
import { initializeCanvasUi, resetCanvasForNewConversation } from "./canvas.js";
import { initializeAdvisorsUi, reloadAdvisorsForActiveProject, resetAdvisors } from "./advisors.js";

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
  // Scroll viewport so the chat-layout (sidebar + chat area) is visible just below the navbar.
  function scrollToChatLayout() {
    const layout = document.getElementById("chatLayout");
    if (!layout) return;
    const rect = layout.getBoundingClientRect();
    if (rect.top < 56) {
      // Navbar is ~56px tall; scroll down only if the layout is hidden behind it.
      window.scrollBy({ top: 56 - rect.top, behavior: "auto" });
    }
  }

  function loadAndScroll() {
    if (state.token) {
      refreshWorkspace()
        .then(() => restoreFromUrl())
        .then(() => scrollToChatLayout());
    } else {
      promptForToken(true);
    }
  }

  setTokenChangeHandler((token) => {
    if (token) {
      refreshWorkspace().then(() => scrollToChatLayout());
    }
  });

  setWorkspaceRefreshHandler(refreshWorkspace);
  setConversationClearedHandler(() => {
    renderMessages([]);
    resetCanvasForNewConversation();
    resetAdvisors();
  });
  setProjectSelectionHandler(() => {
    updateSearchAgentToggleUi();
    loadConversations();
    reloadAdvisorsForActiveProject();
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
  initializeAdvisorsUi();
  bindGlobalErrorLogging();
  updateActivityLogUi();
  registerActivityLogEvents();
  registerProjectEvents();
  registerChatEvents();
  registerVoiceEvents();
  registerSettingsEvents();
  registerMemoriesEvents();
  registerSearchEvents();
  updateSearchAgentToggleUi();

  // Browser back/forward steps through selected projects/chats (history entries
  // added on selection); reapply the URL state without adding a new entry.
  installHistoryListener((urlState) => navigateFromUrlState(urlState));

  loadAndScroll();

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

  // Re-apply the theme whenever the tab becomes visible again. Browsers throttle or suspend
  // background-tab timers, so the scheduled toggle may not have fired while the tab was hidden;
  // recomputing on (re)activation avoids a stale day/night theme until the next reload.
  function refreshNightModeOnActivation() {
    if (document.visibilityState === "visible") {
      applyNightMode(isNightNow());
    }
  }
  document.addEventListener("visibilitychange", refreshNightModeOnActivation);
  window.addEventListener("focus", refreshNightModeOnActivation);

  // apply initially
  applyNightMode(isNightNow());
  // schedule precise toggle
  scheduleNextToggle();

}

bootstrap();
