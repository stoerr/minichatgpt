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

export function updateUrl({ project, chat }) {
  let path = "/";
  if (project) {
    path = `/project/${encodeURIComponent(project)}`;
    if (chat) {
      path += `/chat/${encodeURIComponent(chat)}`;
    }
  }
  // replaceState: the URL always reflects the current project/chat without
  // adding a history entry per navigation (so the back button still exits).
  window.history.replaceState(null, "", path);
}
