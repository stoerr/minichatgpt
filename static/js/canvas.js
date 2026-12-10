import { apiRequest, getToken } from "./api-client.js";
import { alertAndLogError, logError } from "./activity-log.js";
import { modalRefs, selectors } from "./selectors.js";
import { getProjectById, loadDocumentsForProject } from "./projects.js";
import { state } from "./state.js";
import { startDictationForTarget } from "./voice-controls.js";
import { markdownToSafeHtml, toggleReadAloud, continueReadAloudFromClick } from "./chat.js";
import { setupMaximizeEditor } from "./maximize-editor.js";

const CANVAS_ENABLED_KEY = "minichatgpt_canvas_enabled";
const CANVAS_AI_EDIT_KEY = "minichatgpt_canvas_ai_edit";
const CANVAS_WIDTH_KEY = "minichatgpt_canvas_width";
const CANVAS_SAVE_DELAY_MS = 600;
const CANVAS_MAX_LENGTH = 200000;

let canvasDirty = false;
// Height model: the canvas starts at 75% of the viewport on desktop, or one full
// viewport in the stacked mobile layout. The user can drag it; on redraw it grows
// to fit the content, within the layout's available space on desktop.
const CANVAS_INITIAL_HEIGHT_RATIO = 0.75;
const CANVAS_MIN_HEIGHT_PX = 120;
const CANVAS_BOTTOM_MARGIN_PX = 4;
let canvasHeightPx = null;
let canvasEditMode = false;
// After blur the canvas returns to rendered markdown only once the pointer has
// spent the last 3 seconds outside the textarea too. This timer fires that switch.
let canvasViewCountdown = null;
let canvasPointerInside = false;
const CANVAS_MIN_WIDTH = 280;
const CANVAS_MAX_WIDTH = 900;
const CANVAS_KEYBOARD_STEP = 24;
const CHAT_MIN_WIDTH = 320;
const SPLITTER_MIN_VIEWPORT_WIDTH = 992;

let saveTimer = null;
let canvasPanelVisible = true;
let canvasSaveErrorVisible = false;
let lastSavedCanvasMarkdown = "";
// The canvas_updated_at timestamp the local edits are based on. Used as the conflict-check
// base when saving: if the server's canvas is newer, another session changed it → 409 dialog.
let baseCanvasUpdatedAt = null;
// True while a canvas PUT is in flight. checkCanvasForExternalChanges must not run then,
// otherwise the user's own just-committed write looks like a foreign change (false conflict).
let canvasSaveInFlight = false;
// While a chat/AI request is running (state.loading), an autosave must not send a stale
// base_canvas_updated_at: the AI may already have written the canvas server-side, bumping the
// timestamp, and the base is only resynced when the chat response arrives. A PUT in that window
// would falsely 409 against the user's own AI edit. So we defer the save and flush it once the
// response has resynced the base.
let canvasSaveDeferredWhileLoading = false;
let canvasVisibilityObserver = null;

function supportsCanvasSplitter() {
  return window.innerWidth >= SPLITTER_MIN_VIEWPORT_WIDTH;
}

function clampCanvasWidth(width) {
  const layoutWidth = selectors.canvasChatLayout?.clientWidth || CANVAS_MAX_WIDTH;
  const splitterWidth = selectors.canvasSplitter?.offsetWidth || 8;
  const maxWidth = Math.min(CANVAS_MAX_WIDTH, Math.max(CANVAS_MIN_WIDTH, layoutWidth - CHAT_MIN_WIDTH - splitterWidth));
  return Math.min(Math.max(width, CANVAS_MIN_WIDTH), maxWidth);
}

function applyCanvasWidth(width, { persist = true } = {}) {
  if (!selectors.canvasChatLayout) {
    return;
  }
  const nextWidth = clampCanvasWidth(width);
  selectors.canvasChatLayout.style.setProperty("--canvas-width", `${nextWidth}px`);
  if (selectors.canvasSplitter) {
    selectors.canvasSplitter.setAttribute("aria-valuenow", String(nextWidth));
    selectors.canvasSplitter.setAttribute("aria-valuemin", String(CANVAS_MIN_WIDTH));
    selectors.canvasSplitter.setAttribute("aria-valuemax", String(clampCanvasWidth(CANVAS_MAX_WIDTH)));
  }
  if (persist) {
    localStorage.setItem(CANVAS_WIDTH_KEY, String(nextWidth));
  }
}

function initializeCanvasSplitter() {
  const layout = selectors.canvasChatLayout;
  const splitter = selectors.canvasSplitter;
  if (!layout || !splitter) {
    return;
  }

  const storedWidth = Number.parseInt(localStorage.getItem(CANVAS_WIDTH_KEY) || "", 10);
  applyCanvasWidth(Number.isFinite(storedWidth) ? storedWidth : 420, { persist: false });

  let dragging = false;
  let pointerId = null;
  let startX = 0;
  let startWidth = clampCanvasWidth(storedWidth || 420);

  const stopDragging = () => {
    if (!dragging) {
      return;
    }
    dragging = false;
    pointerId = null;
    document.body.classList.remove("resizing-canvas-splitter");
  };

  splitter.addEventListener("pointerdown", (event) => {
    if (!supportsCanvasSplitter()) {
      return;
    }
    if (event.button !== 0 && event.pointerType !== "touch") {
      return;
    }
    if (!state.canvasEnabled) {
      return;
    }
    dragging = true;
    pointerId = event.pointerId;
    startX = event.clientX;
    startWidth = selectors.canvasPanel?.getBoundingClientRect().width || clampCanvasWidth(storedWidth || 420);
    splitter.setPointerCapture(pointerId);
    document.body.classList.add("resizing-canvas-splitter");
    event.preventDefault();
  });

  splitter.addEventListener("pointermove", (event) => {
    if (!dragging || event.pointerId !== pointerId) {
      return;
    }
    applyCanvasWidth(startWidth + (event.clientX - startX));
  });

  splitter.addEventListener("pointerup", (event) => {
    if (event.pointerId !== pointerId) {
      return;
    }
    stopDragging();
  });

  splitter.addEventListener("pointercancel", stopDragging);

  splitter.addEventListener("keydown", (event) => {
    if (!supportsCanvasSplitter() || !state.canvasEnabled) {
      return;
    }
    if (event.key === "ArrowLeft") {
      event.preventDefault();
      applyCanvasWidth((selectors.canvasPanel?.getBoundingClientRect().width || 420) - CANVAS_KEYBOARD_STEP);
    } else if (event.key === "ArrowRight") {
      event.preventDefault();
      applyCanvasWidth((selectors.canvasPanel?.getBoundingClientRect().width || 420) + CANVAS_KEYBOARD_STEP);
    } else if (event.key === "Home") {
      event.preventDefault();
      applyCanvasWidth(CANVAS_MIN_WIDTH);
    } else if (event.key === "End") {
      event.preventDefault();
      applyCanvasWidth(CANVAS_MAX_WIDTH);
    }
  });

  window.addEventListener("resize", () => {
    applyCanvasWidth(selectors.canvasPanel?.getBoundingClientRect().width || storedWidth || 420, { persist: false });
    // Shrink the canvas to fit when the window gets smaller, so it never overflows.
    reclampCanvasHeight();
  });
}

// Clamps the canvas to the currently visible layout space (and never grows it
// beyond what the user picked / the content autosize chose). Safe to call
// repeatedly once the layout has settled.
function reclampCanvasHeight() {
  if (canvasHeightPx == null) return;
  canvasHeightPx = Math.max(CANVAS_MIN_HEIGHT_PX, Math.min(canvasHeightPx, canvasMaxHeightPx()));
  applyCanvasSize();
}

function defaultCanvasDocumentName() {
  const title = selectors.title?.textContent?.trim() || "canvas";
  const slug = title
    .replace(/\s+/g, "-")
    .replace(/[^A-Za-z0-9._/-]+/g, "-")
    .replace(/-+/g, "-")
    .replace(/^-|-$/g, "");
  const normalized = slug || "canvas";
  return /\.[A-Za-z0-9]+$/.test(normalized) ? normalized : `${normalized}.md`;
}

function getCanvasUploadModal() {
  if (!selectors.canvasUploadModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.canvasUpload) {
    modalRefs.canvasUpload = new window.bootstrap.Modal(selectors.canvasUploadModal);
  }
  return modalRefs.canvasUpload;
}

function getCanvasDownloadModal() {
  if (!selectors.canvasDownloadModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.canvasDownload) {
    modalRefs.canvasDownload = new window.bootstrap.Modal(selectors.canvasDownloadModal);
  }
  return modalRefs.canvasDownload;
}

function getCanvasHistoryModal() {
  if (!selectors.canvasHistoryModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.canvasHistory) {
    modalRefs.canvasHistory = new window.bootstrap.Modal(selectors.canvasHistoryModal);
  }
  return modalRefs.canvasHistory;
}

function getCanvasProjectId() {
  return state.conversationProjectId || state.selectedProjectId || null;
}

function setLinkedDocument(linkedDocument) {
  state.canvasLinkedDocumentId = linkedDocument?.id || null;
  state.canvasLinkedDocumentName = linkedDocument?.name || null;
  state.canvasLinkedDocumentUpdatedAt = linkedDocument?.updated_at || linkedDocument?.updatedAt || null;
}

function updateCanvasLinkedDocumentLabel() {
  if (!selectors.canvasLinkedDocumentLabel) {
    return;
  }
  if (state.canvasLinkedDocumentName) {
    selectors.canvasLinkedDocumentLabel.textContent = `Linked: ${state.canvasLinkedDocumentName}`;
  } else {
    selectors.canvasLinkedDocumentLabel.textContent = "Not linked";
  }
}

function updateCanvasStickyState() {
  if (!selectors.canvasHeader) return;
  const shouldStick = state.canvasEnabled && canvasPanelVisible;
  selectors.canvasHeader.classList.toggle("is-sticky", shouldStick);
}

function updateCanvasLayout() {
  if (!selectors.canvasChatLayout) {
    return;
  }
  selectors.canvasChatLayout.classList.toggle("canvas-disabled", !state.canvasEnabled);
  if (selectors.canvasSplitter) {
    selectors.canvasSplitter.hidden = !state.canvasEnabled || !supportsCanvasSplitter();
    selectors.canvasSplitter.tabIndex = !state.canvasEnabled || !supportsCanvasSplitter() ? -1 : 0;
  }
  if (selectors.canvasEditor) {
    selectors.canvasEditor.disabled = !state.canvasEnabled;
  }
  if (selectors.canvasSaveBtn) {
    selectors.canvasSaveBtn.disabled = !state.canvasEnabled || !state.conversationId;
    if (selectors.canvasSaveBtn.disabled) {
      setCanvasDirty(false);
    }
  }
  if (selectors.canvasUploadBtn) {
    selectors.canvasUploadBtn.disabled = !state.canvasEnabled || !state.conversationId;
  }
  if (selectors.canvasDownloadBtn) {
    selectors.canvasDownloadBtn.disabled = !state.conversationId;
  }
  if (selectors.canvasPrintBtn) {
    selectors.canvasPrintBtn.disabled = !state.canvasEnabled;
  }
  if (selectors.canvasDictateBtn) {
    selectors.canvasDictateBtn.disabled = !state.canvasEnabled;
  }
  updateCanvasStickyState();
  applyCanvasWidth(selectors.canvasPanel?.getBoundingClientRect().width || 420, { persist: false });
}

function updateCanvasToggles() {
  if (selectors.canvasToggle) {
    selectors.canvasToggle.classList.toggle("active", !!state.canvasEnabled);
    selectors.canvasToggle.setAttribute("aria-pressed", state.canvasEnabled ? "true" : "false");
  }
  if (selectors.canvasAiToggle) {
    selectors.canvasAiToggle.classList.toggle("active", !!state.canvasAiEditEnabled);
    selectors.canvasAiToggle.setAttribute("aria-pressed", state.canvasAiEditEnabled ? "true" : "false");
  }
  const dependentButtons = [
    selectors.canvasAiToggle,
    selectors.canvasSaveBtn,
    selectors.canvasUploadBtn,
    selectors.canvasDownloadBtn,
    selectors.canvasPrintBtn,
    selectors.canvasHistoryBtn,
    selectors.canvasDictateBtn,
  ].filter(Boolean);
  dependentButtons.forEach((button) => {
    button.classList.toggle("is-hidden", !state.canvasEnabled);
  });
  if (selectors.canvasUndoBtn) {
    selectors.canvasUndoBtn.classList.toggle(
      "is-hidden",
      !state.canvasEnabled || !state.canvasAiEditEnabled
    );
  }
}

function setCanvasEnabled(enabled, { persist = true } = {}) {
  state.canvasEnabled = !!enabled;
  if (persist) {
    localStorage.setItem(CANVAS_ENABLED_KEY, state.canvasEnabled ? "true" : "false");
  }
  updateCanvasLayout();
  updateCanvasToggles();
}

function updateUndoButton() {
  if (!selectors.canvasUndoBtn) return;
  const redo = !!state.canvasRedoMarkdown;
  selectors.canvasUndoBtn.textContent = redo ? "Redo AI" : "Undo AI";
  selectors.canvasUndoBtn.title = redo
    ? "Restore the last AI canvas edit"
    : "Revert the last AI canvas edit";
  selectors.canvasUndoBtn.disabled = redo ? !state.canvasRedoMarkdown : !state.canvasUndoMarkdown;
}

// On desktop, bound the canvas to the space visible below its header in the
// side-by-side layout. In stacked mode, leave 2em of viewport space below it.
function canvasMaxHeightPx() {
  const stackedLayout = !supportsCanvasSplitter();
  const stackedHeight = window.innerHeight - 2 * (parseFloat(getComputedStyle(document.documentElement).fontSize) || 16);
  const windowMax = Math.floor(stackedLayout ? stackedHeight : window.innerHeight * CANVAS_INITIAL_HEIGHT_RATIO);
  const layout = selectors.canvasChatLayout;
  if (!layout) {
    return windowMax;
  }
  // In stacked mode the layout's flex height can be only the small remainder
  // below the wrapped canvas toolbar. Let the canvas use nearly a full viewport.
  if (stackedLayout) {
    return Math.max(CANVAS_MIN_HEIGHT_PX, windowMax);
  }
  const header = selectors.canvasHeader?.offsetHeight || 0;
  const splitter = selectors.canvasHeightSplitter;
  const splitterHeight = splitter
      ? splitter.offsetHeight + (parseFloat(getComputedStyle(splitter).marginTop) || 0)
      : 0;
  // Space visible for the canvas: the layout height minus the header above it and
  // the splitter below it, minus a little breathing room so the last line stays
  // on-screen.
  const available = Math.floor(layout.clientHeight - header - splitterHeight - CANVAS_BOTTOM_MARGIN_PX);
  return Math.max(CANVAS_MIN_HEIGHT_PX, Math.min(available, windowMax));
}

function applyCanvasSize() {
  if (canvasHeightPx == null) return;
  const px = `${canvasHeightPx}px`;
  if (selectors.canvasEditor) {
    selectors.canvasEditor.style.height = px;
  }
  if (selectors.canvasMarkdownView) {
    selectors.canvasMarkdownView.style.height = px;
  }
}

function ensureCanvasInitialHeight() {
  if (canvasHeightPx == null) {
    canvasHeightPx = canvasMaxHeightPx();
    applyCanvasSize();
  }
  // At init the layout (fonts, header wrap, canvas visibility) may not be settled
  // yet, so the measured max can be slightly too large. Re-clamp once things have
  // laid out; this is the same correction that makes a window resize "fix" it.
  requestAnimationFrame(reclampCanvasHeight);
  requestAnimationFrame(() => requestAnimationFrame(reclampCanvasHeight));
  if (document.readyState !== "complete") {
    window.addEventListener("load", reclampCanvasHeight, { once: true });
  }
}

function canvasViewRef() {
  if (selectors.canvasMarkdownView && !selectors.canvasMarkdownView.hidden) {
    return selectors.canvasMarkdownView;
  }
  return selectors.canvasEditor;
}

// After the canvas is redrawn, grow the editing area to fit the content if it is
// taller than the current height, capped at the visible layout space (never
// pushing the page off-screen). Never shrinks below the user's chosen height.
function autosizeCanvasToContent() {
  const ref = canvasViewRef();
  if (!ref) return;
  ensureCanvasInitialHeight();
  const max = canvasMaxHeightPx();
  ref.style.height = "auto";
  const content = ref.scrollHeight;
  if (content > canvasHeightPx && content <= max) {
    canvasHeightPx = content;
  }
  applyCanvasSize();
}

// Maps each top-level Markdown block to the 0-based source line where it starts.
// Uses marked's lexer (token.raw carries exact source spans) when available; else
// falls back to one boundary per non-blank line. Returns an array of line numbers
// aligned with the top-level blocks of the rendered output.
function canvasBlockLineNumbers(markdown) {
  const src = markdown || "";
  const lines = [];
  if (window.marked && typeof window.marked.lexer === "function") {
    try {
      const tokens = window.marked.lexer(src);
      let line = 0;
      for (const t of tokens) {
        // Skip pure-whitespace separators so blocks align 1:1 with rendered top-level elements.
        if (t.type !== "space") {
          lines.push(line);
        }
        const raw = t.raw || "";
        for (let i = 0; i < raw.length; i++) {
          if (raw.charCodeAt(i) === 10) line++;
        }
      }
      if (lines.length > 0 || !src.trim()) {
        return lines;
      }
    } catch (e) {
      /* fall through to line-based estimate */
    }
  }
  if (lines.length === 0) {
    const rawLines = src.split("\n");
    for (let i = 0; i < rawLines.length; i++) {
      if (rawLines[i].trim()) lines.push(i);
    }
  }
  return lines;
}

function renderCanvasView() {
  const view = selectors.canvasMarkdownView;
  if (view) {
    view.innerHTML = state.canvasMarkdown ? markdownToSafeHtml(state.canvasMarkdown) : "";
    // Annotate top-level blocks with their source line range so a click can scroll
    // the textarea to the block under the cursor (block-level granularity).
    const lineNums = canvasBlockLineNumbers(state.canvasMarkdown);
    const blocks = view.children;
    const srcLineCount = (state.canvasMarkdown.match(/\n/g) || []).length + 1;
    for (let i = 0; i < blocks.length && i < lineNums.length; i++) {
      const start = lineNums[i];
      const end = i + 1 < lineNums.length ? lineNums[i + 1] : srcLineCount;
      blocks[i].setAttribute("data-srcline", String(start));
      blocks[i].setAttribute("data-srcline-end", String(Math.max(end, start + 1)));
    }
  }
}

function showCanvasViewMode() {
  if (!selectors.canvasMarkdownView || !selectors.canvasEditor) return;
  canvasEditMode = false;
  // Capture where the caret/scroll was so the rendered view can restore to the same place.
  const editor = selectors.canvasEditor;
  const source = editor.value || "";
  const caretOffset = Math.min(editor.selectionStart ?? source.length, source.length);
  const editRect = editor.getBoundingClientRect();
  const editScrollTop = editor.scrollTop;
  renderCanvasView();
  selectors.canvasEditor.hidden = true;
  selectors.canvasMarkdownView.hidden = false;
  autosizeCanvasToContent();
  restoreCanvasViewScroll(source, caretOffset, editRect, editScrollTop);
}

function showCanvasEditMode() {
  if (!selectors.canvasMarkdownView || !selectors.canvasEditor) return;
  // Returning to edit cancels any pending "return to markdown" countdown.
  if (canvasViewCountdown) {
    clearTimeout(canvasViewCountdown);
    canvasViewCountdown = null;
  }
  canvasEditMode = true;
  selectors.canvasMarkdownView.hidden = true;
  selectors.canvasEditor.hidden = false;
  selectors.canvasEditor.focus();
}

// Cached monospace char width for the canvas editor (invalidated by height/style changes).
let canvasCharWidthCache = 0;
let canvasCharWidthCacheEl = null;
let canvasMeasureCtx = null;

// Approximate width (px) of one monospace character in the canvas editor.
function canvasEditorCharWidth(el) {
  if (canvasCharWidthCacheEl === el && canvasCharWidthCache > 0) return canvasCharWidthCache;
  const style = getComputedStyle(el);
  if (!canvasMeasureCtx) {
    canvasMeasureCtx = document.createElement("canvas").getContext("2d");
  }
  canvasMeasureCtx.font = `${style.fontSize} ${style.fontFamily}`;
  canvasCharWidthCache = canvasMeasureCtx.measureText("0").width || 8;
  canvasCharWidthCacheEl = el;
  return canvasCharWidthCache;
}

// 0-based index in `source` of the first character of the given (0-based) source line.
// Returns source.length if the line is past the end.
function sourceOffsetAtLine(source, line) {
  let cur = 0;
  for (let i = 0; i < line; i++) {
    const nl = source.indexOf("\n", cur);
    if (nl < 0) return source.length;
    cur = nl + 1;
  }
  return cur;
}

// Number of source lines (0-based count, i.e. last valid line index + 1).
function sourceLineCount(source) {
  return (source.match(/\n/g) || []).length + 1;
}

// Visual row (0-based) in the soft-wrapped textarea where the start of the given
// source line sits. The textarea wraps long monospace lines, so visual rows can
// outnumber source lines; this account for the extra wrapped rows above the target.
function canvasEditorVisualRowUpTo(source, targetLine) {
  const editor = selectors.canvasEditor;
  if (!editor) return targetLine;
  const cw = canvasEditorCharWidth(editor);
  const style = getComputedStyle(editor);
  const padL = parseFloat(style.paddingLeft) || 0;
  const padR = parseFloat(style.paddingRight) || 0;
  const contentWidth = Math.max(1, editor.clientWidth - padL - padR);
  const charsPerLine = Math.max(1, Math.floor(contentWidth / cw));
  const lines = source.split("\n");
  let vis = 0;
  const n = Math.min(lines.length, Math.max(0, targetLine));
  for (let i = 0; i < n; i++) {
    vis += Math.max(1, Math.ceil((lines[i] || "").length / charsPerLine));
  }
  return vis;
}

// Scroll the canvas textarea so the source content under the clicked point stays
// roughly under the mouse: the click's fraction within the rendered block maps to the
// same fraction of the block's source line span, that line's wrap-aware visual row is
// aligned at the click's screen Y, and the caret is placed inside the clicked block at
// the proportional character offset. Falls back to the block start on empty blocks.
function scrollCanvasToSourceLine(line, endLine, clickY, block) {
  const editor = selectors.canvasEditor;
  if (!editor || !Number.isFinite(line)) return;
  const source = editor.value || "";
  const editRect = editor.getBoundingClientRect();
  const lineHeight = parseFloat(getComputedStyle(editor).lineHeight) || 20;

  const blockStart = line;
  const blockEnd = Number.isFinite(endLine) && endLine > line ? endLine : line + 1;
  let targetLine = blockStart;
  let frac = 0;
  if (block) {
    const blockRect = block.getBoundingClientRect();
    const blockH = blockRect.height;
    if (blockH > 0) {
      frac = Math.min(1, Math.max(0, (clickY - blockRect.top) / blockH));
      targetLine = blockStart + Math.round(frac * Math.max(1, blockEnd - blockStart));
    }
  }

  // Place the caret into the clicked block at the proportional character offset.
  const absStart = sourceOffsetAtLine(source, blockStart);
  const absEnd = blockEnd < sourceLineCount(source)
    ? sourceOffsetAtLine(source, blockEnd)
    : source.length;
  const caret = absStart + Math.round(frac * Math.max(0, absEnd - absStart));
  try { editor.setSelectionRange(caret, caret); } catch (e) { /* ignore */ }

  // Align the wrap-aware visual row of the target line at the mouse's screen Y.
  const visualRow = canvasEditorVisualRowUpTo(source, targetLine);
  const scrollTop = editRect.top + visualRow * lineHeight - clickY;
  editor.scrollTop = Math.max(0, scrollTop);
}

// Source line (0-based) of the given char offset in the markdown source.
function sourceLineAtOffset(source, offset) {
  let line = 0;
  for (let i = 0; i < offset && i < source.length; i++) {
    if (source.charCodeAt(i) === 10) line++;
  }
  return line;
}

// After switching back to the rendered markdown view, scroll it so the source content
// under the caret stays roughly at the same screen position (mirror of scrollCanvasToSourceLine):
// the caret's line is mapped to the block containing it and the block's fractional position
// is aligned at the caret's former screen Y. Falls back to leaving the view at its default scroll.
function restoreCanvasViewScroll(source, caretOffset, editRect, editScrollTop) {
  const view = selectors.canvasMarkdownView;
  const editor = selectors.canvasEditor;
  if (!view || !editor || view.hidden || !source) return;
  const lineHeight = parseFloat(getComputedStyle(editor).lineHeight) || 20;
  const caretLine = sourceLineAtOffset(source, caretOffset);
  const blocks = view.children;
  let target = null;
  for (let i = blocks.length - 1; i >= 0; i--) {
    const start = Number(blocks[i].getAttribute("data-srcline"));
    if (Number.isFinite(start) && start <= caretLine) {
      const end = Number(blocks[i].getAttribute("data-srcline-end"));
      target = { el: blocks[i], start, end: Number.isFinite(end) ? end : start + 1 };
      break;
    }
  }
  if (!target) return;
  const span = Math.max(1, target.end - target.start);
  const frac = Math.min(1, Math.max(0, (caretLine - target.start) / span));
  const caretScreenY = editRect.top + caretLine * lineHeight - editScrollTop;
  const viewRect = view.getBoundingClientRect();
  const rect = target.el.getBoundingClientRect();
  const blockYInContent = rect.top - viewRect.top + view.scrollTop;
  const contentPoint = blockYInContent + frac * rect.height;
  view.scrollTop = Math.max(0, viewRect.top + contentPoint - caretScreenY);
}

function setCanvasValue(markdown) {
  state.canvasMarkdown = markdown || "";
  if (selectors.canvasEditor && selectors.canvasEditor.value !== state.canvasMarkdown) {
    selectors.canvasEditor.value = state.canvasMarkdown;
  }
  if (!canvasEditMode) {
    renderCanvasView();
    // On a fresh render (e.g. after page reload or an AI redraw) show the rendered
    // markdown when there is content; an empty canvas stays as the editable textarea.
    const hasContent = state.canvasMarkdown.trim();
    if (selectors.canvasEditor && selectors.canvasMarkdownView) {
      selectors.canvasEditor.hidden = hasContent;
      selectors.canvasMarkdownView.hidden = !hasContent;
    }
  }
  autosizeCanvasToContent();
}

function applyCanvasState(payload) {
  if (!payload) {
    return;
  }
  if (Object.prototype.hasOwnProperty.call(payload, "canvas_markdown")) {
    setCanvasValue(payload.canvas_markdown ?? "");
  }
  if (Object.prototype.hasOwnProperty.call(payload, "linked_document")) {
    setLinkedDocument(payload.linked_document);
  }
  updateCanvasLinkedDocumentLabel();
  updateCanvasLayout();
}

function setCanvasDirty(dirty) {
  canvasDirty = dirty;
  if (!dirty && canvasSaveErrorVisible) {
    canvasSaveErrorVisible = false;
    updateBeforeUnloadHandler();
  }
}

function updateBeforeUnloadHandler() {
  if (canvasDirty) {
    window.addEventListener("beforeunload", handleBeforeUnload);
  } else if (canvasSaveErrorVisible) {
    // Keep the handler while an error alert is visible
    window.addEventListener("beforeunload", handleBeforeUnload);
  } else {
    window.removeEventListener("beforeunload", handleBeforeUnload);
  }
}

function handleBeforeUnload(event) {
  event.preventDefault();
  // Some browsers require setting returnValue
  event.returnValue = "";
  return "";
}

async function saveCanvasNow(markdownOverride, forceOverwrite = false) {
  if (!state.conversationId) {
    return;
  }
  // While a chat/AI request is in flight, an AI canvas write may have advanced the server
  // timestamp past our base; the base is resynced when the response arrives. Defer the save so
  // it doesn't falsely 409 against the user's own AI edit. A forceOverwrite (e.g. "keep mine")
  // always proceeds because it sends no base.
  if (state.loading && !forceOverwrite) {
    canvasSaveDeferredWhileLoading = true;
    return;
  }
  const markdown = markdownOverride ?? state.canvasMarkdown;
  let response;
  try {
    response = await putCanvas(markdown, forceOverwrite);
  } catch (error) {
    // Clear the autosave timer to prevent endless retry alerts when offline
    if (saveTimer) {
      clearTimeout(saveTimer);
      saveTimer = null;
    }
    if (error?.status === 409) {
      // Another session saved in the meantime → surface the conflict dialog.
      showCanvasConflictDialog(markdown, error.body);
      return;
    }
    if (!canvasSaveErrorVisible) {
      canvasSaveErrorVisible = true;
      alertAndLogError(error, "Failed to save canvas");
      canvasSaveErrorVisible = false;
    } else {
      logError("Failed to save canvas (alert already visible)", error);
    }
    return;
  }
  lastSavedCanvasMarkdown = markdown;
  canvasDirty = false;
  if (response?.canvas_updated_at) {
    baseCanvasUpdatedAt = response.canvas_updated_at;
  }
  if (canvasSaveErrorVisible) {
    canvasSaveErrorVisible = false;
  }
  updateBeforeUnloadHandler();
}

/**
 * PUT the canvas markdown, returning the parsed CanvasStateDto. On a conflict response
 * (409) it resolves the error object with {status, body} so the caller can show the dialog.
 */
async function putCanvas(markdown, forceOverwrite = false) {
  const token = getToken();
  if (!token) {
    throw new Error("Access token missing");
  }
  canvasSaveInFlight = true;
  try {
    const res = await fetch(`/api/conversations/${state.conversationId}/canvas`, {
      method: "PUT",
      headers: {
        "Content-Type": "application/json",
        "X-APP-TOKEN": token,
      },
      body: JSON.stringify({
        canvas_markdown: markdown,
        base_canvas_updated_at: forceOverwrite ? null : baseCanvasUpdatedAt,
      }),
    });
    if (res.status === 409) {
      let body = null;
      try {
        body = await res.json();
      } catch (_) {
        /* ignore */
      }
      const err = new Error("Canvas changed in another session");
      err.status = 409;
      err.body = body;
      throw err;
    }
    if (res.status === 401) {
      throw new Error("Unauthorized");
    }
    if (!res.ok) {
      throw new Error(`Request failed (${res.status})`);
    }
    const text = await res.text();
    return text ? JSON.parse(text) : null;
  } finally {
    canvasSaveInFlight = false;
  }
}

function scheduleCanvasSave() {
  if (!state.conversationId) {
    return;
  }
  setCanvasDirty(true);
  updateBeforeUnloadHandler();
  if (saveTimer) {
    clearTimeout(saveTimer);
  }
  saveTimer = setTimeout(() => {
    saveTimer = null;
    void saveCanvasNow();
  }, CANVAS_SAVE_DELAY_MS);
}

function handleCanvasInput() {
  if (!selectors.canvasEditor) return;
  state.canvasMarkdown = selectors.canvasEditor.value.slice(0, CANVAS_MAX_LENGTH);
  if (state.canvasMarkdown.length !== selectors.canvasEditor.value.length) {
    selectors.canvasEditor.value = state.canvasMarkdown;
  }
  state.canvasUndoMarkdown = null;
  state.canvasRedoMarkdown = null;
  updateUndoButton();
  scheduleCanvasSave();
}

function handleCanvasToggle(event) {
  event.preventDefault();
  setCanvasEnabled(!state.canvasEnabled);
}

function handleCanvasAiToggle(event) {
  event.preventDefault();
  state.canvasAiEditEnabled = !state.canvasAiEditEnabled;
  localStorage.setItem(CANVAS_AI_EDIT_KEY, state.canvasAiEditEnabled ? "true" : "false");
  updateCanvasToggles();
}

async function handleCanvasUndoClick() {
  if (state.canvasRedoMarkdown) {
    return handleCanvasRedo();
  }
  return handleCanvasUndo();
}

async function handleCanvasUndo() {
  if (!state.canvasUndoMarkdown) {
    return;
  }
  const previous = state.canvasUndoMarkdown;
  state.canvasUndoMarkdown = state.canvasRedoMarkdown;
  state.canvasRedoMarkdown = state.canvasMarkdown;
  updateUndoButton();
  setCanvasValue(previous);
  await saveCanvasNow(previous);
}

async function handleCanvasRedo() {
  if (!state.canvasRedoMarkdown) {
    return;
  }
  const redoValue = state.canvasRedoMarkdown;
  state.canvasRedoMarkdown = state.canvasUndoMarkdown;
  state.canvasUndoMarkdown = state.canvasMarkdown;
  updateUndoButton();
  setCanvasValue(redoValue);
  await saveCanvasNow(redoValue);
}

const CANVAS_READ_ID = "canvas";

function canvasReadAloudTarget() {
  const view = () => selectors.canvasMarkdownView;
  return {
    getRoot: view,
    getBody: view,
    scroll: (node) => node?.scrollIntoView?.({ block: "center", behavior: "smooth" }),
  };
}

function handleCanvasReadAloud() {
  const text = state.canvasMarkdown || "";
  toggleReadAloud(selectors.canvasReadBtn, CANVAS_READ_ID, text, canvasReadAloudTarget());
}

async function handleCanvasDictation() {
  if (!selectors.canvasEditor) {
    return;
  }
  await startDictationForTarget({
    input: selectors.canvasEditor,
    button: selectors.canvasDictateBtn,
  });
}

async function handleCanvasSave(event) {
  event.preventDefault();
  if (selectors.canvasEditor) {
    state.canvasMarkdown = selectors.canvasEditor.value;
  }
  await saveCanvasNow();
}

async function ensureProjectDocumentsLoaded() {
  const projectId = getCanvasProjectId();
  if (!projectId) {
    return { projectId: null, documents: [] };
  }
  await loadDocumentsForProject(projectId);
  return {
    projectId,
    documents: state.documentsByProject.get(projectId) || [],
  };
}

function getUploadSelectionMode() {
  return selectors.canvasUploadNewRadio?.checked ? "new" : "existing";
}

function updateCanvasUploadDialogUi() {
  const mode = getUploadSelectionMode();
  if (selectors.canvasUploadExistingSelect) {
    selectors.canvasUploadExistingSelect.disabled = mode !== "existing";
  }
  if (selectors.canvasUploadNewNameInput) {
    selectors.canvasUploadNewNameInput.disabled = mode !== "new";
  }
  const existingName =
    selectors.canvasUploadExistingSelect?.selectedOptions?.[0]?.textContent?.trim() || "the selected document";
  const newName = selectors.canvasUploadNewNameInput?.value?.trim() || "a new document";
  if (selectors.canvasUploadResultLabel) {
    selectors.canvasUploadResultLabel.textContent =
      mode === "new"
        ? `This conversation will be linked to: ${newName}`
        : `This conversation will be linked to: ${existingName}`;
  }
}

function populateCanvasUploadDialog(projectId, documents) {
  const project = getProjectById(projectId);
  if (selectors.canvasUploadProjectLabel) {
    selectors.canvasUploadProjectLabel.textContent = project ? `Project: ${project.name}` : "Project";
  }
  if (selectors.canvasUploadExistingSelect) {
    selectors.canvasUploadExistingSelect.innerHTML = "";
    documents.forEach((doc) => {
      const option = document.createElement("option");
      option.value = doc.id;
      option.textContent = doc.name;
      if (doc.id === state.canvasLinkedDocumentId) {
        option.selected = true;
      }
      selectors.canvasUploadExistingSelect.appendChild(option);
    });
  }
  const hasExistingDocuments = documents.length > 0;
  if (selectors.canvasUploadExistingRadio) {
    selectors.canvasUploadExistingRadio.disabled = !hasExistingDocuments;
  }
  if (selectors.canvasUploadExistingSelect) {
    selectors.canvasUploadExistingSelect.disabled = !hasExistingDocuments;
  }
  if (selectors.canvasUploadNewRadio && selectors.canvasUploadExistingRadio) {
    if (state.canvasLinkedDocumentId && hasExistingDocuments) {
      selectors.canvasUploadExistingRadio.checked = true;
      selectors.canvasUploadNewRadio.checked = false;
    } else if (hasExistingDocuments) {
      selectors.canvasUploadExistingRadio.checked = true;
      selectors.canvasUploadNewRadio.checked = false;
    } else {
      selectors.canvasUploadExistingRadio.checked = false;
      selectors.canvasUploadNewRadio.checked = true;
    }
  }
  if (selectors.canvasUploadNewNameInput && !selectors.canvasUploadNewNameInput.value.trim()) {
    selectors.canvasUploadNewNameInput.value = state.canvasLinkedDocumentName || defaultCanvasDocumentName();
  }
  updateCanvasUploadDialogUi();
}

async function handleCanvasUploadOpen() {
  if (!state.conversationId) {
    alert("Select a conversation first.");
    return;
  }
  try {
    const { projectId, documents } = await ensureProjectDocumentsLoaded();
    if (!projectId) {
      alert("Select a project first.");
      return;
    }
    populateCanvasUploadDialog(projectId, documents);
    getCanvasUploadModal()?.show();
  } catch (error) {
    alertAndLogError(error, "Failed to load project documents");
  }
}

async function submitCanvasUpload(event) {
  event.preventDefault();
  if (!state.conversationId) {
    return;
  }
  const mode = getUploadSelectionMode();
  const body = {};
  if (mode === "new") {
    const newDocumentName = selectors.canvasUploadNewNameInput?.value?.trim() || "";
    if (!newDocumentName) {
      alert("Enter a document name.");
      return;
    }
    body.new_document_name = newDocumentName;
  } else {
    const documentId = selectors.canvasUploadExistingSelect?.value || "";
    if (!documentId) {
      alert("Select a document.");
      return;
    }
    body.document_id = documentId;
  }
  const button = selectors.canvasUploadConfirmBtn;
  if (button) {
    button.disabled = true;
    button.textContent = "Uploading...";
  }
  try {
    const payload = await apiRequest(`/conversations/${state.conversationId}/canvas/upload`, {
      method: "POST",
      body: JSON.stringify(body),
    });
    applyCanvasState(payload);
    const projectId = getCanvasProjectId();
    if (projectId) {
      await loadDocumentsForProject(projectId);
    }
    getCanvasUploadModal()?.hide();
  } catch (error) {
    alertAndLogError(error, "Failed to upload canvas to the document store");
  } finally {
    if (button) {
      button.disabled = false;
      button.textContent = "Upload";
    }
  }
}

async function handleCanvasHistoryOpen() {
  if (!state.conversationId) {
    return;
  }
  try {
    const versions = await apiRequest(`/conversations/${state.conversationId}/canvas/versions`);
    renderCanvasHistory(versions || []);
    getCanvasHistoryModal()?.show();
  } catch (error) {
    alertAndLogError(error, "Failed to load canvas history");
  }
}

function renderCanvasHistory(versions) {
  const list = selectors.canvasHistoryList;
  const empty = selectors.canvasHistoryEmpty;
  if (!list) {
    return;
  }
  list.innerHTML = "";
  if (empty) {
    empty.hidden = versions.length > 0;
  }
  versions.forEach((version) => {
    const card = document.createElement("div");
    card.className = "border rounded p-2 canvas-history-item";
    card.dataset.canvasVersion = String(version.version);

    const header = document.createElement("div");
    header.className = "d-flex justify-content-between align-items-center gap-2 flex-wrap mb-1";
    const title = document.createElement("span");
    title.className = "fw-semibold small";
    title.textContent = `Version ${version.version}`;
    const by = document.createElement("span");
    by.className = "text-muted small";
    by.textContent = version.updated_by === "user" ? "you" : version.updated_by;
    const time = document.createElement("span");
    time.className = "text-muted small";
    time.textContent = version.updated_at ? ` · ${version.updated_at}` : "";
    by.append(time);

    const actions = document.createElement("div");
    actions.className = "d-flex gap-1";
    const previewBtn = document.createElement("button");
    previewBtn.type = "button";
    previewBtn.className = "btn btn-sm btn-outline-secondary";
    previewBtn.textContent = "Preview";
    const restoreBtn = document.createElement("button");
    restoreBtn.type = "button";
    restoreBtn.className = "btn btn-sm btn-outline-primary";
    restoreBtn.textContent = "Restore";
    restoreBtn.title = "Replace the current canvas with this version";
    actions.append(previewBtn, restoreBtn);

    const labelEl = document.createElement("span");
    labelEl.className = "small canvas-history-label";
    labelEl.title = "Double-click to edit the label";
    renderCanvasVersionLabel(labelEl, version.label);
    labelEl.addEventListener("dblclick", () => startCanvasVersionLabelEdit(version, labelEl));

    header.append(title, labelEl, by, actions);
    card.appendChild(header);

    const body = document.createElement("div");
    body.className = "small text-body canvas-history-body";
    body.dataset.markdown = version.canvas_markdown || "";
    body.hidden = true;
    body.textContent = version.canvas_markdown || "";
    card.appendChild(body);

    previewBtn.addEventListener("click", () => {
      body.hidden = !body.hidden;
      previewBtn.classList.toggle("active", !body.hidden);
    });
    restoreBtn.addEventListener("click", () => restoreCanvasVersion(version.version));

    list.appendChild(card);
  });
}

function renderCanvasVersionLabel(labelEl, label) {
  if (label) {
    labelEl.textContent = label;
    labelEl.classList.remove("text-muted", "fst-italic");
  } else {
    labelEl.textContent = "(double-click to label)";
    labelEl.classList.add("text-muted", "fst-italic");
  }
}

function startCanvasVersionLabelEdit(version, labelEl) {
  const input = document.createElement("input");
  input.type = "text";
  input.className = "form-control form-control-sm canvas-history-label-input";
  input.maxLength = 200;
  input.placeholder = "Label";
  input.value = version.label || "";
  labelEl.replaceWith(input);
  input.focus();
  input.select();

  let saving = false;
  let finished = false;
  const finish = () => {
    finished = true;
    if (input.isConnected) {
      input.replaceWith(labelEl);
    }
  };
  const cancel = () => {
    if (!saving && !finished) {
      finish();
    }
  };
  const save = async () => {
    if (saving || finished) {
      return;
    }
    const label = input.value.trim();
    if (label === (version.label || "")) {
      cancel();
      return;
    }
    saving = true;
    try {
      const updated = await apiRequest(
        `/conversations/${state.conversationId}/canvas/versions/${version.version}/label`,
        { method: "PUT", body: JSON.stringify({ label }) }
      );
      version.label = updated.label || null;
    } catch (error) {
      alertAndLogError(error, "Failed to save canvas history label");
    } finally {
      renderCanvasVersionLabel(labelEl, version.label);
      finish();
    }
  };
  input.addEventListener("keydown", (event) => {
    if (event.key === "Enter") {
      event.preventDefault();
      save();
    } else if (event.key === "Escape") {
      event.preventDefault();
      cancel();
    }
  });
  input.addEventListener("blur", cancel);
}

async function restoreCanvasVersion(version) {
  if (!state.conversationId) {
    return;
  }
  const modal = getCanvasHistoryModal();
  if (!window.confirm(`Restore canvas to version ${version}? This replaces the current canvas content.`)) {
    return;
  }
  try {
    const payload = await apiRequest(
      `/conversations/${state.conversationId}/canvas/versions/${version}/restore`,
      { method: "POST" }
    );
    applyCanvasState(payload);
    // The restore already saved this content server-side, so nothing is dirty.
    lastSavedCanvasMarkdown = state.canvasMarkdown;
    setCanvasDirty(false);
    if (modal) {
      modal.hide();
    }
  } catch (error) {
    alertAndLogError(error, "Failed to restore canvas version");
  }
}

async function clearCanvasHistory() {
  if (!state.conversationId) {
    return;
  }
  if (!window.confirm("Delete all recorded canvas versions? This cannot be undone.")) {
    return;
  }
  try {
    await apiRequest(`/conversations/${state.conversationId}/canvas/versions`, { method: "DELETE" });
    renderCanvasHistory([]);
  } catch (error) {
    alertAndLogError(error, "Failed to clear canvas history");
  }
}

async function updateCanvasDownloadPreview() {
  const projectId = getCanvasProjectId();
  const documentId = selectors.canvasDownloadSelect?.value || "";
  if (!projectId || !documentId || !selectors.canvasDownloadPreview) {
    return;
  }
  selectors.canvasDownloadPreview.value = "Loading preview...";
  try {
    const detail = await apiRequest(`/projects/${encodeURIComponent(projectId)}/documents/${encodeURIComponent(documentId)}`);
    selectors.canvasDownloadPreview.value = detail.content || "";
  } catch (error) {
    selectors.canvasDownloadPreview.value = "";
    alertAndLogError(error, "Failed to load document preview");
  }
}

function populateCanvasDownloadDialog(projectId, documents) {
  const project = getProjectById(projectId);
  if (selectors.canvasDownloadProjectLabel) {
    selectors.canvasDownloadProjectLabel.textContent = project ? `Project: ${project.name}` : "Project";
  }
  if (selectors.canvasDownloadSelect) {
    selectors.canvasDownloadSelect.innerHTML = "";
    documents.forEach((doc) => {
      const option = document.createElement("option");
      option.value = doc.id;
      option.textContent = doc.name;
      if (doc.id === state.canvasLinkedDocumentId) {
        option.selected = true;
      }
      selectors.canvasDownloadSelect.appendChild(option);
    });
  }
}

async function handleCanvasDownloadOpen() {
  if (!state.conversationId) {
    alert("Select a conversation first.");
    return;
  }
  try {
    const { projectId, documents } = await ensureProjectDocumentsLoaded();
    if (!documents.length) {
      alert("This project has no documents yet.");
      return;
    }
    populateCanvasDownloadDialog(projectId, documents);
    await updateCanvasDownloadPreview();
    getCanvasDownloadModal()?.show();
  } catch (error) {
    alertAndLogError(error, "Failed to load project documents");
  }
}

function handleCanvasPrint() {
  const markdown = state.canvasMarkdown || "";
  const bodyHtml = markdownToSafeHtml(markdown);

  const printWindow = window.open("", "_blank", "width=800,height=1000");
  if (!printWindow) {
    alert("Popup blocked. Please allow popups for the canvas print feature.");
    return;
  }
  printWindow.document.open();
  printWindow.document.write(
    "<!doctype html><html lang='en'><head><meta charset='utf-8'>" +
      "<title>Canvas</title>" +
      "<style>" +
      "body{font-family:-apple-system,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;" +
      "color:#1a202c;line-height:1.6;margin:2cm;max-width:960px;}" +
      "h1,h2,h3,h4,h5,h6{line-height:1.25;margin:1.2em 0 0.5em;}" +
      "h1{font-size:1.8em;border-bottom:1px solid #e2e8f0;padding-bottom:0.3em;}" +
      "p{margin:0.6em 0;}a{color:#2563eb;}" +
      "pre{background:#f7fafc;border:1px solid #e2e8f0;border-radius:6px;" +
      "padding:0.75rem;overflow-x:auto;white-space:pre-wrap;word-break:break-word;}" +
      "code{background:#f7fafc;border-radius:4px;padding:0.1em 0.3em;}" +
      "pre code{padding:0;background:transparent;}" +
      "blockquote{border-left:4px solid #cbd5e1;margin:0.8em 0;padding-left:1em;color:#475569;}" +
      "table{border-collapse:collapse;width:100%;margin:0.8em 0;}" +
      "th,td{border:1px solid #cbd5e1;padding:6px 10px;text-align:left;}" +
      "th{background:#f1f5f9;}ul,ol{margin:0.6em 0;padding-left:1.6em;}" +
      "hr{border:none;border-top:1px solid #e2e8f0;margin:1.2em 0;}" +
      "a,button,input,textarea{-webkit-print-color-adjust:exact;}" +
      "@media print{body{margin:1.5cm;}}" +
      "</style></head><body>" +
      bodyHtml +
      "</body></html>"
  );
  printWindow.document.close();
  printWindow.focus();
  // Trigger the browser print dialog; close the temporary window afterwards.
  printWindow.onafterprint = () => printWindow.close();
  printWindow.print();
}

async function submitCanvasDownload(event) {
  event.preventDefault();
  if (!state.conversationId) {
    return;
  }
  const documentId = selectors.canvasDownloadSelect?.value || "";
  if (!documentId) {
    alert("Select a document.");
    return;
  }
  const button = selectors.canvasDownloadConfirmBtn;
  if (button) {
    button.disabled = true;
    button.textContent = "Loading...";
  }
  try {
    const payload = await apiRequest(`/conversations/${state.conversationId}/canvas/load`, {
      method: "POST",
      body: JSON.stringify({ document_id: documentId }),
    });
    applyCanvasState(payload);
    setCanvasEnabled(Boolean(state.canvasMarkdown.trim()));
    getCanvasDownloadModal()?.hide();
  } catch (error) {
    alertAndLogError(error, "Failed to load document into canvas");
  } finally {
    if (button) {
      button.disabled = false;
      button.textContent = "Load";
    }
  }
}

function initializeCanvasHeightControl() {
  const splitter = selectors.canvasHeightSplitter;
  if (!splitter || !selectors.canvasEditor) return;
  let dragging = false;
  let pointerId = null;
  let startY = 0;
  let startHeight = 0;
  const stopDragging = () => {
    if (!dragging) return;
    dragging = false;
    pointerId = null;
    document.body.classList.remove("resizing-canvas-height");
  };
  splitter.addEventListener("pointerdown", (event) => {
    if (event.button !== 0 && event.pointerType !== "touch") return;
    if (!state.canvasEnabled) return;
    dragging = true;
    pointerId = event.pointerId;
    startY = event.clientY;
    startHeight = canvasHeightPx ?? canvasMaxHeightPx();
    splitter.setPointerCapture(pointerId);
    document.body.classList.add("resizing-canvas-height");
    event.preventDefault();
  });
  splitter.addEventListener("pointermove", (event) => {
    if (!dragging || event.pointerId !== pointerId) return;
    const max = canvasMaxHeightPx();
    const next = Math.max(CANVAS_MIN_HEIGHT_PX, Math.min(startHeight + (event.clientY - startY), max));
    canvasHeightPx = next;
    applyCanvasSize();
  });
  splitter.addEventListener("pointerup", (event) => {
    if (event.pointerId !== pointerId) return;
    stopDragging();
  });
  splitter.addEventListener("pointercancel", stopDragging);
}

export function initializeCanvasUi() {
  if (!state.conversationId && !state.canvasMarkdown) {
    setCanvasEnabled(false, { persist: false });
  }
  updateCanvasLayout();
  updateCanvasToggles();
  updateUndoButton();
  updateCanvasStickyState();
  updateCanvasLinkedDocumentLabel();
  initializeCanvasSplitter();
  initializeCanvasHeightControl();
  ensureCanvasInitialHeight();

  selectors.canvasEditor?.addEventListener("focus", showCanvasEditMode);
  // Switch back to rendered markdown only after the editor has blurred AND the
  // pointer has stayed outside the textarea for 3 s (so a user reading their
  // text with the mouse still over it isn't yanked to the rendered view).
  const armCanvasViewCountdown = () => {
    // Still focused -> don't arm (the user is actively editing).
    if (document.activeElement === selectors.canvasEditor) return;
    if (canvasViewCountdown) clearTimeout(canvasViewCountdown);
    canvasViewCountdown = setTimeout(() => {
      canvasViewCountdown = null;
      showCanvasViewMode();
    }, 3000);
  };
  selectors.canvasEditor?.addEventListener("blur", () => {
    // Only start the clock once the pointer is outside the textarea too; if it is
    // still over the textarea, pointerleave will arm it when it leaves.
    if (!canvasPointerInside) armCanvasViewCountdown();
  });
  selectors.canvasEditor?.addEventListener("pointerleave", () => {
    canvasPointerInside = false;
    armCanvasViewCountdown();
  });
  // Pointer back over the textarea pauses the countdown until it leaves again.
  selectors.canvasEditor?.addEventListener("pointerenter", () => {
    canvasPointerInside = true;
    if (canvasViewCountdown) {
      clearTimeout(canvasViewCountdown);
      canvasViewCountdown = null;
    }
  });
  // The rendered markdown becomes an editable textarea only on double-click, so a
  // single click can be used to select/copy text without yanking the view into the
  // editor. (Single click or focusing the view does NOT enter edit mode.)
  selectors.canvasReadBtn?.addEventListener("click", handleCanvasReadAloud);
  selectors.canvasMarkdownView?.addEventListener("click", (event) =>
    continueReadAloudFromClick(event, CANVAS_READ_ID, selectors.canvasMarkdownView)
  );
  selectors.canvasMarkdownView?.addEventListener("dblclick", (event) => {
    const block = event.target?.closest?.("[data-srcline]");
    const line = block ? Number(block.getAttribute("data-srcline")) : NaN;
    const endLine = block ? Number(block.getAttribute("data-srcline-end")) : NaN;
    showCanvasEditMode();
    if (Number.isFinite(line)) scrollCanvasToSourceLine(line, endLine, event.clientY, block);
  });

  if (canvasVisibilityObserver) {
    canvasVisibilityObserver.disconnect();
    canvasVisibilityObserver = null;
  }
  if ("IntersectionObserver" in window && selectors.canvasPanel && selectors.canvasHeader) {
    canvasVisibilityObserver = new IntersectionObserver(
      (entries) => {
        const entry = entries[0];
        canvasPanelVisible = !!entry?.isIntersecting;
        updateCanvasStickyState();
      },
      { root: null, threshold: 0 }
    );
    canvasVisibilityObserver.observe(selectors.canvasPanel);
  } else {
    canvasPanelVisible = true;
  }

  selectors.canvasToggle?.addEventListener("click", handleCanvasToggle);
  selectors.canvasAiToggle?.addEventListener("click", handleCanvasAiToggle);
  selectors.canvasUndoBtn?.addEventListener("click", handleCanvasUndoClick);
  selectors.canvasSaveBtn?.addEventListener("click", handleCanvasSave);
  selectors.canvasUploadBtn?.addEventListener("click", handleCanvasUploadOpen);
  selectors.canvasDownloadBtn?.addEventListener("click", handleCanvasDownloadOpen);
  selectors.canvasPrintBtn?.addEventListener("click", handleCanvasPrint);
  selectors.canvasHistoryBtn?.addEventListener("click", handleCanvasHistoryOpen);
  selectors.canvasHistoryClearBtn?.addEventListener("click", clearCanvasHistory);
  selectors.canvasConflictKeepBtn?.addEventListener("click", () => resolveCanvasConflict("keep"));
  selectors.canvasConflictLoadBtn?.addEventListener("click", () => resolveCanvasConflict("load"));
  selectors.canvasConflictHistoryBtn?.addEventListener("click", () => resolveCanvasConflict("history"));
  selectors.canvasConflictModal?.addEventListener("hidden.bs.modal", () => {
    canvasConflictData = null;
    hideCanvasConflictDialog();
  });
  selectors.canvasEditor?.addEventListener("input", handleCanvasInput);
  selectors.canvasDictateBtn?.addEventListener("click", handleCanvasDictation);
  selectors.canvasUploadForm?.addEventListener("submit", submitCanvasUpload);
  selectors.canvasDownloadForm?.addEventListener("submit", submitCanvasDownload);
  selectors.canvasUploadExistingRadio?.addEventListener("change", updateCanvasUploadDialogUi);
  selectors.canvasUploadNewRadio?.addEventListener("change", updateCanvasUploadDialogUi);
  selectors.canvasUploadExistingSelect?.addEventListener("change", updateCanvasUploadDialogUi);
  selectors.canvasUploadNewNameInput?.addEventListener("input", updateCanvasUploadDialogUi);
  selectors.canvasDownloadSelect?.addEventListener("change", updateCanvasDownloadPreview);
  setupMaximizeEditor(selectors.maximizeCanvasBtn, selectors.canvasEditor, {
    title: "Canvas (Markdown)",
    viewMode: () => !canvasEditMode,
    renderView: (value) => (value ? markdownToSafeHtml(value) : ""),
  });
  registerCanvasVisibilityCheck();
}

// ---- Cross-session conflict detection --------------------------------------
// Tracks the latest server canvas state received via a 409, for the conflict dialog.
let canvasConflictData = null;

// The minimum time a tab must have been hidden before we treat returning to it as
// "possibly changed elsewhere" and re-check the server version.
const CANVAS_VISIBILITY_CHECK_DELAY_MS = 10000;
let canvasLastVisibilityCheck = null;

function registerCanvasVisibilityCheck() {
  const check = () => {
    void checkCanvasForExternalChanges();
  };
  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) {
      check();
    }
  });
  // Re-check only when the window genuinely regains focus after the document had been
  // hidden; while the user keeps typing/clicking the canvas, a plain focus event must not
  // race an in-flight autosave and falsely trigger the conflict dialog.
  window.addEventListener("focus", () => {
    if (document.hidden) {
      check();
    }
  });
}

/**
 * When the page becomes visible again after a long hidden period (tab switch back or
 * browser restore), re-fetch the conversation. If the canvas changed elsewhere, update
 * it: silently if there are no unsaved local edits, otherwise surface the conflict dialog.
 */
async function checkCanvasForExternalChanges() {
  if (!state.conversationId || !state.canvasEnabled) {
    return;
  }
  // A save of our own is in flight: the server may already have committed it while
  // baseCanvasUpdatedAt is still the old value, so a check now would misread our own
  // write as a foreign change and falsely pop the conflict dialog.
  if (canvasSaveInFlight) {
    return;
  }
  const now = Date.now();
  if (canvasLastVisibilityCheck && now - canvasLastVisibilityCheck < CANVAS_VISIBILITY_CHECK_DELAY_MS) {
    return;
  }
  canvasLastVisibilityCheck = now;
  const hasUnsaved = canvasDirty || (state.canvasMarkdown !== lastSavedCanvasMarkdown);
  let serverCanvasUpdatedAt = null;
  let serverMarkdown = null;
  try {
    const conversation = await apiRequest(`/conversations/${state.conversationId}`);
    serverCanvasUpdatedAt = conversation?.canvas_updated_at || null;
    serverMarkdown = conversation?.canvas_markdown || "";
  } catch (error) {
    logError("Failed to refresh canvas for external changes", error);
    return;
  }
  if (serverCanvasUpdatedAt === baseCanvasUpdatedAt) {
    // Nothing changed elsewhere.
    return;
  }
  if (hasUnsaved) {
    // Local edits exist → let the user decide; do not clobber them.
    showCanvasConflictDialog(state.canvasMarkdown, {
      canvas_markdown: serverMarkdown,
      canvas_updated_at: serverCanvasUpdatedAt,
    });
    return;
  }
  // No unsaved edits → silently adopt the external change.
  adoptServerCanvas(serverMarkdown, serverCanvasUpdatedAt);
}

/** Applies a server-provided canvas to the editor without treating it as a local edit. */
function adoptServerCanvas(markdown, updatedAt) {
  state.canvasUndoMarkdown = null;
  state.canvasRedoMarkdown = null;
  setCanvasValue(markdown);
  lastSavedCanvasMarkdown = markdown;
  baseCanvasUpdatedAt = updatedAt || null;
  setCanvasDirty(false);
  updateUndoButton();
  updateBeforeUnloadHandler();
}

function showCanvasConflictDialog(localMarkdown, serverState) {
  canvasConflictData = {
    localMarkdown,
    serverMarkdown: serverState?.canvas_markdown ?? "",
    serverUpdatedAt: serverState?.canvas_updated_at ?? null,
    serverUpdatedBy: serverState?.canvas_updated_by ?? null,
  };
  const modal = getCanvasConflictModal();
  modal?.show();
}

function getCanvasConflictModal() {
  if (!selectors.canvasConflictModal || !window.bootstrap?.Modal) {
    return null;
  }
  if (!modalRefs.canvasConflict) {
    modalRefs.canvasConflict = new window.bootstrap.Modal(selectors.canvasConflictModal);
  }
  return modalRefs.canvasConflict;
}

function hideCanvasConflictDialog() {
  getCanvasConflictModal()?.hide();
}

async function resolveCanvasConflict(action) {
  const data = canvasConflictData;
  if (!data) {
    hideCanvasConflictDialog();
    return;
  }
  if (action === "keep") {
    // Overwrite with our local version; the other session's version stays in history.
    await saveCanvasNow(data.localMarkdown, true);
    hideCanvasConflictDialog();
  } else if (action === "load") {
    adoptServerCanvas(data.serverMarkdown, data.serverUpdatedAt);
    hideCanvasConflictDialog();
  } else if (action === "history") {
    hideCanvasConflictDialog();
    await handleCanvasHistoryOpen();
  }
}

export function loadCanvasFromConversation(conversation) {
  const markdown = conversation?.canvas_markdown || "";
  if (saveTimer) {
    clearTimeout(saveTimer);
    saveTimer = null;
  }
  lastSavedCanvasMarkdown = markdown;
  baseCanvasUpdatedAt = conversation?.canvas_updated_at || null;
  setCanvasEnabled(Boolean(markdown.trim()));
  setCanvasValue(markdown);
  setLinkedDocument(conversation?.linked_document);
  state.canvasUndoMarkdown = null;
  state.canvasRedoMarkdown = null;
  updateUndoButton();
  updateCanvasLinkedDocumentLabel();
  setCanvasDirty(false);
  updateBeforeUnloadHandler();
}

export function resetCanvasForNewConversation() {
  if (saveTimer) {
    clearTimeout(saveTimer);
    saveTimer = null;
  }
  lastSavedCanvasMarkdown = "";
  baseCanvasUpdatedAt = null;
  setCanvasEnabled(false);
  setCanvasValue("");
  setLinkedDocument(null);
  state.canvasUndoMarkdown = null;
  state.canvasRedoMarkdown = null;
  updateUndoButton();
  updateCanvasLinkedDocumentLabel();
  setCanvasDirty(false);
  updateBeforeUnloadHandler();
}

export function applyCanvasFromChatResponse(payload) {
  const markdown = payload?.canvas_markdown ?? "";
  const updatedBy = payload?.canvas_updated_by ?? null;
  if (markdown !== state.canvasMarkdown) {
    if (updatedBy === "assistant") {
      state.canvasUndoMarkdown = state.canvasMarkdown;
    } else {
      state.canvasUndoMarkdown = null;
    }
    state.canvasRedoMarkdown = null;
    setCanvasValue(markdown);
    updateUndoButton();
  }
  // The AI may have written the canvas during this response (last-write-wins),
  // bumping canvas_updated_at server-side. Resync our base so the next user
  // autosave doesn't falsely conflict against the AI's own write.
  if (payload?.canvas_updated_at ?? null) {
    baseCanvasUpdatedAt = payload.canvas_updated_at;
  }
  // The AI's content is now both in the editor and persisted server-side, so it must not count
  // as "unsaved local edits" (that would let checkCanvasForExternalChanges show a false dialog).
  if (Object.prototype.hasOwnProperty.call(payload || {}, "canvas_markdown")) {
    lastSavedCanvasMarkdown = payload.canvas_markdown || "";
  }
  // Flush an autosave that was deferred while this chat request ran, now that the base has been
  // resynced past the AI's write. setTimeout(0) lets sendChatMessage's finally clear state.loading
  // first so the deferred save isn't re-deferred; it saves the merged local content on top.
  if (canvasSaveDeferredWhileLoading) {
    canvasSaveDeferredWhileLoading = false;
    setTimeout(() => {
      if (state.conversationId && !state.loading) {
        void saveCanvasNow();
      }
    }, 0);
  }
  if (Object.prototype.hasOwnProperty.call(payload || {}, "linked_document")) {
    setLinkedDocument(payload.linked_document);
    updateCanvasLinkedDocumentLabel();
  }
  updateCanvasLayout();
}
