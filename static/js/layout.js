import { selectors } from "./selectors.js";

const SIDEBAR_WIDTH_KEY = "minichatgpt_sidebar_width";
const SIDEBAR_COLLAPSED_KEY = "minichatgpt_sidebar_collapsed";
const DEFAULT_SIDEBAR_WIDTH = 360;
const MIN_SIDEBAR_WIDTH = 240;
const MAX_SIDEBAR_WIDTH = 640;
const KEYBOARD_STEP = 20;

function clampSidebarWidth(width) {
  const layoutWidth = selectors.chatLayout?.clientWidth || MAX_SIDEBAR_WIDTH;
  const maxWidth = Math.min(MAX_SIDEBAR_WIDTH, Math.max(MIN_SIDEBAR_WIDTH, layoutWidth - 320));
  return Math.min(Math.max(width, MIN_SIDEBAR_WIDTH), maxWidth);
}

export function initializeSidebarLayout() {
  if (!selectors.chatLayout || !selectors.chatSidebar || !selectors.sidebarHandle || !selectors.toggleSidebarBtn) {
    return;
  }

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
}
