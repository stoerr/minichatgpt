import { apiRequest } from "./api-client.js";
import { alertAndLogError, logEvent } from "./activity-log.js";
import { modalRefs, selectors } from "./selectors.js";
import { escapeHtml } from "./utils.js";
import { selectConversation } from "./chat.js";

let searchRequestId = 0;

function getSearchModal() {
  if (!selectors.searchModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.search) {
    modalRefs.search = new window.bootstrap.Modal(selectors.searchModal);
  }
  return modalRefs.search;
}

function renderEmpty(message) {
  if (!selectors.searchResults) return;
  selectors.searchResults.innerHTML = `<div class="text-muted">${escapeHtml(message)}</div>`;
}

function renderResults(query, results) {
  if (!selectors.searchResults) return;
  if (!results.length) {
    renderEmpty(`No matches for “${query}”.`);
    return;
  }
  const fragment = document.createDocumentFragment();
  results.forEach((hit) => {
    const item = document.createElement("button");
    item.type = "button";
    item.className = "list-group-item list-group-item-action search-result-item";
    item.innerHTML = `
      <div class="d-flex justify-content-between align-items-center gap-2">
        <strong>${escapeHtml(hit.conversation_title || "Untitled")}</strong>
        <small class="text-muted text-nowrap">${escapeHtml(hit.project_name || "")} · ${escapeHtml(hit.role || "")}</small>
      </div>
      <div class="search-result-snippet">${snippetHtml(hit.content, query)}</div>
    `;
    item.addEventListener("click", async () => {
      const modal = getSearchModal();
      modal?.hide();
      try {
        await selectConversation(hit.conversation_id);
      } catch (error) {
        alertAndLogError(error, "Failed to open conversation from search");
      }
    });
    fragment.appendChild(item);
  });

  const list = document.createElement("div");
  list.className = "list-group";
  list.appendChild(fragment);

  selectors.searchResults.innerHTML = "";
  selectors.searchResults.appendChild(list);
}

function snippetHtml(content, query) {
  const plain = (content || "").replace(/\s+/g, " ").trim();
  const lower = plain.toLowerCase();
  const term = (query || "").trim().toLowerCase();
  const index = term ? lower.indexOf(term) : -1;
  const windowSize = 140;
  let snippet = plain;
  if (index >= 0) {
    const start = Math.max(0, index - Math.floor(windowSize / 3));
    const end = Math.min(plain.length, start + windowSize);
    snippet = (start > 0 ? "…" : "") + plain.slice(start, end) + (end < plain.length ? "…" : "");
  } else {
    snippet = plain.slice(0, windowSize) + (plain.length > windowSize ? "…" : "");
  }
  return escapeHtml(snippet);
}

async function runSearch() {
  const query = selectors.searchInput?.value.trim();
  if (!query) {
    renderEmpty("Enter a search term to search the content of all chats.");
    return;
  }
  const requestId = ++searchRequestId;
  try {
    const results = await apiRequest(`/search?q=${encodeURIComponent(query)}`);
    if (requestId !== searchRequestId) {
      return;
    }
    logEvent(`Search: “${query}” → ${results.length} hits`);
    renderResults(query, results);
  } catch (error) {
    if (requestId !== searchRequestId) {
      return;
    }
    console.error(error);
    alertAndLogError(error, "Search failed");
  }
}

export function registerSearchEvents() {
  const modal = getSearchModal();
  selectors.searchBtn?.addEventListener("click", () => {
    modal?.show();
    selectors.searchInput?.focus();
  });
  selectors.searchSubmitBtn?.addEventListener("click", runSearch);
  selectors.searchInput?.addEventListener("keydown", (event) => {
    if (event.key === "Enter") {
      event.preventDefault();
      runSearch();
    }
  });
  // Focus the input whenever the modal finishes opening.
  selectors.searchModal?.addEventListener("shown.bs.modal", () => {
    selectors.searchInput?.focus();
    selectors.searchInput?.select();
  });
}
