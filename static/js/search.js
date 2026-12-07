import { apiRequest } from "./api-client.js";
import { alertAndLogError, logEvent } from "./activity-log.js";
import { modalRefs, selectors } from "./selectors.js";
import { state } from "./state.js";
import { escapeHtml } from "./utils.js";
import { selectConversation, scrollToMessageById } from "./chat.js";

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

function populateProjectSelect() {
  if (!selectors.searchProjectSelect) return;
  const current = selectors.searchProjectSelect.value;
  const options = [`<option value="">All projects</option>`];
  for (const project of state.projects) {
    options.push(
      `<option value="${escapeHtml(project.id)}">${escapeHtml(project.name)}</option>`,
    );
  }
  selectors.searchProjectSelect.innerHTML = options.join("");
  // Restore the previously selected project if it still exists.
  if (
    [...selectors.searchProjectSelect.options].some(
      (option) => option.value === current,
    )
  ) {
    selectors.searchProjectSelect.value = current;
  }
}

function renderEmpty(message) {
  if (!selectors.searchResults) return;
  selectors.searchResults.innerHTML = `<div class="text-muted">${escapeHtml(message)}</div>`;
}

/** Group hits by conversation, preserving the first-hit order. */
function groupByConversation(results) {
  const groups = new Map();
  for (const hit of results) {
    if (!groups.has(hit.conversation_id)) {
      groups.set(hit.conversation_id, { hit, hits: [] });
    }
    groups.get(hit.conversation_id).hits.push(hit);
  }
  return [...groups.values()];
}

/**
 * Sort conversation groups client-side according to the selected sort option.
 * Each group carries the conversation-level metadata on its first hit, so the
 * group sorts by conversation creation/update time, total size (incl. canvas),
 * title, or remains in search-relevance (first-hit) order when "unsorted".
 */
function sortGroups(groups, sort) {
  if (!sort || sort === "unsorted") {
    return groups;
  }
  const [field, order] = sort.split("_");
  const direction = order === "asc" ? 1 : -1;
  const valueOf = (group) => {
    switch (field) {
      case "modified":
        return Date.parse(group.hit.conversation_updated_at || "");
      case "created":
        return Date.parse(group.hit.conversation_created_at || "");
      case "size":
        return group.hit.conversation_size ?? 0;
      case "name":
        return (group.hit.conversation_title || "").toLowerCase();
      default:
        return 0;
    }
  };
  return [...groups].sort((a, b) => {
    const va = valueOf(a);
    const vb = valueOf(b);
    if (va === vb) return 0;
    return va > vb ? direction : -direction;
  });
}

/**
 * REST-style deep link to a conversation, so a search result can be opened in a
 * new tab (/project/<id>/chat/<id> is served the SPA entry and reopens the chat).
 * The fragment marks the matching message (…#message-<id>) and, when a query term
 * is given, the found text (…:~:text=<term>) so it highlights like a browser text
 * fragment.
 */
function conversationUrl(hit, term) {
  const project = encodeURIComponent(hit.project_id || "");
  const chat = encodeURIComponent(hit.conversation_id || "");
  let fragment = "";
  if (hit.message_id != null) {
    fragment = `#message-${encodeURIComponent(hit.message_id)}`;
    const cleanTerm = (term || "").trim();
    if (cleanTerm) {
      fragment += `:~:text=${encodeURIComponent(cleanTerm)}`;
    }
  }
  return `/project/${project}/chat/${chat}${fragment}`;
}

function hitLink(hit, query, term) {
  const link = document.createElement("a");
  link.className = "list-group-item list-group-item-action search-result-item";
  link.href = conversationUrl(hit, term);
  link.target = "_blank";
  link.rel = "noopener";
  link.innerHTML = `
    <div class="search-result-snippet">${snippetHtml(hit.content, query)}</div>
  `;
  // Plain left-click navigates in the current tab (SPA) without leaving history;
  // ctrl/cmd/middle-click keeps the browser default and opens a new tab.
  link.addEventListener("click", async (event) => {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0)
      return;
    event.preventDefault();
    const modal = getSearchModal();
    modal?.hide();
    try {
      await selectConversation(hit.conversation_id, { push: true });
      scrollToMessageById(hit.message_id, {
        highlight: true,
        highlightTerm: term,
      });
    } catch (error) {
      alertAndLogError(error, "Failed to open conversation from search");
    }
  });
  return link;
}

function renderResults(query, results) {
  if (!selectors.searchResults) return;
  if (!results.length) {
    renderEmpty(`No matches for “${query}”.`);
    return;
  }

  const list = document.createElement("div");
  list.className = "list-group search-results";
  const sort = selectors.searchSortSelect?.value;
  const groups = sortGroups(groupByConversation(results), sort);
  for (const group of groups) {
    const heading = document.createElement("div");
    heading.className =
      "search-group-header d-flex justify-content-between align-items-center";
    heading.innerHTML = `
      <div class="search-group-title">
        <strong>${escapeHtml(group.hit.conversation_title || "Untitled")}</strong>
        <small class="text-muted ms-2">${escapeHtml(group.hit.project_name || "")}</small>
      </div>
      <button type="button" class="btn btn-sm btn-link search-toggle-btn">Show all (${group.hits.length})</button>
    `;
    list.appendChild(heading);

    // Initially show only the first hit of this conversation.
    const hitsContainer = document.createElement("div");
    hitsContainer.appendChild(hitLink(group.hits[0], query, query));
    list.appendChild(hitsContainer);

    const toggleBtn = heading.querySelector(".search-toggle-btn");
    if (group.hits.length <= 1) {
      toggleBtn.remove();
    } else {
      const remaining = group.hits.slice(1);
      let expanded = false;
      toggleBtn.addEventListener("click", () => {
        expanded = !expanded;
        hitsContainer
          .querySelectorAll(".search-result-item.additional")
          .forEach((el) => el.remove());
        if (expanded) {
          for (const hit of remaining) {
            const extra = hitLink(hit, query, query);
            extra.classList.add("additional");
            hitsContainer.appendChild(extra);
          }
          toggleBtn.textContent = "Collapse";
        } else {
          toggleBtn.textContent = `Show all (${group.hits.length})`;
        }
      });
    }
  }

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
    snippet =
      (start > 0 ? "…" : "") +
      plain.slice(start, end) +
      (end < plain.length ? "…" : "");
  } else {
    snippet =
      plain.slice(0, windowSize) + (plain.length > windowSize ? "…" : "");
  }
  return escapeHtml(snippet);
}

async function runSearch() {
  const query = selectors.searchInput?.value.trim();
  if (!query) {
    renderEmpty("Enter a search term to search the content of all chats.");
    return;
  }
  const projectId = selectors.searchProjectSelect?.value || null;
  const requestId = ++searchRequestId;
  try {
    const params = new URLSearchParams({ q: query });
    if (projectId) {
      params.set("project_id", projectId);
    }
    const results = await apiRequest(`/search?${params.toString()}`);
    if (requestId !== searchRequestId) {
      return;
    }
    logEvent(
      `Search: “${query}”${projectId ? ` in ${projectId}` : " (all projects)"} → ${results.length} hits`,
    );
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
  });
  selectors.searchSubmitBtn?.addEventListener("click", runSearch);
  selectors.searchSortSelect?.addEventListener("change", runSearch);
  selectors.searchInput?.addEventListener("keydown", (event) => {
    if (event.key === "Enter") {
      event.preventDefault();
      runSearch();
    }
  });
  // Populate the project dropdown and focus the input whenever the modal opens.
  selectors.searchModal?.addEventListener("shown.bs.modal", () => {
    populateProjectSelect();
    selectors.searchInput?.focus();
    selectors.searchInput?.select();
  });
}
