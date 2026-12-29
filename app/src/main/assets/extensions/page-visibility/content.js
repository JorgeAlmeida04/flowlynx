(function () {
  "use strict";

  const MEDIA_HOST_SUFFIXES = [
    "youtube.com",
    "youtu.be",
    "youtube-nocookie.com",
    "vimeo.com",
    "dailymotion.com",
    "twitch.tv",
    "kick.com",
    "rumble.com",
    "odysee.com",
    "bilibili.com",
    "soundcloud.com",
    "mixcloud.com",
  ];

  const host = (location && location.hostname ? location.hostname : "").toLowerCase();
  const isKnownMediaHost = MEDIA_HOST_SUFFIXES.some(
    (suffix) => host === suffix || host.endsWith("." + suffix)
  );
  const isYouTubeHost =
    host === "youtube.com" ||
    host.endsWith(".youtube.com") ||
    host === "youtu.be" ||
    host === "youtube-nocookie.com" ||
    host.endsWith(".youtube-nocookie.com");

  let backgroundPlayEnabled = true;
  let activityInPip = false;
  let mediaSeenPlaying = false;
  let lastUserGestureMs = 0;

  try {
    if (typeof browser !== "undefined" && browser.runtime) {
      browser.runtime.onMessage.addListener((msg) => {
        if (!msg) return;
        if (msg.type === "flowlynx-bg-play-state" && typeof msg.enabled === "boolean") {
          backgroundPlayEnabled = msg.enabled;
        } else if (msg.type === "flowlynx-pip-state" && typeof msg.inPip === "boolean") {
          const wasInPip = activityInPip;
          activityInPip = msg.inPip;
          if (wasInPip && !activityInPip && isYouTubeHost && hasFullscreenElement()) {
            triggerFullscreenLayoutRecalc();
          }
        }
      });
      browser.runtime.sendMessage({ type: "flowlynx-bg-play-query" }).then((reply) => {
        if (reply && typeof reply.enabled === "boolean") {
          backgroundPlayEnabled = reply.enabled;
        }
        if (reply && typeof reply.inPip === "boolean") {
          activityInPip = reply.inPip;
        }
      }).catch(() => {});
    }
  } catch (_) {
  }

  const markPlaying = () => {
    mediaSeenPlaying = true;
  };
  const markUserGesture = () => {
    lastUserGestureMs = Date.now();
  };

  window.addEventListener("play", markPlaying, true);
  window.addEventListener("playing", markPlaying, true);
  for (const gestureEvent of ["pointerdown", "touchstart", "click", "keydown"]) {
    window.addEventListener(gestureEvent, markUserGesture, true);
  }

  function isPipSizedViewport() {
    if (activityInPip) return true;
    try {
      const w = window.innerWidth || 9999;
      const h = window.innerHeight || 9999;
      return w <= 340 || h <= 260;
    } catch (_) {
      return false;
    }
  }

  function hasFullscreenElement() {
    try {
      return Boolean(
        document.fullscreenElement ||
          document.mozFullScreenElement ||
          document.webkitFullscreenElement
      );
    } catch (_) {
      return false;
    }
  }

  function shouldBlockAutomaticPipFullscreenExit() {
    if (!isYouTubeHost) return false;
    try {
      if (!hasFullscreenElement()) return false;
      const recentGesture = Date.now() - lastUserGestureMs < 700;
      return !recentGesture && isPipSizedViewport();
    } catch (_) {
      return false;
    }
  }

  function triggerFullscreenLayoutRecalc() {
    if (!hasFullscreenElement() || isPipSizedViewport()) return;
    for (const delayMs of [60, 220]) {
      setTimeout(() => {
        try {
          if (hasFullscreenElement() && !isPipSizedViewport()) {
            window.dispatchEvent(new Event("resize"));
          }
        } catch (_) {
        }
      }, delayMs);
    }
  }

  function shouldSpoofVisibility() {
    if (!backgroundPlayEnabled && !activityInPip) {
      return false;
    }
    if (isKnownMediaHost || mediaSeenPlaying) {
      return true;
    }
    try {
      return document.querySelector("video, audio") !== null;
    } catch (_) {
      return false;
    }
  }

  const pageWindow = window.wrappedJSObject || window;
  const pageDocument = document.wrappedJSObject || document;
  const origHiddenDesc =
    Object.getOwnPropertyDescriptor(Document.prototype, "hidden") ||
    Object.getOwnPropertyDescriptor(Object.getPrototypeOf(document), "hidden");
  const origVisibilityDesc =
    Object.getOwnPropertyDescriptor(Document.prototype, "visibilityState") ||
    Object.getOwnPropertyDescriptor(Object.getPrototypeOf(document), "visibilityState");
  const nativeHasFocus = Document.prototype.hasFocus;

  const getHidden = () => {
    if (shouldSpoofVisibility()) {
      return false;
    }
    try {
      return origHiddenDesc && origHiddenDesc.get ? Boolean(origHiddenDesc.get.call(document)) : false;
    } catch (_) {
      return false;
    }
  };

  const getVisibilityState = () => {
    if (shouldSpoofVisibility()) {
      return "visible";
    }
    try {
      return origVisibilityDesc && origVisibilityDesc.get
        ? String(origVisibilityDesc.get.call(document))
        : "visible";
    } catch (_) {
      return "visible";
    }
  };

  const spoofedHasFocus = () => {
    if (shouldSpoofVisibility()) {
      return true;
    }
    try {
      return typeof nativeHasFocus === "function" ? Boolean(nativeHasFocus.call(document)) : true;
    } catch (_) {
      return true;
    }
  };

  const getPipDisabled = () => false;
  const getPipElementNull = () => null;

  const origOuterWidthDesc =
    Object.getOwnPropertyDescriptor(window, "outerWidth") ||
    Object.getOwnPropertyDescriptor(Window.prototype, "outerWidth");
  const origOuterHeightDesc =
    Object.getOwnPropertyDescriptor(window, "outerHeight") ||
    Object.getOwnPropertyDescriptor(Window.prototype, "outerHeight");

  const getOuterWidth = () => {
    let raw = 0;
    try {
      raw = origOuterWidthDesc && origOuterWidthDesc.get ? Number(origOuterWidthDesc.get.call(window)) : (window.outerWidth || 0);
    } catch (_) {
    }
    if (isYouTubeHost && isPipSizedViewport()) {
      const sw = (window.screen && window.screen.width) || 360;
      return Math.max(raw, sw);
    }
    return raw;
  };

  const getOuterHeight = () => {
    let raw = 0;
    try {
      raw = origOuterHeightDesc && origOuterHeightDesc.get ? Number(origOuterHeightDesc.get.call(window)) : (window.outerHeight || 0);
    } catch (_) {
    }
    if (isYouTubeHost && isPipSizedViewport()) {
      const sh = (window.screen && window.screen.height) || 800;
      return Math.max(raw, sh);
    }
    return raw;
  };

  try {
    if (isYouTubeHost) {
      const exportedOuterW = typeof exportFunction === "function"
        ? exportFunction(getOuterWidth, pageWindow)
        : getOuterWidth;
      const exportedOuterH = typeof exportFunction === "function"
        ? exportFunction(getOuterHeight, pageWindow)
        : getOuterHeight;
      const winTargets = [pageWindow];
      if (pageWindow.Window && pageWindow.Window.prototype) {
        winTargets.push(pageWindow.Window.prototype);
      }
      for (const wt of winTargets) {
        try {
          Object.defineProperty(wt, "outerWidth", {
            configurable: true,
            enumerable: true,
            get: exportedOuterW,
          });
          Object.defineProperty(wt, "outerHeight", {
            configurable: true,
            enumerable: true,
            get: exportedOuterH,
          });
        } catch (_) {
        }
      }
    }
  } catch (_) {
  }

  try {
    const exportedHidden = typeof exportFunction === "function"
      ? exportFunction(getHidden, pageDocument)
      : getHidden;
    const exportedState = typeof exportFunction === "function"
      ? exportFunction(getVisibilityState, pageDocument)
      : getVisibilityState;
    const exportedHasFocus = typeof exportFunction === "function"
      ? exportFunction(spoofedHasFocus, pageDocument)
      : spoofedHasFocus;
    const exportedPipDisabled = typeof exportFunction === "function"
      ? exportFunction(getPipDisabled, pageDocument)
      : getPipDisabled;
    const exportedPipNull = typeof exportFunction === "function"
      ? exportFunction(getPipElementNull, pageDocument)
      : getPipElementNull;

    const targets = [pageDocument];
    if (pageWindow.Document && pageWindow.Document.prototype) {
      targets.push(pageWindow.Document.prototype);
    }
    for (const target of targets) {
      try {
        for (const prop of ["hidden", "webkitHidden", "mozHidden"]) {
          Object.defineProperty(target, prop, {
            configurable: true,
            enumerable: true,
            get: exportedHidden,
          });
        }
        for (const prop of ["visibilityState", "webkitVisibilityState", "mozVisibilityState"]) {
          Object.defineProperty(target, prop, {
            configurable: true,
            enumerable: true,
            get: exportedState,
          });
        }
        Object.defineProperty(target, "hasFocus", {
          configurable: true,
          writable: true,
          value: exportedHasFocus,
        });
        // GeckoView 162+ exposes the W3C Picture-in-Picture API and dispatches
        // `enterpictureinpicture` when Android enters OS PiP. Mobile YouTube
        // listens for that event to enforce a non-backgroundable PiP pause loop
        // (`this.visibility.pictureInPicture && !backgroundable -> pauseVideo()`).
        // Keep Android's OS PiP transparent to YouTube's web player so native
        // PiP Play/Pause works cleanly without fighting YouTube's player state.
        if (isYouTubeHost) {
          Object.defineProperty(target, "pictureInPictureEnabled", {
            configurable: true,
            enumerable: true,
            get: exportedPipDisabled,
          });
          Object.defineProperty(target, "pictureInPictureElement", {
            configurable: true,
            enumerable: true,
            get: exportedPipNull,
          });
        }
      } catch (_) {
      }
    }
  } catch (_) {
    // Best-effort; some sandboxed frames disallow property redefinition.
  }

  const suppressVisibilityEvent = (event) => {
    if (shouldSpoofVisibility()) {
      event.stopImmediatePropagation();
    }
  };

  for (const eventName of [
    "visibilitychange",
    "webkitvisibilitychange",
    "mozvisibilitychange",
    "pagehide",
    "freeze",
  ]) {
    window.addEventListener(eventName, suppressVisibilityEvent, true);
    document.addEventListener(eventName, suppressVisibilityEvent, true);
  }

  if (isYouTubeHost) {
    const suppressPipEvent = (event) => {
      event.stopImmediatePropagation();
    };
    for (const pipEventName of ["enterpictureinpicture", "leavepictureinpicture"]) {
      window.addEventListener(pipEventName, suppressPipEvent, true);
      document.addEventListener(pipEventName, suppressPipEvent, true);
    }

    document.addEventListener("fullscreenchange", triggerFullscreenLayoutRecalc, true);
    document.addEventListener("mozfullscreenchange", triggerFullscreenLayoutRecalc, true);

    try {
      const nativeExitFullscreen = Document.prototype.exitFullscreen;
      if (typeof nativeExitFullscreen === "function") {
        const guardedExit = function () {
          if (shouldBlockAutomaticPipFullscreenExit()) {
            return pageWindow.Promise ? pageWindow.Promise.resolve() : Promise.resolve();
          }
          return nativeExitFullscreen.call(document);
        };
        const exportedExit = typeof exportFunction === "function"
          ? exportFunction(guardedExit, pageDocument)
          : guardedExit;
        Object.defineProperty(pageDocument, "exitFullscreen", {
          configurable: true,
          writable: true,
          value: exportedExit,
        });
      }
    } catch (_) {
    }

    const suppressPipDisruption = (event) => {
      if (shouldBlockAutomaticPipFullscreenExit() || (shouldSpoofVisibility() && isPipSizedViewport())) {
        event.stopImmediatePropagation();
      }
    };
    window.addEventListener("blur", suppressPipDisruption, true);
    window.addEventListener("focusout", suppressPipDisruption, true);
    window.addEventListener("orientationchange", suppressPipDisruption, true);
    try {
      if (screen && screen.orientation) {
        screen.orientation.addEventListener("change", suppressPipDisruption, true);
      }
    } catch (_) {
    }
  }
})();
