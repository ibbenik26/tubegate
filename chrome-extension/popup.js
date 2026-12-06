function refresh() {
  chrome.storage.local.get(["tubegate"], (res) => {
    const s = res.tubegate || { coins: 20, secondsLeft: 0, rate: 10, pin: "1234", tasks: [] };
    document.getElementById("coins").textContent = `${s.coins} 🪙`;
    const m = Math.floor(s.secondsLeft / 60);
    const sec = s.secondsLeft % 60;
    document.getElementById("time").textContent = `${String(m).padStart(2, "0")}m ${String(sec).padStart(2, "0")}s`;
  });
}

document.getElementById("addTaskBtn").onclick = () => {
  const title = document.getElementById("taskTitle").value.trim();
  const reward = parseInt(document.getElementById("taskReward").value, 10) || 15;
  if (!title) return;
  chrome.storage.local.get(["tubegate"], (res) => {
    const s = res.tubegate || { coins: 20, secondsLeft: 0, rate: 10, pin: "1234", tasks: [] };
    s.tasks.push({ id: Date.now(), title, reward, done: false });
    chrome.storage.local.set({ tubegate: s }, () => {
      document.getElementById("taskTitle").value = "";
      alert("Task added to TubeGate!");
    });
  });
};

document.getElementById("saveSettingsBtn").onclick = () => {
  const pin = document.getElementById("pinInput").value;
  const newRate = parseInt(document.getElementById("rateInput").value, 10);
  chrome.storage.local.get(["tubegate"], (res) => {
    const s = res.tubegate || { coins: 20, secondsLeft: 0, rate: 10, pin: "1234", tasks: [] };
    if (pin !== (s.pin || "1234")) {
      alert("Incorrect PIN!");
      return;
    }
    if (newRate > 0) {
      s.rate = newRate;
      chrome.storage.local.set({ tubegate: s }, () => alert(`Updated rate to ${newRate} coins/minute!`));
    }
  });
};

refresh();
setInterval(refresh, 1000);