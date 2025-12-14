import { state } from "./state.js";
import { selectors } from "./selectors.js";

const LOG_LIMIT = 250;

function formatLogEntry(entry) {
  const timestamp = entry.timestamp.toLocaleTimeString();
  return `[${timestamp}] [${entry.level}] ${entry.message}`;
}

export function updateActivityLogUi() {
  if (selectors.activityLog) {
    selectors.activityLog.value = state.activityLogEntries.map(formatLogEntry).join("\n");
    selectors.activityLog.scrollTop = selectors.activityLog.scrollHeight;
  }
  if (selectors.activityLogCount) {
    selectors.activityLogCount.textContent = state.activityLogEntries.length.toString();
  }
}

function describeError(error) {
  if (!error) {
    return "";
  }
  if (typeof error === "string") {
    return error;
  }
  if (error?.message) {
    return error.message;
  }
  if (error?.statusText) {
    return error.statusText;
  }
  try {
    return JSON.stringify(error);
  } catch (_) {
    return String(error);
  }
}

export function logEvent(message, level = "info") {
  const entry = {
    message,
    level: level.toUpperCase(),
    timestamp: new Date(),
  };
  state.activityLogEntries.push(entry);
  if (state.activityLogEntries.length > LOG_LIMIT) {
    state.activityLogEntries.shift();
  }
  updateActivityLogUi();
  if (entry.level === "ERROR" && selectors.activityLogPanel && !selectors.activityLogPanel.open) {
    selectors.activityLogPanel.open = true;
  }
}

export function logError(message, error) {
  const detail = describeError(error);
  logEvent(detail ? `${message}: ${detail}` : message, "error");
}

export function alertAndLogError(error, context = "Unexpected error") {
  logError(context, error);
  alert(error?.message || context);
}

export function clearActivityLog() {
  state.activityLogEntries = [];
  updateActivityLogUi();
}

export async function copyActivityLog() {
  const content = selectors.activityLog?.value || state.activityLogEntries.map(formatLogEntry).join("\n");
  if (!content) {
    logEvent("Activity log is empty; nothing to copy", "warn");
    return;
  }
  try {
    await navigator.clipboard.writeText(content);
    logEvent("Activity log copied to clipboard", "success");
  } catch (error) {
    logError("Failed to copy activity log", error);
  }
}

export function registerActivityLogEvents() {
  selectors.clearActivityLogBtn?.addEventListener("click", clearActivityLog);
  selectors.copyActivityLogBtn?.addEventListener("click", copyActivityLog);
}

export function bindGlobalErrorLogging() {
  if (typeof window === "undefined") {
    return;
  }
  window.addEventListener("error", (event) => {
    logError("Runtime error", event.error || event.message || event);
  });
  window.addEventListener("unhandledrejection", (event) => {
    logError("Unhandled promise rejection", event.reason || event);
  });
}

