(function () {
  "use strict";

  let backgroundPlayEnabled = true;

  function broadcastState() {
    try {
      browser.tabs.query({}).then((tabs) => {
        for (const tab of tabs) {
          if (tab && typeof tab.id === "number") {
            browser.tabs.sendMessage(tab.id, {
              type: "flowlynx-bg-play-state",
              enabled: backgroundPlayEnabled,
            }).catch(() => {});
          }
        }
      }).catch(() => {});
    } catch (_) {
    }
  }

  try {
    const port = browser.runtime.connectNative("flowlynxPageVisibility");
    port.onMessage.addListener((msg) => {
      if (msg && typeof msg.enabled === "boolean") {
        backgroundPlayEnabled = msg.enabled;
        broadcastState();
      }
    });
  } catch (_) {
  }

  try {
    browser.runtime.onMessage.addListener((msg) => {
      if (msg && msg.type === "flowlynx-bg-play-query") {
        return Promise.resolve({ enabled: backgroundPlayEnabled });
      }
      return undefined;
    });
  } catch (_) {
  }
})();
