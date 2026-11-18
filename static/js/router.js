// REST-style deep linking: the current project and conversation are encoded in
// the URL path (/project/<id> and /project/<id>/chat/<id>) so that reloading or
// sharing the page reopens the same project/chat. The server serves index.html
// for these SPA routes so a reload continues to work.

export function readUrlState() {
  const segments = window.location.pathname.split("/").filter(Boolean);
  const project = segments[0] === "project" && segments[1] ? decodeURIComponent(segments[1]) : null;
  const chat =
    project && segments[2] === "chat" && segments[3] ? decodeURIComponent(segments[3]) : null;
  return { project, chat };
}

export function updateUrl({ project, chat, push = false }) {
  let path = "/";
  if (project) {
    path = `/project/${encodeURIComponent(project)}`;
    if (chat) {
      path += `/chat/${encodeURIComponent(chat)}`;
    }
  }
  // replaceState keeps the URL reflecting the current project/chat without a
  // history entry (internal refreshes, e.g. after a reply). pushState adds a
  // history entry for explicit user navigations (selecting a project/chat) so
  // the browser back/forward buttons step through them.
  const method = push ? "pushState" : "replaceState";
  // Preserve any existing fragment (e.g. a #message-<id> deep link from a search
  // result) so updating the project/chat path doesn't silently drop the anchor.
  window.history[method](null, "", path + (window.location.hash || ""));
}

// Dispatches browser back/forward to the current navigation callback.
let navigateHandler = null;
export function installHistoryListener(navigate) {
  navigateHandler = navigate;
  window.addEventListener("popstate", (event) => {
    if (navigateHandler) {
      navigateHandler(readUrlState());
    }
  });
}
