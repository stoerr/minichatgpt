import { state } from "./state.js";

let tokenChangeHandler = null;

export function setTokenChangeHandler(handler) {
  tokenChangeHandler = typeof handler === "function" ? handler : null;
}

export function getToken() {
  return state.token;
}

export function setToken(value) {  state.token = value;
  if (value) {
    localStorage.setItem("minichatgpt_token", value);
  } else {
    localStorage.removeItem("minichatgpt_token");
  }
  tokenChangeHandler?.(state.token);
}

export function promptForToken(force = false) {
  if (!force && state.token) {
    return;
  }
  while (true) {
    const provided = window.prompt("Enter access token", "");
    if (provided === null) {
      if (state.token) {
        return;
      }
      alert("Access token is required to use MiniChatGPT.");
      continue;
    }
    const trimmed = provided.trim();
    if (!trimmed) {
      alert("Token cannot be empty.");
      continue;
    }
    setToken(trimmed);
    break;
  }
}

export async function apiRequest(path, options = {}, responseType = "json") {
  if (!state.token) {
    promptForToken(true);
  }
  if (!state.token) {
    throw new Error("Set the access token first.");
  }

  const headers = new Headers(options.headers || {});
  headers.set("X-APP-TOKEN", state.token);
  const body = options.body;
  const isFormData = typeof FormData !== "undefined" && body instanceof FormData;
  if (!headers.has("Content-Type") && body && !isFormData) {
    headers.set("Content-Type", "application/json");
  }

  const response = await fetch(`/api${path}`, {
    ...options,
    headers,
  });

  if (response.status === 401) {
    setToken("");
    alert("Access token rejected. Please enter it again.");
    promptForToken(true);
    throw new Error("Unauthorized");
  }

  if (!response.ok) {
    let detail = "Request failed";
    try {
      const payload = await response.json();
      detail = payload.detail || detail;
    } catch (_) {
      // ignore json errors
    }
    throw new Error(detail);
  }

  if (response.status === 204 || response.status === 205) {
    return null;
  }

  if (responseType === "binary") {
    const buffer = await response.arrayBuffer();
    return {
      buffer,
      contentType: response.headers.get("Content-Type") || "application/octet-stream",
    };
  }

  const text = await response.text();
  if (!text) {
    return null;
  }
  return JSON.parse(text);
}

/**
 * Fetch read-only info about the active AI chat provider (provider, model, API type).
 * Returns the object, or null on failure (never throws; used for UI display only).
 */
export async function getConfig() {
  try {
    const config = await apiRequest("/config");
    if (config && typeof config === "object") {
      return config;
    }
  } catch (_) {
    // ignore; provider info is only for display
  }
  return null;
}

