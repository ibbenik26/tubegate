const DEFAULT_STATE = {
  coins: 0,
  secondsLeft: 0,
  rate: 10,
  pin: "1234",
  tasks: []
};

let state = { ...DEFAULT_STATE };
let overlayEl = null;
let badgeEl = null;
let timerId = null;

function isContextValid() {
  return typeof chrome !== "undefined" && chrome.runtime && !!chrome.runtime.id;
}

function loadState(cb) {
  if (!isContextValid()) {
    if (timerId) clearInterval(timerId);
    return;
  }
  try {
    chrome.storage.local.get(["tubegate"], (res) => {
      if (chrome.runtime.lastError) return;
      state = res.tubegate ? { ...DEFAULT_STATE, ...res.tubegate } : { ...DEFAULT_STATE };
      if (cb) cb();
    });
  } catch (e) {
    if (timerId) clearInterval(timerId);
  }
}

function saveState(cb) {
  if (!isContextValid()) return;
  try {
    chrome.storage.local.set({ tubegate: state }, () => {
      if (!chrome.runtime.lastError && cb) cb();
    });
  } catch (e) {}
}

function mountNode(node) {
  const root = document.documentElement || document.body;
  if (root) {
    root.appendChild(node);
  } else {
    window.addEventListener("DOMContentLoaded", () => {
      (document.documentElement || document.body).appendChild(node);
    }, { once: true });
  }
}

function pauseAllVideos() {
  document.querySelectorAll("video").forEach((v) => {
    if (!v.paused) v.pause();
  });
}

function formatTime(sec) {
  const m = Math.floor(sec / 60);
  const s = sec % 60;
  return `${String(m).padStart(2, "0")}m ${String(s).padStart(2, "0")}s`;
}

function renderOverlay() {
  if (!overlayEl) {
    overlayEl = document.createElement("div");
    overlayEl.id = "tubegate-lock-overlay";
    Object.assign(overlayEl.style, {
      position: "fixed",
      inset: "0",
      zIndex: "2147483647",
      background: "#0f172a",
      color: "#f8fafc",
      fontFamily: "system-ui, -apple-system, sans-serif",
      display: "flex",
      alignItems: "center",
      justifyContent: "center",
      padding: "20px"
    });
    mountNode(overlayEl);
  }

  overlayEl.innerHTML = `
    <div style="max-width:480px;width:100%;background:#111827;border:1px solid #334155;border-radius:16px;padding:32px;text-align:center;box-shadow:0 25px 50px -12px rgba(0,0,0,0.75);">
      <span style="background:#dc2626;color:#fff;font-size:11px;font-weight:700;padding:4px 10px;border-radius:999px;letter-spacing:0.6px;">YOUTUBE LOCKED</span>
      <h1 style="margin:14px 0 8px;font-size:26px;">TubeGate Focus Shield</h1>
      <p style="color:#94a3b8;font-size:14px;line-height:1.5;margin:0 0 22px;">
        Your watch time is at <strong>00m 00s</strong>. Complete quizzes or tasks on your TubeGate dashboard to earn coins and buy minutes.
      </p>
      <div style="background:#1e293b;padding:12px;border-radius:10px;margin-bottom:20px;font-size:15px;">
        Current Balance: <strong style="color:#fbbf24;">🪙 ${state.coins} Coins</strong>
      </div>
      <a href="https://tubegate-livid.vercel.app/" target="_blank" rel="noopener"
         style="display:block;width:100%;box-sizing:border-box;background:#3b82f6;color:#fff;text-decoration:none;padding:13px 18px;border-radius:10px;font-weight:700;font-size:15px;">
        Open TubeGate App to Earn Time →
      </a>
    </div>
  `;
}

function updateBadge() {
  if (!badgeEl) {
    badgeEl = document.createElement("div");
    Object.assign(badgeEl.style, {
      position: "fixed",
      bottom: "16px",
      right: "16px",
      zIndex: "2147483646",
      background: "#0f172a",
      color: "#f8fafc",
      border: "1px solid #334155",
      padding: "8px 14px",
      borderRadius: "999px",
      fontFamily: "system-ui, sans-serif",
      fontSize: "13px",
      fontWeight: "600",
      boxShadow: "0 10px 25px rgba(0,0,0,0.4)"
    });
    mountNode(badgeEl);
  }
  badgeEl.textContent = `⏱️ TubeGate: ${formatTime(state.secondsLeft)} left | 🪙 ${state.coins}`;
}

function updateGate() {
  if (state.secondsLeft <= 0) {
    pauseAllVideos();
    if (badgeEl) {
      badgeEl.remove();
      badgeEl = null;
    }
    renderOverlay();
  } else {
    if (overlayEl) {
      overlayEl.remove();
      overlayEl = null;
    }
    updateBadge();
  }
}

loadState(() => updateGate());

timerId = setInterval(() => {
  loadState(() => {
    if (state.secondsLeft > 0 && !document.hidden) {
      state.secondsLeft = Math.max(0, state.secondsLeft - 1);
      saveState(() => updateGate());
    } else {
      updateGate();
    }
  });
}, 1000);