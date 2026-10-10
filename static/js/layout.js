import { selectors } from "./selectors.js";

const SIDEBAR_WIDTH_KEY = "minichatgpt_sidebar_width";
const SIDEBAR_COLLAPSED_KEY = "minichatgpt_sidebar_collapsed";
const FLOATING_TOOLBAR_STATE_KEY = "minichatgpt_floating_toolbar_state";
const FLOATING_TOOLBAR_POSITION_KEY = "minichatgpt_floating_toolbar_position";
const FLOATING_TOOLBAR_COLLAPSED_KEY = "minichatgpt_floating_toolbar_collapsed";
const DEFAULT_SIDEBAR_WIDTH = 360;
const MIN_SIDEBAR_WIDTH = 240;
const MAX_SIDEBAR_WIDTH = 640;
const KEYBOARD_STEP = 20;
const FLOATING_TOOLBAR_MARGIN = 12;

function clampSidebarWidth(width) {
  const layoutWidth = selectors.chatLayout?.clientWidth || MAX_SIDEBAR_WIDTH;
  const maxWidth = Math.min(MAX_SIDEBAR_WIDTH, Math.max(MIN_SIDEBAR_WIDTH, layoutWidth - 320));
  return Math.min(Math.max(width, MIN_SIDEBAR_WIDTH), maxWidth);
}

export function initializeSidebarLayout() {
  if (!selectors.chatLayout || !selectors.chatSidebar || !selectors.sidebarHandle || !selectors.toggleSidebarBtn) {
    return;
  }

  const floatingToolbar = document.querySelector(".floating-sidebar-toolbar");
  const floatingHandle = selectors.floatingSidebarHandle;

  const storedWidth = Number.parseInt(localStorage.getItem(SIDEBAR_WIDTH_KEY) || "", 10);
  let currentWidth = Number.isFinite(storedWidth) ? storedWidth : DEFAULT_SIDEBAR_WIDTH;

  const applyWidth = (width) => {
    currentWidth = clampSidebarWidth(width);
    selectors.chatLayout.style.setProperty("--sidebar-width", `${currentWidth}px`);
    localStorage.setItem(SIDEBAR_WIDTH_KEY, String(currentWidth));
  };

  const setCollapsed = (collapsed) => {
    selectors.chatLayout.classList.toggle("sidebar-collapsed", collapsed);
    selectors.toggleSidebarBtn.textContent = collapsed ? "Show Sidebar" : "Hide Sidebar";
    selectors.toggleSidebarBtn.setAttribute("aria-expanded", collapsed ? "false" : "true");
    selectors.toggleSidebarBtn.setAttribute("aria-pressed", collapsed ? "true" : "false");
    localStorage.setItem(SIDEBAR_COLLAPSED_KEY, collapsed ? "true" : "false");
  };

  applyWidth(currentWidth);
  setCollapsed(localStorage.getItem(SIDEBAR_COLLAPSED_KEY) === "true");

  selectors.toggleSidebarBtn.addEventListener("click", () => {
    const nextCollapsed = !selectors.chatLayout.classList.contains("sidebar-collapsed");
    setCollapsed(nextCollapsed);
  });

  selectors.sidebarHandle.addEventListener("dblclick", () => {
    setCollapsed(true);
  });

  let dragging = false;
  let pointerId = null;
  let startX = 0;
  let startWidth = currentWidth;

  const stopDragging = () => {
    if (!dragging) {
      return;
    }
    dragging = false;
    pointerId = null;
    document.body.classList.remove("resizing-sidebar");
  };

  selectors.sidebarHandle.addEventListener("pointerdown", (event) => {
    if (event.button !== 0 && event.pointerType !== "touch") {
      return;
    }
    if (selectors.chatLayout.classList.contains("sidebar-collapsed")) {
      setCollapsed(false);
    }
    dragging = true;
    pointerId = event.pointerId;
    startX = event.clientX;
    startWidth = currentWidth;
    selectors.sidebarHandle.setPointerCapture(pointerId);
    document.body.classList.add("resizing-sidebar");
  });

  selectors.sidebarHandle.addEventListener("pointermove", (event) => {
    if (!dragging || event.pointerId !== pointerId) {
      return;
    }
    const delta = event.clientX - startX;
    applyWidth(startWidth + delta);
  });

  selectors.sidebarHandle.addEventListener("pointerup", (event) => {
    if (event.pointerId !== pointerId) {
      return;
    }
    stopDragging();
  });

  selectors.sidebarHandle.addEventListener("pointercancel", stopDragging);

  selectors.sidebarHandle.addEventListener("keydown", (event) => {
    if (event.key === "ArrowLeft") {
      event.preventDefault();
      if (selectors.chatLayout.classList.contains("sidebar-collapsed")) {
        setCollapsed(false);
      }
      applyWidth(currentWidth - KEYBOARD_STEP);
    }
    if (event.key === "ArrowRight") {
      event.preventDefault();
      if (selectors.chatLayout.classList.contains("sidebar-collapsed")) {
        setCollapsed(false);
      }
      applyWidth(currentWidth + KEYBOARD_STEP);
    }
    if (event.key === "Enter" || event.key === " ") {
      event.preventDefault();
      const nextCollapsed = !selectors.chatLayout.classList.contains("sidebar-collapsed");
      setCollapsed(nextCollapsed);
    }
  });

  window.addEventListener("resize", () => {
    applyWidth(currentWidth);
  });

  if (!floatingToolbar || !floatingHandle) {
    return;
  }

  function saveFloatingToolbarState(state) {
    try {
      localStorage.setItem(FLOATING_TOOLBAR_STATE_KEY, JSON.stringify(state));
    } catch (_) {
      // Ignore storage failures and fall back to in-memory behavior.
    }
  }

  function loadFloatingToolbarState() {
    try {
      const raw = localStorage.getItem(FLOATING_TOOLBAR_STATE_KEY);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (typeof parsed?.visible === "boolean") {
          return {
            visible: parsed.visible,
            x: Number.isFinite(parsed?.x) ? parsed.x : null,
            y: Number.isFinite(parsed?.y) ? parsed.y : null,
          };
        }
      }
    } catch (_) {
      // Fall through to legacy keys below.
    }
    const legacyPosition = loadFloatingToolbarPosition();
    return {
      visible: localStorage.getItem(FLOATING_TOOLBAR_COLLAPSED_KEY) !== "true",
      x: legacyPosition?.x ?? null,
      y: legacyPosition?.y ?? null,
    };
  }

  // The toolbar is positioned relative to the *visual* viewport - the part of
  // the screen the user actually sees. On desktop the two coincide, but on
  // Android Chrome the visual viewport scrolls and resizes as the on-screen
  // keyboard and URL bar appear/hide. A plain `position: fixed` element is only
  // anchored to the layout viewport, so it drifts as that chrome appears.
  // Keeping our anchor in visual-viewport coordinates and adding the visual
  // viewport's own offset when rendering keeps the bar glued to the screen,
  // where the user left it, instead of being dragged around by the browser.
  function visualViewportSize() {
    const vv = window.visualViewport;
    if (vv && vv.width > 0 && vv.height > 0) {
      return { width: vv.width, height: vv.height };
    }
    return { width: window.innerWidth, height: window.innerHeight };
  }

  function visualViewportOffset() {
    const vv = window.visualViewport;
    if (!vv) {
      return { left: 0, top: 0 };
    }
    const left = Number.isFinite(vv.offsetLeft) ? vv.offsetLeft : 0;
    const top = Number.isFinite(vv.offsetTop) ? vv.offsetTop : 0;
    return { left, top };
  }

  function clampFloatingToolbarPosition(x, y) {
    const toolbarWidth = floatingToolbar.offsetWidth || 0;
    const toolbarHeight = floatingToolbar.offsetHeight || 0;
    const { width, height } = visualViewportSize();
    const maxX = Math.max(FLOATING_TOOLBAR_MARGIN, width - toolbarWidth - FLOATING_TOOLBAR_MARGIN);
    const maxY = Math.max(FLOATING_TOOLBAR_MARGIN, height - toolbarHeight - FLOATING_TOOLBAR_MARGIN);
    return {
      x: Math.min(Math.max(x, FLOATING_TOOLBAR_MARGIN), maxX),
      y: Math.min(Math.max(y, FLOATING_TOOLBAR_MARGIN), maxY),
    };
  }

  let lastToolbarPosition = null;

  // `x`/`y` are clamped visual-viewport coordinates. When rendering we add the
  // visual viewport offset so the element tracks the visible area on Android.
  function applyFloatingToolbarPosition(x, y) {
    const next = clampFloatingToolbarPosition(x, y);
    lastToolbarPosition = next;
    const { left, top } = visualViewportOffset();
    floatingToolbar.style.left = `${next.x + left}px`;
    floatingToolbar.style.top = `${next.y + top}px`;
    localStorage.setItem(FLOATING_TOOLBAR_POSITION_KEY, JSON.stringify(next));
    const currentState = loadFloatingToolbarState();
    saveFloatingToolbarState({
      ...currentState,
      visible: !floatingToolbar.hidden,
      x: next.x,
      y: next.y,
    });
  }

  // Re-render the toolbar at its stored visual-viewport anchor. Whenever the
  // Android browser chrome (URL bar, on-screen keyboard) appears or hides, the
  // visual viewport scrolls/resizes and its offset changes; re-asserting here
  // re-glues the bar to the visible screen so it does not drift or get dragged
  // off by the scrolling chat. The stored anchor itself is untouched, so the
  // bar only moves when the user drags it by hand.
  function reassertToolbarPosition() {
    if (floatingToolbar.hidden || !lastToolbarPosition) {
      return;
    }
    applyFloatingToolbarPosition(lastToolbarPosition.x, lastToolbarPosition.y);
  }

  function loadFloatingToolbarPosition() {
    try {
      const raw = localStorage.getItem(FLOATING_TOOLBAR_POSITION_KEY);
      if (!raw) {
        return null;
      }
      const parsed = JSON.parse(raw);
      if (!Number.isFinite(parsed?.x) || !Number.isFinite(parsed?.y)) {
        return null;
      }
      return parsed;
    } catch (_) {
      return null;
    }
  }

  function setFloatingToolbarUi(isVisible) {
    floatingToolbar.classList.toggle("d-none", !isVisible);
    floatingToolbar.hidden = !isVisible;
    if (selectors.floatingSidebarToggleBtn) {
      selectors.floatingSidebarToggleBtn.textContent = "−";
      selectors.floatingSidebarToggleBtn.title = "Hide message navigation";
      selectors.floatingSidebarToggleBtn.setAttribute("aria-label", "Hide message navigation");
      selectors.floatingSidebarToggleBtn.setAttribute("aria-expanded", isVisible ? "true" : "false");
    }
    if (selectors.floatingSidebarRestoreBtn) {
      selectors.floatingSidebarRestoreBtn.textContent = isVisible ? "Hide Navbar" : "Show Navbar";
      selectors.floatingSidebarRestoreBtn.title = isVisible ? "Hide message navigation" : "Show message navigation";
      selectors.floatingSidebarRestoreBtn.setAttribute("aria-label", isVisible ? "Hide message navigation" : "Show message navigation");
      selectors.floatingSidebarRestoreBtn.setAttribute("aria-pressed", isVisible ? "true" : "false");
    }
  }

  function showFloatingToolbar() {
    setFloatingToolbarUi(true);
    const storedState = loadFloatingToolbarState();
    const storedPosition =
      Number.isFinite(storedState.x) && Number.isFinite(storedState.y)
        ? { x: storedState.x, y: storedState.y }
        : loadFloatingToolbarPosition();
    const defaultPosition = storedPosition || { x: 12, y: 84 };
    window.requestAnimationFrame(() => {
      applyFloatingToolbarPosition(defaultPosition.x, defaultPosition.y);
    });
    localStorage.setItem(FLOATING_TOOLBAR_COLLAPSED_KEY, "false");
    saveFloatingToolbarState({
      visible: true,
      x: defaultPosition.x,
      y: defaultPosition.y,
    });
  }

  function hideFloatingToolbar() {
    const rect = floatingToolbar.getBoundingClientRect();
    setFloatingToolbarUi(false);
    localStorage.setItem(FLOATING_TOOLBAR_COLLAPSED_KEY, "true");
    saveFloatingToolbarState({
      visible: false,
      x: Number.isFinite(rect.left) ? rect.left : null,
      y: Number.isFinite(rect.top) ? rect.top : null,
    });
  }

  if (!loadFloatingToolbarState().visible) {
    hideFloatingToolbar();
  } else {
    showFloatingToolbar();
  }

  let toolbarDragging = false;
  let toolbarPointerId = null;
  let toolbarOffsetX = 0;
  let toolbarOffsetY = 0;

  function stopToolbarDragging() {
    if (!toolbarDragging) {
      return;
    }
    toolbarDragging = false;
    toolbarPointerId = null;
    document.body.classList.remove("dragging-floating-toolbar");
  }

  floatingHandle.addEventListener("pointerdown", (event) => {
    if (event.button !== 0 && event.pointerType !== "touch") {
      return;
    }
    const rect = floatingToolbar.getBoundingClientRect();
    toolbarDragging = true;
    toolbarPointerId = event.pointerId;
    toolbarOffsetX = event.clientX - rect.left;
    toolbarOffsetY = event.clientY - rect.top;
    floatingHandle.setPointerCapture(toolbarPointerId);
    document.body.classList.add("dragging-floating-toolbar");
    event.preventDefault();
  });

  floatingHandle.addEventListener("pointermove", (event) => {
    if (!toolbarDragging || event.pointerId !== toolbarPointerId) {
      return;
    }
    applyFloatingToolbarPosition(event.clientX - toolbarOffsetX, event.clientY - toolbarOffsetY);
  });

  floatingHandle.addEventListener("pointerup", (event) => {
    if (event.pointerId !== toolbarPointerId) {
      return;
    }
    stopToolbarDragging();
  });

  floatingHandle.addEventListener("pointercancel", stopToolbarDragging);

  selectors.floatingSidebarToggleBtn?.addEventListener("click", () => {
    hideFloatingToolbar();
  });

  selectors.floatingSidebarRestoreBtn?.addEventListener("click", () => {
    if (floatingToolbar.hidden) {
      showFloatingToolbar();
      return;
    }
    hideFloatingToolbar();
  });

  window.addEventListener("resize", reassertToolbarPosition);
  window.addEventListener("scroll", reassertToolbarPosition, { passive: true });
  if (window.visualViewport) {
    window.visualViewport.addEventListener("scroll", reassertToolbarPosition, { passive: true });
    window.visualViewport.addEventListener("resize", reassertToolbarPosition);
  }
}
