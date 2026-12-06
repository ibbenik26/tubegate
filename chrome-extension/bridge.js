let lastSyncedHash = "";

function extractTimeAndCoins() {
  let coins = null;
  let secondsLeft = null;

  // 1. Scan ALL localStorage keys on tubegate-red.vercel.app
  for (let i = 0; i < localStorage.length; i++) {
    const key = localStorage.key(i);
    const raw = localStorage.getItem(key);
    if (!raw) continue;

    // Check direct numeric keys (e.g., localStorage.secondsLeft = "300")
    if (/sec|time|min|watch/i.test(key) && !isNaN(Number(raw))) {
      const val = Number(raw);
      secondsLeft = /min/i.test(key) ? val * 60 : val;
    }
    if (/coin|point|balance/i.test(key) && !isNaN(Number(raw))) {
      coins = Number(raw);
    }

    // Check JSON objects in localStorage
    try {
      const obj = JSON.parse(raw);
      if (obj && typeof obj === "object") {
        if (typeof obj.coins === "number") coins = obj.coins;
        if (typeof obj.secondsLeft === "number") secondsLeft = obj.secondsLeft;
        else if (typeof obj.timeLeft === "number") secondsLeft = obj.timeLeft;
        else if (typeof obj.remainingSeconds === "number") secondsLeft = obj.remainingSeconds;
        else if (typeof obj.watchSeconds === "number") secondsLeft = obj.watchSeconds;
        else if (typeof obj.minutes === "number") secondsLeft = obj.minutes * 60;
      }
    } catch (e) {}
  }

  // 2. Fallback: parse visible timer (e.g., "05m 00s" or "05:00") and coins from page text
  const text = document.body ? document.body.innerText : "";
  if (secondsLeft === null) {
    const msMatch = text.match(/(\d{1,3})\s*m\s*(\d{1,2})\s*s/i);
    const colonMatch = text.match(/\b(\d{1,2}):(\d{2})\b/);
    if (msMatch) {
      secondsLeft = parseInt(msMatch[1], 10) * 60 + parseInt(msMatch[2], 10);
    } else if (colonMatch) {
      secondsLeft = parseInt(colonMatch[1], 10) * 60 + parseInt(colonMatch[2], 10);
    }
  }
  if (coins === null) {
    const coinMatch = text.match(/(\d+)\s*Coins?/i);
    if (coinMatch) coins = parseInt(coinMatch[1], 10);
  }

  return { coins, secondsLeft };
}

function showSyncStatus(msg) {
  let pill = document.getElementById("tg-bridge-status");
  if (!pill && document.body) {
    pill = document.createElement("div");
    pill.id = "tg-bridge-status";
    Object.assign(pill.style, {
      position: "fixed",
      bottom: "14px",
      left: "14px",
      zIndex: "999999",
      background: "#0f172a",
      color: "#34d399",
      border: "1px solid #334155",
      padding: "6px 12px",
      borderRadius: "999px",
      fontSize: "12px",
      fontFamily: "system-ui, sans-serif",
      fontWeight: "600"
    });
    document.body.appendChild(pill);
  }
  if (pill) pill.textContent = msg;
}

function syncFromWebApp() {
  if (!chrome.runtime || !chrome.runtime.id) return;
  const { coins, secondsLeft } = extractTimeAndCoins();

  if (coins === null && secondsLeft === null) {
    showSyncStatus("⚠️ TubeGate Bridge: Waiting for timer data...");
    return;
  }

  const safeCoins = coins ?? 0;
  const safeSecs = secondsLeft ?? 0;
  const hash = `${safeCoins}:${safeSecs}`;

  showSyncStatus(`🔗 Synced to YouTube: ${Math.floor(safeSecs / 60)}m ${safeSecs % 60}s | ${safeCoins} coins`);

  if (hash === lastSyncedHash) return;
  lastSyncedHash = hash;

  chrome.storage.local.get(["tubegate"], (res) => {
    const current = res.tubegate || { coins: 0, secondsLeft: 0, rate: 10, pin: "1234", tasks: [] };
    chrome.storage.local.set({
      tubegate: { ...current, coins: safeCoins, secondsLeft: safeSecs }
    });
  });
}

syncFromWebApp();
document.addEventListener("click", () => setTimeout(syncFromWebApp, 200));
setInterval(syncFromWebApp, 1000);