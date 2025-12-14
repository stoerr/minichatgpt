export function escapeHtml(value) {
  return value
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#039;");
}

export function getLogSnippet(text, limit = 80) {
  if (!text) {
    return "";
  }
  const condensed = text.replace(/\s+/g, " ").trim();
  if (!condensed) {
    return "";
  }
  if (condensed.length <= limit) {
    return condensed;
  }
  return `${condensed.slice(0, limit - 1)}…`;
}

export function formatBytes(bytes) {
  if (!Number.isFinite(bytes) || bytes <= 0) {
    return "0 B";
  }
  const units = ["B", "KB", "MB", "GB"];
  let index = 0;
  let value = bytes;
  while (value >= 1024 && index < units.length - 1) {
    value /= 1024;
    index += 1;
  }
  return `${value.toFixed(value < 10 && index > 0 ? 1 : 0)} ${units[index]}`;
}

export function truncateContent(value, limit = 400) {
  if (!value) return "";
  if (value.length <= limit) {
    return value;
  }
  return `${value.slice(0, limit)}…`;
}

export function splitTextIntoSentences(text) {
  const normalized = (text || "").replace(/\s+/g, " ").trim();
  if (!normalized) return [];
  const parts = normalized.match(/[^.!?]+[.!?]?/g);
  const sentences = (parts || [normalized]).map((part) => part.trim()).filter(Boolean);
  return sentences;
}

export function describeCaptureConfig(config) {
  if (!config) {
    return "speech";
  }
  const mode = (config.mode || "speech").replace(/-/g, " ");
  if (config.context && config.context !== config.mode) {
    return `${mode} (${config.context})`;
  }
  return mode;
}

