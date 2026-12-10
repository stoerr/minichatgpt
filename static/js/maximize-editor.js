// Reusable full-screen "maximize" editor for textareas (chat user message, project system prompt, canvas, ...).
// The overlay fills most of the screen above everything else (high z-index) and edits sync
// back to the source textarea live.
//
// For dual-mode editors like the canvas (plain textarea OR rendered markdown), pass `viewMode`
// (predicate returning true while the source shows its rendered, non-edit view) and `renderView`
// (value -> HTML). The overlay then mirrors the source's current mode and offers an Edit/Markdown
// toggle plus double-click-to-edit on the rendered view.

export function setupMaximizeEditor(
  button,
  textarea,
  { title = "Edit", viewMode = null, renderView = null, onClose = null } = {}
) {
  if (!button || !textarea) {
    return null;
  }
  if (button.dataset.maximizeWired) {
    return null;
  }
  button.dataset.maximizeWired = "1";

  const dual = typeof viewMode === "function" && typeof renderView === "function";

  let overlay = null;
  let overlayTextarea = null;
  let overlayView = null;
  let modeToggle = null;

  function syncSource() {
    textarea.value = overlayTextarea.value;
    textarea.dispatchEvent(new Event("input", { bubbles: true }));
  }

  function applyMode() {
    if (!dual) {
      return;
    }
    const viewing = Boolean(viewMode());
    overlayTextarea.hidden = viewing;
    overlayView.hidden = !viewing;
    // Refresh the rendered markdown whenever its mode becomes visible.
    overlayView.innerHTML = renderView(overlayTextarea.value);
    if (modeToggle) {
      modeToggle.textContent = viewing ? "Edit" : "Markdown";
    }
  }

  function ensureOverlay() {
    if (overlay) {
      return;
    }
    overlay = document.createElement("div");
    overlay.className = "prompt-maximize-overlay";

    const header = document.createElement("div");
    header.className = "prompt-maximize-header";

    const heading = document.createElement("span");
    heading.className = "prompt-maximize-title";
    heading.textContent = title;

    const actions = document.createElement("div");
    actions.className = "prompt-maximize-actions";

    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "btn btn-primary";
    closeBtn.textContent = "Done";
    closeBtn.addEventListener("click", close);

    if (dual) {
      modeToggle = document.createElement("button");
      modeToggle.type = "button";
      modeToggle.className = "btn btn-outline-secondary";
      modeToggle.textContent = "Edit";
      modeToggle.addEventListener("click", () => {
        const viewing = Boolean(viewMode());
        // Switch the *overlay* mode: from markdown to edit or back. The source canvas keeps
        // its own mode unaffected, so it stays in markdown mode after the overlay closes.
        overlayView.hidden = !viewing;
        overlayTextarea.hidden = viewing;
        if (viewing) {
          overlayTextarea.focus();
          overlayTextarea.setSelectionRange(overlayTextarea.value.length, overlayTextarea.value.length);
        }
        modeToggle.textContent = viewing ? "Markdown" : "Edit";
        if (!viewing) {
          overlayView.innerHTML = renderView(overlayTextarea.value);
        }
      });
      actions.append(modeToggle);
    }
    actions.append(closeBtn);
    header.append(heading, actions);
    overlay.append(header);

    if (dual) {
      overlayView = document.createElement("div");
      overlayView.className = "canvas-markdown-view prompt-maximize-view";
      overlayView.setAttribute("tabindex", "0");
      overlayView.addEventListener("dblclick", () => {
        overlayView.hidden = true;
        overlayTextarea.hidden = false;
        if (modeToggle) modeToggle.textContent = "Markdown";
        overlayTextarea.focus();
        overlayTextarea.setSelectionRange(overlayTextarea.value.length, overlayTextarea.value.length);
      });
      overlay.append(overlayView);
    }

    overlayTextarea = document.createElement("textarea");
    overlayTextarea.className = "form-control prompt-maximize-textarea";
    overlayTextarea.placeholder = textarea.placeholder || "";
    overlayTextarea.spellcheck = textarea.spellcheck;
    overlayTextarea.addEventListener("input", syncSource);
    overlay.append(overlayTextarea);

    document.body.appendChild(overlay);
  }

  function open() {
    ensureOverlay();
    overlayTextarea.value = textarea.value;
    if (dual) {
      overlayView.innerHTML = renderView(overlayTextarea.value);
      applyMode();
    }
    overlay.classList.remove("prompt-maximize-open");
    // force reflow so the opacity/scale transition actually plays on (re)open
    void overlay.offsetHeight;
    overlay.classList.add("prompt-maximize-open");
    if (!overlayTextarea.hidden) {
      overlayTextarea.focus();
      overlayTextarea.setSelectionRange(overlayTextarea.value.length, overlayTextarea.value.length);
    } else {
      overlayView.focus();
    }
  }

  function close() {
    overlay?.classList.remove("prompt-maximize-open");
    onClose?.();
  }

  button.addEventListener("click", open);
  return { open, close };
}
