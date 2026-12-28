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
  let mediaSeenPlaying = false;
  let lastUserGestureMs = 0;
  let allowExplicitPauseUntilMs = 0;

  try {
    if (typeof browser !== "undefined" && browser.runtime) {
      browser.runtime.onMessage.addListener((msg) => {
        if (msg && msg.type === "flowlynx-bg-play-state" && typeof msg.enabled === "boolean") {
          backgroundPlayEnabled = msg.enabled;
        }
      });
      browser.runtime.sendMessage({ type: "flowlynx-bg-play-query" }).then((reply) => {
        if (reply && typeof reply.enabled === "boolean") {
          backgroundPlayEnabled = reply.enabled;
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
    try {
      const w = Math.min(window.innerWidth || 9999, window.outerWidth || 9999);
      const h = Math.min(window.innerHeight || 9999, window.outerHeight || 9999);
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
    if (!backgroundPlayEnabled || !isYouTubeHost) return false;
    try {
      if (!hasFullscreenElement()) return false;
      const recentGesture = Date.now() - lastUserGestureMs < 700;
      return !recentGesture && (isPipSizedViewport() || !document.hasFocus());
    } catch (_) {
      return false;
    }
  }

  function shouldBlockAutomaticPipPause(mediaEl) {
    if (!backgroundPlayEnabled || !isYouTubeHost) return false;
    try {
      if (mediaEl && mediaEl.ended) return false;
      const now = Date.now();
      if (now <= allowExplicitPauseUntilMs) return false;
      if (now - lastUserGestureMs < 700) return false;
      return isPipSizedViewport() && (hasFullscreenElement() || !document.hasFocus());
    } catch (_) {
      return false;
    }
  }

  function shouldSpoofVisibility() {
    if (!backgroundPlayEnabled) {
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

  try {
    const exportedHidden = typeof exportFunction === "function"
      ? exportFunction(getHidden, pageDocument)
      : getHidden;
    const exportedState = typeof exportFunction === "function"
      ? exportFunction(getVisibilityState, pageDocument)
      : getVisibilityState;

    Object.defineProperty(pageDocument, "hidden", {
      configurable: true,
      enumerable: true,
      get: exportedHidden,
    });
    Object.defineProperty(pageDocument, "visibilityState", {
      configurable: true,
      enumerable: true,
      get: exportedState,
    });
  } catch (_) {
    // Best-effort; some sandboxed frames disallow property redefinition.
  }

  const suppressVisibilityEvent = (event) => {
    if (shouldSpoofVisibility()) {
      event.stopImmediatePropagation();
    }
  };

  for (const eventName of ["visibilitychange", "webkitvisibilitychange", "mozvisibilitychange"]) {
    window.addEventListener(eventName, suppressVisibilityEvent, true);
    document.addEventListener(eventName, suppressVisibilityEvent, true);
  }

  // Prevent mobile YouTube from auto-exiting fullscreen and auto-pausing when
  // Android shrinks the Activity into a floating Picture-in-Picture window,
  // while keeping explicit user and MediaSession pause actions working.
  if (isYouTubeHost) {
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

    // Tag OS/PiP/notification MediaSession pause/stop invocations so our PiP
    // pause guard always allows explicit user pause commands through.
    try {
      const nativeSetActionHandler =
        window.MediaSession &&
        window.MediaSession.prototype &&
        window.MediaSession.prototype.setActionHandler;
      const pageMediaSessionProto =
        pageWindow.MediaSession && pageWindow.MediaSession.prototype;
      if (typeof nativeSetActionHandler === "function" && pageMediaSessionProto) {
        const guardedSetActionHandler = function (action, handler) {
          if ((action === "pause" || action === "stop") && typeof handler === "function") {
            const wrappedHandler = function () {
              allowExplicitPauseUntilMs = Date.now() + 800;
              return handler.apply(this, arguments);
            };
            const exportedHandler = typeof exportFunction === "function"
              ? exportFunction(wrappedHandler, pageWindow, { allowCrossOriginArguments: true })
              : wrappedHandler;
            return nativeSetActionHandler.call(navigator.mediaSession, action, exportedHandler);
          }
          return nativeSetActionHandler.call(navigator.mediaSession, action, handler);
        };
        const exportedSetter = typeof exportFunction === "function"
          ? exportFunction(guardedSetActionHandler, pageWindow, { allowCrossOriginArguments: true })
          : guardedSetActionHandler;
        Object.defineProperty(pageMediaSessionProto, "setActionHandler", {
          configurable: true,
          writable: true,
          value: exportedSetter,
        });
      }
    } catch (_) {
    }

    try {
      const nativePause = HTMLMediaElement.prototype.pause;
      const pageMediaProto =
        pageWindow.HTMLMediaElement && pageWindow.HTMLMediaElement.prototype;
      if (typeof nativePause === "function" && pageMediaProto) {
        const guardedPause = function () {
          if (shouldBlockAutomaticPipPause(this)) {
            return;
          }
          return nativePause.call(this);
        };
        const exportedPause = typeof exportFunction === "function"
          ? exportFunction(guardedPause, pageWindow)
          : guardedPause;
        Object.defineProperty(pageMediaProto, "pause", {
          configurable: true,
          writable: true,
          value: exportedPause,
        });
      }
    } catch (_) {
    }

    const suppressPipDisruption = (event) => {
      if (shouldBlockAutomaticPipFullscreenExit()) {
        event.stopImmediatePropagation();
      }
    };
    window.addEventListener("blur", suppressPipDisruption, true);
    window.addEventListener("orientationchange", suppressPipDisruption, true);
    try {
      if (screen && screen.orientation) {
        screen.orientation.addEventListener("change", suppressPipDisruption, true);
      }
    } catch (_) {
    }
  }
})();
