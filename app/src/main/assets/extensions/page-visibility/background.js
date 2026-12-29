(function () {
  "use strict";

  let backgroundPlayEnabled = true;
  let activityInPip = false;

  function broadcastMessage(payload) {
    try {
      browser.tabs.query({}).then((tabs) => {
        for (const tab of tabs) {
          if (tab && typeof tab.id === "number") {
            browser.tabs.sendMessage(tab.id, payload).catch(() => {});
          }
        }
      }).catch(() => {});
    } catch (_) {
    }
  }

  function broadcastState() {
    broadcastMessage({
      type: "flowlynx-bg-play-state",
      enabled: backgroundPlayEnabled,
    });
  }

  try {
    const port = browser.runtime.connectNative("flowlynxPageVisibility");
    port.onMessage.addListener((msg) => {
      if (!msg) return;
      if (msg.type === "pipState" && typeof msg.inPip === "boolean") {
        activityInPip = msg.inPip;
        broadcastMessage({ type: "flowlynx-pip-state", inPip: activityInPip });
      }
      if (typeof msg.enabled === "boolean") {
        backgroundPlayEnabled = msg.enabled;
        broadcastState();
      }
    });
  } catch (_) {
  }

  try {
    browser.runtime.onMessage.addListener((msg) => {
      if (msg && msg.type === "flowlynx-bg-play-query") {
        return Promise.resolve({ enabled: backgroundPlayEnabled, inPip: activityInPip });
      }
      return undefined;
    });
  } catch (_) {
  }
})();
