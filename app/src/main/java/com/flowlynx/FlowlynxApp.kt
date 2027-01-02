package com.flowlynx

import android.app.ActivityManager
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.flowlynx.browser.NavigationRouter
import com.flowlynx.browser.media.FlowlynxMediaService
import com.flowlynx.browser.media.MediaPlaybackPolicy
import com.flowlynx.browser.recovery.AndroidKeystoreCrypto
import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.recovery.RecoveryStorage
import com.flowlynx.browser.recovery.SessionCheckpointSanitizer
import com.flowlynx.browser.recovery.ProcessStartup
import com.flowlynx.browser.recovery.StartupRecovery
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.BrowserDatabase
import com.flowlynx.browser.storage.BrowsingDataPurge
import com.flowlynx.browser.storage.MetadataRepository
import com.flowlynx.browser.storage.PermissionStore
import com.flowlynx.browser.recovery.RecoveryDestinationPolicy
import com.flowlynx.browser.recovery.RecoveryJson
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.storage.TabSnapshot
import com.flowlynx.browser.storage.WorkspaceEntity
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.permissions.PermissionRequestState
import com.flowlynx.browser.permissions.SitePermissions
import com.flowlynx.browser.tabs.TabPreviewCache
import com.flowlynx.browser.tabs.TabSessionCoordinator
import com.flowlynx.browser.toolbar.NavigationDockConfig
import com.flowlynx.browser.workspaces.Workspace
import com.flowlynx.browser.tabs.ResidentPoolPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import org.mozilla.geckoview.WebRequestError
import org.mozilla.geckoview.MediaSession
import java.io.File
import java.util.Collections
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class FlowlynxApp : Application() {

    interface UiCallbacks {
        fun onTabMetadataChanged(workspaceId: UUID, tabId: UUID) {}
        fun onPageScroll(session: GeckoSession, workspaceId: UUID, tabId: UUID, generation: Long, y: Int) {}
        fun onUiReplaced() {}
        fun onPermissionRequestCancelled(request: PermissionPromptRequest) {}
        fun onUrlChanged(url: String?)
        fun onToolbarStateChanged(
            emoji: String,
            tabCount: Int,
            theme: String = com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM,
            isPrivate: Boolean = false,
        )
        fun onFocusUrlInput()
        fun onDuplicateBlocked(reason: String)
        fun onRecoveryLoading(text: String?)
        fun onEmptyRecoveryChanged(show: Boolean)
        /** Back/Forward enabled state from the navigation delegate. */
        fun onNavigationStateChanged(canGoBack: Boolean, canGoForward: Boolean) {}
        /** Spec 3.6 error-surface change: offline/crash/cert cards refresh. */
        fun onErrorSurfaceChanged() {}
        /** Spec 3.5 confirmation for an external link routed to a workspace. */
        fun onExternalLinkRouted(workspaceName: String) {}
        /** Spec 6.3 engine-truthful lock refresh: null means no signal yet. */
        fun onSecurityStateChanged(isSecure: Boolean?) {}
        /** HTML5 fullscreen state for the currently active foreground tab. */
        fun onFullScreenChanged(fullScreen: Boolean) {}
        /** Live page loading/reloading progress for the active foreground tab. */
        fun onPageLoadProgress(isLoading: Boolean, progress: Int) {}
        /** PR 3: web-page context menu from mouse right-click or touch long-press. */
        fun onContextMenuRequested(request: WebContextMenuRequest) {}
        /** Web file download triggered by GeckoView's external response delegate. */
        fun onDownloadRequested(request: com.flowlynx.browser.downloads.WebDownloadRequest) {}
        /** Live RAM-only media playback state (for Auto-PiP and Active-Media chip). */
        fun onActiveMediaStateChanged(snapshot: MediaPlaybackPolicy.MediaSnapshot?) {}
        /** Called when an evicted/killed foreground GeckoSession is transparently reopened. */
        fun onSessionRecovered() {}
        /** Called when all private workspaces were wiped via the OS notification while foregrounded. */
        fun onPrivateWorkspacesClosedFromNotification(returnedToStandard: Boolean) {}
        /** Called when tracked download items change status or progress. */
        fun onDownloadsChanged() {}
    }

    sealed interface MediaControlCommand {
        data object Play : MediaControlCommand
        data object Pause : MediaControlCommand
        data object Stop : MediaControlCommand
        data object NextTrack : MediaControlCommand
        data object PreviousTrack : MediaControlCommand
        data object SeekForward : MediaControlCommand
        data object SeekBackward : MediaControlCommand
        data class SeekTo(val positionMs: Long) : MediaControlCommand
    }

    data class MediaServiceState(
        val snapshot: MediaPlaybackPolicy.MediaSnapshot?,
        val artwork: Bitmap?,
        val backgroundPlayEnabled: Boolean,
    )

    data class WebContextMenuRequest(
        val tabId: UUID,
        val screenX: Int,
        val screenY: Int,
        val linkUrl: String?,
        val mediaUrl: String?,
        val mediaKind: com.flowlynx.browser.menu.ContextMenuPolicy.MediaKind,
        val title: String?,
    )

    var uiCallbacks: UiCallbacks? = null
        set(value) {
            if (field !== value) {
                cancelPendingSitePermission()
                permissionUiActive = false
            }
            field = value
        }

    @Volatile private var runtimeInitialized: Boolean = false

    val runtime: GeckoRuntime by lazy {
        GeckoRuntime.create(
            this,
            GeckoRuntimeSettings.Builder()
                .aboutConfigEnabled(true)
                .fontSizeFactor(pageZoomFactor)
                .build(),
        ).also {
            runtimeInitialized = true
            it.warmUp()
            Handler(Looper.getMainLooper()).post {
                syncPageVisibilityExtension()
            }
        }
    }

    /** Apply global text scale (GeckoView `fontSizeFactor`) across all open sessions. */
    fun applyPageZoomFactor(factor: Float) {
        val sanitized = AppPreferences.sanitizePageZoomFactor(factor)
        pageZoomFactor = sanitized
        if (runtimeInitialized) {
            runCatching { runtime.settings.setFontSizeFactor(sanitized) }
        }
    }

    fun isRuntimeInitialized(): Boolean = runtimeInitialized

    private val webExecutor: org.mozilla.geckoview.GeckoWebExecutor by lazy {
        org.mozilla.geckoview.GeckoWebExecutor(runtime)
    }
    private var lastSearchPreconnectOrigin: String? = null
    private var lastSearchPreconnectUptimeMs: Long = -1L

    /**
     * Speculatively warm DNS + TCP + TLS to the configured search engine when
     * the user focuses the address or Start Page search bar in a standard
     * workspace. Never fires in Private Mode and cools down per origin.
     */
    fun warmSearchEngineForFocus(isPrivate: Boolean) {
        val origin = NavigationRouter.searchPreconnectOrigin(searchTemplate)
        val now = android.os.SystemClock.elapsedRealtime()
        if (!NavigationRouter.shouldSpeculativePreconnect(
                isPrivate = isPrivate,
                origin = origin,
                lastOrigin = lastSearchPreconnectOrigin,
                lastPreconnectUptimeMs = lastSearchPreconnectUptimeMs,
                nowUptimeMs = now,
            )
        ) {
            return
        }
        val targetOrigin = origin ?: return
        lastSearchPreconnectOrigin = targetOrigin
        lastSearchPreconnectUptimeMs = now
        runCatching { webExecutor.speculativeConnect(targetOrigin) }
    }

    fun notifyRuntimeConfigurationChanged(newConfig: android.content.res.Configuration) {
        if (!runtimeInitialized) return
        runCatching { runtime.configurationChanged(newConfig) }
    }

    fun notifyRuntimeOrientationChanged(orientation: Int? = null) {
        if (!runtimeInitialized) return
        runCatching {
            if (orientation != null) {
                runtime.orientationChanged(orientation)
            } else {
                runtime.orientationChanged()
            }
        }
    }

    @Volatile var isActivityInPictureInPicture: Boolean = false

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isActivityInPictureInPicture || activeTabOrNull()?.isFullscreen == true) return
        notifyRuntimeConfigurationChanged(newConfig)
        notifyRuntimeOrientationChanged(newConfig.orientation)
    }

    val workspaces = mutableListOf<Workspace>()
    var workspaceIndex: Int = 0
        set(value) {
            if (field != value) cancelPendingSitePermission()
            field = value
        }

    val metadataScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val processStartup = ProcessStartup(startupScope) { recoverProcessState() }
    val startupState get() = processStartup.state
    val isStartupReady get() = startupState.value == ProcessStartup.State.Completed
    /** True on brand-new installs (or interrupted setup) until Fast Setup completes. */
    @Volatile var needsFastSetup: Boolean = false
        private set
    /** True on version upgrades (never fresh installs) until user taps or swipes away the pill. */
    @Volatile var showWhatsNewUpgradePill: Boolean = false
        private set
    /** Conditional second floating pill shown only if an upgrader swiped What's New without granting notifications. */
    @Volatile var showNotificationOptInPill: Boolean = false
        private set
    @Volatile var notificationOptInPillDismissed: Boolean = false
        private set
    @Volatile var notificationPermissionRequested: Boolean = false
        private set
    /** True while MainActivity is resumed in the foreground (used by OS private-close receiver). */
    @Volatile var isActivityForeground: Boolean = false
    /** Most recently active standard workspace UUID (for returning after closing private workspaces). */
    @Volatile private var lastStandardWorkspaceId: UUID? = null

    // --- v1.5.1 Download Manager RAM + Room bridge ---
    private val standardDownloads = mutableListOf<com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadItem>()
    private val privateDownloads = mutableListOf<com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadItem>()
    private val sessionDownloadRetryMap = mutableMapOf<String, com.flowlynx.browser.downloads.WebDownloadRequest>()
    private var downloadsHydratedFromDb = false
    private var downloadPollJob: Job? = null
    @Volatile private var downloadsPanelVisible = false
    // RAM cache avoiding redundant SQLite writes on repeated onTitleChange pings per tab.
    private val lastRecordedHistoryByTab = mutableMapOf<UUID, Pair<String, String>>()

    fun currentVersionCode(): Int = try {
        packageManager.getPackageInfo(packageName, 0).longVersionCode.toInt()
    } catch (_: Exception) {
        com.flowlynx.browser.release.ReleaseNotesPolicy.LATEST_VERSION_CODE
    }

    fun markFastSetupCompleted() {
        needsFastSetup = false
        showWhatsNewUpgradePill = false
        showNotificationOptInPill = false
        val versionCode = currentVersionCode()
        val prefs = appPreferences
        if (prefs != null) {
            metadataScope.launch {
                runCatching { prefs.setOnboardingCompleted(true) }
                runCatching { prefs.setLastSeenVersionCode(versionCode) }
            }
        }
    }

    fun dismissWhatsNewUpgradePill(swipedAway: Boolean = false) {
        showWhatsNewUpgradePill = false
        if (swipedAway) {
            val allowed = com.flowlynx.browser.privacy.PrivateWorkspaceNotificationManager
                .hasNotificationPermission(this)
            if (com.flowlynx.browser.release.UpgradeBannerPolicy.shouldShowNotificationOptInAfterUpgradeSwipe(
                    sdkInt = android.os.Build.VERSION.SDK_INT,
                    notificationsAlreadyGranted = allowed,
                    alreadyDismissed = notificationOptInPillDismissed,
                )
            ) {
                showNotificationOptInPill = true
            }
        }
        val versionCode = currentVersionCode()
        val prefs = appPreferences
        if (prefs != null) {
            metadataScope.launch {
                runCatching { prefs.setLastSeenVersionCode(versionCode) }
            }
        }
    }

    fun dismissNotificationOptInPill() {
        showNotificationOptInPill = false
        notificationOptInPillDismissed = true
        val prefs = appPreferences
        if (prefs != null) {
            metadataScope.launch {
                runCatching { prefs.setNotificationOptInPillDismissed(true) }
            }
        }
    }

    fun markNotificationPermissionRequested() {
        notificationPermissionRequested = true
        val prefs = appPreferences
        if (prefs != null) {
            metadataScope.launch {
                runCatching { prefs.setNotificationPermissionRequested(true) }
            }
        }
    }
    /** Controllable storage boundary for instrumentation; called before any startup IO. */
    var startupStorageBoundary: (suspend () -> Unit)? = null
    private var metadataInitializationFailure: Exception? = null
    // Delivery payloads and ownership remain exclusively in application RAM.
    private val pendingExternalDeliveries = java.util.ArrayDeque<android.content.Intent>()
    fun retainExternalDelivery(delivery: android.content.Intent) {
        pendingExternalDeliveries.addLast(delivery)
    }
    fun pendingExternalDelivery(): android.content.Intent? = pendingExternalDeliveries.peekFirst()
    fun consumeExternalDelivery(delivery: android.content.Intent) {
        if (pendingExternalDeliveries.peekFirst() === delivery) pendingExternalDeliveries.removeFirst()
    }
    fun ownsUi(callbacks: UiCallbacks): Boolean = uiCallbacks === callbacks
    /**
     * Main-confined web prompt host (Web Share API, JS alert/confirm/prompt,
     * `<select>` choices, before-unload, repost confirmation), owned by
     * `MainActivity`. Null dismisses/aborts safely so Gecko never hangs.
     */
    interface WebPromptHost {
        fun onSharePrompt(
            prompt: GeckoSession.PromptDelegate.SharePrompt,
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>

        fun onAlertPrompt(
            prompt: GeckoSession.PromptDelegate.AlertPrompt,
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>

        fun onButtonPrompt(
            prompt: GeckoSession.PromptDelegate.ButtonPrompt,
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>

        fun onTextPrompt(
            prompt: GeckoSession.PromptDelegate.TextPrompt,
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>

        fun onChoicePrompt(
            prompt: GeckoSession.PromptDelegate.ChoicePrompt,
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>

        fun onBeforeUnloadPrompt(
            prompt: GeckoSession.PromptDelegate.BeforeUnloadPrompt,
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>

        fun onRepostConfirmPrompt(
            prompt: GeckoSession.PromptDelegate.RepostConfirmPrompt,
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>
    }

    var webPromptHost: WebPromptHost? = null

    fun releaseUi(callbacks: UiCallbacks): Boolean {
        if (!ownsUi(callbacks)) return false
        uiCallbacks = null
        permissionPrompter = null
        webPromptHost = null
        return true
    }


    var metadataRepository: MetadataRepository? = null
        private set
    var permissionStore: PermissionStore? = null
        private set
    var appPreferences: AppPreferences? = null
        private set
    var storedWorkspaces: StateFlow<List<WorkspaceEntity>>? = null
        private set

    val tabCoordinator = TabSessionCoordinator()
    private var poolOverride: Int = 0

    // --- Spec 6.3 workspace-scoped origin permissions. ---
    //
    // One native prompt per request (origin + capability, Deny /
    // Allow-while-using-app) driven by `permissionPrompter` (owned by
    // MainActivity, Main-confined). Stored overrides live in
    // [permissionStore] (standard, durable) with a Main-confined
    // [permissionDecisionCache] coherence layer so an Allow/Deny resolves
    // synchronously for re-requests racing the DAO write. Private overrides
    // stay RAM-only. Active engine grants are tracked per tab in
    // [activePermissionGrants] so Block/Reset revocation can stop live
    // media/location via verified engine calls (stop + reload, which
    // re-enters the gate and now denies); the reload's own re-request is
    // consumed by the one-shot [revokeSuppressPrompts] instead of
    // re-prompting.

    /** Native prompt request: one surface names [origin] + [capabilities]. */
    data class PermissionPromptRequest(
        val tabId: UUID,
        val workspaceId: String,
        val generation: Long,
        val origin: String,
        val capabilities: Set<SitePermissions.Capability>,
        val isPrivate: Boolean,
        /** True when a stored ALLOW skipped the native prompt: OS check only. */
        val storedAllow: Boolean,
        /** Volatile operation identity; never persisted or placed in saved state. */
        val state: PermissionRequestState = PermissionRequestState(),
    )

    /** Prompt outcome: ALLOW persists + grants, DENY persists BLOCK + denies, CANCEL denies with no write. */
    enum class PromptChoice { ALLOW, DENY, CANCEL }

    /** Main-confined native prompt + OS-flow owner (MainActivity). Null denies safely. */
    var permissionPrompter: ((PermissionPromptRequest, (PromptChoice) -> Unit) -> Unit)? = null

    private var permissionUiActive = false

    fun setPermissionUiActive(callbacks: UiCallbacks, active: Boolean) {
        requireMainThread()
        if (!ownsUi(callbacks)) return
        permissionUiActive = active
        if (!active) cancelPendingSitePermission()
    }

    private class PendingSitePermission(
        val request: PermissionPromptRequest,
        val session: GeckoSession,
        val document: Long,
        val documentUrl: String,
        val ui: UiCallbacks,
        val grant: () -> Unit,
        val deny: () -> Unit,
    ) {
        var lookupJob: Job? = null
    }
    private var pendingSitePermission: PendingSitePermission? = null
    private val permissionDocuments = java.util.WeakHashMap<GeckoSession, Long>()

    /** Test suspension boundary before the production permission-store read. */
    internal var permissionReadBoundary: (suspend () -> Unit)? = null

    class OsPermissionHandoff internal constructor(
        val request: PermissionPromptRequest,
        val respond: (PromptChoice) -> Unit,
    )
    // A cancelled slot remains reserved until its Activity Result drains, including recreation.
    var osPermissionHandoff: OsPermissionHandoff? = null
        private set

    fun reserveOsPermissionHandoff(request: PermissionPromptRequest, respond: (PromptChoice) -> Unit): Boolean {
        requireMainThread()
        if (osPermissionHandoff != null || !isPermissionRequestCurrent(request) ||
            !request.state.beginOsHandoff()) return false
        osPermissionHandoff = OsPermissionHandoff(request, respond)
        return true
    }

    fun drainOsPermissionHandoff(): OsPermissionHandoff? {
        requireMainThread()
        return osPermissionHandoff.also { osPermissionHandoff = null }
    }

    private fun permissionOwnerCurrent(pending: PendingSitePermission): Boolean {
        val request = pending.request
        val (workspace, tab) = findTabById(request.tabId) ?: return false
        return workspace.id.toString() == request.workspaceId &&
            workspace.id !in purgingWorkspaceIds &&
            !tabCoordinator.isWorkspaceFenced(request.workspaceId) &&
            !tab.pendingDelete && !tab.pendingDismiss &&
            tab.generation == request.generation && tab.session === pending.session &&
            activeTabOrNull() === tab && uiCallbacks === pending.ui && permissionUiActive &&
            (permissionDocuments[pending.session] ?: 0L) == pending.document && tab.currentUrl == pending.documentUrl
    }

    fun isPermissionRequestCurrent(request: PermissionPromptRequest): Boolean {
        val pending = pendingSitePermission ?: return false
        return pending.request.state === request.state && !request.state.isTerminal && permissionOwnerCurrent(pending)
    }

    /** Cancellation claims terminal state before UI or engine callbacks can re-enter. */
    fun cancelPendingSitePermission() {
        requireMainThread()
        val pending = pendingSitePermission ?: return
        if (!pending.request.state.claimTerminal()) return
        pendingSitePermission = null
        pending.lookupJob?.cancel()
        pending.lookupJob = null
        runCatching { pending.ui.onPermissionRequestCancelled(pending.request) }
        runCatching { pending.deny() }
    }

    private fun invalidateStaleSitePermission() {
        pendingSitePermission?.let { if (!permissionOwnerCurrent(it)) cancelPendingSitePermission() }
    }

    /** Invalidate document-scoped RAM state before issuing navigation and on engine transitions. */
    private fun permissionDocumentChanged(session: GeckoSession) {
        val (workspace, index) = findTab(session)
        workspace?.tabs?.getOrNull(index)?.takeIf { it.session === session }?.let { tab ->
            tab.previewDocumentRevision++
            tab.previewDocumentReady = false
            TabPreviewCache.remove(tab.id)
        }
        permissionDocuments[session] = (permissionDocuments[session] ?: 0L) + 1
        if (pendingSitePermission?.session === session) cancelPendingSitePermission()
    }

    /** Main-confined coherence cache for process-written decisions (both scopes). */
    private data class PermissionScopeKey(
        val workspaceId: String,
        val origin: String,
        val capability: String,
        val isPrivate: Boolean,
    )

    private val permissionDecisionCache = mutableMapOf<PermissionScopeKey, SitePermissions.Decision>()

    /** Main-confined live engine grants per tab (for revocation-stop). */
    private val activePermissionGrants: MutableMap<UUID, MutableSet<SitePermissions.Capability>> =
        mutableMapOf()

    /** Main-confined one-shot prompt suppressions for revoke-triggered reloads. */
    private val revokeSuppressPrompts = mutableSetOf<Pair<UUID, SitePermissions.Capability>>()

    private fun scopeKey(
        workspaceId: String,
        origin: String,
        capability: SitePermissions.Capability,
        isPrivate: Boolean,
    ) = PermissionScopeKey(workspaceId, origin, capability.storageKey, isPrivate)

    /** Forget live grants for a retired tab id (close/evict/crash/navigation). */
    private fun clearActivePermissionGrants(tabId: UUID) {
        if (pendingSitePermission?.request?.tabId == tabId) cancelPendingSitePermission()
        activePermissionGrants.remove(tabId)
        // A retired tab's pending revoke suppressions die with it so a later
        // tab reusing nothing (or a recreated tab) never inherits a stale
        // one-shot deny.
        revokeSuppressPrompts.removeAll { it.first == tabId }
    }
    /**
     * Spec 6.1 selected search template, cached from DataStore off Main and
     * read volatile on Main for omnibox routing. Never persisted per-query:
     * only the template lives here; raw input stays volatile.
     */
    @Volatile var searchTemplate: String = AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE
        private set
    /**
     * Spec 6.2 global Desktop Site default, cached from DataStore off Main
     * and read volatile on Main when a new session is built (before
     * `open(runtime)`) and when fresh tabs are created. Default false
     * (mobile layout). Never carries URLs or UA strings: a Boolean only.
     */
    @Volatile var desktopSiteDefault: Boolean = AppPreferences.DEFAULT_DESKTOP_SITE
        private set
    @Volatile var backgroundPlayEnabled: Boolean = AppPreferences.DEFAULT_BACKGROUND_PLAY_ENABLED
        private set
    @Volatile var autoPipEnabled: Boolean = AppPreferences.DEFAULT_AUTO_PIP_ENABLED
        private set
    @Volatile var fullscreenOrientationMode: String = AppPreferences.DEFAULT_FULLSCREEN_ORIENTATION_MODE
        private set
    @Volatile var showActiveMediaChip: Boolean = AppPreferences.DEFAULT_SHOW_ACTIVE_MEDIA_CHIP
        private set
    @Volatile var pageZoomFactor: Float = AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR
        private set
    @Volatile var activeMediaSnapshot: MediaPlaybackPolicy.MediaSnapshot? = null
        private set
    private var activeMediaArtwork: Bitmap? = null
    private var activeMediaArtworkTabId: UUID? = null
    private var pausedByTransientAudioFocus: Boolean = false
    private var attachedMediaService: FlowlynxMediaService? = null
    private var pageVisibilityExtension: WebExtension? = null
    private var pageVisibilityPort: WebExtension.Port? = null
    private var pageVisibilitySyncInFlight: Boolean = false

    private data class CachedMediaMetadata(
        val title: String?,
        val artist: String?,
        val album: String?,
    )

    private data class CachedMediaPosition(
        val durationMs: Long,
        val positionMs: Long,
        val playbackRate: Float,
    )

    private data class CachedVideoGeometry(
        val isFullscreen: Boolean,
        val width: Int,
        val height: Int,
    )

    private val tabMediaMetadata: MutableMap<UUID, CachedMediaMetadata> =
        Collections.synchronizedMap(mutableMapOf())
    private val tabMediaPosition: MutableMap<UUID, CachedMediaPosition> =
        Collections.synchronizedMap(mutableMapOf())
    private val tabMediaFeatures: MutableMap<UUID, Long> =
        Collections.synchronizedMap(mutableMapOf())
    private val tabMediaVideoGeometry: MutableMap<UUID, CachedVideoGeometry> =
        Collections.synchronizedMap(mutableMapOf())
    private var activeSeq: Long = 0L
    /**
     * Back/Forward availability from the navigation delegate
     * (`onCanGoBack`/`onCanGoForward`). Never read a nonexistent
     * `session.canGoBack` property; absent delegate state means disabled.
     */
    @Volatile var canGoBack: Boolean = false
        private set
    @Volatile var canGoForward: Boolean = false
        private set
    /** Per-session delegate history state, keyed by stable tab id. */
    private val navigationAbility: MutableMap<UUID, Pair<Boolean, Boolean>> =
        Collections.synchronizedMap(mutableMapOf())
    @Volatile var deviceTier: Int = ResidentPoolPolicy.TIER_SMALL
        private set
    @Volatile var pressureLatched: Boolean = false
        private set
    /** Future single audio-pin ID protected from eviction (story 1.6 owns media). */
    @Volatile var audioPinTabId: UUID? = null
    /**
     * Generation captured when the single audio pin was acquired.
     * Media-delegate callbacks whose generation drifted are rejected as stale.
     */
    @Volatile private var audioPinGeneration: Long = -1L
    /** Audio wake-lock held only for the pinned tab lifetime (at most one). */
    private var audioWakeLock: PowerManager.WakeLock? = null
    /**
     * Latest verified `MediaSession` per tab, Main-confined. Used to pause
     * the prior pin on preempt and to pause playback through the earlier
     * close/evict command before deactivate/detach/close.
     */
    private val audioMediaSessions: MutableMap<UUID, MediaSession> =
        Collections.synchronizedMap(mutableMapOf())

    // --- Rolling pending-dismiss batch (story 1.8). ---
    //
    // Dismiss hides entries behind one 4000 ms monotonic Undo window instead
    // of immediate deletion. Holds retain the Tab object + live session for
    // Undo; commit on expiry fences writers and permanently removes rows.
    // Standard holds are durable via TabPendingDismiss; private holds stay
    // RAM-only. All in-memory ops are Main-confined.

    /** One held dismissal: retained object + session, hidden from visible lists. */
    data class PendingDismissEntry(
        val tab: Tab,
        val workspaceId: UUID,
        val originalIndex: Int,
        val wasActive: Boolean,
        val batchEpoch: Long,
    )

    /** Live tab flags snapshotted before a workspace delete closes sessions; restored if the durable last-row guard aborts. */
    private data class DeletedTabState(
        val tab: Tab,
        val pendingDelete: Boolean,
        val generation: Long,
        val session: GeckoSession?,
        val latestStateCopy: String?,
    )

    private val pendingDismissals = mutableListOf<PendingDismissEntry>()
    private data class DismissWorkspaceOrder(var ids: List<UUID>, var priorActiveId: UUID?)
    private val pendingWorkspaceOrders = mutableMapOf<UUID, DismissWorkspaceOrder>()
    private var pendingBatchEpoch: Long = 0L
    @Volatile private var pendingExpiryUptime: Long = 0L
    private var pendingTimerJob: Job? = null
    private var pendingDismissStorageTail: Job? = null

    /** Preserve Main command order when marker writers start on different IO workers. */
    private fun enqueuePendingDismissStorage(
        onCancelledBeforeStart: suspend () -> Unit = {},
        work: suspend () -> Unit,
    ) {
        requireMainThread()
        val predecessor = pendingDismissStorageTail?.takeUnless { it.isCompleted }
        pendingDismissStorageTail = metadataScope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            var started = false
            try {
                withContext(Dispatchers.IO) {
                    predecessor?.join()
                    coroutineContext.ensureActive()
                    started = true
                    work()
                }
            } finally {
                if (!started) withContext(NonCancellable) { onCancelledBeforeStart() }
            }
        }
    }

    /** Visible pending count for the single rolling Snackbar. */
    fun pendingDismissCount(): Int = pendingDismissals.size

    fun isUndoAvailable(): Boolean = pendingDismissals.isNotEmpty()

    fun undoBannerText(): String =
        tabCoordinator.undoBannerForCount(pendingDismissals.size)

    fun pendingExpiryUptime(): Long = pendingExpiryUptime

    fun hasPendingDismissForWorkspace(workspaceId: UUID): Boolean =
        pendingDismissals.any { it.workspaceId == workspaceId }

    /** Exact pinned engine build checkpoint support is enabled for. */
    val engineBuild: String = SessionCheckpointSanitizer.SUPPORTED_ENGINE_BUILD

    /** Injectable suspension boundary for observing retired restore results on a real device. */
    internal var checkpointRestoreBoundary: (suspend () -> Unit)? = null
    /** Failure boundary after ciphertext flush but before durable authority publication. */
    internal var checkpointAuthorityBoundary: (suspend () -> Unit)? = null
    /** After the last Main preflight, at the database-publication suspension boundary. */
    internal var checkpointDatabasePublicationBoundary: (suspend () -> Unit)? = null

    var recoveryStorage: RecoveryStorage? = null
        private set
    private val pendingCheckpoints: MutableSet<UUID> =
        Collections.synchronizedSet(mutableSetOf())

    // Main-confined restore intent. Weak keys cannot retain retired native sessions.
    private val pendingRestores = java.util.WeakHashMap<GeckoSession, Any>()

    /** Main-confined, RAM-only activity; checkpoint quality is not a loading signal. */
    private class RecoveryAttempt(
        val workspaceId: UUID,
        val tabId: UUID,
        val generation: Long,
        val quality: RecoveryQuality,
        var dispatched: Boolean = false,
    )
    private val recoveryAttempts = java.util.WeakHashMap<GeckoSession, RecoveryAttempt>()

    fun currentRecoveryLoadingText(): String? {
        val workspace = workspaces.getOrNull(workspaceIndex) ?: return null
        val tab = workspace.activeTabOrNull() ?: return null
        val session = tab.session ?: return null
        val attempt = recoveryAttempts[session] ?: return null
        if (attempt.workspaceId != workspace.id || attempt.tabId != tab.id ||
            attempt.generation != tab.generation || tab.pendingDelete || tab.pendingDismiss ||
            workspace.id in purgingWorkspaceIds || tabCoordinator.isWorkspaceFenced(workspace.id.toString())) return null
        return loadingTextFor(attempt.quality)
    }

    private fun beginRecovery(workspace: Workspace, tab: Tab, session: GeckoSession, quality: RecoveryQuality) {
        recoveryAttempts[session] = RecoveryAttempt(workspace.id, tab.id, tab.generation, quality)
        if (activeWorkspace().id == workspace.id && activeTabOrNull() === tab) {
            uiCallbacks?.onRecoveryLoading(currentRecoveryLoadingText())
        }
    }

    private fun cancelRecovery(session: GeckoSession) {
        pendingRestores.remove(session)
        if (recoveryAttempts.remove(session) != null && activeTabOrNull()?.session === session) {
            uiCallbacks?.onRecoveryLoading(currentRecoveryLoadingText())
        }
    }

    private fun loadRecoveryUrl(workspace: Workspace, tab: Tab, session: GeckoSession, url: String) {
        // A reload supersedes checkpoint lookup even when admission just scheduled it.
        pendingRestores.remove(session)
        beginRecovery(workspace, tab, session, RecoveryQuality.RELOAD_ONLY)
        recoveryAttempts[session]?.dispatched = true
        try {
            permissionDocumentChanged(session)
            session.loadUri(url)
        } catch (error: Exception) {
            cancelRecovery(session)
            tab.loadFailed = true
            tab.isOffline = true
            if (activeTabOrNull() === tab) uiCallbacks?.onErrorSurfaceChanged()
            throw error
        }
    }

    /** Snapshot of Main-confined tab fields taken before off-Main checkpoint IO. */
    private data class CheckpointWork(
        val tabId: UUID,
        val workspaceId: UUID,
        val generation: Long,
        val owner: Tab,
        val sourceSession: GeckoSession?,
        val expectedRevision: Long,
        val rawCopy: String,
        val currentUrl: String,
        val isPrivate: Boolean,
        val pendingDelete: Boolean,
        val evictionDeadlineMillis: Long = Long.MAX_VALUE,
    )

    fun sessionsDir(): File = File(noBackupFilesDir, "sessions")

    fun checkpointFile(tabId: UUID): File = File(sessionsDir(), "${tabId}.state")

    fun effectiveSessionBound(): Int =
        tabCoordinator.effectiveBound(
            AppPreferences.resolvePoolOverrideForTier(poolOverride, deviceTier),
            deviceTier,
            pressureLatched,
        )

    fun effectiveSessionBoundForTest(override: Int, tier: Int, latched: Boolean): Int =
        tabCoordinator.effectiveBound(override, tier, latched)

    /** RAM-tiered resident limit (3/5/10); unknown/low-RAM clamps to 3. */
    fun queryDeviceTier() {
        deviceTier = try {
            val manager = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (manager == null) {
                ResidentPoolPolicy.TIER_SMALL
            } else {
                val info = ActivityManager.MemoryInfo()
                try {
                    manager.getMemoryInfo(info)
                } catch (_: Exception) {
                }
                ResidentPoolPolicy.tierFor(
                    totalMemBytes = info.totalMem.takeIf { it > 0L },
                    isLowRam = runCatching { manager.isLowRamDevice }.getOrDefault(false),
                )
            }
        } catch (_: Exception) {
            ResidentPoolPolicy.TIER_SMALL
        }
    }

    /** RAM-only tab IDs currently visible in active split-screen panes (pinned against eviction). */
    private val visibleSplitPaneTabIds: MutableSet<UUID> = mutableSetOf()

    fun updateVisibleSplitPaneTabIds(tabIds: Set<UUID>) {
        visibleSplitPaneTabIds.clear()
        visibleSplitPaneTabIds.addAll(tabIds)
    }

    fun protectedEvictionIds(activeId: UUID?): Set<UUID> {
        val pinned = audioPinTabId
        return movingTabIds +
            visibleSplitPaneTabIds +
            if (pinned != null && pinned != activeId) setOf(pinned) else emptySet()
    }

    /**
     * Single background-audio pin driven only by verified media-delegate
     * playback state (`MediaSession.Delegate.onPlay`), never by `setActive`
     * alone. The pin counts as one ordinary pool slot (still counted by
     * [residentSessionCount], excluded from victims via
     * [protectedEvictionIds]); `setActive(false)` stays enforced on the
     * backgrounded tab. All writers run on Main with generation gating so
     * stale callbacks after close/evict are rejected.
     */

    /** Verified-playing entry: preempts any prior pin before acquiring. */
    private fun handleVerifiedAudioPlaying(tabId: UUID, callbackGeneration: Long, media: MediaSession) {
        val (ownerWorkspace, tab) = findTabById(tabId) ?: return
        if (tabCoordinator.isWorkspaceFenced(ownerWorkspace.id.toString())) return
        if (tab.pendingDelete || tab.pendingDismiss) return
        if (tab.generation != callbackGeneration) return
        audioMediaSessions[tabId] = media
        pausedByTransientAudioFocus = false
        val current = audioPinTabId
        if (current == tabId && audioPinGeneration == tab.generation) {
            ensureAudioWakeLock()
            enforceBackgroundInactive(tab)
            publishActiveMediaSnapshot(ownerWorkspace, tab, MediaPlaybackPolicy.PlaybackState.PLAYING)
            return
        }
        if (!tabCoordinator.shouldAcquireAudioPin(
                currentPinId = current,
                candidateId = tabId,
                tabGeneration = tab.generation,
                callbackGeneration = callbackGeneration,
                isVerifiedPlaying = true,
                pendingDelete = tab.pendingDelete,
            )
        ) {
            publishActiveMediaSnapshot(ownerWorkspace, tab, MediaPlaybackPolicy.PlaybackState.PLAYING)
            return
        }
        // Preempt: pause the prior stream and release its pin/wake-lock
        // before the new single pin is set (at most one pin, no dual playback).
        val prior = tabCoordinator.priorPinToPreempt(current, tabId)
        if (prior != null) {
            pauseAudioForTabId(prior)
            if (audioPinTabId == prior) {
                audioPinTabId = null
                audioPinGeneration = -1L
                audioMediaSessions.remove(prior)
            }
            if (activeMediaArtworkTabId == prior) {
                activeMediaArtwork = null
                activeMediaArtworkTabId = null
            }
            releaseAudioWakeLockIfUnpinned()
        }
        // Failed pause still leaves at most one pin: the new verified stream wins.
        audioPinTabId = tabId
        audioPinGeneration = tab.generation
        ensureAudioWakeLock()
        enforceBackgroundInactive(tab)
        publishActiveMediaSnapshot(ownerWorkspace, tab, MediaPlaybackPolicy.PlaybackState.PLAYING)
    }

    /**
     * Media pause: releases wake-lock/pin immediately, while retaining the
     * verified MediaSession handle and paused notification when Background Play
     * is enabled so lock-screen, notification, and Bluetooth Play can resume.
     */
    private fun handleAudioPaused(tabId: UUID, eventGeneration: Long) {
        val pinned = audioPinTabId
        if (pinned != null && tabCoordinator.shouldClearAudioPin(
                currentPinId = pinned,
                eventTabId = tabId,
                pinGeneration = audioPinGeneration,
                eventGeneration = eventGeneration,
                isEndSignal = true,
            )
        ) {
            audioPinTabId = null
            audioPinGeneration = -1L
            releaseAudioWakeLockIfUnpinned()
        }
        val (ownerWorkspace, tab) = findTabById(tabId) ?: run {
            if (activeMediaSnapshot?.tabId == tabId) clearActiveMediaSnapshot()
            return
        }
        if (tab.generation != eventGeneration || tab.pendingDelete || tab.pendingDismiss) {
            if (activeMediaSnapshot?.tabId == tabId) clearActiveMediaSnapshot()
            return
        }
        if (MediaPlaybackPolicy.shouldRetainSessionOnPause(backgroundPlayEnabled, isActivityInPictureInPicture)) {
            if (activeMediaSnapshot?.tabId == tabId) {
                publishActiveMediaSnapshot(ownerWorkspace, tab, MediaPlaybackPolicy.PlaybackState.PAUSED)
            }
        } else {
            audioMediaSessions.remove(tabId)
            if (activeMediaSnapshot?.tabId == tabId) {
                clearActiveMediaSnapshot()
            }
        }
        enforceBackgroundInactive(tab)
    }

    /** Stop/deactivate/close/error clears ownership and releases pin/wake-lock/service. */
    private fun handleAudioPlaybackEnded(tabId: UUID, eventGeneration: Long) {
        val pinned = audioPinTabId
        if (pinned != null && tabCoordinator.shouldClearAudioPin(
                currentPinId = pinned,
                eventTabId = tabId,
                pinGeneration = audioPinGeneration,
                eventGeneration = eventGeneration,
                isEndSignal = true,
            )
        ) {
            audioPinTabId = null
            audioPinGeneration = -1L
            releaseAudioWakeLockIfUnpinned()
        }
        val (_, tab) = findTabById(tabId) ?: (null to null)
        if (tab == null || tab.generation == eventGeneration) {
            audioMediaSessions.remove(tabId)
            clearCachedMediaStateForTab(tabId)
            if (activeMediaSnapshot?.tabId == tabId) {
                clearActiveMediaSnapshot()
            }
            if (tab != null) {
                enforceBackgroundInactive(tab)
            }
        }
    }

    private fun handleMediaMetadataUpdated(tabId: UUID, eventGeneration: Long, meta: MediaSession.Metadata) {
        val (ownerWorkspace, tab) = findTabById(tabId) ?: return
        if (tabCoordinator.isWorkspaceFenced(ownerWorkspace.id.toString())) return
        if (tab.pendingDelete || tab.pendingDismiss || tab.generation != eventGeneration) return
        val isPrivate = ownerWorkspace.isPrivate || tab.isPrivate
        if (isPrivate) {
            // Strict Private Tab redaction: never cache raw metadata or fetch artwork.
            tabMediaMetadata.remove(tabId)
            if (activeMediaArtworkTabId == tabId) {
                activeMediaArtwork = null
                activeMediaArtworkTabId = null
            }
            if (activeMediaSnapshot?.tabId == tabId) {
                publishActiveMediaSnapshot(ownerWorkspace, tab, activeMediaSnapshot!!.state)
            }
            return
        }
        tabMediaMetadata[tabId] = CachedMediaMetadata(
            title = meta.title,
            artist = meta.artist,
            album = meta.album,
        )
        if (activeMediaArtworkTabId == tabId) {
            activeMediaArtwork = null
            activeMediaArtworkTabId = null
        }
        val artworkRef = meta.artwork
        if (artworkRef != null) {
            try {
                artworkRef.getBitmap(MediaPlaybackPolicy.MAX_ARTWORK_SIZE_PX).accept(
                    { bmp ->
                        val (liveWs, liveTab) = findTabById(tabId) ?: return@accept
                        if (liveWs.isPrivate || liveTab.isPrivate ||
                            liveTab.pendingDelete || liveTab.pendingDismiss ||
                            liveTab.generation != eventGeneration
                        ) {
                            return@accept
                        }
                        if (bmp != null && !bmp.isRecycled && activeMediaSnapshot?.tabId == tabId) {
                            activeMediaArtwork = bmp
                            activeMediaArtworkTabId = tabId
                            syncMediaService()
                        }
                    },
                    { _ -> },
                )
            } catch (_: Exception) {
            }
        }
        if (activeMediaSnapshot?.tabId == tabId) {
            publishActiveMediaSnapshot(ownerWorkspace, tab, activeMediaSnapshot!!.state)
        }
    }

    private fun handleMediaPositionUpdated(tabId: UUID, eventGeneration: Long, state: MediaSession.PositionState) {
        val (ownerWorkspace, tab) = findTabById(tabId) ?: return
        if (tabCoordinator.isWorkspaceFenced(ownerWorkspace.id.toString())) return
        if (tab.pendingDelete || tab.pendingDismiss || tab.generation != eventGeneration) return
        tabMediaPosition[tabId] = CachedMediaPosition(
            durationMs = MediaPlaybackPolicy.sanitizeTimeSecondsToMs(state.duration),
            positionMs = MediaPlaybackPolicy.sanitizeTimeSecondsToMs(state.position),
            playbackRate = MediaPlaybackPolicy.sanitizePlaybackRate(state.playbackRate),
        )
        if (activeMediaSnapshot?.tabId == tabId) {
            publishActiveMediaSnapshot(ownerWorkspace, tab, activeMediaSnapshot!!.state)
        }
    }

    private fun handleMediaFeaturesUpdated(tabId: UUID, eventGeneration: Long, features: Long) {
        val (ownerWorkspace, tab) = findTabById(tabId) ?: return
        if (tabCoordinator.isWorkspaceFenced(ownerWorkspace.id.toString())) return
        if (tab.pendingDelete || tab.pendingDismiss || tab.generation != eventGeneration) return
        tabMediaFeatures[tabId] = features
        if (activeMediaSnapshot?.tabId == tabId) {
            publishActiveMediaSnapshot(ownerWorkspace, tab, activeMediaSnapshot!!.state)
        }
    }

    private fun handleMediaFullscreenUpdated(
        tabId: UUID,
        eventGeneration: Long,
        enabled: Boolean,
        elementMeta: MediaSession.ElementMetadata?,
    ) {
        val (ownerWorkspace, tab) = findTabById(tabId) ?: return
        if (tabCoordinator.isWorkspaceFenced(ownerWorkspace.id.toString())) return
        if (tab.pendingDelete || tab.pendingDismiss || tab.generation != eventGeneration) return
        tabMediaVideoGeometry[tabId] = CachedVideoGeometry(
            isFullscreen = enabled,
            width = elementMeta?.width?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt() ?: 0,
            height = elementMeta?.height?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt() ?: 0,
        )
        if (activeMediaSnapshot?.tabId == tabId) {
            publishActiveMediaSnapshot(ownerWorkspace, tab, activeMediaSnapshot!!.state)
        }
    }

    private fun publishActiveMediaSnapshot(
        workspace: Workspace,
        tab: Tab,
        state: MediaPlaybackPolicy.PlaybackState,
    ) {
        val isPrivate = workspace.isPrivate || tab.isPrivate
        val meta = if (isPrivate) null else tabMediaMetadata[tab.id]
        val pos = tabMediaPosition[tab.id]
        val features = tabMediaFeatures[tab.id] ?: 0L
        val geom = tabMediaVideoGeometry[tab.id]
        if (isPrivate && activeMediaArtworkTabId == tab.id) {
            activeMediaArtwork = null
            activeMediaArtworkTabId = null
        }
        activeMediaSnapshot = MediaPlaybackPolicy.MediaSnapshot(
            tabId = tab.id,
            workspaceId = workspace.id,
            generation = tab.generation,
            isPrivate = isPrivate,
            state = state,
            rawTitle = meta?.title,
            rawArtist = meta?.artist,
            rawAlbum = meta?.album,
            fallbackPageTitle = if (isPrivate) null else tab.title,
            durationMs = pos?.durationMs ?: 0L,
            positionMs = pos?.positionMs ?: 0L,
            playbackRate = pos?.playbackRate ?: 1f,
            supportedFeatures = features,
            isFullscreen = geom?.isFullscreen ?: tab.isFullscreen,
            videoWidth = geom?.width ?: 0,
            videoHeight = geom?.height ?: 0,
        )
        syncMediaService()
    }

    private fun clearCachedMediaStateForTab(tabId: UUID) {
        tabMediaMetadata.remove(tabId)
        tabMediaPosition.remove(tabId)
        tabMediaFeatures.remove(tabId)
        tabMediaVideoGeometry.remove(tabId)
        if (activeMediaArtworkTabId == tabId) {
            activeMediaArtwork = null
            activeMediaArtworkTabId = null
        }
    }

    private fun clearActiveMediaSnapshot() {
        pausedByTransientAudioFocus = false
        activeMediaSnapshot = null
        activeMediaArtwork = null
        activeMediaArtworkTabId = null
        syncMediaService()
    }

    fun currentMediaServiceState(): MediaServiceState {
        val snap = activeMediaSnapshot
        val art = if (snap != null && !snap.isPrivate && activeMediaArtworkTabId == snap.tabId) {
            activeMediaArtwork
        } else {
            null
        }
        return MediaServiceState(
            snapshot = snap,
            artwork = art,
            backgroundPlayEnabled = backgroundPlayEnabled,
        )
    }

    fun attachMediaService(service: FlowlynxMediaService) {
        attachedMediaService = service
        service.syncFromApp()
    }

    fun detachMediaService(service: FlowlynxMediaService) {
        if (attachedMediaService === service) {
            attachedMediaService = null
        }
    }

    private fun syncMediaService() {
        val snap = activeMediaSnapshot
        uiCallbacks?.onActiveMediaStateChanged(snap)
        val keepAlive = MediaPlaybackPolicy.shouldKeepMediaServiceAlive(snap, backgroundPlayEnabled)
        val service = attachedMediaService
        if (keepAlive) {
            if (service != null) {
                service.syncFromApp()
            } else {
                FlowlynxMediaService.sync(
                    context = this,
                    promoteForeground = MediaPlaybackPolicy.shouldPromoteForeground(snap, backgroundPlayEnabled),
                )
            }
        } else {
            if (service != null) {
                service.syncFromApp()
            } else {
                FlowlynxMediaService.stop(this)
            }
        }
    }

    /** Dispatch lock-screen, notification, PiP, or Bluetooth transport actions to GeckoView. */
    fun handleMediaControlCommand(command: MediaControlCommand) {
        requireMainThread()
        val snap = activeMediaSnapshot
        val targetTab = if (snap != null) {
            val (_, tab) = findTabById(snap.tabId) ?: run {
                clearActiveMediaSnapshot()
                return
            }
            if (tab.generation != snap.generation || tab.pendingDelete || tab.pendingDismiss) {
                clearActiveMediaSnapshot()
                return
            }
            tab
        } else if (isActivityInPictureInPicture) {
            // Fallback for PiP transport controls if the snapshot was cleared mid-pause.
            activeTabOrNull()?.takeIf { !it.pendingDelete && !it.pendingDismiss } ?: return
        } else {
            return
        }
        val media = audioMediaSessions[targetTab.id]
        when (command) {
            MediaControlCommand.Play -> {
                pausedByTransientAudioFocus = false
                try {
                    media?.play()
                } catch (_: Exception) {
                }
            }
            MediaControlCommand.Pause -> {
                pausedByTransientAudioFocus = false
                try {
                    media?.pause()
                } catch (_: Exception) {
                }
            }
            MediaControlCommand.Stop -> {
                pausedByTransientAudioFocus = false
                try {
                    media?.pause()
                } catch (_: Exception) {
                }
                try {
                    media?.stop()
                } catch (_: Exception) {
                }
                if (audioPinTabId == targetTab.id) {
                    audioPinTabId = null
                    audioPinGeneration = -1L
                    releaseAudioWakeLockIfUnpinned()
                }
                audioMediaSessions.remove(targetTab.id)
                clearActiveMediaSnapshot()
                enforceBackgroundInactive(targetTab)
            }
            MediaControlCommand.NextTrack -> try {
                media?.nextTrack()
            } catch (_: Exception) {
            }
            MediaControlCommand.PreviousTrack -> try {
                media?.previousTrack()
            } catch (_: Exception) {
            }
            MediaControlCommand.SeekForward -> try {
                media?.seekForward()
            } catch (_: Exception) {
            }
            MediaControlCommand.SeekBackward -> try {
                media?.seekBackward()
            } catch (_: Exception) {
            }
            is MediaControlCommand.SeekTo -> try {
                media?.seekTo(command.positionMs.coerceAtLeast(0L) / 1000.0, false)
            } catch (_: Exception) {
            }
        }
    }

    /** Handle Android audio focus & noisy headphone disconnect events safely. */
    fun handleAudioFocusEvent(event: MediaPlaybackPolicy.AudioFocusEvent) {
        requireMainThread()
        val snap = activeMediaSnapshot ?: return
        val isPlaying = snap.state == MediaPlaybackPolicy.PlaybackState.PLAYING
        when (
            MediaPlaybackPolicy.resolveAudioFocusAction(
                event = event,
                isCurrentlyPlaying = isPlaying,
                pausedByTransientFocusLoss = pausedByTransientAudioFocus,
            )
        ) {
            MediaPlaybackPolicy.AudioFocusAction.NONE -> Unit
            MediaPlaybackPolicy.AudioFocusAction.PAUSE_AND_RETAIN -> {
                pausedByTransientAudioFocus = false
                pauseAudioForTabId(snap.tabId)
            }
            MediaPlaybackPolicy.AudioFocusAction.PAUSE_AND_RESUME_ON_GAIN -> {
                pausedByTransientAudioFocus = true
                pauseAudioForTabId(snap.tabId)
            }
            MediaPlaybackPolicy.AudioFocusAction.RESUME_AFTER_TRANSIENT -> {
                pausedByTransientAudioFocus = false
                try {
                    audioMediaSessions[snap.tabId]?.play()
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Enforce Background Play OFF by pausing active playback when moving to background. */
    fun onAppMovedToBackground(isInPictureInPicture: Boolean, isChangingConfigurations: Boolean) {
        requireMainThread()
        if (!MediaPlaybackPolicy.shouldPauseOnAppBackgrounded(
                backgroundPlayEnabled = backgroundPlayEnabled,
                isInPictureInPicture = isInPictureInPicture,
                isChangingConfigurations = isChangingConfigurations,
            )
        ) {
            // Even when Background Play stays on, demote non-playing tabs so Android's
            // LMK on 4GB devices does not treat idle tabs as foreground-critical.
            syncSessionPriorityHints(appInBackground = !isInPictureInPicture && !isChangingConfigurations)
            return
        }
        val targets = buildSet {
            audioPinTabId?.let(::add)
            activeMediaSnapshot?.tabId?.let(::add)
            activeTabOrNull()?.id?.let(::add)
            synchronized(audioMediaSessions) {
                addAll(audioMediaSessions.keys)
            }
        }
        for (id in targets) {
            pauseAudioForTabId(id)
        }
        // Deactivate the foreground session so Gecko natively marks the document
        // hidden and halts any media when Background Play is OFF.
        runCatching { activeTabOrNull()?.session?.setActive(false) }
        syncSessionPriorityHints(appInBackground = true)
        syncWebExtensionActiveTab(null)
    }

    private var lastWebExtensionActiveSession: GeckoSession? = null

    /**
     * Synchronize GeckoView's WebExtension active-tab state so extension action
     * popups (uBlock Origin, Dark Reader, Bitwarden) always receive the live
     * foreground tab context.
     */
    fun syncWebExtensionActiveTab(activeSession: GeckoSession?) {
        requireMainThread()
        val controller = runCatching { runtime.webExtensionController }.getOrNull() ?: return
        val previous = lastWebExtensionActiveSession
        if (previous != null && previous !== activeSession) {
            runCatching { controller.setTabActive(previous, false) }
        }
        if (activeSession != null && runCatching { activeSession.isOpen }.getOrDefault(false)) {
            runCatching { controller.setTabActive(activeSession, true) }
            lastWebExtensionActiveSession = activeSession
        } else {
            lastWebExtensionActiveSession = null
        }
    }

    /**
     * Open a tab requested by a WebExtension (`browser.tabs.create` or options
     * page) strictly inside the active workspace, preserving its standard or
     * private privacy class. Accepts `http`, `https`, and `moz-extension` URLs.
     */
    fun openExtensionTab(rawUrl: String?, inBackground: Boolean = false): GeckoSession? {
        requireMainThread()
        if (workspaces.isEmpty()) return null
        val workspace = activeWorkspace()
        if (workspace.id in movingWorkspaceIds || workspace.id in purgingWorkspaceIds ||
            tabCoordinator.isWorkspaceFenced(workspace.id.toString())) return null
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() && !it.any(Char::isWhitespace) }
        val validated = when {
            trimmed == null -> null
            trimmed.startsWith("moz-extension://", ignoreCase = true) -> trimmed
            else -> com.flowlynx.browser.storage.ExternalIntentRouting.validateExternalUrl(trimmed)
        }
        val previous = workspace.activeTabOrNull()
        if (!inBackground && previous != null) {
            runCatching { requestCheckpoint(previous) }
            deactivateBackgroundSessionIfAllowed(previous)
        }
        val newTab = Tab(
            currentUrl = validated.orEmpty(),
            isPrivate = workspace.isPrivate,
            desktopSite = desktopSiteDefault,
        )
        val insertPos = if (previous != null) {
            val idx = workspace.tabs.indexOfFirst { it.id == previous.id }
            if (idx >= 0) idx + 1 else workspace.tabs.size
        } else {
            workspace.tabs.size
        }
        workspace.tabs.add(insertPos, newTab)
        if (!inBackground || workspace.activeTabIndex < 0) {
            workspace.activeTabIndex = insertPos
            pendingWorkspaceOrders[workspace.id]?.priorActiveId = newTab.id
            newTab.lastActiveSeq = ++activeSeq
        }
        val session = ensureSessionForTab(workspace, newTab) ?: return null
        if (validated != null) {
            runCatching {
                permissionDocumentChanged(session)
                session.loadUri(validated)
            }
            newTab.currentUrl = validated
        }
        if (inBackground && workspace.activeTabIndex != insertPos) {
            runCatching { session.setActive(false) }
        } else {
            runCatching { session.setActive(true) }
            syncWebExtensionActiveTab(session)
        }
        notifyToolbarState()
        persistMetadataSnapshot()
        if (!inBackground) {
            uiCallbacks?.onUrlChanged(newTab.currentUrl)
        }
        return session
    }

    /** Jump directly to the workspace and tab currently owning active/paused media. */
    fun focusActiveMediaTab(): Boolean {
        requireMainThread()
        val targetId = activeMediaSnapshot?.tabId ?: audioPinTabId ?: return false
        for (wsIdx in workspaces.indices) {
            val ws = workspaces[wsIdx]
            if (tabCoordinator.isWorkspaceFenced(ws.id.toString()) || ws.id in purgingWorkspaceIds) continue
            val tabIdx = ws.tabs.indexOfFirst { it.id == targetId && !it.pendingDelete && !it.pendingDismiss }
            if (tabIdx != -1) {
                if (workspaceIndex != wsIdx) {
                    switchToWorkspace(wsIdx)
                }
                if (activeWorkspace().activeTabIndex != tabIdx) {
                    switchToTab(tabIdx)
                }
                return true
            }
        }
        return false
    }

    /**
     * Install and synchronize the internal built-in Page Visibility WebExtension
     * with the user's [backgroundPlayEnabled] preference. Hidden from user UI.
     */
    fun syncPageVisibilityExtension() {
        if (!runtimeInitialized) return
        val shouldEnable = MediaPlaybackPolicy.shouldEnablePageVisibilityExtension(backgroundPlayEnabled)
        val controller = try {
            runtime.webExtensionController
        } catch (_: Exception) {
            return
        }
        val existing = pageVisibilityExtension
        if (existing != null) {
            pushPageVisibilityEnabledState(shouldEnable)
            return
        }
        if (pageVisibilitySyncInFlight) return
        pageVisibilitySyncInFlight = true
        try {
            controller.ensureBuiltIn(
                MediaPlaybackPolicy.PAGE_VISIBILITY_EXTENSION_URI,
                MediaPlaybackPolicy.PAGE_VISIBILITY_EXTENSION_ID,
            ).accept(
                { ext ->
                    pageVisibilitySyncInFlight = false
                    if (ext != null) {
                        pageVisibilityExtension = ext
                        attachPageVisibilityPort(ext)
                        try {
                            controller.setAllowedInPrivateBrowsing(ext, true).accept(
                                { updated ->
                                    val target = updated ?: ext
                                    pageVisibilityExtension = target
                                    attachPageVisibilityPort(target)
                                    ensurePageVisibilityEnabledAndPush(controller, target)
                                },
                                { _ ->
                                    ensurePageVisibilityEnabledAndPush(controller, ext)
                                },
                            )
                        } catch (_: Exception) {
                            ensurePageVisibilityEnabledAndPush(controller, ext)
                        }
                    }
                },
                { _ ->
                    pageVisibilitySyncInFlight = false
                },
            )
        } catch (_: Exception) {
            pageVisibilitySyncInFlight = false
        }
    }

    private fun attachPageVisibilityPort(extension: WebExtension) {
        try {
            extension.setMessageDelegate(
                object : WebExtension.MessageDelegate {
                    override fun onConnect(port: WebExtension.Port) {
                        pageVisibilityPort = port
                        port.setDelegate(object : WebExtension.PortDelegate {
                            override fun onDisconnect(disconnected: WebExtension.Port) {
                                if (pageVisibilityPort === disconnected) {
                                    pageVisibilityPort = null
                                }
                            }
                        })
                        pushPageVisibilityEnabledState(
                            MediaPlaybackPolicy.shouldEnablePageVisibilityExtension(backgroundPlayEnabled),
                        )
                    }
                },
                "flowlynxPageVisibility",
            )
        } catch (_: Exception) {
        }
    }

    private fun ensurePageVisibilityEnabledAndPush(
        controller: WebExtensionController,
        extension: WebExtension,
    ) {
        try {
            controller.enable(extension, WebExtensionController.EnableSource.APP).accept(
                { updated ->
                    if (updated != null) {
                        pageVisibilityExtension = updated
                        attachPageVisibilityPort(updated)
                    }
                    pushPageVisibilityEnabledState(
                        MediaPlaybackPolicy.shouldEnablePageVisibilityExtension(backgroundPlayEnabled),
                    )
                },
                { _ ->
                    pushPageVisibilityEnabledState(
                        MediaPlaybackPolicy.shouldEnablePageVisibilityExtension(backgroundPlayEnabled),
                    )
                },
            )
        } catch (_: Exception) {
        }
    }

    private fun pushPageVisibilityEnabledState(enabled: Boolean) {
        try {
            pageVisibilityPort?.postMessage(org.json.JSONObject().put("enabled", enabled))
        } catch (_: Exception) {
        }
    }

    fun updateActivityPictureInPictureState(inPip: Boolean) {
        isActivityInPictureInPicture = inPip
        try {
            pageVisibilityPort?.postMessage(
                org.json.JSONObject()
                    .put("type", "pipState")
                    .put("inPip", inPip),
            )
        } catch (_: Exception) {
        }
    }

    /** Store the latest media session without pinning (`onActivated` is not playback). */
    private fun trackAudioMediaSession(tabId: UUID, callbackGeneration: Long, media: MediaSession) {
        val (ownerWorkspace, tab) = findTabById(tabId) ?: return
        if (tabCoordinator.isWorkspaceFenced(ownerWorkspace.id.toString())) return
        if (tab.pendingDelete || tab.pendingDismiss) return
        if (tab.generation != callbackGeneration) return
        audioMediaSessions[tabId] = media
    }

    /** Pause via the stored verified media session; never throws. */
    private fun pauseAudioForTabId(tabId: UUID) {
        try {
            audioMediaSessions[tabId]?.pause()
        } catch (_: Exception) {
        }
    }

    /**
     * Earlier close/evict command: pause playback and release pin/wake-lock
     * before deactivate/detach/close. Unconditional for the closing victim
     * (its generation was already bumped); late media callbacks afterwards
     * are rejected by generation gating.
     */
    private fun pauseAndReleasePinForClosing(tabId: UUID) {
        pauseAudioForTabId(tabId)
        // Spec 6.3: retiring the session ends its live permission grants too
        // (media/location streams die with the session; re-grants re-add).
        clearActivePermissionGrants(tabId)
        cancelStalledProgressSettle(tabId)
        if (audioPinTabId == tabId) {
            audioPinTabId = null
            audioPinGeneration = -1L
        }
        audioMediaSessions.remove(tabId)
        clearCachedMediaStateForTab(tabId)
        if (activeMediaSnapshot?.tabId == tabId) {
            clearActiveMediaSnapshot()
        }
        releaseAudioWakeLockIfUnpinned()
    }

    private val stalledProgressHandler by lazy { Handler(Looper.getMainLooper()) }
    private val stalledProgressRunnables = mutableMapOf<UUID, Runnable>()

    private fun cancelStalledProgressSettle(tabId: UUID) {
        stalledProgressRunnables.remove(tabId)?.let { runnable ->
            runCatching { stalledProgressHandler.removeCallbacks(runnable) }
        }
    }

    private fun scheduleStalledProgressSettle(tab: Tab, generation: Long) {
        cancelStalledProgressSettle(tab.id)
        if (!tab.isLoading || tab.loadProgress !in 1..99 || !tab.hasPaintedCurrentDocument) return
        val scheduledAtMs = SystemClock.elapsedRealtime()
        val tabId = tab.id
        val runnable = Runnable {
            stalledProgressRunnables.remove(tabId)
            val (ws, liveTab) = findTabById(tabId) ?: return@Runnable
            if (liveTab.generation != generation || liveTab.pendingDelete || liveTab.pendingDismiss) return@Runnable
            val elapsed = SystemClock.elapsedRealtime() - scheduledAtMs
            if (com.flowlynx.browser.toolbar.PageLoadProgressPolicy.shouldSettleStalledProgress(
                    isLoading = liveTab.isLoading,
                    rawProgress = liveTab.loadProgress,
                    hasPaintedOrMediaReady = liveTab.hasPaintedCurrentDocument,
                    stalledDurationMs = elapsed,
                )
            ) {
                liveTab.isLoading = false
                liveTab.loadProgress = 100
                if (activeWorkspace().id == ws.id && activeTabOrNull() === liveTab) {
                    uiCallbacks?.onPageLoadProgress(false, 100)
                }
            }
        }
        stalledProgressRunnables[tabId] = runnable
        runCatching {
            stalledProgressHandler.postDelayed(
                runnable,
                com.flowlynx.browser.toolbar.PageLoadProgressPolicy.STALLED_AFTER_PAINT_SETTLE_MS,
            )
        }
    }

    fun hasActiveMediaSessionForTab(tabId: UUID?): Boolean {
        if (tabId == null) return false
        if (activeMediaSnapshot?.tabId == tabId || audioPinTabId == tabId) return true
        return synchronized(audioMediaSessions) { audioMediaSessions.containsKey(tabId) }
    }

    fun shouldKeepSessionActiveInBackground(tab: Tab?): Boolean {
        if (tab == null || tab.pendingDelete || tab.pendingDismiss) return false
        return MediaPlaybackPolicy.shouldKeepBackgroundSessionActive(
            tabId = tab.id,
            snapshot = activeMediaSnapshot,
            backgroundPlayEnabled = backgroundPlayEnabled,
        )
    }

    fun shouldKeepSessionActiveInBackground(session: GeckoSession?): Boolean {
        if (session == null) return false
        val (workspace, tabIndex) = findTab(session)
        val tab = workspace?.tabs?.getOrNull(tabIndex) ?: return false
        return shouldKeepSessionActiveInBackground(tab)
    }

    private fun deactivateBackgroundSessionIfAllowed(tab: Tab?) {
        if (tab == null) return
        if (shouldKeepSessionActiveInBackground(tab)) return
        runCatching { tab.session?.setActive(false) }
    }

    /**
     * Synchronize GeckoView process priority hints across all resident sessions.
     * Only visible foreground tab(s) and an actively playing background audio-pinned
     * tab keep `PRIORITY_HIGH`; all other background tabs demote to `PRIORITY_DEFAULT`
     * so 4GB devices avoid pinning multiple content processes at high OOM priority.
     */
    fun syncSessionPriorityHints(
        appInBackground: Boolean = !isActivityForeground && !isActivityInPictureInPicture,
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) return
        val activeId = runCatching { activeTabOrNull()?.id }.getOrNull()
        val pinnedId = audioPinTabId
        val playingId = activeMediaSnapshot
            ?.takeIf { it.state == MediaPlaybackPolicy.PlaybackState.PLAYING }
            ?.tabId
        val splitVisible = visibleSplitPaneTabIds
        for (tab in allResidentTabs()) {
            val session = tab.session ?: continue
            val isForegroundVisible = !appInBackground && (tab.id == activeId || tab.id in splitVisible)
            val high = ResidentPoolPolicy.shouldUseHighPriority(
                isForegroundVisible = isForegroundVisible,
                isAudioPinned = tab.id == pinnedId,
                isActivelyPlayingMedia = tab.id == playingId,
            )
            runCatching {
                session.setPriorityHint(
                    if (high) GeckoSession.PRIORITY_HIGH else GeckoSession.PRIORITY_DEFAULT,
                )
            }
        }
    }

    /**
     * Keep a backgrounded session `setActive(true)` strictly while Background
     * Play is enabled and verified media playback is actively `PLAYING` on
     * that tab; drop back to `setActive(false)` as soon as playback pauses,
     * stops, or Background Play is disabled.
     */
    private fun enforceBackgroundInactive(tab: Tab) {
        val activeId = runCatching { activeTabOrNull()?.id }.getOrNull()
        if (tab.id != activeId && tab.id !in visibleSplitPaneTabIds) {
            try {
                if (shouldKeepSessionActiveInBackground(tab)) {
                    tab.session?.setActive(true)
                    tab.session?.setPriorityHint(GeckoSession.PRIORITY_HIGH)
                } else {
                    tab.session?.setActive(false)
                    tab.session?.setPriorityHint(GeckoSession.PRIORITY_DEFAULT)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun ensureAudioWakeLock() {
        try {
            if (audioWakeLock?.isHeld == true) return
            val manager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val lock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Flowlynx:audio")
            lock.setReferenceCounted(false)
            // Released immediately on pause/end/stop/deactivate/close/evict; a 4-hour
            // safety ceiling prevents stuck wake locks if an engine teardown is missed.
            lock.acquire(4L * 60L * 60L * 1000L)
            audioWakeLock = lock
        } catch (_: Exception) {
        }
    }

    private fun releaseAudioWakeLockIfUnpinned() {
        if (audioPinTabId != null) return
        try {
            audioWakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        } finally {
            audioWakeLock = null
        }
    }

    @Volatile
    private var storageInitDeferred: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    /**
     * Fast non-sensitive appearance cache (theme mode + radii toggle only; zero URLs/IDs)
     * so MainActivity avoids blocking the Main thread on DataStore disk I/O during cold start.
     */
    fun readCachedAppearance(): Pair<String, Boolean> {
        return try {
            val sp = getSharedPreferences("flowlynx_ui_cache", MODE_PRIVATE)
            AppPreferences.resolveThemeMode(sp.getString("theme_mode", null)) to
                sp.getBoolean("extra_expressive_radii", AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII)
        } catch (_: Exception) {
            AppPreferences.DEFAULT_THEME_MODE to AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII
        }
    }

    fun cacheAppearance(themeMode: String, extraExpressiveRadii: Boolean) {
        try {
            getSharedPreferences("flowlynx_ui_cache", MODE_PRIVATE).edit()
                .putString("theme_mode", AppPreferences.sanitizeThemeMode(themeMode))
                .putBoolean("extra_expressive_radii", extraExpressiveRadii)
                .apply()
        } catch (_: Exception) {
        }
    }

    /**
     * Fast non-sensitive cache for the selected app icon variant + Auto/Dark mode so
     * cold-start crests (restoring overlay, About, Fast Setup) render the user's chosen
     * Flowlynx icon from Frame 0 without blocking on DataStore disk I/O.
     */
    fun readCachedAppIcon(): Pair<String, Boolean> {
        return try {
            val sp = getSharedPreferences("flowlynx_ui_cache", MODE_PRIVATE)
            AppPreferences.sanitizeAppIconVariant(sp.getString("app_icon_variant", null)) to
                sp.getBoolean("app_icon_dark", com.flowlynx.browser.settings.AppIconPolicy.DEFAULT_ICON_DARK)
        } catch (_: Exception) {
            com.flowlynx.browser.settings.AppIconPolicy.DEFAULT_ICON_VARIANT to
                com.flowlynx.browser.settings.AppIconPolicy.DEFAULT_ICON_DARK
        }
    }

    fun cacheAppIcon(variant: String, dark: Boolean) {
        try {
            getSharedPreferences("flowlynx_ui_cache", MODE_PRIVATE).edit()
                .putString("app_icon_variant", AppPreferences.sanitizeAppIconVariant(variant))
                .putBoolean("app_icon_dark", dark)
                .apply()
        } catch (_: Exception) {
        }
    }

    private fun fastStartupUuid(): UUID {
        val r = java.util.concurrent.ThreadLocalRandom.current()
        val msb = (r.nextLong() and -0xf001L) or 0x4000L
        val lsb = (r.nextLong() and 0x3fffffffffffffffL) or Long.MIN_VALUE
        return UUID(msb, lsb)
    }

    override fun onCreate() {
        super.onCreate()
        // Gecko child processes (:tab*, :gpu, :socket, :utility, :media) inherit
        // FlowlynxApp; skip browser storage/DB/Keystore initialization outside main process.
        val procName = runCatching { getProcessName() }.getOrNull()
        if (!procName.isNullOrEmpty() && procName != packageName) {
            return
        }
        // Cold start always starts with zero RAM-only private workspaces; clear
        // any stale OS notification left behind by a prior silent background kill.
        com.flowlynx.browser.privacy.PrivateWorkspaceNotificationManager.cancelNotification(this)
        ensureDefaultWorkspace()
        val deferred = kotlinx.coroutines.CompletableDeferred<Unit>()
        storageInitDeferred = deferred
        metadataScope.launch {
            try {
                // Parallelize DataStore init, Room DB open, Keystore IPC, RAM tier query, and
                // UI cache pre-warm strictly off the Main thread while Frame 0 renders.
                kotlinx.coroutines.coroutineScope {
                    launch { runCatching { getSharedPreferences("flowlynx_ui_cache", MODE_PRIVATE) } }
                    launch {
                        if (appPreferences == null) {
                            appPreferences = try {
                                AppPreferences(this@FlowlynxApp)
                            } catch (_: Exception) {
                                null
                            }
                        }
                        runCatching { appPreferences?.readRawPreferencesSnapshot() }
                    }
                    launch { queryDeviceTier() }
                    launch { initRecoveryStorage() }
                    launch {
                        initMetadataStore()
                        // Pre-open SQLite WAL connection in background while Frame 0 paints.
                        runCatching { metadataRepository?.listWorkspacesOrdered() }
                    }
                }
            } finally {
                deferred.complete(Unit)
            }
        }
    }

    private fun initRecoveryStorage() {
        recoveryStorage = try {
            RecoveryStorage(sessionsDir(), AndroidKeystoreCrypto())
        } catch (_: Exception) {
            null
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Shed disposable preview bitmap RAM progressively before Android escalates
        // to LMKD killing live tabs on 4GB devices.
        ResidentPoolPolicy.previewCacheTrimFraction(level)?.let { fraction ->
            runCatching { TabPreviewCache.trimToFraction(fraction) }
        }
        runCatching { syncSessionPriorityHints() }
        // Lighter, media-friendly memory pressure handling: normal app backgrounding
        // (TRIM_MEMORY_UI_HIDDEN) checkpoints state without aggressively suspending
        // open tabs down to 3. Only genuine critical OS memory signals latch pressure.
        if (ResidentPoolPolicy.shouldTriggerMemoryPressure(level)) {
            try {
                if (tabCoordinator.shouldLatchPressure(residentSessionCount())) {
                    pressureLatched = true
                }
            } catch (_: Exception) {
            }
            if (pressureLatched) {
                try {
                    drainToPressureTarget()
                } catch (_: Exception) {
                }
            }
        }
        checkpointAllResident()
        persistMetadataSnapshot()
    }

    /**
     * Release a transient memory-pressure latch once the user returns to the
     * foreground and Android reports healthy available memory again.
     */
    fun maybeRecoverFromMemoryPressure() {
        if (!pressureLatched) return
        val lowMemory = try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val info = ActivityManager.MemoryInfo()
                am.getMemoryInfo(info)
                info.lowMemory
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
        if (!lowMemory) {
            pressureLatched = false
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        runCatching { TabPreviewCache.trimToFraction(0f) }
        runCatching { syncSessionPriorityHints() }
        try {
            if (tabCoordinator.shouldLatchPressure(residentSessionCount())) {
                pressureLatched = true
            }
        } catch (_: Exception) {
        }
        if (pressureLatched) {
            try {
                drainToPressureTarget()
            } catch (_: Exception) {
            }
        }
        checkpointAllResident()
        persistMetadataSnapshot()
    }

    /**
     * Drain eligible LRU sessions until resident count reaches the latched
     * pressure target (3). Must run on Main: session deactivate/close are
     * Main-confined. Visible tab + audio-pin ID are never victims.
     */
    fun drainToPressureTarget() {
        requireMainThread()
        while (residentSessionCount() > ResidentPoolPolicy.PRESSURE_TARGET) {
            val victim = selectDrainVictim() ?: break
            evictVictimForPressure(victim)
        }
    }

    /**
     * LRU drain victim via [ResidentPoolPolicy]: resident, not
     * pending-delete, neither the visible tab nor the audio-pin ID.
     * Null means nothing eligible remains (queue/done).
     */
    private fun selectDrainVictim(): Tab? {
        val activeId = runCatching { activeTabOrNull()?.id }.getOrNull()
        val pinned = audioPinTabId
        val all = allResidentTabs()
        val entries = all.map {
            ResidentPoolPolicy.PoolEntry(
                id = it.id,
                lastActiveSeq = it.lastActiveSeq,
                hasSession = it.session != null,
                pendingDelete = it.pendingDelete,
            )
        }
        val protected = buildSet {
            if (activeId != null) add(activeId)
            if (pinned != null) add(pinned)
            addAll(movingTabIds)
            addAll(visibleSplitPaneTabIds)
        }
        val softMedia = synchronized(audioMediaSessions) { audioMediaSessions.keys.toSet() }
        val activeWorkspaceTabIds = runCatching { activeWorkspace().tabs.map { it.id }.toSet() }
            .getOrDefault(emptySet())
        val pick = ResidentPoolPolicy.selectVictimWithWorkspaceAndMediaPreference(
            tabs = entries,
            activeId = activeId,
            activeWorkspaceTabIds = activeWorkspaceTabIds,
            hardProtectedIds = protected,
            softMediaIds = softMedia,
        ) ?: return null
        return all.firstOrNull { it.id == pick.id }
    }

    private fun evictVictimForPressure(victim: Tab) {
        // Capture before retirement; the bounded writer and pressure path share publication.
        evictVictimBounded(victim)
    }

    /** Coalesced commit for every resident tab with a snapshot copy. */
    fun checkpointAllResident() {
        requireMainThread()
        for (workspace in workspaces) {
            if (workspace.isPrivate) continue
            for (tab in workspace.tabs) {
                if (tab.pendingDelete || tab.pendingDismiss || tab.isPrivate) continue
                ensureCheckpointSeedForCurrentUrl(tab)
                if (!tab.latestStateCopy.isNullOrEmpty()) {
                    pendingCheckpoints.add(tab.id)
                }
            }
        }
        if (pendingCheckpoints.isEmpty()) return
        metadataScope.launch {
            runCatching {
                tabCoordinator.serialized { commitPendingCheckpoints() }
            }
        }
    }

    /**
     * When the user closes or backgrounds the app right after navigating/searching
     * (before GeckoView emits an async `onSessionStateChange` for the new URL),
     * seed a minimal valid single-entry SessionState JSON for the live URL so the
     * encrypted checkpoint pipeline still persists the exact search/page destination.
     */
    private fun ensureCheckpointSeedForCurrentUrl(tab: Tab) {
        if (tab.isPrivate || tab.pendingDelete || tab.pendingDismiss) return
        val url = tab.currentUrl.trim()
        if (url.isEmpty() || SafeNavigationUrl.produce(url) == null) return
        val existing = tab.latestStateCopy
        if (!existing.isNullOrEmpty()) {
            val parsed = RecoveryJson.parseObject(existing)
            val history = parsed?.let { SessionCheckpointSanitizer.engineHistory(it) }
            val existingUrl = (history?.entries?.getOrNull(history.currentOffset) as? Map<*, *>)?.get("url") as? String
            if (RecoveryDestinationPolicy.sameLiveDocument(url, existingUrl)) return
        }
        tab.latestStateCopy = RecoveryJson.stringify(
            linkedMapOf(
                "history" to linkedMapOf(
                    "entries" to listOf(linkedMapOf("url" to url)),
                    "index" to 1,
                ),
            ),
        )
    }

    /** Queue recovery work while this Activity still owns the foreground lifecycle. */
    fun onUiBackgrounded(callbacks: UiCallbacks) {
        requireMainThread()
        if (!ownsUi(callbacks) || !isStartupReady) return
        persistMetadataSnapshot()
        checkpointAllResident()
        // Copy callbacks remain asynchronous; never wait for engine/network work on Main.
        for (workspace in workspaces) for (tab in workspace.tabs) {
            if (!workspace.isPrivate && !tab.isPrivate && !tab.pendingDelete && !tab.pendingDismiss) {
                runCatching { tab.session?.flushSessionState() }
            }
        }
    }

    @Synchronized
    private fun initMetadataStore() {
        if (metadataRepository != null && appPreferences != null) return
        metadataInitializationFailure = null
        val repository = try {
            MetadataRepository(BrowserDatabase.create(this).browserDao())
        } catch (error: Exception) {
            metadataInitializationFailure = error
            null
        } ?: return
        metadataRepository = repository
        // Spec 6.3: workspace-scoped origin overrides share the database;
        // private overrides stay RAM-only inside the store.
        permissionStore = try {
            PermissionStore(repository.browserDao())
        } catch (_: Exception) {
            Log.w(TAG, "permission store unavailable; requests deny safely")
            null
        }
        if (appPreferences == null) {
            appPreferences = try {
                AppPreferences(this)
            } catch (_: Exception) {
                Log.w(TAG, "preferences store unavailable; using built-in defaults")
                null
            }
        }
        storedWorkspaces = repository.observeWorkspaces()
            .stateIn(metadataScope, SharingStarted.Eagerly, emptyList())
        metadataScope.launch {
            try {
                appPreferences?.maxActiveSessions?.collect { value ->
                    withContext(Dispatchers.Main) { poolOverride = value }
                }
            } catch (error: Exception) {
                if (error is kotlinx.coroutines.CancellationException) throw error
            }
        }
        // Spec 6.1 selected search template, cached volatile for Main-thread
        // omnibox routing; raw queries never enter durable stores.
        metadataScope.launch {
            try {
                appPreferences?.defaultSearchEngineUrl?.collect { value ->
                    withContext(Dispatchers.Main) { searchTemplate = value }
                }
            } catch (_: Exception) {
            }
        }
        // Spec 6.2 global Desktop Site default, cached volatile for
        // Main-thread session construction; a Boolean only, never URLs.
        metadataScope.launch {
            try {
                appPreferences?.desktopSiteDefault?.collect { value ->
                    withContext(Dispatchers.Main) { desktopSiteDefault = value }
                }
            } catch (_: Exception) {
            }
        }
        // v1.3.0 Background Play & Auto-PiP preferences, cached volatile on Main.
        metadataScope.launch {
            try {
                appPreferences?.backgroundPlayEnabled?.collect { value ->
                    withContext(Dispatchers.Main) {
                        val changed = backgroundPlayEnabled != value
                        backgroundPlayEnabled = value
                        if (changed) {
                            syncPageVisibilityExtension()
                            syncMediaService()
                            if (!value) {
                                activeMediaSnapshot?.tabId?.let { findTabById(it)?.second }?.let {
                                    enforceBackgroundInactive(it)
                                }
                                audioPinTabId?.let { findTabById(it)?.second }?.let {
                                    enforceBackgroundInactive(it)
                                }
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        metadataScope.launch {
            try {
                appPreferences?.autoPipEnabled?.collect { value ->
                    withContext(Dispatchers.Main) { autoPipEnabled = value }
                }
            } catch (_: Exception) {
            }
        }
        metadataScope.launch {
            try {
                appPreferences?.fullscreenOrientationMode?.collect { value ->
                    withContext(Dispatchers.Main) { fullscreenOrientationMode = value }
                }
            } catch (_: Exception) {
            }
        }
        metadataScope.launch {
            try {
                appPreferences?.showActiveMediaChip?.collect { value ->
                    withContext(Dispatchers.Main) { showActiveMediaChip = value }
                }
            } catch (_: Exception) {
            }
        }
        metadataScope.launch {
            try {
                appPreferences?.pageZoomFactor?.collect { value ->
                    withContext(Dispatchers.Main) { applyPageZoomFactor(value) }
                }
            } catch (_: Exception) {
            }
        }
        metadataScope.launch {
            try {
                appPreferences?.hapticFeedbackEnabled?.collect { value ->
                    com.flowlynx.browser.input.FlowlynxHaptics.enabled = value
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Replay durable workspace tombstones before workspaces are exposed.
     * Fenced workspaces are dropped from memory with resident sessions
     * closed on Main and files retried on IO; failures keep the hidden
     * marker for retry and never resurrect rows. Runs first in the startup
     * dispatcher so deleted workspaces/tabs never appear.
     */
    suspend fun replayWorkspaceDeletionsBeforeExpose() {
        val repository = metadataRepository ?: return
        val hidden: Set<String> = try {
            repository.replayWorkspaceMarkers()
        } catch (_: Exception) {
            return
        }
        if (hidden.isEmpty()) return
        for (workspaceId in hidden) {
            tabCoordinator.fenceWorkspaceDelete(workspaceId)
        }
        // Never resurrect: drop tombstoned workspaces from memory, close
        // resident sessions on Main, retry file cleanup on IO.
        val tombstoned = workspaces.filter { it.id.toString() in hidden }
        for (workspace in tombstoned) {
            for (tab in workspace.tabs) {
                withContext(Dispatchers.Main) {
                    try {
                        tab.session?.setActive(false)
                    } catch (_: Exception) {
                    }
                    try {
                        tab.session?.close()
                    } catch (_: Exception) {
                    }
                    tab.session = null
                }
                cleanupTabFiles(tab.id)
            }
        }
        workspaces.removeAll(tombstoned.toSet())
        pendingDismissals.removeAll { it.workspaceId.toString() in hidden }
        workspaceIndex = workspaceIndex.coerceIn(
            0, maxOf(0, workspaces.size - 1),
        )
        for (workspace in workspaces) {
            workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(
                0, maxOf(0, workspace.tabs.size - 1),
            )
        }
        for (workspaceId in hidden) {
            // Rows are gone via the coordinated replay above and files were
            // retried; stray leftovers also fall to the cold-start stray
            // sweep. Clearing here exposes nothing (rows never resurrect).
            try {
                repository.clearWorkspaceMarker(workspaceId)
            } catch (_: Exception) {
                // Stays hidden for retry; never resurrects.
                try {
                    repository.bumpWorkspaceMarkerAttempts(workspaceId)
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Replay durable deletion markers before tabs are exposed; retry failed cleanup. */
    suspend fun replayDeletionMarkersBeforeExpose() {
        val repository = metadataRepository ?: return
        // Hydration already omitted retired rows: cleanup must iterate durable IDs.
        for (marker in repository.listAllDeletionMarkers()) {
            withContext(Dispatchers.Main) {
                val workspace = workspaces.firstOrNull { it.id.toString() == marker.workspaceId }
                val tab = workspace?.tabs?.firstOrNull { it.id.toString() == marker.id }
                if (tab != null) {
                    tab.pendingDelete = true
                    tab.generation += 1
                    runCatching { tab.session?.setActive(false) }
                    runCatching { tab.session?.close() }
                    tab.session = null
                    workspace.tabs.remove(tab)
                    workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(0, maxOf(0, workspace.tabs.size - 1))
                }
            }
            cleanupCommittedMoveSource(marker.id, repository)
        }
    }

    // --- Cold-start recovery orchestrator (story 1-7). ---
    //
    // Honest single-foreground restart: hydrate standard Room metadata into
    // memory, replay committed cleanup through the dispatcher before tabs
    // are exposed, resolve DataStore pointers with first-by-order fallback,
    // create the default workspace when absent, skip private state, and
    // initiate at most one foreground session while background tabs stay
    // SUSPENDED. Timings are local sanitized outcome codes only.

    /** Sanitized cold-start verdict for the 800 ms reference target. */
    @Volatile var lastColdStartOutcome: String? = null
        private set

    /** Measured wall time for the last cold-start run (diagnostic only). */
    @Volatile var lastColdStartElapsedMillis: Long = -1L
        private set

    /** Sanitized verdict for recent suspended-tab restore initiation (500 ms). */
    @Volatile var lastSuspendedRestoreOutcome: String? = null
        private set

    /** Measured wall time for the last suspended restore initiation. */
    @Volatile var lastSuspendedRestoreElapsedMillis: Long = -1L
        private set

    /** Sanitized verdict for the last workspace-switch chrome update (150 ms). */
    @Volatile var lastWorkspaceSwitchOutcome: String? = null
        private set

    /** Measured wall time for the last workspace-switch chrome update. */
    @Volatile var lastWorkspaceSwitchElapsedMillis: Long = -1L
        private set

    private var startupHandlersRegistered: Boolean = false

    /**
     * Expose operation-specific handler registration: 1.8 Undo and future
     * move commands add handlers here without rewriting replay. The default
     * tab-deletion-marker handler is always registered first.
     */
    fun registerStartupHandler(kind: String, handler: suspend () -> Unit) {
        tabCoordinator.registerStartupHandler(kind, handler)
    }

    fun unregisterStartupHandler(kind: String) {
        tabCoordinator.unregisterStartupHandler(kind)
    }

    fun registeredStartupKinds(): Set<String> = tabCoordinator.registeredStartupKinds()

    @Synchronized
    private fun ensureStartupHandlers() {
        if (startupHandlersRegistered) return
        startupHandlersRegistered = true
        // Workspace tombstones replay first so deleted workspaces (and
        // their tabs) never appear; purge markers and tab markers follow.
        tabCoordinator.registerStartupHandler("workspace-deletion-markers") {
            replayWorkspaceDeletionsBeforeExpose()
        }
        tabCoordinator.registerStartupHandler("browsing-data-purge-markers") {
            replayBrowsingDataPurgeMarkersAlreadyLocked()
        }
        tabCoordinator.registerStartupHandler("tab-deletion-markers") {
            replayDeletionMarkersBeforeExpose()
        }
        // Pending-dismiss batch killed mid-window commits before expose; a
        // killed batch never resurrects and never offers Undo after restart.
        tabCoordinator.registerStartupHandler("pending-dismiss-commits") {
            replayPendingDismissCommitsBeforeExpose()
        }
    }

    /**
     * Cold-start entry point. Safe to call from Main (e.g. MainActivity
     * after chrome renders): callers share one process-owned attempt.
     * IO runs off Main, session initiation runs on Main, and failure is an
     * explicit retryable result with a zero-session safe fallback.
     */
    suspend fun performColdStartRecovery(): ProcessStartup.State = processStartup.awaitReady()

    private suspend fun recoverProcessState() {
        ensureStartupHandlers()
        val start = SystemClock.elapsedRealtime()
        try {
            // Capture the seed workspace on the caller thread before entering IO so we never
            // hop IO -> Main -> IO while Frame 1 Compose is busy on the Main thread.
            val seed = workspaces.firstOrNull()
            val seedId = seed?.id?.toString()
            val seedName = seed?.name ?: "Personal"
            val seedEmoji = seed?.emoji ?: "♥"
            val seedTheme = seed?.theme ?: com.flowlynx.browser.workspaces.WorkspaceTheme.INDIGO_BLOOM.key
            storageInitDeferred?.await()
            if (metadataRepository == null || appPreferences == null) initMetadataStore()
            metadataInitializationFailure?.let { throw it }
            checkNotNull(appPreferences)
            val (hydrated, preloadedPrefs) = withContext(Dispatchers.IO) {
                startupStorageBoundary?.invoke()
                val repository = checkNotNull(metadataRepository)
                val preSeedPrefs = appPreferences?.readRawPreferencesSnapshot()
                val onboardingDecision = com.flowlynx.browser.onboarding.FastSetupPolicy.resolveStartupDecision(
                    onboardingCompleted = preSeedPrefs?.let { appPreferences?.onboardingCompletedFrom(it) },
                    hasExistingWorkspacePointer = !preSeedPrefs?.let { appPreferences?.activeWorkspaceIdFrom(it) }.isNullOrBlank(),
                )
                when (onboardingDecision) {
                    com.flowlynx.browser.onboarding.FastSetupPolicy.StartupDecision.MIGRATE_EXISTING_USER -> {
                        runCatching { appPreferences?.setOnboardingCompleted(true) }
                    }
                    com.flowlynx.browser.onboarding.FastSetupPolicy.StartupDecision.SHOW_FRESH_INSTALL -> {
                        runCatching { appPreferences?.setOnboardingCompleted(false) }
                    }
                    else -> Unit
                }
                needsFastSetup = com.flowlynx.browser.onboarding.FastSetupPolicy.shouldShowOnboarding(onboardingDecision)
                val storedLastSeenVersion = preSeedPrefs?.let { appPreferences?.lastSeenVersionCodeFrom(it) }
                notificationOptInPillDismissed = preSeedPrefs?.get(AppPreferences.NOTIFICATION_OPT_IN_PILL_DISMISSED) == true
                notificationPermissionRequested = preSeedPrefs?.get(AppPreferences.NOTIFICATION_PERMISSION_REQUESTED) == true
                showWhatsNewUpgradePill = com.flowlynx.browser.release.UpgradeBannerPolicy.shouldShowUpgradePill(
                    onboardingDecision = onboardingDecision,
                    lastSeenVersionCode = storedLastSeenVersion,
                    currentVersionCode = currentVersionCode(),
                )
                repository.seedDefaultWorkspace(
                    seedId,
                    seedName,
                    seedEmoji,
                    theme = seedTheme,
                )
                appPreferences?.ensureActiveWorkspacePointer(seedId)
                val hydratedList = readHydratedWorkspacesFromIo(repository)
                val prefsSnap = appPreferences?.readRawPreferencesSnapshot()
                hydratedList to prefsSnap
            }
            coroutineContext.ensureActive()
            if (hydrated.isNotEmpty()) {
                workspaces.clear()
                workspaces.addAll(hydrated)
                workspaceIndex = workspaceIndex.coerceIn(workspaces.indices)
                for (workspace in workspaces) {
                    workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(
                        0, maxOf(0, workspace.tabs.size - 1),
                    )
                }
            }
            // The dispatcher owns admission; registered handlers must use already-locked bodies.
            tabCoordinator.replayStartupHandlers()
            resolveStartupPointersAndSelect(preloadedPrefs)
            runCatching { activeWorkspace() }.getOrNull()?.takeIf { !it.isPrivate }?.let {
                lastStandardWorkspaceId = it.id
            }
            val knownTabs = workspaces.filterNot { it.isPrivate }
                .flatMap { it.tabs }.filterNot { it.isPrivate }.map { it.id.toString() }.toSet()
            coroutineContext.ensureActive()
            initiateSingleForegroundRestore()
            // Clean up any stray checkpoint temp files asynchronously after startup completes.
            metadataScope.launch { runCatching { deleteStrayCheckpointFiles(knownTabs) } }
        } catch (error: Exception) {
            // Settle partially created sessions before publishing failure or
            // admitting retry. A canceled attempt cannot later mutate RAM.
            withContext(NonCancellable + Dispatchers.Main) {
                for (workspace in workspaces) for (tab in workspace.tabs) {
                    tab.generation += 1
                    runCatching { tab.session?.setActive(false) }
                    runCatching { tab.session?.close() }
                    tab.session = null
                }
                workspaces.clear()
                workspaceIndex = 0
                ensureDefaultWorkspace()
            }
            throw error
        } finally {
            val elapsed = SystemClock.elapsedRealtime() - start
            lastColdStartElapsedMillis = elapsed
            lastColdStartOutcome = StartupRecovery.coldStartOutcome(elapsed)
        }
    }

    /**
     * Hydrate standard Room metadata into memory with residency rebuilt, not
     * trusted: every tab starts SUSPENDED (`session == null`); recovery
     * quality comes from checkpoint-file presence plus safe-URL validity.
     * Private state is never hydrated (all entries are standard); rows with
     * non-UUID ids are skipped defensively.
     */
    private suspend fun readHydratedWorkspacesFromIo(repository: MetadataRepository): ArrayList<Workspace> {
        val entities = repository.listWorkspacesOrdered()
        val hydrated = ArrayList<Workspace>(entities.size)
        for (entity in entities) {
            val workspaceId = try {
                UUID.fromString(entity.id)
            } catch (_: Exception) {
                continue
            }
            val visible = repository.listVisibleTabs(entity.id)
            val tabs = ArrayList<Tab>(visible.size)
            // Room persists standard workspaces only, so hydration targets a
            // standard workspace; the explicit guard below keeps a pin from
            // ever hydrating into a private one.
            val hydratedIsPrivate = false
            for (row in visible) {
                val hydratedTab = StartupRecovery.hydrateTab(
                    row.id,
                    row.safeUrl,
                    hasCheckpointFileFor(row.id),
                ) ?: continue
                tabs.add(
                    Tab(
                        id = hydratedTab.tabId,
                        session = null,
                        currentUrl = hydratedTab.currentUrl,
                        title = "",
                        checkpointRevision = row.checkpointRevision,
                        recoveryQuality = if (row.checkpointRevision > 0) hydratedTab.quality
                            else if (hydratedTab.fallbackUrl.isNotEmpty()) RecoveryQuality.RELOAD_ONLY else RecoveryQuality.NONE,
                        recoveryFallbackUrl = hydratedTab.fallbackUrl,
                        // Pins resolve only from surviving standard rows after
                        // marker replay; stale entries never recreate tabs.
                        isSharedPinned = row.sharedPinned && !hydratedIsPrivate,
                        // Spec 6.2: standard per-tab desktop mode hydrates
                        // from the durable flag (existing overrides untouched).
                        // Hydration targets standard workspaces only, so the
                        // private guard is structural (never hydrated).
                        desktopSite = row.desktopSite && !hydratedIsPrivate,
                    ),
                )
            }
            hydrated.add(
                Workspace(
                    name = entity.name,
                    emoji = entity.emoji,
                    tabs = tabs.toMutableList(),
                    activeTabIndex = 0,
                    id = workspaceId,
                    theme = com.flowlynx.browser.workspaces.WorkspaceManager.sanitizeTheme(entity.theme),
                ),
            )
        }
        return hydrated
    }

    private suspend fun hydrateWorkspacesFromMetadata() {
        val hydrated = withContext(Dispatchers.IO) {
            readHydratedWorkspacesFromIo(checkNotNull(metadataRepository))
        }
        coroutineContext.ensureActive()
        if (hydrated.isEmpty()) return
        workspaces.clear()
        workspaces.addAll(hydrated)
        workspaceIndex = workspaceIndex.coerceIn(workspaces.indices)
        for (workspace in workspaces) {
            workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(
                0, maxOf(0, workspace.tabs.size - 1),
            )
        }
    }

    /** Checkpoint-file presence for one row id; invalid ids never touch disk. */
    private fun hasCheckpointFileFor(rowId: String): Boolean = try {
        checkpointFile(UUID.fromString(rowId)).isFile
    } catch (_: Exception) {
        false
    }

    /**
     * Resolve DataStore pointers via `resolvePointer` with invalid-pointer
     * fallback to the first standard workspace by order, then its first tab.
     * An empty workspace keeps a null tab (zero sessions); an absent standard
     * workspace creates the default before navigation. Private pointers are
     * never recovered: only ids present in the hydrated standard order win.
     */
    private suspend fun resolveStartupPointersAndSelect(
        preloadedPrefs: androidx.datastore.preferences.core.Preferences? = null,
    ) {
        if (workspaces.isEmpty()) {
            withContext(Dispatchers.Main) { ensureDefaultWorkspace() }
            val seed = workspaces.firstOrNull() ?: return
            try {
                metadataRepository?.seedDefaultWorkspace(
                    seed.id.toString(),
                    seed.name,
                    seed.emoji,
                    theme = seed.theme,
                )
            } catch (_: Exception) {
            }
            try {
                appPreferences?.ensureActiveWorkspacePointer(seed.id.toString())
            } catch (_: Exception) {
            }
            return
        }
        val preferences = appPreferences
        val orderedWorkspaces = workspaces.map { it.id.toString() }
        // Single DataStore snapshot read instead of 1 + N sequential flow reads.
        val rawPrefs = preloadedPrefs ?: preferences?.readRawPreferencesSnapshot()
        val storedWorkspace = rawPrefs?.let { preferences?.activeWorkspaceIdFrom(it) }
        val tabsByWorkspace =
            workspaces.associate { it.id.toString() to it.tabs.map { tab -> tab.id.toString() } }
        // Resolve per-workspace tab pointers from the single snapshot with first-by-order fallback.
        val layout = StartupRecovery.resolveStartupLayout(
            orderedWorkspaces,
            storedWorkspace,
            tabsByWorkspace,
        ) { workspaceId ->
            rawPrefs?.let {
                preferences?.resolvedActiveTabIdFrom(it, workspaceId, tabsByWorkspace[workspaceId] ?: emptyList())
            }
        }
        workspaceIndex = layout.workspaceIndex.coerceIn(workspaces.indices)
        for (workspace in workspaces) {
            workspace.activeTabIndex =
                (layout.tabIndexByWorkspaceId[workspace.id.toString()] ?: 0)
                    .coerceIn(0, maxOf(0, workspace.tabs.size - 1))
        }
        workspaceIndex = workspaceIndex.coerceIn(workspaces.indices)
    }

    /**
     * Delete stray checkpoint files: tmp leftovers plus any `.state` file
     * whose tab id is not a hydrated standard tab (includes stray private
     * files, which are never recovered). Never touches non-state files.
     */
    private fun deleteStrayCheckpointFiles(known: Set<String>) {
        val dir = try {
            sessionsDir()
        } catch (_: Exception) {
            return
        }
        val files = try {
            dir.listFiles()
        } catch (_: Exception) {
            null
        } ?: return
        for (file in files) {
            if (!StartupRecovery.shouldDeleteCheckpointFile(file.name, known)) continue
            try {
                file.delete()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Initiate at most one foreground restore on Main. Background tabs stay
     * SUSPENDED with no network/DOM wait. Uses `ensureSessionForTab` plus
     * `restoreAfterOpen` so compatible authenticated checkpoints restore,
     * else a safe-URL reload or the empty recovery card. URL input, tab
     * selection, and Close stay operational in every branch.
     */
    private fun initiateSingleForegroundRestore() {
        if (workspaces.isEmpty()) return
        val workspace = activeWorkspace()
        val tab = workspace.activeTabOrNull()
        val hasCheckpoint = try {
            tab != null && checkpointFile(tab.id).isFile
        } catch (_: Exception) {
            false
        }
        when (val decision = StartupRecovery.decideForegroundRestore(
            hasTab = tab != null,
            pendingDelete = tab?.pendingDelete == true,
            isPrivate = tab?.isPrivate == true,
            hasSession = tab?.session != null,
            hasCheckpointFile = hasCheckpoint,
            hasLiveStateCopy = !tab?.latestStateCopy.isNullOrEmpty(),
            currentUrl = tab?.currentUrl ?: "",
            fallbackUrl = tab?.recoveryFallbackUrl ?: "",
        )) {
            StartupRecovery.ForegroundRestoreDecision.EmptyWorkspace -> {
                // Empty workspace opens zero sessions and focuses URL input.
                uiCallbacks?.onRecoveryLoading(null)
                uiCallbacks?.onEmptyRecoveryChanged(false)
                uiCallbacks?.onFocusUrlInput()
                return
            }
            StartupRecovery.ForegroundRestoreDecision.Skip -> return
            StartupRecovery.ForegroundRestoreDecision.EmptyCard -> {
                val live = tab ?: return
                if (live.currentUrl.isNotEmpty()) live.currentUrl = ""
                if (live.recoveryQuality != RecoveryQuality.CHECKPOINT) {
                    live.recoveryQuality = RecoveryQuality.NONE
                }
                uiCallbacks?.onRecoveryLoading(null)
                uiCallbacks?.onEmptyRecoveryChanged(true)
                uiCallbacks?.onFocusUrlInput()
                return
            }
            is StartupRecovery.ForegroundRestoreDecision.Reload -> {
                val live = tab ?: return
                live.currentUrl = decision.safeUrl
                live.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                live.recoveryFallbackUrl = decision.safeUrl
            }
            StartupRecovery.ForegroundRestoreDecision.CheckpointRestore -> {
                if (tab == null) return
            }
        }
        val triggeredRestore = hasCheckpoint || !tab?.latestStateCopy.isNullOrEmpty()
        if (tab == null) return
        val session = checkNotNull(ensureSessionForTab(workspace, tab)) { "Foreground initiation failed" }
        if (!triggeredRestore) {
            // No checkpoint path owned navigation; do the honest safe-URL reload.
            val safe = SafeNavigationUrl.revalidate(tab.currentUrl.ifEmpty { null })
                ?: SafeNavigationUrl.revalidate(tab.recoveryFallbackUrl.ifEmpty { null })
            if (safe != null) {
                loadRecoveryUrl(workspace, tab, session, safe)
                uiCallbacks?.onRecoveryLoading(loadingTextFor(RecoveryQuality.RELOAD_ONLY))
                uiCallbacks?.onEmptyRecoveryChanged(false)
            }
        }
        // Deactivate-before-activate: background sessions off, foreground on.
        activateForeground()
        notifyToolbarState()
        uiCallbacks?.onUrlChanged(tab.currentUrl)
        if (tab.session == null) uiCallbacks?.onFocusUrlInput()
    }

    /** Record a suspended-restore initiation verdict, kept separate from cold start. */
    fun recordSuspendedRestoreTiming(startMillis: Long) {
        val elapsed = SystemClock.elapsedRealtime() - startMillis
        lastSuspendedRestoreElapsedMillis = elapsed
        lastSuspendedRestoreOutcome = StartupRecovery.suspendedRestoreOutcome(elapsed)
    }

    /** Record a workspace-switch chrome/selection verdict (150 ms reference target). */
    fun recordWorkspaceSwitchTiming(startMillis: Long) {
        val elapsed = SystemClock.elapsedRealtime() - startMillis
        lastWorkspaceSwitchElapsedMillis = elapsed
        lastWorkspaceSwitchOutcome = StartupRecovery.workspaceSwitchOutcome(elapsed)
    }

    private data class PersistedWorkspace(
        val id: String,
        val name: String,
        val emoji: String,
        val theme: String,
        val sortOrder: Int,
        val tabs: List<TabSnapshot>,
        val activeTabId: String?,
    )

    private data class MetadataSnapshotRequest(
        val workspaces: List<PersistedWorkspace>,
        val activeId: String?,
        val ownershipEpoch: Long,
    )
    private val pendingCheckpointInvalidations = mutableMapOf<UUID, Any>()
    private val checkpointInvalidationsInFlight = mutableSetOf<UUID>()
    private class PendingNavigationSnapshot(var latest: MetadataSnapshotRequest)
    private var pendingNavigationSnapshot: PendingNavigationSnapshot? = null

    fun persistMetadataSnapshot() {
        // Structural commands are barriers: never conflate navigation across their snapshots.
        pendingNavigationSnapshot = null
        val request = captureMetadataSnapshotRequest() ?: return
        enqueuePendingDismissStorage {
            runCatching {
                tabCoordinator.serialized { writeMetadataSnapshot(request.workspaces, request.activeId, request.ownershipEpoch) }
            }
        }
    }

    private fun persistNavigationMetadataSnapshot() {
        val request = captureMetadataSnapshotRequest() ?: return
        pendingNavigationSnapshot?.let { it.latest = request; return }
        val pending = PendingNavigationSnapshot(request)
        pendingNavigationSnapshot = pending
        enqueuePendingDismissStorage {
            runCatching {
                tabCoordinator.serialized {
                    val latest = withContext(Dispatchers.Main) {
                        if (pendingNavigationSnapshot === pending) pendingNavigationSnapshot = null
                        pending.latest
                    }
                    writeMetadataSnapshot(latest.workspaces, latest.activeId, latest.ownershipEpoch)
                }
            }
        }
    }

    /** RAM fences writers immediately; only committed authority retirement changes cold recovery. */
    private fun invalidateSamePathCheckpoint(workspace: Workspace, tab: Tab) {
        if (tab.isPrivate || workspace.isPrivate || tab.pendingDelete || tab.pendingDismiss) return
        val token = pendingCheckpointInvalidations.getOrPut(tab.id) { Any() }
        if (!checkpointInvalidationsInFlight.add(tab.id)) return
        enqueuePendingDismissStorage(onCancelledBeforeStart = {
            withContext(Dispatchers.Main) { checkpointInvalidationsInFlight.remove(tab.id) }
        }) {
            try {
                tabCoordinator.serialized {
                    val live = withContext(Dispatchers.Main) {
                        findTabById(tab.id)?.let { it.first === workspace && it.second === tab &&
                            !tab.pendingDelete && workspace.id !in purgingWorkspaceIds &&
                            !tabCoordinator.isWorkspaceFenced(workspace.id.toString()) } == true
                    }
                    if (!live) {
                        withContext(Dispatchers.Main) {
                            if (pendingCheckpointInvalidations[tab.id] === token) pendingCheckpointInvalidations.remove(tab.id)
                        }
                        return@serialized
                    }
                    val committed = runCatching { metadataRepository?.invalidateCheckpointForNavigation(
                        tab.id.toString(), workspace.id.toString()) == true }.getOrDefault(false)
                    withContext(Dispatchers.Main) {
                        // This is durable document authority, independent of native-session generation.
                        // Every writer stays blocked until the same surviving owner's reset commits.
                        if (committed && findTabById(tab.id)?.second === tab) {
                            tab.checkpointRevision = 0
                            tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                            tab.recoveryFallbackUrl = SafeNavigationUrl.produce(tab.currentUrl).orEmpty()
                        }
                        if (committed && pendingCheckpointInvalidations[tab.id] === token) {
                            pendingCheckpointInvalidations.remove(tab.id)
                            requestCheckpoint(tab)
                        }
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { checkpointInvalidationsInFlight.remove(tab.id) }
            }
        }
    }

    private fun captureMetadataSnapshotRequest(): MetadataSnapshotRequest? {
        if (!isStartupReady) return null
        // SQL can already be committed while RAM still describes the old owners.
        // Capture only after handoff reconciliation; an epoch alone cannot fence that window.
        if (movingWorkspaceIds.isNotEmpty()) {
            metadataSnapshotDeferred = true
            return null
        }
        if (purgingWorkspaceIds.isNotEmpty()) metadataSnapshotDeferred = true
        val payload = buildMetadataSnapshotPayload() ?: return null
        val (allSnapshot, allActiveId) = payload
        val snapshot = allSnapshot.filterNot { UUID.fromString(it.id) in purgingWorkspaceIds }
        val activeId = allActiveId?.takeUnless { UUID.fromString(it) in purgingWorkspaceIds }
        val ownershipEpoch = metadataRepository?.snapshotOwnershipEpoch() ?: return null
        return MetadataSnapshotRequest(snapshot, activeId, ownershipEpoch)
    }

    /** Main-confined snapshot computation: pure projection over live RAM state. */
    private fun buildMetadataSnapshotPayload(): Pair<List<PersistedWorkspace>, String?>? {
        if (metadataRepository == null) return null
        // Unified RAM routing via the pure projector: private workspaces,
        // tabs, and pointers never reach Room/DataStore.
        val inputs = workspaces.mapIndexed { index, workspace ->
            val active = workspace.activeTabOrNull()
            com.flowlynx.browser.workspaces.WorkspaceManager.SnapshotWorkspaceInput(
                id = workspace.id.toString(),
                name = workspace.name,
                emoji = workspace.emoji,
                theme = workspace.theme,
                sortOrder = index,
                isPrivate = workspace.isPrivate,
                tabs = workspace.tabs.map { tab ->
                    val safe = SafeNavigationUrl.produce(tab.currentUrl) ?: ""
                    com.flowlynx.browser.workspaces.WorkspaceManager.SnapshotTabInput(
                        stableId = tab.id.toString(),
                        safeUrl = safe,
                        domainLabel = SafeNavigationUrl.domainLabel(safe),
                        isPrivate = tab.isPrivate,
                        hidden = tab.pendingDelete || tab.pendingDismiss,
                    )
                },
                activeTabStableId = active?.id?.toString(),
                activeTabIsPrivate = active?.isPrivate == true,
            )
        }
        val activeWorkspace = workspaces.getOrNull(workspaceIndex)
        val (projected, activeId) =
            com.flowlynx.browser.workspaces.WorkspaceManager.projectStandardSnapshot(
                inputs,
                activeWorkspace?.id?.toString(),
                activeWorkspace?.isPrivate == true,
            )
        val snapshot = projected.map { persisted ->
            PersistedWorkspace(
                id = persisted.id,
                name = persisted.name,
                emoji = persisted.emoji,
                theme = persisted.theme,
                sortOrder = persisted.sortOrder,
                tabs = persisted.tabs.map { tab ->
                    val live = workspaces
                        .firstOrNull { it.id.toString() == persisted.id }
                        ?.tabs?.firstOrNull { it.id.toString() == tab.stableId }
                    val pinned = live?.isSharedPinned == true
                    // Spec 6.2: standard per-tab desktop mode persists from
                    // the live flag; private tabs never reach this projection
                    // (dropped in projectStandardSnapshot), and the explicit
                    // guard below keeps a private flag from ever persisting.
                    val desktop = live?.desktopSite == true && live.isPrivate != true
                    TabSnapshot(
                        tab.safeUrl,
                        tab.domainLabel,
                        stableId = tab.stableId,
                        sharedPinned = pinned,
                        desktopSite = desktop,
                    )
                },
                activeTabId = persisted.activeTabStableId,
            )
        }
        return snapshot to activeId
    }

    /**
     * Snapshot IO body. Call only under [TabSessionCoordinator.serialized];
     * never calls [persistMetadataSnapshot] (the gate is not reentrant).
     */
    private suspend fun writeMetadataSnapshot(
        snapshot: List<PersistedWorkspace>,
        activeId: String?,
        ownershipEpoch: Long = metadataRepository?.snapshotOwnershipEpoch() ?: 0L,
    ) {
        val repository = metadataRepository ?: return
        if (repository.snapshotOwnershipEpoch() != ownershipEpoch) return
        val preferences = appPreferences
        snapshot.forEach { persisted ->
            if (UUID.fromString(persisted.id) in purgingWorkspaceIds) return@forEach
            val rowIds = repository.saveWorkspaceSnapshot(
                persisted.id,
                persisted.name,
                persisted.emoji,
                persisted.theme,
                persisted.sortOrder,
                persisted.tabs,
                isPrivate = false,
                expectedOwnershipEpoch = ownershipEpoch,
            )
            val visibleIds = persisted.tabs.mapNotNull { it.stableId }
            val activeRowId = persisted.activeTabId?.let { stable ->
                val position = visibleIds.indexOf(stable)
                if (position != -1) rowIds.getOrNull(position) else null
            } ?: rowIds.firstOrNull()
            preferences?.setActiveTabId(persisted.id, activeRowId, isPrivate = false)
        }
        if (activeId != null && UUID.fromString(activeId) !in purgingWorkspaceIds)
            preferences?.setActiveWorkspaceId(activeId, isPrivate = false)
    }

    fun ensureDefaultWorkspace() {
        requireMainThread()
        if (workspaces.isNotEmpty()) return
        val default = Workspace(
            id = fastStartupUuid(),
            name = "Personal",
            emoji = "♥",
            theme = com.flowlynx.browser.workspaces.WorkspaceTheme.INDIGO_BLOOM.key,
            tabs = mutableListOf(),
            activeTabIndex = 0,
        )
        workspaces.add(default)
        workspaceIndex = 0
        // Empty entry: no session allocated until navigation.
        // Spec 6.2: fresh tabs adopt the global desktop default before
        // their session first navigates; existing overrides never change here.
        default.tabs.add(Tab(id = fastStartupUuid(), currentUrl = "", desktopSite = desktopSiteDefault))
        default.activeTabIndex = 0
    }

    fun activeWorkspace(): Workspace {
        check(workspaces.isNotEmpty()) { "No workspace available" }
        workspaceIndex = workspaceIndex.coerceIn(workspaces.indices)
        return workspaces[workspaceIndex]
    }

    fun hasTabs(): Boolean = try {
        activeWorkspace().tabs.any { !it.pendingDelete && !it.pendingDismiss }
    } catch (_: Exception) {
        false
    }

    fun activeTabOrNull(): Tab? = try {
        activeWorkspace().activeTabOrNull()
    } catch (_: Exception) {
        null
    }

    fun activeTab(): Tab {
        val workspace = activeWorkspace()
        val tab = workspace.activeTabOrNull()
            ?: throw IllegalStateException("No tab available")
        return tab
    }

    fun residentSessionCount(): Int =
        workspaces.sumOf { ws -> ws.tabs.count { it.session != null && !it.pendingDelete } } +
            pendingDismissals.count { it.tab.session != null }

    fun createNewSession(contextId: UUID, owner: Tab? = null, isPrivate: Boolean = false): GeckoSession {
        requireMainThread()
        check(contextId !in purgingWorkspaceIds) { "Workspace purge unresolved" }
        // Private isolation: stable UUID contextId plus usePrivateMode(true)
        // configured before open(runtime). In-place conversion is forbidden:
        // privacy comes from the owner tab or the explicit flag, never mutated later.
        val privateMode = isPrivate || owner?.isPrivate == true
        // Spec 6.2: UA + viewport mode share the one tested decision
        // ([TabSessionCoordinator.resolveDesktopMode]): the owner tab's
        // recorded mode wins in both directions, and the cached global
        // default governs only when there is no owner. Set once here
        // before open(runtime); live settings are never mutated (toggling
        // rebuilds the session instead). contextId immutability unchanged.
        val desktopMode = tabCoordinator.resolveDesktopMode(owner?.desktopSite, desktopSiteDefault)
        val settings = GeckoSessionSettings.Builder()
            .contextId(contextId.toString())
            .usePrivateMode(privateMode)
            .userAgentMode(
                if (desktopMode) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                else GeckoSessionSettings.USER_AGENT_MODE_MOBILE,
            )
            .viewportMode(
                if (desktopMode) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                else GeckoSessionSettings.VIEWPORT_MODE_MOBILE,
            )
            // Explicit background-media config: verified playback may continue
            // while `setActive(false)` stays enforced; ownership still comes
            // only from the media-session delegate below, never from setActive.
            .suspendMediaWhenInactive(false)
            .build()
        val newSession = GeckoSession(settings)
        val ownerId = owner?.id
        val creationGeneration = owner?.generation ?: 0L
        newSession.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) {
                val workspace = workspaces.firstOrNull { it.id == contextId } ?: return
                val tab = workspace.tabs.firstOrNull { it.id == ownerId } ?: return
                if (tab.session !== session || tab.generation != creationGeneration || tab.pendingDelete || tab.pendingDismiss ||
                    activeWorkspace().id != contextId || activeTabOrNull()?.id != ownerId ||
                    tabCoordinator.isWorkspaceFenced(contextId.toString()) || contextId in purgingWorkspaceIds) return
                uiCallbacks?.onPageScroll(session, contextId, tab.id, creationGeneration, scrollY)
            }
        }
        var awaitingInitialDocument = true
        var loadingRecoveryAttempt: RecoveryAttempt? = null
        newSession.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                sess: GeckoSession,
                url: String?,
                p2: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                p3: Boolean,
            ) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace != null && tabIndex != -1) {
                    // Fenced workspace: stale callback after delete is rejected.
                    if (tabCoordinator.isWorkspaceFenced(workspace.id.toString()) || workspace.id in purgingWorkspaceIds) return
                    val tab = workspace.tabs[tabIndex]
                    // Generation gate: stale callbacks after close are rejected.
                    if (tab.pendingDelete || tab.pendingDismiss) return
                    if (ownerId != null && tab.id != ownerId) return
                    if (tab.generation != creationGeneration) return
                    // Bundled offline page never becomes navigation state: it
                    // carries no safe URL and must never reach persistence.
                    if (com.flowlynx.browser.recovery.ErrorRecovery.OFFLINE_PAGE_URL == url) return
                    // The newly opened engine's blank document is not the checkpoint's
                    // location. Keep the safe owner metadata while recovery is pending.
                    val blankDocument = url == null || url == "about:blank"
                    if (blankDocument && (recoveryAttempts.containsKey(sess) || pendingRestores.containsKey(sess) ||
                            (awaitingInitialDocument && tab.currentUrl.isNotEmpty() && tab.currentUrl != "about:blank") ||
                            (awaitingInitialDocument && tab.recoveryQuality == RecoveryQuality.RELOAD_ONLY &&
                                SafeNavigationUrl.revalidate(tab.recoveryFallbackUrl) != null))) return
                    val isInitialCommit = awaitingInitialDocument && !blankDocument &&
                        !recoveryAttempts.containsKey(sess) && !pendingRestores.containsKey(sess)
                    awaitingInitialDocument = false
                    tab.pendingNavigationSnapshot = null
                    val previousUrl = tab.currentUrl
                    tab.currentUrl = url ?: ""
                    if (previousUrl != tab.currentUrl) {
                        val wasReady = tab.previewDocumentReady
                        permissionDocumentChanged(sess)
                        tab.previewDocumentReady = wasReady
                        // New document: engine security is unknown again (the
                        // lock falls back to the scheme-derived state) and
                        // prior live grants died with the old document.
                        tab.isSecure = null
                        clearActivePermissionGrants(tab.id)
                    }
                    // Gecko can report the failed destination again after
                    // onLoadError while committing its error document. That
                    // location is not a successful retry: preserve the visible
                    // offline/Retry state. Explicit navigation/retry clears the
                    // failure before dispatch; a different destination resolves it.
                    val sameFailedDocument = tab.isOffline && tab.loadFailed && previousUrl == tab.currentUrl
                    if (!sameFailedDocument) {
                        tab.isOffline = false
                        tab.isCrashed = false
                        tab.restoreFailed = false
                        tab.loadFailed = false
                    }
                    if (!sameFailedDocument && (previousUrl != tab.currentUrl || isInitialCommit) &&
                        !workspace.isPrivate && !tab.isPrivate &&
                        !com.flowlynx.browser.history.GlobalHistoryPolicy.isSearchEngineResultsUrl(tab.currentUrl)
                    ) {
                        val recordUrl = tab.currentUrl
                        val recordTitle = tab.title
                        val recordWorkspaceId = workspace.id.toString()
                        val safe = SafeNavigationUrl.produce(recordUrl)
                        if (safe != null) {
                            val host = SafeNavigationUrl.domainLabel(safe)
                            val cleanTitle = com.flowlynx.browser.history.GlobalHistoryPolicy.sanitizeTitle(recordTitle, host)
                            if (lastRecordedHistoryByTab.size > 128) lastRecordedHistoryByTab.clear()
                            lastRecordedHistoryByTab[tab.id] = safe to cleanTitle
                            metadataScope.launch {
                                runCatching {
                                    metadataRepository?.recordGlobalHistoryVisit(
                                        rawUrl = recordUrl,
                                        rawTitle = recordTitle,
                                        isPrivateWorkspace = false,
                                        isPrivateTab = false,
                                        workspaceId = recordWorkspaceId,
                                    )
                                }
                            }
                        }
                    }
                    if (previousUrl != tab.currentUrl) {
                        if (RecoveryDestinationPolicy.requiresAuthorityInvalidation(previousUrl, tab.currentUrl)) {
                            invalidateSamePathCheckpoint(workspace, tab)
                        }
                        if (SafeNavigationUrl.produce(previousUrl) != SafeNavigationUrl.produce(tab.currentUrl)) {
                            persistNavigationMetadataSnapshot()
                        }
                        requestCheckpoint(tab)
                    }
                }
                if (runCatching { sess == activeTabOrNull()?.session }.getOrDefault(false)) {
                    if (com.flowlynx.browser.recovery.ErrorRecovery.OFFLINE_PAGE_URL != url) {
                        uiCallbacks?.onUrlChanged(url)
                    }
                    // A committed location can precede document completion.
                    uiCallbacks?.onRecoveryLoading(currentRecoveryLoadingText())
                    uiCallbacks?.onErrorSurfaceChanged()
                    // Spec 6.3: the lock re-renders from the scheme fallback
                    // until the new document's engine signal arrives.
                    uiCallbacks?.onSecurityStateChanged(activeTabOrNull()?.isSecure)
                }
            }

            override fun onCanGoBack(sess: GeckoSession, canGoBack: Boolean) {
                onDelegateHistoryChanged(sess, back = canGoBack, forward = null)
            }

            override fun onCanGoForward(sess: GeckoSession, canGoForward: Boolean) {
                onDelegateHistoryChanged(sess, back = null, forward = canGoForward)
            }

            override fun onLoadError(
                sess: GeckoSession,
                uri: String?,
                error: WebRequestError,
            ): GeckoResult<String>? {
                // Bundled-page loads never re-enter error handling.
                if (uri == com.flowlynx.browser.recovery.ErrorRecovery.OFFLINE_PAGE_URL) return null
                try {
                    handleLoadError(sess, uri, error)
                } catch (_: Exception) {
                }
                // Let Gecko finish this failed navigation with its error document.
                // A second loadUri here races a promptly requested Retry.
                val (workspace, index) = findTab(sess)
                val tab = workspace?.tabs?.getOrNull(index)
                return if (tab?.isOffline == true) {
                    GeckoResult.fromValue(com.flowlynx.browser.recovery.ErrorRecovery.OFFLINE_PAGE_URL)
                } else null
            }
        }
        newSession.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(sess: GeckoSession, title: String?) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace != null && tabIndex != -1) {
                    if (tabCoordinator.isWorkspaceFenced(workspace.id.toString()) || workspace.id in purgingWorkspaceIds) return
                    val tab = workspace.tabs[tabIndex]
                    if (tab.pendingDelete || tab.pendingDismiss) return
                    if (ownerId != null && tab.id != ownerId) return
                    if (tab.generation != creationGeneration) return
                    tab.title = title ?: ""
                    if (!workspace.isPrivate && !tab.isPrivate && tab.currentUrl.isNotBlank() &&
                        !com.flowlynx.browser.history.GlobalHistoryPolicy.isSearchEngineResultsUrl(tab.currentUrl)
                    ) {
                        val updateUrl = tab.currentUrl
                        val updateTitle = tab.title
                        val safe = SafeNavigationUrl.produce(updateUrl)
                        if (safe != null) {
                            val host = SafeNavigationUrl.domainLabel(safe)
                            val cleanTitle = com.flowlynx.browser.history.GlobalHistoryPolicy.sanitizeTitle(updateTitle, host)
                            val cached = lastRecordedHistoryByTab[tab.id]
                            if (cleanTitle != host && (cached == null || cached.first != safe || cached.second != cleanTitle)) {
                                lastRecordedHistoryByTab[tab.id] = safe to cleanTitle
                                metadataScope.launch {
                                    runCatching {
                                        metadataRepository?.updateGlobalHistoryTitle(
                                            rawUrl = updateUrl,
                                            rawTitle = updateTitle,
                                            isPrivateWorkspace = false,
                                            isPrivateTab = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    uiCallbacks?.onTabMetadataChanged(workspace.id, tab.id)
                }
            }

            override fun onFullScreen(sess: GeckoSession, fullScreen: Boolean) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace != null && tabIndex != -1) {
                    if (tabCoordinator.isWorkspaceFenced(workspace.id.toString()) || workspace.id in purgingWorkspaceIds) return
                    val tab = workspace.tabs[tabIndex]
                    if (tab.session !== sess || tab.pendingDelete || tab.pendingDismiss) return
                    if (ownerId != null && tab.id != ownerId) return
                    if (tab.generation != creationGeneration) return
                    tab.isFullscreen = fullScreen
                    if (activeWorkspace().id == workspace.id && activeTabOrNull() === tab) {
                        uiCallbacks?.onFullScreenChanged(fullScreen)
                    }
                }
            }

            override fun onContextMenu(
                sess: GeckoSession,
                screenX: Int,
                screenY: Int,
                element: GeckoSession.ContentDelegate.ContextElement,
            ) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace == null || tabIndex == -1) return
                if (tabCoordinator.isWorkspaceFenced(workspace.id.toString()) || workspace.id in purgingWorkspaceIds) return
                val tab = workspace.tabs[tabIndex]
                if (tab.session !== sess || tab.pendingDelete || tab.pendingDismiss) return
                if (ownerId != null && tab.id != ownerId) return
                if (tab.generation != creationGeneration) return
                val isVisiblePane = activeWorkspace().id == workspace.id &&
                    (activeTabOrNull() === tab || tab.id in visibleSplitPaneTabIds)
                if (!isVisiblePane) return
                val kind = when (element.type) {
                    GeckoSession.ContentDelegate.ContextElement.TYPE_IMAGE ->
                        com.flowlynx.browser.menu.ContextMenuPolicy.MediaKind.IMAGE
                    GeckoSession.ContentDelegate.ContextElement.TYPE_VIDEO ->
                        com.flowlynx.browser.menu.ContextMenuPolicy.MediaKind.VIDEO
                    GeckoSession.ContentDelegate.ContextElement.TYPE_AUDIO ->
                        com.flowlynx.browser.menu.ContextMenuPolicy.MediaKind.AUDIO
                    else -> com.flowlynx.browser.menu.ContextMenuPolicy.MediaKind.NONE
                }
                val label = element.title?.takeIf { it.isNotBlank() }
                    ?: element.altText?.takeIf { it.isNotBlank() }
                uiCallbacks?.onContextMenuRequested(
                    WebContextMenuRequest(
                        tabId = tab.id,
                        screenX = screenX,
                        screenY = screenY,
                        linkUrl = element.linkUri,
                        mediaUrl = element.srcUri,
                        mediaKind = kind,
                        title = label,
                    ),
                )
            }

            override fun onFirstComposite(sess: GeckoSession) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace == null || tabIndex == -1) return
                val tab = workspace.tabs[tabIndex]
                if (tab.session !== sess || tab.pendingDelete || tab.pendingDismiss) return
                if (ownerId != null && tab.id != ownerId) return
                if (tab.generation != creationGeneration) return
                tab.hasPaintedCurrentDocument = true
                if (tab.isLoading && tab.loadProgress in 1..99) {
                    scheduleStalledProgressSettle(tab, creationGeneration)
                }
            }

            override fun onFirstContentfulPaint(sess: GeckoSession) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace == null || tabIndex == -1) return
                val tab = workspace.tabs[tabIndex]
                if (tab.session !== sess || tab.pendingDelete || tab.pendingDismiss) return
                if (ownerId != null && tab.id != ownerId) return
                if (tab.generation != creationGeneration) return
                tab.hasPaintedCurrentDocument = true
                if (tab.isLoading && tab.loadProgress in 1..99) {
                    scheduleStalledProgressSettle(tab, creationGeneration)
                }
            }

            override fun onExternalResponse(
                sess: GeckoSession,
                response: org.mozilla.geckoview.WebResponse,
            ) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace == null || tabIndex == -1) return
                if (tabCoordinator.isWorkspaceFenced(workspace.id.toString()) || workspace.id in purgingWorkspaceIds) return
                val tab = workspace.tabs[tabIndex]
                if (tab.session !== sess || tab.pendingDelete || tab.pendingDismiss) return
                if (ownerId != null && tab.id != ownerId) return
                if (tab.generation != creationGeneration) return
                val isForeground = activeWorkspace().id == workspace.id && activeTabOrNull() === tab
                cancelStalledProgressSettle(tab.id)
                tab.isLoading = false
                tab.loadProgress = 0
                val rollback = com.flowlynx.browser.downloads.ExternalResponseRollbackPolicy
                    .resolveRollback(tab.pendingNavigationSnapshot)
                tab.pendingNavigationSnapshot = null
                if (rollback != null) {
                    tab.currentUrl = rollback.previousUrl
                    tab.title = rollback.previousTitle
                    tab.isSecure = rollback.previousIsSecure
                    tab.isOffline = rollback.previousIsOffline
                    tab.isCrashed = rollback.previousIsCrashed
                    tab.certBlocked = rollback.previousCertBlocked
                    tab.restoreFailed = rollback.previousRestoreFailed
                    tab.loadFailed = rollback.previousLoadFailed
                    persistNavigationMetadataSnapshot()
                    uiCallbacks?.onTabMetadataChanged(workspace.id, tab.id)
                    if (isForeground) {
                        uiCallbacks?.onUrlChanged(tab.currentUrl)
                        uiCallbacks?.onSecurityStateChanged(tab.isSecure)
                        uiCallbacks?.onPageLoadProgress(false, 0)
                        uiCallbacks?.onErrorSurfaceChanged()
                        notifyToolbarState()
                    }
                } else if (isForeground) {
                    uiCallbacks?.onPageLoadProgress(false, 0)
                }
                val headers = response.headers
                val disposition = headers.entries.firstOrNull {
                    it.key.equals("content-disposition", ignoreCase = true)
                }?.value
                val contentType = headers.entries.firstOrNull {
                    it.key.equals("content-type", ignoreCase = true)
                }?.value
                val request = com.flowlynx.browser.downloads.DownloadPolicy.resolve(
                    url = response.uri,
                    contentDisposition = disposition,
                    contentType = contentType,
                    isPrivate = workspace.isPrivate,
                ) ?: return
                uiCallbacks?.onDownloadRequested(request)
            }

            override fun onCrash(sess: GeckoSession) {
                try {
                    handleContentCrash(sess, ownerId, creationGeneration)
                } catch (_: Exception) {
                }
            }

            override fun onKill(sess: GeckoSession) {
                try {
                    handleContentKill(sess, ownerId, creationGeneration)
                } catch (_: Exception) {
                }
            }
        }
        newSession.progressDelegate = object : GeckoSession.ProgressDelegate {
            override fun onPageStart(sess: GeckoSession, url: String) {
                val (workspace, index) = findTab(sess)
                val tab = workspace?.tabs?.getOrNull(index) ?: return
                if (tab.session !== sess || tab.generation != creationGeneration || tab.pendingDelete || tab.pendingDismiss ||
                    (ownerId != null && tab.id != ownerId) || workspace.id in purgingWorkspaceIds ||
                    tabCoordinator.isWorkspaceFenced(workspace.id.toString())) return
                // Includes reloads with unchanged URLs and link-driven navigation.
                permissionDocumentChanged(sess)
                val isRealDoc = url != "about:blank" && url != com.flowlynx.browser.recovery.ErrorRecovery.OFFLINE_PAGE_URL
                if (isRealDoc) {
                    cancelStalledProgressSettle(tab.id)
                    tab.hasPaintedCurrentDocument = false
                    tab.isLoading = true
                    tab.loadProgress = 10
                    if (activeWorkspace().id == workspace.id && activeTabOrNull() === tab) {
                        uiCallbacks?.onPageLoadProgress(true, 10)
                    }
                }
                // A new native history/reload navigation can keep the same URL.
                // Its real start supersedes an earlier offline failure; the late
                // location-only callback of an error document must not do so.
                if (isRealDoc &&
                    tab.isOffline && tab.loadFailed) {
                    tab.isOffline = false
                    tab.loadFailed = false
                    if (activeWorkspace().id == workspace.id && activeTabOrNull() === tab) uiCallbacks?.onErrorSurfaceChanged()
                }
                // Opening a session emits an unrelated initial blank document.
                // Only a real document started by this dispatched attempt may finish it.
                loadingRecoveryAttempt = recoveryAttempts[sess]?.takeIf {
                    it.dispatched && isRealDoc
                }
            }

            override fun onProgressChange(sess: GeckoSession, progress: Int) {
                val (workspace, index) = findTab(sess)
                val tab = workspace?.tabs?.getOrNull(index) ?: return
                if (tab.session !== sess || tab.generation != creationGeneration || tab.pendingDelete || tab.pendingDismiss ||
                    (ownerId != null && tab.id != ownerId) || workspace.id in purgingWorkspaceIds ||
                    tabCoordinator.isWorkspaceFenced(workspace.id.toString())) return
                if (tab.isOffline || tab.certBlocked || tab.isCrashed) {
                    cancelStalledProgressSettle(tab.id)
                    if (tab.isLoading || tab.loadProgress != 0) {
                        tab.isLoading = false
                        tab.loadProgress = 0
                        if (activeWorkspace().id == workspace.id && activeTabOrNull() === tab) {
                            uiCallbacks?.onPageLoadProgress(false, 0)
                        }
                    }
                    return
                }
                val clamped = progress.coerceIn(0, 100)
                val loading = clamped in 1..99
                tab.loadProgress = clamped
                tab.isLoading = loading
                if (loading && tab.hasPaintedCurrentDocument) {
                    scheduleStalledProgressSettle(tab, creationGeneration)
                } else if (!loading) {
                    cancelStalledProgressSettle(tab.id)
                }
                if (activeWorkspace().id == workspace.id && activeTabOrNull() === tab) {
                    uiCallbacks?.onPageLoadProgress(loading, clamped)
                }
            }

            override fun onPageStop(sess: GeckoSession, success: Boolean) {
                val (workspace, index) = findTab(sess)
                val tab = workspace?.tabs?.getOrNull(index) ?: return
                if (tab.session !== sess || tab.generation != creationGeneration || tab.pendingDelete || tab.pendingDismiss ||
                    (ownerId != null && tab.id != ownerId) || workspace.id in purgingWorkspaceIds ||
                    tabCoordinator.isWorkspaceFenced(workspace.id.toString())) return
                cancelStalledProgressSettle(tab.id)
                loadingRecoveryAttempt?.let { attempt ->
                    if (recoveryAttempts[sess] === attempt) recoveryAttempts.remove(sess)
                }
                loadingRecoveryAttempt = null
                tab.isLoading = false
                tab.loadProgress = 100
                tab.previewDocumentReady = success
                uiCallbacks?.onTabMetadataChanged(workspace.id, tab.id)
                if (activeWorkspace().id == workspace.id && activeTabOrNull() === tab) {
                    uiCallbacks?.onPageLoadProgress(false, 100)
                    uiCallbacks?.onRecoveryLoading(currentRecoveryLoadingText())
                    uiCallbacks?.onErrorSurfaceChanged()
                }
            }

            override fun onSessionStateChange(
                sess: GeckoSession,
                state: GeckoSession.SessionState,
            ) {
                // Copy-on-Main: snapshot the latest engine state without blocking.
                // Never calls saveState(); never waits for a new callback.
                val copyString = try {
                    GeckoSession.SessionState(state).toString()
                } catch (_: Exception) {
                    null
                } ?: return
                // Bound in-memory retention; oversized snapshots skip checkpointing.
                if (copyString.length > MAX_STATE_COPY_CHARS) return
                val (workspace, tabIndex) = findTab(sess)
                val tab = if (workspace != null && tabIndex != -1) {
                    // Fenced workspace: stale snapshot after delete is rejected.
                    if (tabCoordinator.isWorkspaceFenced(workspace.id.toString()) || workspace.id in purgingWorkspaceIds) return
                    workspace.tabs[tabIndex]
                } else {
                    return
                }
                if (tab.session !== sess || (owner != null && tab !== owner)) return
                if (tab.pendingDelete || tab.pendingDismiss) return
                if (ownerId != null && tab.id != ownerId) return
                if (tab.generation != creationGeneration) return
                if (tab.isPrivate || workspace?.isPrivate == true) return
                if (pendingRestores.containsKey(sess)) return
                if (tab.latestStateCopy == copyString) return
                tab.latestStateCopy = copyString
                requestCheckpoint(tab)
            }

            override fun onSecurityChange(
                sess: GeckoSession,
                securityInfo: GeckoSession.ProgressDelegate.SecurityInformation,
            ) {
                // Spec 6.3 engine-truthful lock state: every verified signal
                // is recorded on the tab (RAM-only) under the same
                // owner/generation fence. A verified-secure signal still
                // clears a stale cert block; failure states arrive via
                // onLoadError (default-block there).
                val (workspace, tabIndex) = findTab(sess)
                if (workspace != null && tabIndex != -1) {
                    if (tabCoordinator.isWorkspaceFenced(workspace.id.toString()) || workspace.id in purgingWorkspaceIds) return
                    val tab = workspace.tabs[tabIndex]
                    if (tab.pendingDelete || tab.pendingDismiss) return
                    if (ownerId != null && tab.id != ownerId) return
                    if (tab.generation != creationGeneration) return
                    val changed = tab.isSecure != securityInfo.isSecure
                    tab.isSecure = securityInfo.isSecure
                    val isForeground =
                        runCatching { sess == activeTabOrNull()?.session }.getOrDefault(false)
                    if (securityInfo.isSecure && tab.certBlocked) {
                        tab.certBlocked = false
                        if (isForeground) {
                            uiCallbacks?.onErrorSurfaceChanged()
                        }
                        notifyToolbarState()
                    }
                    if (changed && isForeground) {
                        uiCallbacks?.onSecurityStateChanged(securityInfo.isSecure)
                    }
                }
            }
        }
        newSession.historyDelegate = object : GeckoSession.HistoryDelegate {
            override fun onHistoryStateChange(
                sess: GeckoSession,
                historyList: GeckoSession.HistoryDelegate.HistoryList,
            ) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace == null || tabIndex == -1) return
                if (tabCoordinator.isWorkspaceFenced(workspace.id.toString()) || workspace.id in purgingWorkspaceIds) return
                val tab = workspace.tabs[tabIndex]
                if (tab.session !== sess || tab.pendingDelete || tab.pendingDismiss) return
                if (ownerId != null && tab.id != ownerId) return
                if (tab.generation != creationGeneration) return
                val urls = ArrayList<String?>(historyList.size)
                for (i in 0 until historyList.size) {
                    urls.add(historyList[i].uri)
                }
                tab.liveHistorySnapshot = com.flowlynx.browser.history.HistoryInspector.fromLiveHistory(
                    rawUrls = urls,
                    rawCurrentIndex = historyList.currentIndex,
                )
            }
        }
        // Verified single background-audio pin: only `onPlay` acquires
        // ownership; `onActivated`/metadata alone never pins. Pause/stop/
        // deactivate clear ownership and release pin/wake-lock. Every callback
        // is generation-gated so stale events after close/evict are rejected.
        newSession.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onActivated(sess: GeckoSession, media: MediaSession) {
                val (workspace, index) = findTab(sess)
                val tab = workspace?.tabs?.getOrNull(index)
                val id = ownerId ?: tab?.id ?: return
                if (tab != null && tab.generation == creationGeneration) {
                    tab.hasPaintedCurrentDocument = true
                    if (tab.isLoading && tab.loadProgress in 1..99) {
                        scheduleStalledProgressSettle(tab, creationGeneration)
                    }
                }
                trackAudioMediaSession(id, creationGeneration, media)
            }

            override fun onMetadata(sess: GeckoSession, media: MediaSession, meta: MediaSession.Metadata) {
                val id = ownerId ?: findTab(sess).let { (workspace, index) ->
                    if (workspace != null && index != -1) workspace.tabs[index].id else return
                }
                handleMediaMetadataUpdated(id, creationGeneration, meta)
            }

            override fun onFeatures(sess: GeckoSession, media: MediaSession, features: Long) {
                val id = ownerId ?: findTab(sess).let { (workspace, index) ->
                    if (workspace != null && index != -1) workspace.tabs[index].id else return
                }
                handleMediaFeaturesUpdated(id, creationGeneration, features)
            }

            override fun onPositionState(sess: GeckoSession, media: MediaSession, state: MediaSession.PositionState) {
                val id = ownerId ?: findTab(sess).let { (workspace, index) ->
                    if (workspace != null && index != -1) workspace.tabs[index].id else return
                }
                handleMediaPositionUpdated(id, creationGeneration, state)
            }

            override fun onFullscreen(
                sess: GeckoSession,
                media: MediaSession,
                enabled: Boolean,
                meta: MediaSession.ElementMetadata?,
            ) {
                val id = ownerId ?: findTab(sess).let { (workspace, index) ->
                    if (workspace != null && index != -1) workspace.tabs[index].id else return
                }
                handleMediaFullscreenUpdated(id, creationGeneration, enabled, meta)
            }

            override fun onPlay(sess: GeckoSession, media: MediaSession) {
                val (workspace, index) = findTab(sess)
                val tab = workspace?.tabs?.getOrNull(index)
                val id = ownerId ?: tab?.id ?: return
                if (tab != null && tab.generation == creationGeneration) {
                    tab.hasPaintedCurrentDocument = true
                    if (tab.isLoading) {
                        cancelStalledProgressSettle(tab.id)
                        tab.isLoading = false
                        tab.loadProgress = 100
                        if (workspace != null && activeWorkspace().id == workspace.id && activeTabOrNull() === tab) {
                            uiCallbacks?.onPageLoadProgress(false, 100)
                        }
                    }
                }
                handleVerifiedAudioPlaying(id, creationGeneration, media)
            }

            override fun onPause(sess: GeckoSession, media: MediaSession) {
                val id = ownerId ?: findTab(sess).let { (workspace, index) ->
                    if (workspace != null && index != -1) workspace.tabs[index].id else return
                }
                handleAudioPaused(id, creationGeneration)
            }

            override fun onStop(sess: GeckoSession, media: MediaSession) {
                val id = ownerId ?: findTab(sess).let { (workspace, index) ->
                    if (workspace != null && index != -1) workspace.tabs[index].id else return
                }
                handleAudioPlaybackEnded(id, creationGeneration)
            }

            override fun onDeactivated(sess: GeckoSession, media: MediaSession) {
                val id = ownerId ?: findTab(sess).let { (workspace, index) ->
                    if (workspace != null && index != -1) workspace.tabs[index].id else return
                }
                handleAudioPlaybackEnded(id, creationGeneration)
            }
        }
        // v1.5.4 Web prompts: Web Share API (`navigator.share` on YouTube and across
        // the web) plus core JS alert/confirm/prompt, `<select>` choice pickers,
        // before-unload, and form-repost prompts. Owner, generation, and foreground
        // fencing guarantees stale/background sessions never hijack the active UI.
        newSession.promptDelegate = object : GeckoSession.PromptDelegate {
            private fun activePromptHost(sess: GeckoSession): WebPromptHost? {
                val (workspace, index) = findTab(sess)
                if (workspace == null || index == -1) return null
                if (tabCoordinator.isWorkspaceFenced(workspace.id.toString()) || workspace.id in purgingWorkspaceIds) return null
                val tab = workspace.tabs[index]
                if (tab.session !== sess || tab.pendingDelete || tab.pendingDismiss) return null
                if (ownerId != null && tab.id != ownerId) return null
                if (tab.generation != creationGeneration) return null
                val isVisible = activeWorkspace().id == workspace.id &&
                    (activeTabOrNull() === tab || tab.id in visibleSplitPaneTabIds)
                if (!isVisible) return null
                return webPromptHost
            }

            override fun onSharePrompt(
                sess: GeckoSession,
                prompt: GeckoSession.PromptDelegate.SharePrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val host = activePromptHost(sess)
                    ?: return GeckoResult.fromValue(
                        prompt.confirm(GeckoSession.PromptDelegate.SharePrompt.Result.ABORT),
                    )
                return host.onSharePrompt(prompt)
            }

            override fun onAlertPrompt(
                sess: GeckoSession,
                prompt: GeckoSession.PromptDelegate.AlertPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val host = activePromptHost(sess) ?: return GeckoResult.fromValue(prompt.dismiss())
                return host.onAlertPrompt(prompt)
            }

            override fun onButtonPrompt(
                sess: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ButtonPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val host = activePromptHost(sess) ?: return GeckoResult.fromValue(prompt.dismiss())
                return host.onButtonPrompt(prompt)
            }

            override fun onTextPrompt(
                sess: GeckoSession,
                prompt: GeckoSession.PromptDelegate.TextPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val host = activePromptHost(sess) ?: return GeckoResult.fromValue(prompt.dismiss())
                return host.onTextPrompt(prompt)
            }

            override fun onChoicePrompt(
                sess: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ChoicePrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val host = activePromptHost(sess) ?: return GeckoResult.fromValue(prompt.dismiss())
                return host.onChoicePrompt(prompt)
            }

            override fun onBeforeUnloadPrompt(
                sess: GeckoSession,
                prompt: GeckoSession.PromptDelegate.BeforeUnloadPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val host = activePromptHost(sess) ?: return GeckoResult.fromValue(prompt.dismiss())
                return host.onBeforeUnloadPrompt(prompt)
            }

            override fun onRepostConfirmPrompt(
                sess: GeckoSession,
                prompt: GeckoSession.PromptDelegate.RepostConfirmPrompt,
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val host = activePromptHost(sess) ?: return GeckoResult.fromValue(prompt.dismiss())
                return host.onRepostConfirmPrompt(prompt)
            }
        }
        // Spec 6.3 workspace-scoped origin permissions: camera, microphone,
        // geolocation, and push requests gate on one native prompt (origin +
        // capability) with workspace/privacy-scoped overrides. Owner and
        // generation fencing mirrors the navigation/content delegates: stale
        // callbacks deny safely with no prompt and no write. Exactly-once
        // engine resolution holds for every path (stored, prompt, stale).
        newSession.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission,
            ): GeckoResult<Int>? {
                val autoplayKind = when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE ->
                        SitePermissions.AutoplayKind.INAUDIBLE
                    GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ->
                        SitePermissions.AutoplayKind.AUDIBLE
                    else -> null
                }
                if (autoplayKind != null) {
                    val (workspace, index) = findTab(session)
                    val tab = workspace?.tabs?.getOrNull(index)
                    val stale = tab == null ||
                        tab.session !== session ||
                        tab.generation != creationGeneration ||
                        tab.pendingDelete ||
                        tab.pendingDismiss ||
                        (ownerId != null && tab.id != ownerId) ||
                        workspace.id in purgingWorkspaceIds ||
                        tabCoordinator.isWorkspaceFenced(workspace.id.toString())
                    val allowed = !stale && SitePermissions.defaultAutoplayAllowed(autoplayKind)
                    val value = if (allowed) {
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                    } else {
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
                    }
                    return GeckoResult.fromValue(value)
                }
                val caps = when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION ->
                        setOf(SitePermissions.Capability.GEOLOCATION)
                    GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION ->
                        setOf(SitePermissions.Capability.NOTIFICATION)
                    else -> return null
                }
                val result = GeckoResult<Int>()
                val settled = AtomicBoolean(false)
                fun settle(value: Int) {
                    if (settled.compareAndSet(false, true)) {
                        try {
                            result.complete(value)
                        } catch (_: Exception) {
                        }
                    }
                }
                handleSitePermissionRequest(
                    session = session,
                    requestUri = perm.uri,
                    requested = caps,
                    ownerId = ownerId,
                    creationGeneration = creationGeneration,
                    grant = {
                        settle(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                    },
                    deny = {
                        settle(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                    },
                )
                return result
            }

            override fun onMediaPermissionRequest(
                session: GeckoSession,
                uri: String,
                video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<GeckoSession.PermissionDelegate.MediaSource>?,
                callback: GeckoSession.PermissionDelegate.MediaCallback,
            ) {
                val videos = video?.toList().orEmpty()
                val audios = audio?.toList().orEmpty()
                val caps = buildSet {
                    if (videos.isNotEmpty()) add(SitePermissions.Capability.CAMERA)
                    if (audios.isNotEmpty()) add(SitePermissions.Capability.MICROPHONE)
                }
                val settled = AtomicBoolean(false)
                fun safeGrant() {
                    if (!settled.compareAndSet(false, true)) return
                    try {
                        callback.grant(videos.firstOrNull(), audios.firstOrNull())
                    } catch (_: Exception) {
                    }
                }
                fun safeDeny() {
                    if (!settled.compareAndSet(false, true)) return
                    try {
                        callback.reject()
                    } catch (_: Exception) {
                    }
                }
                // Empty media sets carry no capturable device: deny safely.
                if (caps.isEmpty()) {
                    safeDeny()
                    return
                }
                handleSitePermissionRequest(
                    session = session,
                    requestUri = uri,
                    requested = caps,
                    ownerId = ownerId,
                    creationGeneration = creationGeneration,
                    grant = ::safeGrant,
                    deny = ::safeDeny,
                )
            }

            override fun onAndroidPermissionsRequest(
                session: GeckoSession,
                permissions: Array<String>?,
                callback: GeckoSession.PermissionDelegate.Callback,
            ) {
                // Engine-level Android request: grant only what the OS already
                // holds. The required runtime permissions go through the
                // platform flow in the prompt path before an Allow resolves,
                // so this path never prompts; missing OS grants reject so the
                // engine fails closed without stalling navigation.
                val missing = permissions?.toList().orEmpty().filterNot { isOsPermissionGranted(it) }
                try {
                    val found = findTabById(ownerId ?: return callback.reject())
                    val tab = found?.second
                    val validOwner = found != null && tab?.session === session &&
                        tab.generation == creationGeneration && !tab.pendingDelete && !tab.pendingDismiss &&
                        activeTabOrNull() === tab && uiCallbacks != null && permissionUiActive &&
                        !tabCoordinator.isWorkspaceFenced(found.first.id.toString()) &&
                        found.first.id !in purgingWorkspaceIds
                    if (validOwner && missing.isEmpty()) callback.grant() else callback.reject()
                } catch (_: Exception) {
                }
            }
        }
        try {
            newSession.open(runtime)
        } catch (error: Exception) {
            runCatching { newSession.close() }
            throw error
        }
        return newSession
    }

    // --- Spec 6.3 workspace-scoped origin permission engine. ---
    //
    // All entry points run on Main (delegates are @UiThread); durable reads
    // and writes go through [metadataScope] off Main. Every resolution path
    // (stored Block, stored Allow + OS flow, prompt Allow/Deny/Cancel,
    // stale fence, missing prompter) calls exactly one of [grant]/[deny]
    // exactly once. No credential-bearing origins, userinfo, query/fragment,
    // full URLs, or titles ever reach storage or logs: only safe origins.

    /** OS-level grant check for one Android runtime permission name. */
    private fun isOsPermissionGranted(permission: String): Boolean {
        // POST_NOTIFICATIONS needs no runtime grant below API 33.
        if (permission == "android.permission.POST_NOTIFICATIONS" &&
            android.os.Build.VERSION.SDK_INT < 33
        ) {
            return true
        }
        return try {
            checkSelfPermission(permission) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
    }

    private fun postToMain(block: () -> Unit) {
        try {
            Handler(Looper.getMainLooper()).post {
                try {
                    block()
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }
    }

    /** Own the operation before any asynchronous store read or native UI. */
    private fun handleSitePermissionRequest(
        session: GeckoSession,
        requestUri: String?,
        requested: Set<SitePermissions.Capability>,
        ownerId: UUID?,
        creationGeneration: Long,
        grant: () -> Unit,
        deny: () -> Unit,
    ) {
        requireMainThread()
        invalidateStaleSitePermission()
        val tab = ownerId?.let { findTabById(it)?.second }
        val workspace = ownerId?.let { findTabById(it)?.first }
        val ui = uiCallbacks
        val origin = if (requestUri == null) SafeNavigationUrl.originOf(tab?.currentUrl)
            else SafeNavigationUrl.originOf(requestUri)
        if (requested.isEmpty() || tab == null || workspace == null || ui == null || !permissionUiActive || origin == null ||
            tab.session !== session || tab.generation != creationGeneration ||
            tab.pendingDelete || tab.pendingDismiss || activeTabOrNull() !== tab ||
            workspace.id in purgingWorkspaceIds || tabCoordinator.isWorkspaceFenced(workspace.id.toString()) ||
            pendingSitePermission != null || osPermissionHandoff != null) {
            deny()
            return
        }
        // Any suppressed part denies the whole media request; never synthesize a partial grant.
        if (requested.map { revokeSuppressPrompts.remove(tab.id to it) }.any { it }) {
            deny()
            return
        }
        val request = PermissionPromptRequest(tab.id, workspace.id.toString(), creationGeneration,
            origin, requested, tab.isPrivate || workspace.isPrivate, storedAllow = false)
        val pending = PendingSitePermission(request, session, permissionDocuments[session] ?: 0L, tab.currentUrl, ui, grant, deny)
        pendingSitePermission = pending
        val cached = requested.associateWith { cap ->
            permissionDecisionCache[scopeKey(request.workspaceId, origin, cap, request.isPrivate)]
        }
        val uncached = requested.filter { cached[it] == null }.toSet()
        if (uncached.isEmpty()) {
            deliverSitePermissionDecision(pending, cached)
            return
        }
        val lookup = metadataScope.launch {
            permissionReadBoundary?.invoke()
            val fetched = uncached.associateWith { cap ->
                try { permissionStore?.decision(request.workspaceId, origin, cap, request.isPrivate) }
                catch (_: Exception) { null }
            }
            coroutineContext.ensureActive()
            postToMain {
                val merged = requested.associateWith { cap ->
                    permissionDecisionCache[scopeKey(request.workspaceId, origin, cap, request.isPrivate)] ?: fetched[cap]
                }
                deliverSitePermissionDecision(pending, merged)
            }
        }
        pending.lookupJob = lookup
        lookup.invokeOnCompletion { cause ->
            if (cause != null) postToMain { settleSitePermission(pending, PromptChoice.CANCEL) }
        }
    }

    private fun deliverSitePermissionDecision(
        pending: PendingSitePermission,
        stored: Map<SitePermissions.Capability, SitePermissions.Decision?>,
    ) {
        if (!isPermissionRequestCurrent(pending.request)) {
            settleSitePermission(pending, PromptChoice.CANCEL)
            return
        }
        val route = SitePermissions.routeFor(stored, pending.request.capabilities)
        if (route == SitePermissions.Route.AUTO_DENY) {
            settleSitePermission(pending, PromptChoice.CANCEL)
            return
        }
        val request = pending.request.copy(storedAllow = route == SitePermissions.Route.AUTO_ALLOW)
        if (!request.state.beginNativeConsent()) return
        val prompter = permissionPrompter ?: run { settleSitePermission(pending, PromptChoice.CANCEL); return }
        try {
            prompter(request) { choice ->
                // Gecko sessions, terminal state and the decision cache are Main-confined.
                if (Looper.myLooper() == Looper.getMainLooper()) settleSitePermission(pending, choice)
                else postToMain { settleSitePermission(pending, choice) }
            }
        } catch (_: Exception) {
            settleSitePermission(pending, PromptChoice.CANCEL)
        }
    }

    private fun settleSitePermission(pending: PendingSitePermission, choice: PromptChoice) {
        requireMainThread()
        if (pendingSitePermission !== pending) return
        val request = pending.request
        val valid = permissionOwnerCurrent(pending)
        val actualChoice = if (!valid || (choice == PromptChoice.ALLOW &&
                !SitePermissions.osPermissionsFor(request.capabilities).all(::isOsPermissionGranted)))
            PromptChoice.CANCEL else choice
        // No callback (including a duplicate Deny after Allow) can mutate settled decisions.
        if (!request.state.claimTerminal()) return
        pendingSitePermission = null
        pending.lookupJob?.cancel()
        pending.lookupJob = null
        if (!valid) runCatching { pending.ui.onPermissionRequestCancelled(request) }
        if (actualChoice != PromptChoice.CANCEL) {
            val decision = if (actualChoice == PromptChoice.ALLOW) SitePermissions.Decision.ALLOW
                else SitePermissions.Decision.BLOCK
            for (cap in request.capabilities) {
                permissionDecisionCache[scopeKey(request.workspaceId, request.origin, cap, request.isPrivate)] = decision
            }
            enqueuePermissionPublication(request.workspaceId) { store ->
                for (cap in request.capabilities) store.save(request.workspaceId, request.origin, cap,
                    decision, isPrivate = request.isPrivate)
            }
        }
        if (actualChoice == PromptChoice.ALLOW) {
            activePermissionGrants.getOrPut(request.tabId) { mutableSetOf() }.addAll(request.capabilities)
            pending.grant()
        } else pending.deny()
    }

    private val permissionPublicationEpochs = mutableMapOf<UUID, Long>()

    private fun enqueuePermissionPublication(workspaceId: String, write: suspend (PermissionStore) -> Unit) {
        requireMainThread()
        val id = runCatching { UUID.fromString(workspaceId) }.getOrNull() ?: return
        if (id in purgingWorkspaceIds) return
        val epoch = permissionPublicationEpochs[id] ?: 0L
        enqueuePendingDismissStorage {
            runCatching {
                tabCoordinator.serialized {
                    val admissible = withContext(Dispatchers.Main) {
                        (permissionPublicationEpochs[id] ?: 0L) == epoch
                    }
                    if (admissible) permissionStore?.let { write(it) }
                }
            }
        }
    }

    /**
     * Spec 6.3 Site Settings read: stored overrides for one origin/scope
     * (Ask = absent). Main-safe (Room suspend calls are main-safe); null or
     * unsafe origins yield an empty map. Never throws.
     */
    suspend fun siteDecisionsFor(
        workspaceId: String,
        origin: String?,
        isPrivate: Boolean,
    ): Map<SitePermissions.Capability, SitePermissions.Decision> {
        if (origin == null) return emptyMap()
        return try {
            permissionStore?.decisionsForOrigin(workspaceId, origin, isPrivate) ?: emptyMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /**
     * Spec 6.3 Site Settings write. Must run on Main (session ops are
     * Main-confined). A null [decision] resets to Ask; otherwise the
     * override persists (standard) or stays RAM-only (private). Block/Reset
     * revocation stops active media/location via verified engine calls
     * (`stop` + `reload`, which re-enters the gate and now denies); the
     * reload's own re-request is one-shot suppressed, so Reset returns to
     * Ask without an instant re-prompt. The reload only fires when the tab
     * still shows the revoked origin. Never throws.
     */
    fun setSitePermission(
        workspaceId: String,
        origin: String?,
        capability: SitePermissions.Capability,
        decision: SitePermissions.Decision?,
        tabId: UUID?,
        isPrivate: Boolean,
    ) {
        requireMainThread()
        val permissionOwnerId = runCatching { UUID.fromString(workspaceId) }.getOrNull() ?: return
        if (permissionOwnerId in purgingWorkspaceIds) return
        val safeOrigin = origin?.let { SafeNavigationUrl.originOf(it) } ?: return
        val key = scopeKey(workspaceId, safeOrigin, capability, isPrivate)
        if (decision == null) {
            permissionDecisionCache.remove(key)
        } else {
            permissionDecisionCache[key] = decision
        }
        enqueuePermissionPublication(workspaceId) { store ->
            if (decision == null) store.reset(workspaceId, safeOrigin, capability, isPrivate)
            else store.save(workspaceId, safeOrigin, capability, decision, isPrivate = isPrivate)
        }

        // Allow (re)grants need no engine action; the next request auto-allows.
        // A fresh Allow also consumes any pending revoke suppression for this
        // tab/capability so the reload-triggered re-request is not wrongly
        // denied after the user re-granted.
        if (decision == SitePermissions.Decision.ALLOW) {
            if (tabId != null) revokeSuppressPrompts.remove(tabId to capability)
            return
        }
        if (!SitePermissions.stopsActiveAccess(capability)) return
        val liveTabId = tabId ?: return
        val live = findTabById(liveTabId)?.second ?: return
        if (live.session == null || live.pendingDelete || live.pendingDismiss) return
        if (activePermissionGrants[liveTabId]?.contains(capability) != true) return
        // Only the tab still showing the revoked origin reloads; a tab that
        // moved on keeps its document (its grants died with navigation).
        if (SafeNavigationUrl.originOf(live.currentUrl) != safeOrigin) {
            activePermissionGrants[liveTabId]?.remove(capability)
            return
        }
        activePermissionGrants[liveTabId]?.remove(capability)
        revokeSuppressPrompts.add(liveTabId to capability)
        try {
            live.session?.stop()
        } catch (_: Exception) {
        }
        try {
            live.session?.let { permissionDocumentChanged(it) }
            live.session?.reload()
        } catch (_: Exception) {
        }
    }

    // --- Spec 3.6 error recovery: offline / crash / certificate. ---
    //
    // All session/view mutations on Main under the single shared runtime;
    // every reload re-enters admission (ensureSessionForTab) plus the
    // SafeNavigationUrl gate. Diagnostics carry outcome codes only, never
    // full URLs/titles/queries. No second runtime, no duplicate session on
    // crash/reload/retry, no saveState calls, no new schemas.

    /**
     * Classify one engine load failure. Cert failures block by default;
     * offline/DNS/reset failures show the bundled page with Retry (cached
     * only when actually held); anything else marks inline retry.
     * Must run on Main (session ops are Main-confined).
     */
    fun handleLoadError(session: GeckoSession, uri: String?, error: WebRequestError) {
        requireMainThread()
        val found = workspaces.flatMap { it.tabs }.firstOrNull { it.session === session }
            ?: return
        if (found.pendingDelete || found.pendingDismiss) return
        if (tabCoordinator.isWorkspaceFenced(
                workspaces.firstOrNull { ws -> ws.tabs.any { it.id == found.id } }?.id.toString(),
            )
        ) {
            return
        }
        // Subframe/tracker failures carry their own uri: only the top-level
        // destination may mark the tab. The bundled asset never re-enters.
        if (!uri.isNullOrEmpty() && uri != com.flowlynx.browser.recovery.ErrorRecovery.OFFLINE_PAGE_URL &&
            uri != found.currentUrl && uri != found.recoveryFallbackUrl
        ) {
            return
        }
        val code = error.code
        val category = error.category
        cancelRecovery(session)
        cancelStalledProgressSettle(found.id)
        found.pendingNavigationSnapshot = null
        found.isLoading = false
        found.loadProgress = 0
        found.hasPaintedCurrentDocument = false
        val isForegroundErrorTab = activeTabOrNull() === found
        when {
            com.flowlynx.browser.recovery.ErrorRecovery.isCertError(code, category) -> {
                // Default-block TLS: no navigation, warning state only.
                found.certBlocked = true
                found.isOffline = false
                found.loadFailed = false
                if (isForegroundErrorTab) {
                    uiCallbacks?.onPageLoadProgress(false, 0)
                }
                uiCallbacks?.onRecoveryLoading(null)
                uiCallbacks?.onErrorSurfaceChanged()
                notifyToolbarState()
            }
            else -> {
                // Offline-class presentation for every non-cert failure (the
                // classifier covers offline/DNS/reset; unknown errors still
                // need a visible Retry surface, never silent LIVE with a
                // dangling loadFailed flag).
                val safe = com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
                    found.currentUrl, found.recoveryFallbackUrl,
                )
                if (safe != null) found.recoveryFallbackUrl = safe
                found.isOffline = true
                found.networkErrorKind = com.flowlynx.browser.recovery.ErrorRecovery.classifyNetworkError(code, category)
                found.loadFailed = true
                found.restoreFailed = false
                // Cached option only when a real checkpoint exists for the same host.
                val cachedStateUrl = com.flowlynx.browser.history.HistoryInspector
                    .parseSnapshot(found.latestStateCopy)
                    ?.let { snap -> snap.entries.getOrNull(snap.currentIndex)?.url }
                val hasCheckpointFile = runCatching { checkpointFile(found.id).isFile }.getOrDefault(false)
                found.hasCachedCopy = com.flowlynx.browser.recovery.ErrorRecovery.hasCachedCopyForUrl(
                    recoveryQuality = found.recoveryQuality,
                    hasCheckpointFile = hasCheckpointFile,
                    failedUrl = found.currentUrl,
                    cachedStateUrl = cachedStateUrl,
                )
                if (isForegroundErrorTab) {
                    uiCallbacks?.onPageLoadProgress(false, 0)
                }
                uiCallbacks?.onRecoveryLoading(null)
                uiCallbacks?.onErrorSurfaceChanged()
                notifyToolbarState()
            }
        }
    }

    /**
     * Retire a crashed content session safely: pause audio/pin, deactivate,
     * close, null the reference, bump the generation, and mark RELOAD_ONLY
     * with only a safe fallback. Workspace/tab identity (UUID, index) is
     * preserved; no second runtime/session is created here.
     */
    fun handleContentCrash(session: GeckoSession, ownerId: UUID?, creationGeneration: Long) {
        requireMainThread()
        val located = workspaces.flatMap { it.tabs }.firstOrNull { it.session === session }
            ?: ownerId?.let { findTabById(it)?.second }?.takeIf { it.session === session }
            ?: return
        if (located.pendingDelete || located.pendingDismiss) return
        if (ownerId != null && located.id != ownerId) return
        if (located.generation != creationGeneration) return
        cancelRecovery(session)
        val retired = com.flowlynx.browser.recovery.ErrorRecovery.prepareCrashRetire(
            located.id.toString(), located.generation, located.currentUrl, located.recoveryFallbackUrl,
        )
        pauseAndReleasePinForClosing(located.id)
        try {
            located.session?.setActive(false)
        } catch (_: Exception) {
        }
        if (lastWebExtensionActiveSession === session) {
            syncWebExtensionActiveTab(null)
        }
        try {
            located.session?.close()
        } catch (_: Exception) {
        }
        located.session = null
        val wasFullscreen = located.isFullscreen
        located.isFullscreen = false
        located.latestStateCopy = null
        located.liveHistorySnapshot = null
        located.generation = retired.newGeneration
        located.recoveryQuality = RecoveryQuality.RELOAD_ONLY
        located.recoveryFallbackUrl = retired.safeFallbackUrl
        located.isCrashed = true
        located.isOffline = false
        located.certBlocked = false
        located.loadFailed = false
        located.isLoading = false
        located.loadProgress = 0
        located.hasPaintedCurrentDocument = false
        located.pendingNavigationSnapshot = null
        // Stale retry/reload state must not fence later recovery: a crash
        // mid-retry clears the single-flight gate so RELOAD TAB stays reachable.
        located.retryInFlight = false
        located.isReloading = false
        located.restoreFailed = false
        clearNavigationAbility(located.id)
        val isForegroundCrashTab = activeTabOrNull() === located
        if (wasFullscreen && isForegroundCrashTab) {
            uiCallbacks?.onFullScreenChanged(false)
        }
        if (isForegroundCrashTab) {
            uiCallbacks?.onPageLoadProgress(false, 0)
        }
        uiCallbacks?.onRecoveryLoading(null)
        uiCallbacks?.onErrorSurfaceChanged()
        notifyToolbarState()
    }

    /**
     * Handle non-fatal Android Low Memory Killer eviction (`ContentDelegate.onKill`)
     * or a closed dead session (`!session.isOpen`). Detaches and retires the dead
     * session cleanly while preserving safe URL, title, and (for standard tabs)
     * encrypted checkpoint state. If the evicted tab is foregrounded, transparently
     * reopens a fresh session so the viewport never sticks on solid black.
     */
    fun handleContentKill(session: GeckoSession, ownerId: UUID?, creationGeneration: Long) {
        requireMainThread()
        val ownerPair = workspaces.firstNotNullOfOrNull { ws ->
            ws.tabs.firstOrNull { it.session === session }?.let { ws to it }
        } ?: ownerId?.let { findTabById(it) }?.takeIf { it.second.session === session }
            ?: return
        val workspace = ownerPair.first
        val located = ownerPair.second
        if (located.pendingDelete || located.pendingDismiss) return
        if (ownerId != null && located.id != ownerId) return
        if (located.generation != creationGeneration) return
        cancelRecovery(session)
        val hasCheckpoint = !workspace.isPrivate && !located.isPrivate &&
            runCatching { checkpointFile(located.id).isFile }.getOrDefault(false)
        val retired = com.flowlynx.browser.recovery.ErrorRecovery.prepareKillRetire(
            tabId = located.id.toString(),
            generation = located.generation,
            currentUrl = located.currentUrl,
            fallbackUrl = located.recoveryFallbackUrl,
            isPrivate = workspace.isPrivate || located.isPrivate,
            hasCheckpoint = hasCheckpoint,
        )
        pauseAndReleasePinForClosing(located.id)
        try {
            located.session?.setActive(false)
        } catch (_: Exception) {
        }
        if (lastWebExtensionActiveSession === session) {
            syncWebExtensionActiveTab(null)
        }
        try {
            located.session?.close()
        } catch (_: Exception) {
        }
        located.session = null
        val wasFullscreen = located.isFullscreen
        located.isFullscreen = false
        located.latestStateCopy = null
        located.liveHistorySnapshot = null
        located.generation = retired.newGeneration
        located.recoveryQuality = retired.recoveryQuality
        located.recoveryFallbackUrl = retired.safeFallbackUrl
        located.isCrashed = false
        located.isLoading = false
        located.loadProgress = 0
        located.hasPaintedCurrentDocument = false
        located.pendingNavigationSnapshot = null
        located.isReloading = false
        located.retryInFlight = false
        located.loadFailed = false
        located.restoreFailed = false
        clearNavigationAbility(located.id)
        val isForeground = activeWorkspace().id == workspace.id && activeTabOrNull() === located
        if (wasFullscreen && isForeground) {
            uiCallbacks?.onFullScreenChanged(false)
        }
        if (isForeground) {
            uiCallbacks?.onPageLoadProgress(false, 0)
        }
        if (com.flowlynx.browser.recovery.ErrorRecovery.shouldAutoRecoverKilledSession(
                isForeground = isForeground,
                isPendingDeleteOrDismiss = located.pendingDelete || located.pendingDismiss,
                hasSafeDestination = retired.safeFallbackUrl.isNotEmpty(),
                preserveCheckpoint = retired.preserveCheckpoint,
            )
        ) {
            admitSuspendedForegroundTab(workspace, located)
            activateForeground()
            uiCallbacks?.onSessionRecovered()
        } else if (isForeground) {
            uiCallbacks?.onRecoveryLoading(null)
            uiCallbacks?.onErrorSurfaceChanged()
        }
        notifyToolbarState()
    }

    /**
     * Guard resume/attach/reload paths against holding a closed/killed GeckoSession
     * (`!session.isOpen`). Returns true if recovery reopened the foreground session.
     */
    fun ensureLiveForegroundSession(): Boolean {
        requireMainThread()
        if (workspaces.isEmpty()) return false
        val workspace = activeWorkspace()
        val tab = workspace.activeTabOrNull() ?: return false
        if (tab.pendingDelete || tab.pendingDismiss || tab.isCrashed) return false
        val session = tab.session
        if (session != null) {
            val isOpen = runCatching { session.isOpen }.getOrDefault(false)
            if (!isOpen) {
                handleContentKill(session, tab.id, tab.generation)
                syncSessionPriorityHints(appInBackground = false)
                return tab.session != null
            }
            syncSessionPriorityHints(appInBackground = false)
            return false
        }
        // Also recover a foreground tab that was evicted while backgrounded.
        val safe = com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
            tab.currentUrl, tab.recoveryFallbackUrl,
        )
        val hasCheckpoint = !workspace.isPrivate && !tab.isPrivate &&
            runCatching { checkpointFile(tab.id).isFile }.getOrDefault(false)
        if (!tab.isOffline && !tab.certBlocked && !tab.loadFailed && (safe != null || hasCheckpoint)) {
            admitSuspendedForegroundTab(workspace, tab)
            if (tab.session != null) {
                activateForeground()
                syncSessionPriorityHints(appInBackground = false)
                return true
            }
        }
        syncSessionPriorityHints(appInBackground = false)
        return false
    }

    /**
     * RELOAD TAB after a crash: clears the crash flag and re-enters normal
     * admission + safe-recovery (no second runtime/session, no excluded-input
     * restore). Returns false when no safe destination exists.
     */
    fun reloadCrashedTab(tabId: UUID): Boolean {
        requireMainThread()
        val found = findTabById(tabId) ?: return false
        val workspace = found.first
        val tab = found.second
        if (tab.pendingDelete || tab.pendingDismiss) return false
        if (!tab.isCrashed) return false
        val safe = com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
            tab.currentUrl, tab.recoveryFallbackUrl,
        ) ?: return false
        tab.loadFailed = false
        tab.isReloading = true
        tab.retryInFlight = true
        notifyToolbarState()
        try {
            val session = try {
                ensureSessionForTab(workspace, tab)
            } catch (_: Exception) {
                null
            }
            val live = findTabById(tabId)?.second
            if (live == null || live !== tab || live.pendingDelete || live.pendingDismiss) return false
            if (session == null) return false
            try {
                loadRecoveryUrl(workspace, tab, session, safe)
            } catch (_: Exception) {
                tab.loadFailed = true
                return false
            }
            tab.currentUrl = safe
            tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
            tab.recoveryFallbackUrl = safe
            tab.loadFailed = false
            // Crash card clears only on confirmed navigation; every failure
            // return above retains isCrashed so RELOAD TAB stays reachable.
            tab.isCrashed = false
            uiCallbacks?.onRecoveryLoading(loadingTextFor(RecoveryQuality.RELOAD_ONLY))
            uiCallbacks?.onErrorSurfaceChanged()
            activateForeground()
            return true
        } finally {
            tab.retryInFlight = false
            tab.isReloading = false
            notifyToolbarState()
            uiCallbacks?.onErrorSurfaceChanged()
            persistMetadataSnapshot()
        }
    }

    /**
     * Offline Retry: reloads the existing tab's safe URL through admission.
     * Clears the offline flag on success; keeps the bundled page on failure.
     */
    fun retryOffline(tabId: UUID): Boolean {
        requireMainThread()
        val found = findTabById(tabId) ?: return false
        val tab = found.second
        if (tab.pendingDelete || tab.pendingDismiss) return false
        if (!tab.isOffline) return false
        if (tab.retryInFlight) return false
        val safe = com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
            tab.currentUrl, tab.recoveryFallbackUrl,
        ) ?: return false
        // Reuse the committed-destination retry path (admission + fencing).
        // The offline flag clears only on confirmed navigation: pending
        // admission also reports loadFailed=false, so the session check
        // distinguishes it from a completed reload.
        retryDestination(tabId)
        val confirmed = tab.session != null && !tab.loadFailed
        if (confirmed) tab.isOffline = false
        uiCallbacks?.onErrorSurfaceChanged()
        return confirmed
    }

    /**
     * Cached-version fallback: reloads the safe fallback when one is actually
     * held. Returns false (no-op) when no cached copy exists.
     */
    fun openCachedCopy(tabId: UUID): Boolean {
        requireMainThread()
        val found = findTabById(tabId) ?: return false
        val tab = found.second
        if (tab.pendingDelete || tab.pendingDismiss) return false
        if (!tab.isOffline) return false
        if (!com.flowlynx.browser.recovery.ErrorRecovery.shouldOfferCachedCopy(tab.hasCachedCopy)) return false
        com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
            tab.currentUrl, tab.recoveryFallbackUrl,
        ) ?: return false
        retryDestination(tabId)
        // Confirmed navigation only: pending admission keeps the offline
        // card, and currentUrl is written by retryDestination itself.
        val confirmed = tab.session != null && !tab.loadFailed
        if (confirmed) tab.isOffline = false
        uiCallbacks?.onErrorSurfaceChanged()
        return confirmed
    }

    /**
     * Safe Go Back from the cert warning: steps back in the target tab's own
     * page history when possible, else falls back to the safe URL. The block
     * clears only after goBack or the safe load succeeds (re-set on
     * failure). Never bypasses TLS.
     */
    fun certGoBack(tabId: UUID) {
        requireMainThread()
        val found = findTabById(tabId) ?: return
        val tab = found.second
        if (tab.pendingDelete || tab.pendingDismiss) return
        // Per-tab delegate history, never the global foreground state.
        val tabCanGoBack = navigationAbility[tab.id]?.first == true && tab.session != null
        var navigated = false
        try {
            if (tabCanGoBack) {
                tab.session?.let { permissionDocumentChanged(it) }
                tab.session?.goBack()
                navigated = true
            } else {
                val safe = com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
                    tab.currentUrl, tab.recoveryFallbackUrl,
                )
                if (safe != null && tab.session != null) {
                    try {
                        tab.session?.let { permissionDocumentChanged(it) }
                        tab.session?.loadUri(safe)
                        navigated = true
                    } catch (_: Exception) {
                        navigated = false
                    }
                }
            }
        } catch (_: Exception) {
            navigated = false
        }
        tab.certBlocked = !navigated
        uiCallbacks?.onErrorSurfaceChanged()
        notifyToolbarState()
    }

    /**
     * Explicit unsafe Proceed: the engine exposes no cert-bypass API, so the
     * bypass stays blocked with an explanation. Returns false always (never
     * bypasses TLS); callers surface [R.string.recovery_cert_unsupported].
     */
    fun certProceed(tabId: UUID): Boolean {
        requireMainThread()
        val tab = findTabById(tabId)?.second ?: return false
        if (!tab.certBlocked) return false
        val remainBlocked = com.flowlynx.browser.recovery.ErrorRecovery.certShouldRemainBlocked(
            userConfirmedBypass = true,
            bypassSupported = false,
        )
        if (remainBlocked) return false
        return false
    }

    /** Dismiss the cert warning without bypassing (cancel never bypasses TLS). */
    fun dismissCertWarning(tabId: UUID) {
        requireMainThread()
        val tab = findTabById(tabId)?.second ?: return
        // Dismiss keeps the block: loading stays stopped on the warning.
        uiCallbacks?.onErrorSurfaceChanged()
    }

    /**
     * Coalesced checkpoint request: marks [tab] pending and drains the queue
     * off Main under the coordinator [TabSessionCoordinator.serialized] gate.
     * Snapshot copy already happened on Main; sanitization, crypto, and file
     * work run off Main with no indefinite wait for a new callback.
     */
    fun requestCheckpoint(tab: Tab) {
        requireMainThread()
        if (tab.pendingDelete || tab.pendingDismiss || tab.isPrivate) return
        // A failed authority reset stays fail-closed. Each later state/save request
        // retries once, coalesced with any in-flight attempt; never spin on failing IO.
        if (tab.id in pendingCheckpointInvalidations) {
            findTabById(tab.id)?.first?.let { invalidateSamePathCheckpoint(it, tab) }
            return
        }
        if (tab.latestStateCopy.isNullOrEmpty()) return
        pendingCheckpoints.add(tab.id)
        metadataScope.launch {
            runCatching {
                tabCoordinator.serialized { commitPendingCheckpoints() }
            }
        }
    }

    /** Drain [pendingCheckpoints] off Main; retains prior commits on failure. */
    suspend fun commitPendingCheckpoints() {
        val storage = recoveryStorage ?: run {
            synchronized(pendingCheckpoints) { pendingCheckpoints.clear() }
            return
        }
        val queued = synchronized(pendingCheckpoints) {
            pendingCheckpoints.toList().also { pendingCheckpoints.clear() }
        }
        if (queued.isEmpty()) return
        // Snapshot needed tab fields on Main before any off-Main IO.
        val due = withContext(Dispatchers.Main) {
            queued.mapNotNull { id ->
                val (workspace, tab) = findTabById(id) ?: return@mapNotNull null
                val raw = tab.latestStateCopy ?: return@mapNotNull null
                CheckpointWork(
                    tabId = id,
                    workspaceId = workspace.id,
                    generation = tab.generation,
                    owner = tab,
                    sourceSession = tab.session,
                    expectedRevision = tab.checkpointRevision,
                    rawCopy = raw,
                    currentUrl = tab.currentUrl,
                    isPrivate = tab.isPrivate,
                    pendingDelete = tab.pendingDelete,
                )
            }
        }
        for (work in due) {
            if (work.pendingDelete) continue
            if (work.isPrivate) {
                // Rejected before serialization: no opaque state may remain.
                runCatching { storage.delete(work.tabId.toString()) }
                markReloadOnly(work)
                continue
            }
            val sanitized = try {
                SessionCheckpointSanitizer.sanitize(
                    rawState = work.rawCopy,
                    tabId = work.tabId.toString(),
                    workspaceId = work.workspaceId.toString(),
                    generation = work.generation,
                    engineBuild = engineBuild,
                    isPrivate = false,
                )
            } catch (_: Exception) {
                SessionCheckpointSanitizer.Result.ReloadOnly("sanitizer-threw")
            }
            when (sanitized) {
                is SessionCheckpointSanitizer.Result.ReloadOnly -> {
                    // Failure retains the prior commit; quality downgrades to
                    // RELOAD_ONLY with a safe-URL fallback. Timeout is never
                    // labeled success; late writes are fenced by generation.
                    markReloadOnly(work)
                }
                is SessionCheckpointSanitizer.Result.Allowed -> {
                    val checkpoint = sanitized.checkpoint
                    // Re-verify the owner/generation gate on Main before committing.
                    val gateOk = withContext(Dispatchers.Main) {
                        val cur = findTabById(work.tabId)?.second
                        cur != null && isCheckpointLive(work) && tabCoordinator.shouldCommitCheckpoint(
                            hasSanitizedState = true,
                            isPrivate = cur.isPrivate,
                            tabGeneration = cur.generation,
                            writeGeneration = work.generation,
                            pendingDelete = cur.pendingDelete,
                        )
                    }
                    if (!gateOk) {
                        // Gate failure retains the prior file (not delete);
                        // late work cannot replace checkpoints or mutate UI.
                        markReloadOnly(work)
                        continue
                    }
                    val outcome = publishCheckpoint(work, checkpoint)
                    withContext(Dispatchers.Main) {
                        val cur = findTabById(work.tabId)?.second
                        if (cur == null || !isCheckpointLive(work, requireRevision = false)) {
                            return@withContext
                        }
                        when (outcome) {
                            is RecoveryStorage.CommitResult.Committed -> {
                                cur.recoveryQuality = RecoveryQuality.CHECKPOINT
                                cur.recoveryFallbackUrl = checkpoint.safeFallbackUrl
                            }
                            else -> {
                                // Failure retains the prior commit; never labeled success.
                                if (cur.recoveryQuality != RecoveryQuality.CHECKPOINT) {
                                    cur.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                                    cur.recoveryFallbackUrl =
                                        SafeNavigationUrl.produce(cur.currentUrl) ?: ""
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Downgrade path: no opaque state on disk, safe fallback only. */
    private suspend fun markReloadOnly(work: CheckpointWork) {
        withContext(Dispatchers.Main) {
            val cur = findTabById(work.tabId)?.second ?: return@withContext
            // Stale-generation fencing: ignore late results.
            if (!isCheckpointLive(work, requireRevision = false)) return@withContext
            if (cur.checkpointRevision == 0L) {
                cur.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                cur.recoveryFallbackUrl = SafeNavigationUrl.produce(cur.currentUrl) ?: ""
            }
        }
    }

    /** Main-confined immutable ownership check for checkpoint work. */
    private fun isCheckpointLive(work: CheckpointWork, requireRevision: Boolean = true): Boolean {
        val located = findTabById(work.tabId) ?: return false
        val (workspace, tab) = located
        return workspace.id == work.workspaceId && tab === work.owner &&
            work.tabId !in pendingCheckpointInvalidations &&
            tab.generation == work.generation && !tab.pendingDelete && !tab.pendingDismiss &&
            tab.currentUrl == work.currentUrl &&
            !tab.isPrivate && work.workspaceId !in purgingWorkspaceIds && !tabCoordinator.isWorkspaceFenced(work.workspaceId.toString()) &&
            (!requireRevision || tab.checkpointRevision == work.expectedRevision) &&
            (if (work.evictionDeadlineMillis == Long.MAX_VALUE) tab.session === work.sourceSession
             else tab.session == null)
    }

    private fun isEvictionExpired(work: CheckpointWork): Boolean =
        SystemClock.elapsedRealtime() >= work.evictionDeadlineMillis

    /** Both writers use file-first publication; old advertised ciphertext remains in the envelope. */
    private suspend fun publishCheckpoint(
        work: CheckpointWork,
        checkpoint: SessionCheckpointSanitizer.SanitizedCheckpoint,
    ): RecoveryStorage.CommitResult {
        try {
            // Both normal and eviction writers reject a delayed previous-document snapshot.
            if (!RecoveryDestinationPolicy.sameLiveDocument(work.currentUrl, checkpoint.sourceDocumentUrl)) {
                return RecoveryStorage.CommitResult.Rejected("document")
            }
            val storage = recoveryStorage ?: return RecoveryStorage.CommitResult.Failed("storage")
            val repository = metadataRepository ?: return RecoveryStorage.CommitResult.Failed("authority")
            if (!withContext(Dispatchers.Main) { isCheckpointLive(work) && !isEvictionExpired(work) }) return RecoveryStorage.CommitResult.Rejected("stale")
            val revision = repository.reserveCheckpointRevision(work.tabId.toString(), work.workspaceId.toString(),
                work.expectedRevision) ?: return RecoveryStorage.CommitResult.Rejected("authority")
            val written = storage.commit(work.tabId.toString(), work.workspaceId.toString(), revision,
                false, checkpoint.sanitizedState, previousRevision = work.expectedRevision,
                isLive = { kotlinx.coroutines.runBlocking(Dispatchers.Main) { isCheckpointLive(work) && !isEvictionExpired(work) } })
            if (written != RecoveryStorage.CommitResult.Committed) return written
            checkpointAuthorityBoundary?.invoke()
            if (!withContext(Dispatchers.Main) { isCheckpointLive(work) && !isEvictionExpired(work) }) return RecoveryStorage.CommitResult.Rejected("stale")
            checkpointDatabasePublicationBoundary?.invoke()
            if (!repository.publishCheckpointRevision(work.tabId.toString(), work.workspaceId.toString(),
                    work.expectedRevision, revision)) return RecoveryStorage.CommitResult.Failed("authority")
            withContext(Dispatchers.Main) {
                // Authority follows the completed durable commit even if navigation/session
                // changed while the database was suspended. Document freshness still gates
                // checkpoint quality and restoration; a stale RAM revision would fence saves forever.
                if (work.owner.checkpointRevision == work.expectedRevision && !work.owner.pendingDelete &&
                    !work.owner.isPrivate && work.workspaceId !in purgingWorkspaceIds &&
                    !tabCoordinator.isWorkspaceFenced(work.workspaceId.toString())) {
                    work.owner.checkpointRevision = revision
                }
            }
            return RecoveryStorage.CommitResult.Committed
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            return RecoveryStorage.CommitResult.Failed("publication")
        }
    }

    /**
     * Restore entry point: call only after `open(runtime)` on [session].
     * Attempts compatible checkpoint restore into the original
     * tab/workspace/privacy class, else falls back to a revalidated safe-URL
     * reload or the empty recovery card. Never blocks Main on file/crypto.
     */
    fun restoreAfterOpen(workspace: Workspace, tab: Tab, session: GeckoSession) {
        requireMainThread()
        beginRecovery(workspace, tab, session, RecoveryQuality.CHECKPOINT)
        // Excluded searches/fragments retain their full RAM address through reload.
        if (tab.id in pendingCheckpointInvalidations || StartupRecovery.requiresLiveAddressReload(tab.currentUrl)) {
            fallbackReloadOrEmpty(workspace, tab, session)
            return
        }
        val storage = recoveryStorage
        val targetSession = session
        val ownerWorkspaceId = workspace.id
        val ownerGeneration = tab.generation
        val ownerRevision = tab.checkpointRevision
        val ownerPrivate = tab.isPrivate
        fun isForeground(): Boolean = activeTabOrNull() === tab && activeWorkspace().id == ownerWorkspaceId
        if (storage == null) {
            fallbackReloadOrEmpty(workspace, tab, session)
            return
        }
        val restoreIntent = Any()
        pendingRestores[targetSession] = restoreIntent
        metadataScope.launch {
            val loaded = try {
                tabCoordinator.serialized {
                    if (ownerRevision <= 0) RecoveryStorage.LoadResult.Miss("authority") else storage.load(
                        tabId = tab.id.toString(),
                        workspaceId = ownerWorkspaceId.toString(),
                        revision = ownerRevision,
                        engineBuild = engineBuild,
                        isPrivate = ownerPrivate,
                    )
                }
            } catch (_: Exception) {
                RecoveryStorage.LoadResult.Miss("load-threw")
            }
            checkpointRestoreBoundary?.invoke()
            withContext(Dispatchers.Main) {
                // Restore only into the live original owner/generation/session.
                // URL input may supersede this restore without rebuilding the session.
                if (pendingRestores[targetSession] !== restoreIntent) return@withContext
                pendingRestores.remove(targetSession)
                val located = findTabById(tab.id)
                val live = located?.second
                if (located?.first?.id != ownerWorkspaceId || live == null || live !== tab ||
                    live.pendingDelete || live.pendingDismiss || live.isPrivate != ownerPrivate ||
                    tabCoordinator.isWorkspaceFenced(ownerWorkspaceId.toString()) || ownerWorkspaceId in purgingWorkspaceIds ||
                    live.generation != ownerGeneration || live.checkpointRevision != ownerRevision ||
                    live.session !== targetSession
                ) {
                    cancelRecovery(targetSession)
                    return@withContext
                }
                val recoveryUi = uiCallbacks.takeIf { isForeground() }
                when (loaded) {
                    is RecoveryStorage.LoadResult.Hit -> {
                        // Durable navigation metadata may be newer than this valid checkpoint.
                        if (tab.id in pendingCheckpointInvalidations ||
                            !RecoveryDestinationPolicy.matchesCheckpoint(tab.currentUrl, loaded.recoveryUrl)) {
                            fallbackReloadOrEmpty(workspace, tab, session)
                            return@withContext
                        }
                        recoveryAttempts[targetSession]?.dispatched = true
                        // Hydrated metadata is query-free. Seed the authenticated destination before
                        // its engine location callback so restoration does not retire its own authority.
                        if ('?' !in tab.currentUrl && '#' !in tab.currentUrl) tab.currentUrl = loaded.recoveryUrl
                        val restored = tryRestoreEngineState(session, loaded.sanitizedState)
                        if (restored) {
                            tab.recoveryQuality = RecoveryQuality.CHECKPOINT
                            tab.recoveryFallbackUrl = loaded.safeFallbackUrl
                            recoveryUi?.onRecoveryLoading(loadingTextFor(RecoveryQuality.CHECKPOINT))
                            recoveryUi?.onEmptyRecoveryChanged(false)
                        } else {
                            // Compatible state unusable: honest safe-URL reload.
                            tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                            val safe = RecoveryDestinationPolicy.produce(loaded.recoveryUrl)
                                ?: SafeNavigationUrl.revalidate(tab.currentUrl)
                            if (safe != null) {
                                tab.recoveryFallbackUrl = SafeNavigationUrl.produce(safe).orEmpty()
                                try {
                                    loadRecoveryUrl(workspace, tab, session, safe)
                                } catch (_: Exception) {
                                }
                                tab.currentUrl = safe
                                recoveryUi?.onRecoveryLoading(loadingTextFor(RecoveryQuality.RELOAD_ONLY))
                                recoveryUi?.onEmptyRecoveryChanged(false)
                            } else {
                                cancelRecovery(session)
                                tab.recoveryFallbackUrl = ""
                                recoveryUi?.onRecoveryLoading(null)
                                recoveryUi?.onEmptyRecoveryChanged(true)
                            }
                        }
                    }
                    is RecoveryStorage.LoadResult.Miss -> {
                        fallbackReloadOrEmpty(workspace, tab, session)
                    }
                }
            }
        }
    }

    private fun tryRestoreEngineState(session: GeckoSession, sanitizedState: String): Boolean {
        return try {
            val state = GeckoSession.SessionState.fromString(sanitizedState) ?: return false
            permissionDocumentChanged(session)
            session.restoreState(state)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun fallbackReloadOrEmpty(workspace: Workspace, tab: Tab, session: GeckoSession) {
        // Must run on Main; callers guarantee Main.
        val recoveryUi = uiCallbacks.takeIf { activeTabOrNull() === tab && activeWorkspace().id == workspace.id }
        val safe = com.flowlynx.browser.storage.ExternalIntentRouting.validateExternalUrl(tab.currentUrl)
            ?: SafeNavigationUrl.revalidate(tab.recoveryFallbackUrl.ifEmpty { null })
        val hadSomething = tab.currentUrl.isNotEmpty() || tab.recoveryFallbackUrl.isNotEmpty() ||
            tab.recoveryQuality != RecoveryQuality.NONE
        tab.recoveryQuality = if (safe != null) RecoveryQuality.RELOAD_ONLY else RecoveryQuality.NONE
        if (safe != null) {
            tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
            tab.recoveryFallbackUrl = SafeNavigationUrl.produce(safe).orEmpty()
            tab.restoreFailed = false
            try {
                loadRecoveryUrl(workspace, tab, session, safe)
            } catch (_: Exception) {
            }
            tab.currentUrl = safe
            recoveryUi?.onRecoveryLoading(loadingTextFor(RecoveryQuality.RELOAD_ONLY))
            recoveryUi?.onEmptyRecoveryChanged(false)
        } else {
            cancelRecovery(session)
            // Failed restore with no safe URL: honest "could not be
            // restored" card (never claims preserved state) vs a fresh
            // empty tab. URL input and Close stay usable in both.
            if (tab.currentUrl.isNotEmpty() &&
                SafeNavigationUrl.revalidate(tab.currentUrl) == null
            ) {
                tab.currentUrl = ""
            }
            if (tab.recoveryQuality != RecoveryQuality.CHECKPOINT) {
                tab.recoveryQuality =
                    if (tab.recoveryFallbackUrl.isNotEmpty()) RecoveryQuality.RELOAD_ONLY
                    else RecoveryQuality.NONE
            }
            tab.restoreFailed = hadSomething && SafeNavigationUrl.revalidate(
                tab.recoveryFallbackUrl.ifEmpty { null },
            ) == null
            recoveryUi?.onRecoveryLoading(null)
            // Empty recovery card retains URL input and Close (no safe URL here).
            recoveryUi?.onEmptyRecoveryChanged(true)
            if (tab.session == null) recoveryUi?.onFocusUrlInput()
        }
        recoveryUi?.onErrorSurfaceChanged()
    }

    fun loadingTextFor(quality: RecoveryQuality?): String? = StartupRecovery.loadingTextFor(quality)

    private fun findTabById(tabId: UUID): Pair<Workspace, Tab>? {
        for (workspace in workspaces) {
            for (tab in workspace.tabs) {
                if (tab.id == tabId) return workspace to tab
            }
        }
        // Pending-dismiss holds retain the object + session for Undo; async
        // checkpoint/commit work must still resolve their owner/generation.
        for (entry in pendingDismissals) {
            if (entry.tab.id == tabId) {
                val workspace = workspaces.firstOrNull { it.id == entry.workspaceId }
                if (workspace != null) return workspace to entry.tab
                // Workspace gone (should not happen): synthesize owner context
                // from the entry without resurrecting a visible row.
                return workspaces.firstOrNull()?.let { it to entry.tab }
            }
        }
        return null
    }

    /** All resident sessions, visible plus pending-dismiss holds (no extra slot). */
    private fun allResidentTabs(): List<Tab> =
        workspaces.flatMap { it.tabs } + pendingDismissals.map { it.tab }

    /**
     * Ensure [tab] has a live session, evicting the oldest eligible LRU tab at
     * the bound. One serialized admission gate owns select/evict ordering; the
     * visible tab plus the future single audio-pin ID are protected. Eviction
     * uses the latest copied `onSessionStateChange` snapshot with no
     * new-callback wait; a 1500 ms monotonic budget covers
     * sanitize+encrypt+guarded commit. Timeout/failure still closes the
     * victim, retains the prior checkpoint, and marks RELOAD_ONLY; the
     * replacement opens only after the victim close completes.
     */
    private fun ensureSessionForTab(workspace: Workspace, tab: Tab): GeckoSession? {
        if (workspace.id in purgingWorkspaceIds) return null
        if (tab.session != null || tab.pendingDelete || tab.pendingDismiss) return tab.session
        val bound = effectiveSessionBound()
        if (residentSessionCount() >= bound) {
            val activeId = activeTabOrNull()?.id
            val protected = protectedEvictionIds(activeId) + setOfNotNull(tab.id, activeId)
            val all = allResidentTabs()
            val entries = all.map {
                ResidentPoolPolicy.PoolEntry(
                    id = it.id,
                    lastActiveSeq = it.lastActiveSeq,
                    hasSession = it.session != null,
                    pendingDelete = it.pendingDelete,
                )
            }
            val softMedia = synchronized(audioMediaSessions) { audioMediaSessions.keys.toSet() }
            val activeWorkspaceTabIds = runCatching { activeWorkspace().tabs.map { it.id }.toSet() }
                .getOrDefault(emptySet())
            // Pending-dismiss holds count toward the bound and may suspend
            // within the same 1500 ms budget (no extra slot); inactive-workspace
            // tabs suspend before active-workspace tabs, and ordinary non-media
            // tabs suspend before paused media tabs (e.g., YouTube).
            val pick = ResidentPoolPolicy.selectVictimWithWorkspaceAndMediaPreference(
                tabs = entries,
                activeId = activeId,
                activeWorkspaceTabIds = activeWorkspaceTabIds,
                hardProtectedIds = protected,
                softMediaIds = softMedia,
            ) ?: return null
            val victim = all.firstOrNull { it.id == pick.id } ?: return null
            evictVictimBounded(victim)
        }
        val session = try {
            createNewSession(workspace.id, tab, isPrivate = workspace.isPrivate || tab.isPrivate)
        } catch (_: Exception) {
            return null
        }
        tab.session = session
        // Private suspend uses bounded RAM state or reload-only: never restore
        // opaque checkpoints into private sessions; safe-URL reload only.
        if (!workspace.isPrivate && !tab.isPrivate &&
            !StartupRecovery.requiresLiveAddressReload(tab.currentUrl) &&
            (tab.latestStateCopy != null || checkpointFile(tab.id).isFile)
        ) {
            try {
                restoreAfterOpen(workspace, tab, session)
            } catch (_: Exception) {
            }
        }
        return session
    }

    /**
     * Bounded LRU eviction: snapshot-on-Main, generation-gated 1500 ms commit
     * off Main, then deactivate+detach+close on Main. Replacement opens only
     * after this victim close completes (caller opens after return).
     */
    private fun evictVictimBounded(victim: Tab) {
        if (victim.session == null || victim.pendingDelete) return
        // Snapshot Main-confined fields before any off-Main IO; no new-callback wait.
        val deadline = SystemClock.elapsedRealtime() + ResidentPoolPolicy.EVICTION_BUDGET_MILLIS
        val rawCopy = victim.latestStateCopy
        val snapshot = CheckpointWork(
            tabId = victim.id,
            workspaceId = findTabById(victim.id)?.first?.id ?: activeWorkspace().id,
            generation = victim.generation,
            owner = victim,
            sourceSession = victim.session,
            expectedRevision = victim.checkpointRevision,
            rawCopy = rawCopy ?: "",
            currentUrl = victim.currentUrl,
            isPrivate = victim.isPrivate,
            pendingDelete = victim.pendingDelete,
            evictionDeadlineMillis = deadline,
        )
        val hasSnapshot = !snapshot.rawCopy.isNullOrEmpty() && !snapshot.isPrivate && !snapshot.pendingDelete
        if (hasSnapshot) {
            // Bounded async commit: timeout is never success; late writes are
            // invalidated by epoch+generation fencing; prior file retained.
            metadataScope.launch {
                runCatching {
                    tabCoordinator.serialized {
                        commitEvictionCheckpoint(snapshot)
                    }
                }
            }
        } else {
            // Missing/unsafe snapshot: no opaque write and no epoch
            // invalidation (a concurrent valid commit owns its own epoch).
            // A prior checkpoint file stays authoritative; otherwise fall
            // back to a safe-URL reload.
            if (victim.checkpointRevision > 0 && runCatching { checkpointFile(victim.id).isFile }.getOrDefault(false)) {
                victim.recoveryQuality = RecoveryQuality.CHECKPOINT
                if (victim.recoveryFallbackUrl.isEmpty()) {
                    victim.recoveryFallbackUrl =
                        SafeNavigationUrl.produce(victim.currentUrl) ?: ""
                }
            } else {
                val safe = SafeNavigationUrl.produce(victim.currentUrl)
                victim.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                victim.recoveryFallbackUrl = safe ?: victim.recoveryFallbackUrl
            }
        }
        // Victim close completes on Main before the replacement opens.
        // Deactivate-before-activate ordering is preserved by callers.
        // Earlier evict command pauses pinned playback and releases
        // pin/wake-lock before deactivate/close (pin is normally protected).
        pauseAndReleasePinForClosing(victim.id)
        try {
            victim.session?.setActive(false)
        } catch (_: Exception) {
        }
        try {
            victim.session?.close()
        } catch (_: Exception) {
        }
        victim.session = null
        victim.isFullscreen = false
        victim.latestStateCopy = null
        clearNavigationAbility(victim.id)
    }

    /**
     * Single bounded eviction commit off Main (sanitize+encrypt+guarded commit
     * within 1500 ms monotonic). Called under the serialized gate. On
     * timeout/failure the victim is already closed; the prior checkpoint file
     * is retained and quality becomes RELOAD_ONLY with a safe fallback.
     */
    private suspend fun commitEvictionCheckpoint(work: CheckpointWork) {
        val storage = recoveryStorage ?: run {
            markReloadOnly(work)
            return
        }
        if (work.isPrivate || work.pendingDelete || work.rawCopy.isBlank()) {
            if (work.isPrivate) runCatching { storage.delete(work.tabId.toString()) }
            markReloadOnly(work)
            return
        }
        val start = work.evictionDeadlineMillis - ResidentPoolPolicy.EVICTION_BUDGET_MILLIS
        try {
            withTimeout(ResidentPoolPolicy.EVICTION_BUDGET_MILLIS) {
                val sanitized = try {
                    withContext(Dispatchers.Default) {
                        SessionCheckpointSanitizer.sanitize(
                            rawState = work.rawCopy,
                            tabId = work.tabId.toString(),
                            workspaceId = work.workspaceId.toString(),
                            generation = work.generation,
                            engineBuild = engineBuild,
                            isPrivate = false,
                        )
                    }
                } catch (_: Exception) {
                    SessionCheckpointSanitizer.Result.ReloadOnly("sanitizer-threw")
                }
                when (sanitized) {
                    is SessionCheckpointSanitizer.Result.ReloadOnly -> {
                        markReloadOnly(work)
                        return@withTimeout
                    }
                    is SessionCheckpointSanitizer.Result.Allowed -> {
                        val checkpoint = sanitized.checkpoint
                        val gateOk = withContext(Dispatchers.Main) {
                            if (isEvictionExpired(work)) {
                                false
                            } else {
                                val cur = findTabById(work.tabId)?.second
                                cur != null && isCheckpointLive(work) && tabCoordinator.shouldCommitCheckpoint(
                                    hasSanitizedState = true,
                                    isPrivate = cur.isPrivate,
                                    tabGeneration = cur.generation,
                                    writeGeneration = work.generation,
                                    pendingDelete = cur.pendingDelete,
                                )
                            }
                        }
                        if (!gateOk) {
                            markReloadOnly(work)
                            return@withTimeout
                        }
                        val outcome = publishCheckpoint(work, checkpoint)
                        // Late work cannot report success after the deadline/epoch
                        // moved: mark RELOAD_ONLY with a safe fallback, matching
                        // the timeout path. The prior file is retained.
                        if (isEvictionExpired(work)) {
                            markReloadOnly(work)
                            return@withTimeout
                        }
                        if (ResidentPoolPolicy.isDeadlineExceeded(
                                start,
                                SystemClock.elapsedRealtime(),
                            )
                        ) {
                            markReloadOnly(work)
                            return@withTimeout
                        }
                        withContext(Dispatchers.Main) {
                            if (isEvictionExpired(work)) return@withContext
                            val cur = findTabById(work.tabId)?.second ?: return@withContext
                            // Generation drift fencing: ignore late results.
                            if (!isCheckpointLive(work, requireRevision = false)) return@withContext
                            when (outcome) {
                                is RecoveryStorage.CommitResult.Committed -> {
                                    cur.recoveryQuality = RecoveryQuality.CHECKPOINT
                                    cur.recoveryFallbackUrl = checkpoint.safeFallbackUrl
                                }
                                else -> {
                                    if (cur.recoveryQuality != RecoveryQuality.CHECKPOINT) {
                                        cur.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                                        cur.recoveryFallbackUrl =
                                            SafeNavigationUrl.produce(cur.currentUrl) ?: ""
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (_: TimeoutCancellationException) {
            // Timeout is never success: invalidate generation, retain prior
            // file, mark RELOAD_ONLY with a safe fallback.
            markReloadOnly(work)
        } catch (_: Exception) {
            markReloadOnly(work)
        }
    }

    fun navigate(input: String) {
        requireMainThread()
        val target = resolveNavigationUrlForInput(input) ?: return
        navigateResolved(target)
    }

    /** Single-pass navigation entry when the caller already resolved [target]. */
    fun navigateResolved(target: String) {
        requireMainThread()
        var workspace = activeWorkspace()
        if (workspace.id in purgingWorkspaceIds) return
        var tab = workspace.activeTabOrNull()
        if (tab == null) {
            // Empty workspace: create the entry, then navigate it.
            // Spec 6.2: the fresh entry adopts the global desktop default
            // so its session is built in that mode before first navigation.
            val fresh = Tab(
                currentUrl = "",
                isPrivate = workspace.isPrivate,
                desktopSite = desktopSiteDefault,
            )
            workspace.tabs.add(fresh)
            workspace.activeTabIndex = workspace.tabs.lastIndex
            pendingWorkspaceOrders[workspace.id]?.priorActiveId = fresh.id
            tab = fresh
        }
        if (RecoveryDestinationPolicy.requiresAuthorityInvalidation(tab.currentUrl, target)) {
            invalidateSamePathCheckpoint(workspace, tab)
        }
        val session = ensureSessionForTab(workspace, tab)
        if (session == null) {
            // No safe session (at bound with no victim, or open failed): keep empty card.
            tab.currentUrl = target
            tab.lastActiveSeq = ++activeSeq
            uiCallbacks?.onUrlChanged(tab.currentUrl)
            uiCallbacks?.onFocusUrlInput()
            persistMetadataSnapshot()
            return
        }
        cancelRecovery(session)
        cancelStalledProgressSettle(tab.id)
        tab.hasPaintedCurrentDocument = false
        tab.pendingNavigationSnapshot = com.flowlynx.browser.downloads.ExternalResponseRollbackPolicy.capture(
            pendingTargetUrl = target,
            currentUrl = tab.currentUrl,
            title = tab.title,
            isSecure = tab.isSecure,
            isOffline = tab.isOffline,
            isCrashed = tab.isCrashed,
            certBlocked = tab.certBlocked,
            restoreFailed = tab.restoreFailed,
            loadFailed = tab.loadFailed,
        )
        syncSessionPriorityHints(appInBackground = false)
        tab.session?.setActive(true)
        try {
            permissionDocumentChanged(session)
            session.loadUri(target)
        } catch (_: Exception) {
        }
        tab.currentUrl = target
        // Fresh navigation resolves transient error presentation.
        tab.isOffline = false
        tab.isCrashed = false
        tab.certBlocked = false
        tab.restoreFailed = false
        tab.loadFailed = false
        tab.lastActiveSeq = ++activeSeq
        persistNavigationMetadataSnapshot()
        uiCallbacks?.onErrorSurfaceChanged()
    }

    /**
     * Spec 6.2 per-tab Desktop Site toggle. Records the mode on the tab
     * (durable for standard tabs via `MetadataRepository.setTabDesktopSite`,
     * RAM-only for private), rebuilds the live session with the new UA +
     * viewport mode, and reloads the current page. Toggling back reverses
     * both mode bits. Live `GeckoSessionSettings` are never mutated and the
     * `contextId` is unchanged: the old session is closed and a new one is
     * built with the recorded mode before `open(runtime)`.
     *
     * Empty/suspended tabs record the mode for next navigation with no
     * reload; admission (`ensureSessionForTab` via `createNewSession`)
     * applies it before first navigation. Must run on Main.
     */
    fun setTabDesktopSite(tab: Tab, enabled: Boolean) {
        requireMainThread()
        if (tab.pendingDelete || tab.pendingDismiss) return
        val (workspace, live) = findTabById(tab.id) ?: return
        if (live !== tab || workspace.id in movingWorkspaceIds || workspace.id in purgingWorkspaceIds) return
        if (tab.desktopSite == enabled) return
        tab.desktopSite = enabled
        if (tabCoordinator.shouldPersistDesktopSite(tab.isPrivate || workspace.isPrivate)) {
            val id = tab.id.toString()
            val private = tab.isPrivate || workspace.isPrivate
            metadataScope.launch {
                runCatching {
                    tabCoordinator.serialized {
                        metadataRepository?.setTabDesktopSite(id, enabled, isPrivate = private)
                    }
                }
            }
        }
        if (tab.session == null) {
            // Suspended/empty tab: mode is recorded above and applied on
            // next admission; no reload without a session.
            notifyToolbarState()
            persistMetadataSnapshot()
            return
        }
        val reloadSafe = SafeNavigationUrl.revalidate(tab.currentUrl.ifEmpty { null })
            ?: SafeNavigationUrl.revalidate(tab.recoveryFallbackUrl.ifEmpty { null })
        if (reloadSafe == null) {
            // Live session but nothing safe to reload (blank tab): record
            // the mode only and return without retiring the session,
            // rebuilding, or bumping the generation.
            notifyToolbarState()
            persistMetadataSnapshot()
            return
        }
        rebuildSessionForDesktopMode(workspace, tab)
    }

    /**
     * Spec 6.2 per-tab toggle by stable id: applies [setTabDesktopSite] to
     * the tab that owns [tabId] even when it is no longer the foreground
     * tab (a mid-dialog switch never inherits or drops the pending mode).
     * Returns true when a mode change was applied, false when the tab is
     * unknown, hidden, or already in the requested mode. Must run on Main.
     */
    fun setTabDesktopSiteById(tabId: UUID, enabled: Boolean): Boolean {
        requireMainThread()
        val (_, tab) = findTabById(tabId) ?: return false
        if (tab.pendingDelete || tab.pendingDismiss) return false
        if (tab.desktopSite == enabled) return false
        setTabDesktopSite(tab, enabled)
        return true
    }

    /**
     * Spec 6.2: refresh the cached global default immediately after a
     * confirmed [AppPreferences.setDesktopSiteDefault] write instead of
     * waiting for the DataStore collector round-trip, so sessions built
     * right after Save already see the new default. Must run on Main.
     */
    fun updateDesktopSiteDefaultCache(enabled: Boolean) {
        desktopSiteDefault = enabled
    }

    /**
     * Rebuild one tab's session around its recorded desktop mode: retire
     * the old session (deactivate, close), fence its stale async work with
     * a generation bump (mirrors crash retire; UUID/index preserved), build
     * a fresh session in the recorded mode, and reload the committed
     * destination. No cross-workspace transfer: only this tab's own mode
     * governs the rebuild. Must run on Main.
     */
    private fun rebuildSessionForDesktopMode(workspace: Workspace, tab: Tab) {
        requireMainThread()
        val retired = tab.session ?: return
        // Closing ends playback on the retired session: release the audio
        // pin first so a dead session never holds it.
        pauseAndReleasePinForClosing(tab.id)
        try {
            retired.setActive(false)
        } catch (_: Exception) {
        }
        try {
            retired.close()
        } catch (_: Exception) {
        }
        tab.session = null
        tab.generation += 1
        tab.latestStateCopy = null
        clearNavigationAbility(tab.id)
        val fresh = try {
            createNewSession(workspace.id, tab, isPrivate = workspace.isPrivate || tab.isPrivate)
        } catch (_: Exception) {
            null
        } ?: run {
            // Honest failure: stay suspended with a safe reload fallback.
            tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
            if (tab.recoveryFallbackUrl.isEmpty()) {
                tab.recoveryFallbackUrl = SafeNavigationUrl.produce(tab.currentUrl) ?: ""
            }
            notifyToolbarState()
            persistMetadataSnapshot()
            return
        }
        tab.session = fresh
        // Fresh navigation of the committed destination in the new mode
        // (mirrors navigate(): transient error presentation resolves and a
        // failed load re-marks). No safe URL means no reload.
        val safe = SafeNavigationUrl.revalidate(tab.currentUrl.ifEmpty { null })
            ?: SafeNavigationUrl.revalidate(tab.recoveryFallbackUrl.ifEmpty { null })
        if (safe != null) {
            tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
            tab.recoveryFallbackUrl = safe
            try {
                permissionDocumentChanged(fresh)
                fresh.loadUri(safe)
            } catch (_: Exception) {
            }
            tab.currentUrl = safe
            tab.isOffline = false
            tab.isCrashed = false
            tab.certBlocked = false
            tab.restoreFailed = false
            tab.loadFailed = false
        }
        tab.lastActiveSeq = ++activeSeq
        // Deactivate-before-activate: the rebuilt session goes live only
        // when it is the foreground tab.
        activateForeground()
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(tab.currentUrl)
        uiCallbacks?.onErrorSurfaceChanged()
    }

    fun goBack() {
        requireMainThread()
        if (activeWorkspace().id in purgingWorkspaceIds) return
        try {
            activeTabOrNull()?.session?.let { cancelRecovery(it); permissionDocumentChanged(it); it.goBack() }
        } catch (_: Exception) {
        }
    }

    fun goForward() {
        requireMainThread()
        if (activeWorkspace().id in purgingWorkspaceIds) return
        try {
            activeTabOrNull()?.session?.let { cancelRecovery(it); permissionDocumentChanged(it); it.goForward() }
        } catch (_: Exception) {
        }
    }

    /**
     * Spec 3.4 sanitized in-memory history for the active tab's sheet.
     * Parses `latestStateCopy` through the [SafeNavigationUrl] allowlist
     * (safe URLs + domain labels only, no query/fragment/userinfo/form data);
     * fallback selection (parsed vs current-URL-only vs empty) routes through
     * the pure [HistoryInspector.resolveSnapshot]. Volatile: never persisted,
     * logged, or written to saved state.
     */
    fun historyEntriesFor(tabId: UUID): com.flowlynx.browser.history.HistoryInspector.HistorySnapshot {
        val tab = workspaces.flatMap { it.tabs }.firstOrNull { it.id == tabId }
            ?: return com.flowlynx.browser.history.HistoryInspector.HistorySnapshot(emptyList(), 0)
        val parsed = try {
            com.flowlynx.browser.history.HistoryInspector.parseSnapshot(tab.latestStateCopy)
        } catch (_: Exception) {
            null
        }
        return try {
            com.flowlynx.browser.history.HistoryInspector.preferLiveSnapshot(
                live = tab.liveHistorySnapshot,
                parsed = parsed,
                currentUrl = tab.currentUrl,
            )
        } catch (_: Exception) {
            com.flowlynx.browser.history.HistoryInspector.HistorySnapshot(emptyList(), 0)
        }
    }

    /** Select the displayed row's original engine offset without crossing filtered rows manually. */
    fun goToHistoryIndex(
        tabId: UUID,
        snapshot: com.flowlynx.browser.history.HistoryInspector.HistorySnapshot,
        displayedIndex: Int,
    ): Int {
        requireMainThread()
        val target = snapshot.entries.getOrNull(displayedIndex) ?: return 0
        val steps = com.flowlynx.browser.history.HistoryInspector.stepsDelta(
            snapshot.currentEngineOffset,
            target.engineIndex,
        )
        val session = try {
            workspaces.flatMap { it.tabs }.firstOrNull { it.id == tabId }?.session
        } catch (_: Exception) {
            null
        } ?: return 0
        return try {
            cancelRecovery(session)
            permissionDocumentChanged(session)
            session.gotoHistoryIndex(target.engineIndex)
            steps
        } catch (_: Exception) {
            0
        }
    }

    /**
     * PR 4: ensure a live GeckoSession for a visible split pane in the active
     * workspace. Enforces strict workspace isolation and resident-pool pinning
     * (via [visibleSplitPaneTabIds]) so opening pane 3 never evicts pane 1.
     */
    fun ensureSessionForSplitPane(workspaceId: UUID, tabId: UUID): GeckoSession? {
        requireMainThread()
        val workspace = activeWorkspace()
        if (workspace.id != workspaceId) return null
        if (workspace.id in purgingWorkspaceIds || tabCoordinator.isWorkspaceFenced(workspace.id.toString())) {
            return null
        }
        val tab = workspace.tabs.firstOrNull { it.id == tabId && !it.pendingDelete && !it.pendingDismiss }
            ?: return null
        val hadSession = tab.session != null
        val session = ensureSessionForTab(workspace, tab) ?: return null
        tab.lastActiveSeq = ++activeSeq
        if (!hadSession && !tab.isReloading && !tab.isCrashed && !tab.isOffline) {
            val safe = SafeNavigationUrl.produce(tab.currentUrl)
            if (safe != null && tab.latestStateCopy == null && !checkpointFile(tab.id).isFile) {
                runCatching {
                    permissionDocumentChanged(session)
                    session.loadUri(safe)
                }
            }
        }
        return session
    }

    /**
     * PR 3 context-menu navigation: open a validated HTTP(S) URL in a new tab
     * inside the active workspace (foreground or background) or in a Private
     * workspace. Rejects unsafe schemes; preserves private isolation.
     */
    fun openUrlInNewTab(
        rawUrl: String,
        inBackground: Boolean = false,
        openInPrivate: Boolean = false,
    ): Tab? {
        requireMainThread()
        val validated = com.flowlynx.browser.storage.ExternalIntentRouting
            .validateExternalUrl(rawUrl) ?: return null
        if (openInPrivate) {
            val existingPrivate = workspaces.indexOfFirst { it.isPrivate }
            if (existingPrivate >= 0) {
                switchToWorkspace(existingPrivate)
            } else {
                createPrivateWorkspace()
            }
        }
        val workspace = activeWorkspace()
        if (workspace.id in movingWorkspaceIds || workspace.id in purgingWorkspaceIds ||
            tabCoordinator.isWorkspaceFenced(workspace.id.toString())) return null

        val previous = workspace.activeTabOrNull()
        if (!inBackground && previous != null) {
            try {
                requestCheckpoint(previous)
            } catch (_: Exception) {
            }
            deactivateBackgroundSessionIfAllowed(previous)
        }

        val newTab = Tab(
            currentUrl = validated,
            isPrivate = workspace.isPrivate,
            desktopSite = desktopSiteDefault,
        )
        val insertPos = if (previous != null) {
            val idx = workspace.tabs.indexOfFirst { it.id == previous.id }
            if (idx >= 0) idx + 1 else workspace.tabs.size
        } else {
            workspace.tabs.size
        }
        workspace.tabs.add(insertPos, newTab)
        if (!inBackground || workspace.activeTabIndex < 0) {
            workspace.activeTabIndex = insertPos
            pendingWorkspaceOrders[workspace.id]?.priorActiveId = newTab.id
            newTab.lastActiveSeq = ++activeSeq
        }

        val session = ensureSessionForTab(workspace, newTab)
        if (session != null) {
            try {
                permissionDocumentChanged(session)
                session.loadUri(validated)
                if (inBackground && workspace.activeTabIndex != insertPos) {
                    session.setActive(false)
                }
            } catch (_: Exception) {
            }
            newTab.currentUrl = validated
        }
        notifyToolbarState()
        persistMetadataSnapshot()
        if (!inBackground) {
            uiCallbacks?.onUrlChanged(newTab.currentUrl)
        }
        return newTab
    }

    /** Reload a specific visible tab in the active workspace by its full index. */
    fun reloadTab(tabIndex: Int): Boolean {
        requireMainThread()
        val workspace = activeWorkspace()
        if (tabIndex == workspace.activeTabIndex) return reloadActiveTab()
        val tab = workspace.tabs.getOrNull(tabIndex) ?: return false
        if (tab.pendingDelete || tab.pendingDismiss || tab.id in movingTabIds) return false
        val session = tab.session ?: return false
        if (!runCatching { session.isOpen }.getOrDefault(false)) {
            handleContentKill(session, tab.id, tab.generation)
            return tab.session != null
        }
        val currentSafe = SafeNavigationUrl.produce(tab.currentUrl) ?: return false
        permissionDocumentChanged(session)
        return runCatching {
            session.reload()
            true
        }.getOrDefault(false)
    }

    /** New tab: empty entry with focused URL input, no session until navigation. */
    fun createTab(): Tab {
        requireMainThread()
        val workspace = activeWorkspace()
        workspace.activeTabOrNull()?.let { previous ->
            try {
                requestCheckpoint(previous)
            } catch (_: Exception) {
            }
            deactivateBackgroundSessionIfAllowed(previous)
        }
        val newTab = Tab(
            currentUrl = "",
            isPrivate = workspace.isPrivate,
            // Spec 6.2: fresh tabs adopt the global desktop default before
            // their session first navigates.
            desktopSite = desktopSiteDefault,
        )
        workspace.tabs.add(newTab)
        workspace.activeTabIndex = workspace.tabs.lastIndex
        pendingWorkspaceOrders[workspace.id]?.priorActiveId = newTab.id
        newTab.lastActiveSeq = ++activeSeq
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged("")
        uiCallbacks?.onFocusUrlInput()
        return newTab
    }

    /**
     * Safe-URL-only duplicate. On success the duplicate (fresh UUID) becomes
     * active with focused URL input and fresh same-context navigation.
     * Returns null + user-visible explanation when the source URL is unsafe.
     */
    fun duplicateTab(sourceIndex: Int): Tab? {
        requireMainThread()
        val workspace = activeWorkspace()
        val visible = workspace.tabs.filterNot { it.pendingDelete || it.pendingDismiss }
        val source = visible.getOrNull(sourceIndex)
            ?: workspace.tabs.getOrNull(sourceIndex)
            ?: return null
        val safe = SafeNavigationUrl.produce(source.currentUrl)
        if (safe == null) {
            val reason = "Cannot duplicate this tab: no safe web address to copy."
            uiCallbacks?.onDuplicateBlocked(reason)
            return null
        }
        workspace.activeTabOrNull()?.let { previous ->
            try {
                requestCheckpoint(previous)
            } catch (_: Exception) {
            }
            deactivateBackgroundSessionIfAllowed(previous)
        }
        // Same-workspace duplicate inherits privacy; private stays RAM-only.
        // Duplicate never inherits the shared-pin flag (independent unpinned tab).
        // Spec 6.2: the duplicate keeps the source presentation mode so the
        // same page does not flip layout; it is the new tab's own override
        // from birth (persisted only when standard).
        val duplicate = Tab(
            currentUrl = safe,
            isPrivate = source.isPrivate || workspace.isPrivate,
            desktopSite = source.desktopSite,
        )
        // Insert directly after the source, then activate it.
        val sourcePos = workspace.tabs.indexOfFirst { it.id == source.id }
        if (sourcePos != -1) {
            workspace.tabs.add(sourcePos + 1, duplicate)
            workspace.activeTabIndex = sourcePos + 1
        } else {
            workspace.tabs.add(duplicate)
            workspace.activeTabIndex = workspace.tabs.lastIndex
        }
        pendingWorkspaceOrders[workspace.id]?.priorActiveId = duplicate.id
        duplicate.lastActiveSeq = ++activeSeq
        // Fresh same-context navigation using only the safe URL (no history/form/scroll).
        val session = ensureSessionForTab(workspace, duplicate)
        if (session != null) {
            try {
                permissionDocumentChanged(session)
                session.loadUri(safe)
            } catch (_: Exception) {
            }
            duplicate.currentUrl = safe
        }
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(duplicate.currentUrl)
        uiCallbacks?.onFocusUrlInput()
        return duplicate
    }

    /** Stable reorder; active identity follows the active tab id. */
    fun moveTab(fromVisibleIndex: Int, toVisibleIndex: Int) {
        requireMainThread()
        val workspace = activeWorkspace()
        workspace.reorderVisible(fromVisibleIndex, toVisibleIndex)
        notifyToolbarState()
        persistMetadataSnapshot()
    }

    // --- Cross-workspace move + shared pins + inline retry (story 2.5). ---
    //
    // Move commits destination ownership plus safe metadata transactionally
    // before source retirement under the serialized gate with generation
    // fencing. Full validated addresses cross only in RAM for live navigation;
    // durable fallbacks still use SafeNavigationUrl.produce/revalidate plus domainLabel.
    // Pins reference the original tab UUID (no duplicate
    // tab/session, no residency exemption). Retry reloads the existing
    // committed destination only. All session open/close stays Main-only on
    // the single shared runtime.

    data class MoveOutcome(val succeeded: Int, val failed: Int)

    /** Eligible Move destinations: excludes source workspace and private-to-standard targets. */
    fun eligibleMoveDestinations(sourceWorkspaceId: UUID, sourceIsPrivate: Boolean, sourceUrl: String): List<Workspace> {
        val hasSafe = SafeNavigationUrl.produce(sourceUrl) != null
        return workspaces.filter {
            com.flowlynx.browser.workspaces.WorkspaceManager.moveBlockReason(
                sameWorkspace = it.id == sourceWorkspaceId,
                sourceIsPrivate = sourceIsPrivate,
                destIsPrivate = it.isPrivate,
                hasSafeUrl = hasSafe,
            ) == null
        }
    }

    /** Copy-free block reason for one destination, or null when eligible. */
    fun moveBlockReasonFor(sourceTab: Tab, sourceWorkspaceId: UUID, dest: Workspace): String? {
        val hasSafe = SafeNavigationUrl.produce(sourceTab.currentUrl) != null
        return com.flowlynx.browser.workspaces.WorkspaceManager.moveBlockReason(
            sameWorkspace = dest.id == sourceWorkspaceId,
            sourceIsPrivate = sourceTab.isPrivate,
            destIsPrivate = dest.isPrivate,
            hasSafeUrl = hasSafe,
        )
    }

    /** Shared Pinned section for the active workspace surface. */
    fun sharedPinEntries(): List<com.flowlynx.browser.workspaces.WorkspaceManager.SharedPinEntry> {
        val activePrivate = runCatching { activeWorkspace().isPrivate }.getOrDefault(false)
        val inputs = workspaces.flatMap { ws ->
            ws.tabs
                .filterNot { it.pendingDelete || it.pendingDismiss }
                .map {
                    com.flowlynx.browser.workspaces.WorkspaceManager.SharedPinTabInput(
                        tabId = it.id.toString(),
                        domainLabel = SafeNavigationUrl.domainLabel(
                            SafeNavigationUrl.produce(it.currentUrl) ?: it.recoveryFallbackUrl,
                        ),
                        ownerWorkspaceId = ws.id.toString(),
                        ownerName = ws.name,
                        isPrivate = it.isPrivate || ws.isPrivate,
                        hidden = false,
                        isSharedPinned = it.isSharedPinned,
                    )
                }
        }
        return com.flowlynx.browser.workspaces.WorkspaceManager.projectSharedPins(inputs, activePrivate)
    }

    /** Pin a standard tab: one shared entry, no new tab/session, no residency change. */
    fun pinTab(tabId: UUID): Boolean {
        requireMainThread()
        val (owner, tab) = findTabById(tabId) ?: return false
        if (tabId in movingTabIds) return false
        if (tab.pendingDelete || tab.pendingDismiss) return false
        if (tab.isPrivate || owner.isPrivate) {
            uiCallbacks?.onDuplicateBlocked("Private tabs cannot be pinned.")
            return false
        }
        if (!tabCoordinator.shouldSetSharedPin(tab.isPrivate, tab.isSharedPinned)) return true
        tab.isSharedPinned = true
        val id = tab.id.toString()
        val ownerPrivate = tab.isPrivate || owner.isPrivate
        metadataScope.launch {
            runCatching {
                tabCoordinator.serialized {
                    metadataRepository?.setTabSharedPinned(id, true, isPrivate = ownerPrivate)
                }
            }
        }
        notifyToolbarState()
        persistMetadataSnapshot()
        return true
    }

    /** Unpin: shared entries disappear; the original tab stays open. */
    fun unpinTab(tabId: UUID): Boolean {
        requireMainThread()
        val (_, tab) = findTabById(tabId) ?: return false
        if (tabId in movingTabIds) return false
        if (!tab.isSharedPinned) return true
        tab.isSharedPinned = false
        val id = tab.id.toString()
        val private = tab.isPrivate
        metadataScope.launch {
            runCatching {
                tabCoordinator.serialized {
                    metadataRepository?.setTabSharedPinned(id, false, isPrivate = private)
                }
            }
        }
        notifyToolbarState()
        persistMetadataSnapshot()
        return true
    }

    /**
     * Open a shared pin: switch to the owning workspace/account and select
     * the original tab with normal live/suspended recovery. Never duplicates.
     */
    fun openSharedPin(tabId: UUID): Boolean {
        requireMainThread()
        var ownerIndex = -1
        var tabIndex = -1
        for ((index, ws) in workspaces.withIndex()) {
            val pos = ws.tabs.indexOfFirst {
                it.id == tabId && !it.pendingDelete && !it.pendingDismiss
            }
            if (pos != -1) {
                ownerIndex = index
                tabIndex = pos
                break
            }
        }
        if (ownerIndex == -1 || tabIndex == -1) return false
        if (ownerIndex != workspaceIndex) {
            switchToWorkspace(ownerIndex)
        }
        val workspace = activeWorkspace()
        val pos = workspace.tabs.indexOfFirst { it.id == tabId }
        if (pos == -1) return false
        switchToTab(pos)
        return true
    }

    /**
     * Serialized transactional cross-workspace move of owned tabs. Each tab
     * commits its destination before its source retires; per-tab failures
     * preserve that source. Standard-to-private retires the standard row
     * behind a durable marker before private navigation and never persists
     * private IDs. Returns count-only outcome (no browsing data).
     */
    // Keep destructive Main commands out of the commit handoff window.
    private var metadataSnapshotDeferred = false
    private val movingWorkspaceIds = mutableSetOf<UUID>()
    private val movingTabIds = mutableSetOf<UUID>()

    /** Deterministic synthetic cleanup failure boundary for production recovery tests. */
    @Volatile var moveCleanupBoundary: (suspend () -> Unit)? = null
    /** Runs after SQL ownership commit, before Main/session reconciliation. */
    @Volatile var moveAfterCommitBoundary: (suspend () -> Unit)? = null
    @Volatile var moveNavigationBoundary: ((GeckoSession) -> Unit)? = null

    suspend fun moveTabsToWorkspace(sourceTabIds: List<UUID>, destWorkspaceId: UUID): MoveOutcome =
        withContext(Dispatchers.Main.immediate) {
            tabCoordinator.serialized {
                var succeeded = 0
                var failed = 0
                for (tabId in sourceTabIds.distinct()) {
                    if (commitOneTabMove(tabId, destWorkspaceId)) succeeded++ else failed++
                }
                MoveOutcome(succeeded, failed)
            }
        }

    /** Completion means durable ownership has committed and Main reconciliation finished. */
    suspend fun moveOneTabToWorkspace(tabId: UUID, destIndex: Int): Boolean =
        withContext(Dispatchers.Main.immediate) {
            val destinationId = workspaces.getOrNull(destIndex)?.id ?: return@withContext false
            tabCoordinator.serialized { commitOneTabMove(tabId, destinationId) }
        }

    /** Called inside the coordinator gate, never reacquires it. */
    private suspend fun commitOneTabMove(tabId: UUID, destinationId: UUID): Boolean {
        requireMainThread()
        val found = findTabById(tabId) ?: return false
        val sourceWorkspace = found.first
        val sourceTab = found.second
        val destWorkspace = workspaces.firstOrNull { it.id == destinationId } ?: return false
        // Live navigation retains the search/route; only its reduced fallback is durable.
        val liveUrl = com.flowlynx.browser.storage.ExternalIntentRouting.validateExternalUrl(sourceTab.currentUrl)
        val safeUrl = SafeNavigationUrl.produce(liveUrl)
        if (sourceWorkspace.id in purgingWorkspaceIds || destinationId in purgingWorkspaceIds ||
            sourceTab.pendingDismiss || tabCoordinator.isWorkspaceFenced(sourceWorkspace.id.toString()) ||
            !tabCoordinator.shouldCommitMove(
                hasSafeUrl = safeUrl != null,
                sameWorkspace = sourceWorkspace.id == destinationId,
                sourceIsPrivate = sourceTab.isPrivate || sourceWorkspace.isPrivate,
                destIsPrivate = destWorkspace.isPrivate,
                sourceGeneration = sourceTab.generation,
                writeGeneration = sourceTab.generation,
                sourcePendingDelete = sourceTab.pendingDelete,
                destWorkspaceFenced = tabCoordinator.isWorkspaceFenced(destinationId.toString()),
                sourceWorkspaceFenced = tabCoordinator.isWorkspaceFenced(sourceWorkspace.id.toString()),
            )) {
            uiCallbacks?.onDuplicateBlocked(moveBlockReasonFor(sourceTab, sourceWorkspace.id, destWorkspace)
                ?: tabCoordinator.moveFailedMessage())
            return false
        }
        val safe = safeUrl ?: return false
        val navigationUrl = liveUrl ?: return false
        val sourceGeneration = sourceTab.generation
        val destTab = Tab(currentUrl = navigationUrl, isPrivate = destWorkspace.isPrivate,
            recoveryQuality = RecoveryQuality.RELOAD_ONLY, recoveryFallbackUrl = safe,
            isSharedPinned = sourceTab.isSharedPinned && !destWorkspace.isPrivate,
            desktopSite = desktopSiteDefault)
        movingTabIds.add(sourceTab.id)
        movingWorkspaceIds.add(sourceWorkspace.id)
        movingWorkspaceIds.add(destinationId)
        // Cancellation after a successful SQL commit cannot skip RAM reconciliation.
        return try {
            withContext(NonCancellable) {
                val sourceIsPrivate = sourceTab.isPrivate || sourceWorkspace.isPrivate
                val repository = metadataRepository
                if (!sourceIsPrivate) {
                    if (repository == null) {
                        uiCallbacks?.onDuplicateBlocked(tabCoordinator.moveFailedMessage())
                        return@withContext false
                    }
                    val committed = try {
                        // Flush current owners first, including recently created tabs/workspaces.
                        // This contains no intended transfer and remains the pre-move state.
                        buildMetadataSnapshotPayload()?.let { writeMetadataSnapshot(it.first, it.second) }
                        val owner = findTabById(sourceTab.id)
                        if (owner?.first !== sourceWorkspace || owner.second !== sourceTab ||
                            sourceTab.generation != sourceGeneration || sourceTab.pendingDelete || sourceTab.pendingDismiss ||
                            workspaces.none { it === destWorkspace } ||
                            tabCoordinator.isWorkspaceFenced(sourceWorkspace.id.toString()) ||
                            tabCoordinator.isWorkspaceFenced(destinationId.toString())) {
                            return@withContext false
                        }
                        val now = System.currentTimeMillis()
                        val destination = if (destWorkspace.isPrivate) null else
                            com.flowlynx.browser.storage.TabEntity(
                                id = destTab.id.toString(), workspaceId = destinationId.toString(),
                                sortOrder = destWorkspace.tabs.size, safeUrl = safe,
                                domainLabel = SafeNavigationUrl.domainLabel(safe), createdAt = now,
                                updatedAt = now, lastAccessedAt = now,
                                sharedPinned = destTab.isSharedPinned, desktopSite = destTab.desktopSite)
                        repository.commitTabMove(sourceTab.id.toString(), sourceWorkspace.id.toString(), destination)
                    } catch (_: Exception) { false }
                    if (!committed) {
                        uiCallbacks?.onDuplicateBlocked(tabCoordinator.moveFailedMessage())
                        return@withContext false
                    }
                }
                runCatching { moveAfterCommitBoundary?.invoke() }
                runCatching { pauseAndReleasePinForClosing(sourceTab.id) }
                val sourcePos = sourceWorkspace.tabs.indexOfFirst { it.id == sourceTab.id }
                val wasActive = sourcePos == sourceWorkspace.activeTabIndex
                val selectedSourceId = sourceWorkspace.activeTabOrNull()?.id
                destTab.lastActiveSeq = ++activeSeq
                destWorkspace.tabs.add(destTab)
                if (workspaces.getOrNull(workspaceIndex)?.id == destinationId) {
                    destWorkspace.activeTabIndex = destWorkspace.tabs.lastIndex
                    pendingWorkspaceOrders[destWorkspace.id]?.priorActiveId = destTab.id
                }
                // Fence callbacks before invoking native close, which may itself emit delegates.
                dropTabPreview(sourceTab.id)
                sourceTab.generation += 1
                sourceTab.pendingDelete = true
                sourceTab.isSharedPinned = false
                pendingCheckpoints.remove(sourceTab.id)
                sourceTab.session?.let { cancelRecovery(it) }
                try {
                    sourceTab.session?.setActive(false)
                } catch (_: Exception) {
                }
                try {
                    sourceTab.session?.close()
                } catch (_: Exception) {
                }
                sourceTab.session = null
                sourceTab.latestStateCopy = null
                runCatching { clearNavigationAbility(sourceTab.id) }
                if (sourcePos != -1) {
                    sourceWorkspace.tabs.removeAt(sourcePos)
                    if (sourceWorkspace.tabs.isEmpty()) {
                        sourceWorkspace.activeTabIndex = 0
                    } else {
                        sourceWorkspace.activeTabIndex =
                            sourceWorkspace.tabs.indexOfFirst { it.id == selectedSourceId }.takeIf { it >= 0 }
                                ?: sourcePos.coerceIn(sourceWorkspace.tabs.indices)
                        if (wasActive) {
                            sourceWorkspace.tabs[sourceWorkspace.activeTabIndex].lastActiveSeq = ++activeSeq
                        }
                    }
                }
                // Pool admission: open only when the resident pool admits it, else
                // stay suspended with `Will reload`.
                destTab.isReloading = true
                val session = try {
                    ensureSessionForTab(destWorkspace, destTab)
                } catch (_: Exception) {
                    destTab.loadFailed = true
                    null
                }
                if (session != null) {
                    runCatching { session.setActive(activeTabOrNull() === destTab) }
                    try {
                        moveNavigationBoundary?.invoke(session)
                        permissionDocumentChanged(session)
                        session.loadUri(navigationUrl)
                    } catch (_: Exception) {
                        destTab.loadFailed = true
                    }
                    destTab.currentUrl = navigationUrl
                    if (!destTab.loadFailed) {
                        destTab.loadFailed = false
                    }
                } else {
                    // Suspended awaiting admission; `Will reload` via row state.
                    destTab.currentUrl = navigationUrl
                }
                destTab.isReloading = false
                runCatching { activateForeground() }
                runCatching { notifyToolbarState() }
                // The marker belongs to the source only. IO failure keeps it retryable.
                if (!sourceIsPrivate && repository != null) {
                    cleanupCommittedMoveSource(sourceTab.id.toString(), repository)
                    runCatching { buildMetadataSnapshotPayload()?.let { writeMetadataSnapshot(it.first, it.second) } }
                }
                runCatching { uiCallbacks?.onUrlChanged(activeWorkspace().activeTabOrNull()?.currentUrl ?: "") }
                true
            }
        } finally {
            movingTabIds.remove(sourceTab.id)
            movingWorkspaceIds.remove(sourceWorkspace.id)
            movingWorkspaceIds.remove(destinationId)
            if (metadataSnapshotDeferred && movingWorkspaceIds.isEmpty()) {
                metadataSnapshotDeferred = false
                runCatching { persistMetadataSnapshot() }
            }
        }
    }

    private suspend fun cleanupCommittedMoveSource(sourceId: String, repository: MetadataRepository) {
        try {
            withContext(Dispatchers.IO) {
                moveCleanupBoundary?.invoke()
                check(cleanupTabFiles(UUID.fromString(sourceId))) { "Tab artifact cleanup failed" }
            }
            repository.removeDeletedTabRow(sourceId)
            repository.clearDeletionMarker(sourceId)
        } catch (_: Exception) {
            runCatching { repository.bumpMarkerAttempts(sourceId) }
        }
    }

    /**
     * Inline Retry on a committed destination: validates the live RAM URL and
     * reloads that existing tab under its committed owner/account and normal
     * pool admission. Never repeats Move, changes ownership, creates a new
     * tab, or recreates the source. Single in-flight retry; stale work
     * cannot reopen a removed destination.
     */
    fun retryDestination(tabId: UUID) {
        requireMainThread()
        val found = findTabById(tabId) ?: return
        val workspace = found.first
        val tab = found.second
        if (tab.pendingDelete || tab.pendingDismiss) return
        if (!tabCoordinator.shouldAllowRetry(tab.retryInFlight, tab.pendingDelete, removed = false)) return
        tab.retryInFlight = true
        tab.isReloading = true
        tab.loadFailed = false
        val retryGeneration = tab.generation
        notifyToolbarState()
        try {
            val url = com.flowlynx.browser.storage.ExternalIntentRouting.validateExternalUrl(tab.currentUrl)
                ?: SafeNavigationUrl.revalidate(tab.recoveryFallbackUrl.ifEmpty { null })
            if (url == null) {
                tab.loadFailed = true
                return
            }
            val session = try {
                ensureSessionForTab(workspace, tab)
            } catch (_: Exception) {
                null
            }
            // Re-lookup after admission work: abort when the destination is
            // gone or its generation drifted; stale work must not reopen it.
            val live = findTabById(tabId)?.second
            if (live == null || live !== tab || live.generation != retryGeneration ||
                live.pendingDelete || live.pendingDismiss
            ) {
                return
            }
            if (session != null) {
                try {
                    loadRecoveryUrl(workspace, tab, session, url)
                } catch (_: Exception) {
                    tab.loadFailed = true
                    return
                }
                tab.currentUrl = url
                tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                tab.recoveryFallbackUrl = SafeNavigationUrl.produce(url).orEmpty()
                tab.loadFailed = false
                // Successful retry resolves offline/crash presentation (cert
                // blocks are never cleared here: TLS stays default-blocked).
                tab.isOffline = false
                tab.isCrashed = false
                tab.restoreFailed = false
            } else {
                // Still awaiting admission: keep `Will reload`.
                tab.loadFailed = false
            }
        } finally {
            tab.retryInFlight = false
            tab.isReloading = false
            notifyToolbarState()
            uiCallbacks?.onErrorSurfaceChanged()
            persistMetadataSnapshot()
        }
    }

    /** Test-only: mark a committed destination failed without engine work. */
    fun markDestinationFailedForTest(tabId: UUID) {
        val tab = findTabById(tabId)?.second ?: return
        tab.loadFailed = true
    }

    // --- External web-link routing (spec 3.5). ---
    //
    // ACTION_VIEW http(s) links resolve to the active workspace, a designated
    // standard Inbox, or a one-shot destination prompt. New tabs store only
    // SafeNavigationUrl.produce fallbacks; the live load uses the validated
    // full http(s) URI (query/fragment preserved in the live load only).
    // Credential-bearing (userinfo) and non-http(s) inputs are rejected with
    // no implicit launch. Cold routing reuses the cold-start ordering:
    // background tabs stay suspended and the routed link replaces (reuses) an
    // empty foreground placeholder rather than duplicating recovery.

    /**
     * Destination resolution over standard workspaces in order. Unknown modes
     * fall back to the active workspace; a missing/deleted Inbox falls back
     * to Prompt without dropping the link. Private IDs never resolve: only
     * ids present in the standard order win.
     */
    fun resolveExternalDestination(
        modeRaw: String?,
        inboxId: String?,
    ): com.flowlynx.browser.storage.ExternalIntentRouting.ExternalDestination {
        val sanitized = AppPreferences.sanitizeExternalRouting(modeRaw)
        val orderedStandard = workspaces.filterNot { it.isPrivate }.map { it.id.toString() }
        val activeId = try {
            workspaces.getOrNull(workspaceIndex)?.id?.toString()?.takeIf { id ->
                workspaces.getOrNull(workspaceIndex)?.isPrivate != true &&
                    orderedStandard.contains(id)
            }
        } catch (_: Exception) {
            null
        }
        return com.flowlynx.browser.storage.ExternalIntentRouting.resolveDestination(
            sanitizedMode = sanitized,
            inboxId = inboxId,
            orderedStandardIds = orderedStandard,
            activeId = activeId,
        )
    }

    /**
     * Open one validated external URL in the given standard destination.
     * Reuses an empty foreground placeholder (cold-start replace semantics),
     * else creates one new tab and selects it. Stores only the safe fallback;
     * loads the validated full URI. Returns the new/reused tab, or null when
     * the destination is unknown. Never throws; a failed load keeps exactly
     * one retryable destination tab with prior tabs intact.
     */
    fun openExternalTab(fullValidatedUrl: String, destWorkspaceId: UUID): Tab? {
        requireMainThread()
        val destIndex = workspaces.indexOfFirst { it.id == destWorkspaceId && !it.isPrivate }
        if (destIndex == -1) return null
        val safe = SafeNavigationUrl.produce(fullValidatedUrl) ?: return null
        if (destIndex != workspaceIndex) {
            try {
                switchToWorkspace(destIndex)
            } catch (_: Exception) {
                return null
            }
        }
        val workspace = try {
            activeWorkspace()
        } catch (_: Exception) {
            return null
        }
        if (workspace.isPrivate) return null
        // Cold-start replace: reuse the empty foreground placeholder instead
        // of duplicating recovery with a second tab/session.
        val placeholder = workspace.activeTabOrNull()?.takeIf {
            !it.pendingDelete && !it.pendingDismiss &&
                it.session == null && it.currentUrl.isEmpty() &&
                it.recoveryQuality == RecoveryQuality.NONE
        }
        val target: Tab = if (placeholder != null) {
            placeholder
        } else {
            workspace.activeTabOrNull()?.let { previous ->
                try {
                    requestCheckpoint(previous)
                } catch (_: Exception) {
                }
                deactivateBackgroundSessionIfAllowed(previous)
            }
            val fresh = Tab(
                currentUrl = "",
                isPrivate = false,
                recoveryQuality = RecoveryQuality.RELOAD_ONLY,
                recoveryFallbackUrl = safe,
                // Spec 6.2: fresh external tabs adopt the global default
                // before first navigation.
                desktopSite = desktopSiteDefault,
            )
            workspace.tabs.add(fresh)
            workspace.activeTabIndex = workspace.tabs.lastIndex
            fresh.lastActiveSeq = ++activeSeq
            fresh
        }
        pendingWorkspaceOrders[workspace.id]?.priorActiveId = target.id
        target.recoveryFallbackUrl = safe
        target.recoveryQuality = RecoveryQuality.RELOAD_ONLY
        target.loadFailed = false
        target.retryInFlight = false
        target.isReloading = true
        val session = try {
            ensureSessionForTab(workspace, target)
        } catch (_: Exception) {
            null
        }
        if (session != null) {
            try {
                permissionDocumentChanged(session)
                session.loadUri(fullValidatedUrl)
            } catch (_: Exception) {
                target.loadFailed = true
            }
            target.currentUrl = fullValidatedUrl
        } else {
            // Pool-bound: stay suspended with Will-reload treatment.
            target.currentUrl = fullValidatedUrl
        }
        target.isReloading = false
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(target.currentUrl)
        try {
            uiCallbacks?.onExternalLinkRouted(workspace.name.ifBlank { "Workspace" })
        } catch (_: Exception) {
        }
        return target
    }

    fun switchToTab(newTabIndex: Int) {
        requireMainThread()
        val workspace = activeWorkspace()
        if (newTabIndex !in workspace.tabs.indices) return
        val target = workspace.tabs[newTabIndex]
        if (target.pendingDelete || target.pendingDismiss) return
        // Explicit selection supersedes the batch's prior selection; automatic close fallback does not.
        pendingWorkspaceOrders[workspace.id]?.priorActiveId = target.id
        if (workspace.activeTabIndex in workspace.tabs.indices) {
            if (newTabIndex == workspace.activeTabIndex) return
            workspace.activeTabOrNull()?.let { previous ->
                try {
                    requestCheckpoint(previous)
                } catch (_: Exception) {
                }
                deactivateBackgroundSessionIfAllowed(previous)
            }
        }
        workspace.activeTabIndex = newTabIndex
        // Nonresident tabs: prefer encrypted checkpoint restore; else safe-URL
        // reload; no safe URL -> empty card with URL input.
        admitSuspendedForegroundTab(workspace, target)
        target.lastActiveSeq = ++activeSeq
        target.session?.let {
            try {
                it.setActive(true)
            } catch (_: Exception) {
            }
        }
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(target.currentUrl)
        if (target.session == null) uiCallbacks?.onFocusUrlInput()
    }

    /**
     * Admit/recover a suspended foreground tab (`session == null`) via encrypted
     * checkpoint restore or safe-URL reload, so neither switching to nor landing
     * on a suspended tab after closing another tab leaves GeckoView detached on
     * a frozen frame until manual Reload.
     */
    private fun admitSuspendedForegroundTab(workspace: Workspace, target: Tab) {
        if (!tabCoordinator.shouldAdmitSuspendedForeground(
                hasForegroundTab = true,
                hasLiveSession = target.session != null,
                isPendingDelete = target.pendingDelete,
                isPendingDismiss = target.pendingDismiss,
            )
        ) {
            uiCallbacks?.onEmptyRecoveryChanged(false)
            uiCallbacks?.onRecoveryLoading(currentRecoveryLoadingText())
            return
        }
        val restoreStart = SystemClock.elapsedRealtime()
        val hasCheckpoint = try {
            checkpointFile(target.id).isFile
        } catch (_: Exception) {
            false
        }
        if ((hasCheckpoint || target.recoveryQuality == RecoveryQuality.CHECKPOINT) &&
            !StartupRecovery.requiresLiveAddressReload(target.currentUrl)
        ) {
            val session = try {
                ensureSessionForTab(workspace, target)
            } finally {
                recordSuspendedRestoreTiming(restoreStart)
            }
            if (session == null) {
                uiCallbacks?.onRecoveryLoading(null)
                uiCallbacks?.onEmptyRecoveryChanged(true)
            } else {
                uiCallbacks?.onRecoveryLoading(loadingTextFor(RecoveryQuality.CHECKPOINT))
            }
        } else {
            val safe = com.flowlynx.browser.storage.ExternalIntentRouting.validateExternalUrl(target.currentUrl)
                ?: SafeNavigationUrl.revalidate(target.recoveryFallbackUrl.ifEmpty { null })
            if (safe != null) {
                target.currentUrl = safe
                target.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                target.recoveryFallbackUrl = SafeNavigationUrl.produce(safe).orEmpty()
                val session = try {
                    ensureSessionForTab(workspace, target)
                } finally {
                    recordSuspendedRestoreTiming(restoreStart)
                }
                if (session != null && (!checkpointFile(target.id).isFile ||
                        StartupRecovery.requiresLiveAddressReload(target.currentUrl))
                ) {
                    try {
                        loadRecoveryUrl(workspace, target, session, safe)
                    } catch (_: Exception) {
                    }
                }
                uiCallbacks?.onRecoveryLoading(loadingTextFor(RecoveryQuality.RELOAD_ONLY))
                uiCallbacks?.onEmptyRecoveryChanged(false)
            } else {
                if (target.currentUrl.isNotEmpty()) {
                    target.currentUrl = ""
                }
                target.recoveryQuality = RecoveryQuality.NONE
                uiCallbacks?.onRecoveryLoading(null)
                uiCallbacks?.onEmptyRecoveryChanged(true)
            }
        }
    }

    /**
     * Dismiss-hold with rolling Undo batch (story 1.8).
     *
     * Replaces immediate removal: the entry hides, visible count decrements,
     * the resident view deactivates/detaches, playback pauses/releases via
     * [pauseAndReleasePinForClosing], and the hold retains object + session
     * behind one 4000 ms monotonic Undo window (reset per dismissal).
     * Generation is NOT bumped here (live keeps live state on Undo); it bumps
     * only on commit. Standard holds write a durable pending-dismiss marker;
     * private holds stay RAM-only. Closing the last tab exposes the empty
     * workspace (zero sessions, URL focus).
     */
    /** True when the active foreground tab holds a live session currently in HTML5 fullscreen. */
    fun isActiveTabFullscreen(): Boolean {
        val tab = activeTabOrNull() ?: return false
        return tab.session != null && tab.isFullscreen
    }

    /**
     * Request HTML5 fullscreen exit on the active tab's live session.
     * Falls back to clearing local fullscreen state if the session is absent
     * or throws so the user can never be trapped in immersive mode.
     */
    fun exitActiveFullscreen(): Boolean {
        requireMainThread()
        val tab = activeTabOrNull() ?: return false
        if (!tab.isFullscreen) return false
        val session = tab.session
        if (session == null) {
            tab.isFullscreen = false
            uiCallbacks?.onFullScreenChanged(false)
            return true
        }
        return try {
            session.exitFullScreen()
            true
        } catch (_: Exception) {
            tab.isFullscreen = false
            uiCallbacks?.onFullScreenChanged(false)
            true
        }
    }

    fun closeTab(tabIndex: Int) {
        requireMainThread()
        val workspace = activeWorkspace()
        if (tabIndex !in workspace.tabs.indices) return
        val tabToHold = workspace.tabs[tabIndex]
        if (tabToHold.pendingDelete || tabToHold.pendingDismiss) return
        dismissTabsForUndo(
            workspace = workspace,
            entries = listOf(tabToHold to tabIndex),
        )
    }

    /**
     * Batch close selected visible tabs in the active workspace through the
     * single serialized rolling Undo authority. Returns count closed.
     */
    fun closeTabs(tabIds: List<UUID>): Int {
        requireMainThread()
        val workspace = activeWorkspace()
        if (workspace.id in movingWorkspaceIds || workspace.id in purgingWorkspaceIds ||
            tabCoordinator.isWorkspaceFenced(workspace.id.toString())) return 0
        val idSet = tabIds.toSet()
        if (idSet.isEmpty()) return 0
        val entries = workspace.tabs.mapIndexedNotNull { index, tab ->
            if (tab.id in idSet && !tab.pendingDelete && !tab.pendingDismiss && tab.id !in movingTabIds) {
                tab to index
            } else {
                null
            }
        }
        if (entries.isEmpty()) return 0
        dismissTabsForUndo(workspace, entries)
        return entries.size
    }

    /**
     * Reload the active tab via main-thread coordinator authorities (live
     * session reload, crashed/offline recovery, or suspended admission).
     * Returns false when no active tab or safe URL exists, or when fenced.
     */
    fun reloadActiveTab(): Boolean {
        requireMainThread()
        val workspace = activeWorkspace()
        if (workspace.id in movingWorkspaceIds || workspace.id in purgingWorkspaceIds ||
            tabCoordinator.isWorkspaceFenced(workspace.id.toString())) return false
        val tab = workspace.activeTabOrNull() ?: return false
        if (tab.pendingDelete || tab.pendingDismiss || tab.id in movingTabIds) return false
        if (tab.isCrashed) return reloadCrashedTab(tab.id)
        if (tab.isOffline) return retryOffline(tab.id)
        if (tab.loadFailed) {
            if (tab.retryInFlight) return false
            retryDestination(tab.id)
            return true
        }
        val currentSafe = SafeNavigationUrl.produce(tab.currentUrl)
        val fallbackSafe = SafeNavigationUrl.revalidate(tab.recoveryFallbackUrl.ifEmpty { null })
        if (currentSafe == null && fallbackSafe == null) return false
        val session = tab.session
        val sessionOpen = session != null && runCatching { session.isOpen }.getOrDefault(false)
        if (session != null && !sessionOpen) {
            handleContentKill(session, tab.id, tab.generation)
            return tab.session != null
        }
        return if (session != null && sessionOpen && currentSafe != null) {
            permissionDocumentChanged(session)
            runCatching {
                session.reload()
                true
            }.getOrDefault(false)
        } else {
            retryDestination(tab.id)
            true
        }
    }

    /**
     * Close All:
     * - Standard workspaces dismiss every visible entry in the active workspace
     *   as one rolling Undo batch.
     * - Private workspaces wipe live sessions, RAM previews, and workspace RAM
     *   holds immediately with zero Undo and zero disk writes.
     */
    fun closeAllTabs() {
        requireMainThread()
        val workspace = activeWorkspace()
        if (workspace.isPrivate) {
            if (workspace.id in movingWorkspaceIds || workspace.id in purgingWorkspaceIds ||
                tabCoordinator.isWorkspaceFenced(workspace.id.toString())) return
            val liveTabs = workspace.tabs.filterNot { it.id in movingTabIds }
            val heldEntries = pendingDismissals.filter {
                it.workspaceId == workspace.id && it.tab.id !in movingTabIds
            }
            if (liveTabs.isEmpty() && heldEntries.isEmpty()) {
                if (workspace.tabs.isEmpty()) uiCallbacks?.onFocusUrlInput()
                return
            }
            val victims = (liveTabs + heldEntries.map { it.tab }).distinctBy { it.id }
            val victimIds = victims.map { it.id }.toSet()
            for (tab in victims) {
                runCatching { pauseAndReleasePinForClosing(tab.id) }
                tab.generation += 1
                tab.pendingDelete = true
                tab.pendingDismiss = false
                tab.latestStateCopy = null
                pendingCheckpoints.remove(tab.id)
                tab.session?.let { session ->
                    runCatching { cancelRecovery(session) }
                    runCatching { session.setActive(false) }
                    runCatching { session.close() }
                }
                tab.session = null
                tab.isFullscreen = false
                clearNavigationAbility(tab.id)
                dropTabPreview(tab.id)
                runCatching { recoveryStorage?.delete(tab.id.toString()) }
            }
            workspace.tabs.removeAll { it.id in victimIds }
            workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(0, (workspace.tabs.size - 1).coerceAtLeast(0))
            pendingDismissals.removeAll { it.workspaceId == workspace.id && it.tab.id in victimIds }
            if (pendingDismissals.none { it.workspaceId == workspace.id }) {
                pendingWorkspaceOrders.remove(workspace.id)
            }
            if (pendingDismissals.isEmpty()) {
                pendingTimerJob?.cancel()
                pendingTimerJob = null
                pendingExpiryUptime = 0L
                tabCoordinator.invalidateDismissBatch()
                pendingBatchEpoch = tabCoordinator.currentDismissEpoch()
            }
            activateForeground()
            notifyToolbarState()
            uiCallbacks?.onEmptyRecoveryChanged(false)
            uiCallbacks?.onRecoveryLoading(null)
            uiCallbacks?.onErrorSurfaceChanged()
            uiCallbacks?.onUrlChanged(workspace.activeTabOrNull()?.currentUrl ?: "")
            if (workspace.tabs.isEmpty()) uiCallbacks?.onFocusUrlInput()
            return
        }
        if (workspace.tabs.isEmpty()) {
            uiCallbacks?.onFocusUrlInput()
            return
        }
        val entries = workspace.tabs.mapIndexed { index, tab -> tab to index }
            .filterNot { (tab, _) -> tab.pendingDelete || tab.pendingDismiss }
        if (entries.isEmpty()) return
        dismissTabsForUndo(workspace, entries)
    }

    private fun dismissTabsForUndo(
        workspace: Workspace,
        entries: List<Pair<Tab, Int>>,
    ) {
        requireMainThread()
        if (entries.isEmpty() || workspace.id in movingWorkspaceIds) return
        if (pendingDismissals.isNotEmpty() &&
            tabCoordinator.isUndoExpired(android.os.SystemClock.elapsedRealtime(), pendingExpiryUptime)
        ) commitPendingDismissals()
        val selectedId = workspace.activeTabOrNull()?.id
        val beforeIds = workspace.tabs.map { it.id }
        val order = pendingWorkspaceOrders.getOrPut(workspace.id) {
            DismissWorkspaceOrder(beforeIds, selectedId)
        }
        order.ids = tabCoordinator.extendDismissOrder(order.ids, beforeIds)
        // Rolling batch continues: same epoch, reset window. First dismissal
        // after an empty batch starts a new epoch for commit-vs-undo fencing.
        if (pendingDismissals.isEmpty()) {
            pendingBatchEpoch = tabCoordinator.beginDismissBatch()
        }
        val batchEpoch = pendingBatchEpoch
        val sortedForRemoval = entries.sortedByDescending { (_, index) -> index }
        for ((tab, originalIndex) in sortedForRemoval) {
            val currentPos = workspace.tabs.indexOfFirst { it.id == tab.id }
            if (currentPos == -1) continue
            val wasActive = tab.id == selectedId
            // Hold: hide without generation bump; live session retained.
            tab.pendingDismiss = true
            dropTabPreview(tab.id)
            // Earlier dismiss command pauses playback and releases pin/wake-lock
            // before deactivate/detach. Undo never auto-resumes audio.
            pauseAndReleasePinForClosing(tab.id)
            try {
                tab.session?.setActive(false)
            } catch (_: Exception) {
            }
            workspace.tabs.removeAt(currentPos)
            pendingDismissals.add(
                PendingDismissEntry(
                    tab = tab,
                    workspaceId = workspace.id,
                    originalIndex = originalIndex,
                    wasActive = wasActive,
                    batchEpoch = batchEpoch,
                ),
            )
            // Durable standard hold; private stays RAM-only (no IDs/metadata).
            if (tabCoordinator.shouldPersistPendingDismiss(tab.isPrivate)) {
                val tabId = tab.id.toString()
                val wsId = workspace.id.toString()
                val repository = metadataRepository
                enqueuePendingDismissStorage {
                    runCatching {
                        tabCoordinator.serialized {
                            // Preserve the recorded command before its snapshot, even if Main
                            // has already queued Undo/commit; their ordered cleanup follows it.
                            repository?.markTabPendingDismiss(tabId, wsId, originalIndex)
                        }
                    }
                }
            } else {
                // Private: no checkpoint file may remain.
                try {
                    recoveryStorage?.delete(tab.id.toString())
                } catch (_: Exception) {
                }
            }
        }
        val survivorId = tabCoordinator.selectAfterDismiss(beforeIds, selectedId, workspace.tabs.map { it.id })
        workspace.activeTabIndex = workspace.tabs.indexOfFirst { it.id == survivorId }.coerceAtLeast(0)
        val survivor = workspace.activeTabOrNull()
        if (survivorId != selectedId) survivor?.lastActiveSeq = ++activeSeq
        if (survivor != null && tabCoordinator.shouldAdmitSuspendedForeground(
                hasForegroundTab = true,
                hasLiveSession = survivor.session != null,
                isPendingDelete = survivor.pendingDelete,
                isPendingDismiss = survivor.pendingDismiss,
            )
        ) {
            admitSuspendedForegroundTab(workspace, survivor)
        }
        activateForeground()
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(workspace.activeTabOrNull()?.currentUrl ?: "")
        if (!hasTabs()) uiCallbacks?.onFocusUrlInput()
        schedulePendingCommitLocked()
    }

    /** Reset the single 4000 ms monotonic window; prior timer cancelled (no overlap). */
    private fun schedulePendingCommitLocked() {
        requireMainThread()
        pendingTimerJob?.cancel()
        pendingExpiryUptime = android.os.SystemClock.elapsedRealtime() +
            TabSessionCoordinator.UNDO_WINDOW_MILLIS
        val epochAtSchedule = pendingBatchEpoch
        val deadlineAtSchedule = pendingExpiryUptime
        pendingTimerJob = metadataScope.launch {
            delay(TabSessionCoordinator.UNDO_WINDOW_MILLIS)
            withContext(Dispatchers.Main) {
                expirePendingDismissals(epochAtSchedule, deadlineAtSchedule)
            }
        }
    }

    /** Recheck the rolling window on Main, after any queued dismissal or Undo. */
    internal fun expirePendingDismissals(epoch: Long, deadline: Long) {
        requireMainThread()
        if (epoch != pendingBatchEpoch || deadline != pendingExpiryUptime || pendingDismissals.isEmpty()) return
        if (!tabCoordinator.isUndoExpired(android.os.SystemClock.elapsedRealtime(), deadline)) return
        commitPendingDismissals()
    }

    /**
     * Undo the rolling batch before expiry: all entries reappear at saved
     * relative order without overriding a newer active selection (emptied
     * workspaces select the previously active restored tab). Live sessions
     * keep live state; evicted (suspended) entries keep checkpoint/reload/
     * empty treatment; audio never auto-resumes.
     */
    fun undoPendingDismissals() {
        requireMainThread()
        if (pendingDismissals.isEmpty()) return
        if (tabCoordinator.isUndoExpired(android.os.SystemClock.elapsedRealtime(), pendingExpiryUptime)) {
            commitPendingDismissals()
            return
        }
        // Fence: invalidate in-flight commit work so stale expiry cannot delete.
        tabCoordinator.invalidateDismissBatch()
        pendingBatchEpoch = tabCoordinator.currentDismissEpoch()
        pendingTimerJob?.cancel()
        pendingTimerJob = null
        pendingExpiryUptime = 0L
        val batch = pendingDismissals.toList()
        pendingDismissals.clear()
        // Group per workspace to preserve saved relative order per list.
        val byWorkspace = batch.groupBy { it.workspaceId }
        for ((workspaceId, holds) in byWorkspace) {
            val workspace = workspaces.firstOrNull { it.id == workspaceId } ?: continue
            val hadVisible = workspace.tabs.isNotEmpty()
            val currentActiveId = workspace.activeTabOrNull()?.id
            val saved = pendingWorkspaceOrders[workspaceId]
            val order = tabCoordinator.extendDismissOrder(saved?.ids ?: holds.map { it.tab.id }, workspace.tabs.map { it.id })
            val byId = holds.associateBy { it.tab.id }
            val restoredIds = tabCoordinator.restoreDismissedOrder(order, workspace.tabs.map { it.id }, byId.keys)
            val visibleById = workspace.tabs.associateBy { it.id }
            workspace.tabs.clear()
            for (id in restoredIds) {
                val held = byId[id]?.tab
                if (held != null) held.pendingDismiss = false
                workspace.tabs.add(held ?: visibleById.getValue(id))
            }
            val reselectId = tabCoordinator.selectActiveOnUndo(
                currentActiveId, hadVisible, saved?.priorActiveId,
                restoredIds.firstOrNull { it in byId },
            )
            workspace.activeTabIndex = workspace.tabs.indexOfFirst { it.id == reselectId }.coerceAtLeast(0)
            if (!hadVisible) workspace.activeTabOrNull()?.lastActiveSeq = ++activeSeq
        }
        pendingWorkspaceOrders.clear()
        // Clear durable standard holds in order before any subsequent dismissal marker.
        val standardIds = batch.filterNot { it.tab.isPrivate }.map { it.tab.id.toString() }
        if (standardIds.isNotEmpty()) {
            val repository = metadataRepository
            enqueuePendingDismissStorage {
                runCatching {
                    tabCoordinator.serialized {
                        repository?.clearPendingDismisses(standardIds)
                    }
                }
            }
        }
        // Admit a suspended foreground tab if Undo landed on one before activating.
        val activeWs = activeWorkspace()
        val restoredActive = activeWs.activeTabOrNull()
        if (restoredActive != null && tabCoordinator.shouldAdmitSuspendedForeground(
                hasForegroundTab = true,
                hasLiveSession = restoredActive.session != null,
                isPendingDelete = restoredActive.pendingDelete,
                isPendingDismiss = restoredActive.pendingDismiss,
            )
        ) {
            admitSuspendedForegroundTab(activeWs, restoredActive)
        }
        // Deactivate-before-activate: exactly one foreground active.
        try {
            activateForeground()
        } catch (_: Exception) {
        }
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(activeWorkspace().activeTabOrNull()?.currentUrl ?: "")
        uiCallbacks?.onEmptyRecoveryChanged(false)
    }

    /**
     * Commit on expiry, explicit commit, or startup replay: fence writers,
     * close resident sessions on Main, delete checkpoint/temp/legacy files
     * on IO, then remove standard rows/pointers. Failures stay hidden
     * retryable tombstones; private purges RAM-only; stale work cannot
     * recreate entries.
     */
    /**
     * Spec 4.3: drop a hard-closed tab's RAM-only preview reference. No-op
     * until the preview budget is configured (JVM unit tests included).
     */
    private fun dropTabPreview(tabId: UUID) {
        try {
            TabPreviewCache.remove(tabId)
        } catch (_: Exception) {
        }
    }

    fun commitPendingDismissals() {
        requireMainThread()
        if (pendingDismissals.isEmpty()) return
        val committing = pendingDismissals.toList()
        val commitEpoch = pendingBatchEpoch
        pendingDismissals.clear()
        pendingWorkspaceOrders.clear()
        pendingTimerJob?.cancel()
        pendingTimerJob = null
        pendingExpiryUptime = 0L
        tabCoordinator.invalidateDismissBatch()
        pendingBatchEpoch = tabCoordinator.currentDismissEpoch()
        // Main: fence + close resident sessions. Single staleness check: a
        // hold whose batch epoch drifted (undone/committed by a newer batch)
        // never commits; every hold in the live batch shares [commitEpoch].
        for (hold in committing) {
            val tab = hold.tab
            if (hold.batchEpoch != commitEpoch) {
                continue
            }
            tab.pendingDismiss = false
            tab.generation += 1
            tab.pendingDelete = true
            tab.latestStateCopy = null
            pendingCheckpoints.remove(tab.id)
            pauseAndReleasePinForClosing(tab.id)
            try {
                tab.session?.setActive(false)
            } catch (_: Exception) {
            }
            try {
                tab.session?.close()
            } catch (_: Exception) {
            }
            tab.session = null
            clearNavigationAbility(tab.id)
            dropTabPreview(tab.id)
        }
        notifyToolbarState()
        persistMetadataSnapshot()
        try {
            uiCallbacks?.onUrlChanged(activeWorkspace().activeTabOrNull()?.currentUrl ?: "")
        } catch (_: Exception) {
        }
        if (!hasTabs()) uiCallbacks?.onFocusUrlInput()
        // IO under the serialized gate: files, then rows/pointers.
        val repository = metadataRepository
        if (repository != null) {
            val standard = committing.filterNot { it.tab.isPrivate }
            val privateIds = committing.filter { it.tab.isPrivate }.map { it.tab.id }
            // Private RAM-only purge already done on Main (sessions closed);
            // never touch durable storage for private ids.
            for (pid in privateIds) {
                pendingCheckpoints.remove(pid)
            }
            if (standard.isNotEmpty()) {
                enqueuePendingDismissStorage {
                    runCatching {
                        tabCoordinator.serialized {
                            for (hold in standard) {
                                // Same single fence as Main: never recreate entries.
                                if (hold.batchEpoch != commitEpoch) {
                                    continue
                                }
                                val tabId = hold.tab.id.toString()
                                val wsId = hold.workspaceId.toString()
                                try {
                                    repository.markTabForDeletion(tabId, wsId)
                                } catch (_: Exception) {
                                }
                                try {
                                    cleanupTabFiles(hold.tab.id)
                                } catch (_: Exception) {
                                }
                                try {
                                    repository.removeDeletedTabRow(tabId)
                                } catch (_: Exception) {
                                    try {
                                        repository.bumpMarkerAttempts(tabId)
                                    } catch (_: Exception) {
                                    }
                                    continue
                                }
                                try {
                                    repository.clearDeletionMarker(tabId)
                                } catch (_: Exception) {
                                }
                                try {
                                    repository.clearPendingDismiss(tabId)
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }.onFailure {
                        for (hold in standard) {
                            runCatching {
                                repository.bumpMarkerAttempts(hold.tab.id.toString())
                            }
                            runCatching {
                                repository.bumpPendingDismissAttempts(hold.tab.id.toString())
                            }
                        }
                    }
                }
            } else {
                // Private-only batch: nothing durable to clear.
            }
        } else {
            // No repository (tests/in-memory): pending markers cannot exist.
        }
    }

    /** Startup replay: commit killed pending batches before tabs are exposed. */
    suspend fun replayPendingDismissCommitsBeforeExpose() {
        val repository = metadataRepository ?: return
        val allPending = try {
            repository.listAllPendingDismisses()
        } catch (_: Exception) {
            return
        }
        if (allPending.isEmpty()) return
        for (marker in allPending) {
            val tabId = marker.id
            val wsId = marker.workspaceId
            try {
                repository.markTabForDeletion(tabId, wsId)
            } catch (_: Exception) {
            }
            try {
                val uuid = UUID.fromString(tabId)
                withContext(Dispatchers.Main) {
                    try {
                        findTabById(uuid)?.second?.session?.close()
                    } catch (_: Exception) {
                    }
                    findTabById(uuid)?.second?.session = null
                }
                cleanupTabFiles(uuid)
            } catch (_: Exception) {
            }
            try {
                repository.removeDeletedTabRow(tabId)
            } catch (_: Exception) {
                try {
                    repository.bumpMarkerAttempts(tabId)
                } catch (_: Exception) {
                }
                continue
            }
            try {
                repository.clearDeletionMarker(tabId)
            } catch (_: Exception) {
            }
            try {
                repository.clearPendingDismiss(tabId)
            } catch (_: Exception) {
            }
        }
    }

    private fun cleanupTabFiles(tabId: UUID): Boolean {
        val artifacts = listOf(
            File(sessionsDir(), "${tabId}.state"),
            File(sessionsDir(), "${tabId}.state.tmp"),
            File(filesDir, "sessions/${tabId}"),
            File(File(filesDir, "sessions"), "${tabId}.state"),
            File(File(filesDir, "sessions"), "${tabId}.state.tmp"),
        )
        var succeeded = true
        for (artifact in artifacts) {
            val deleted = runCatching {
                val path = artifact.toPath()
                val attributes = try {
                    java.nio.file.Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes::class.java,
                        java.nio.file.LinkOption.NOFOLLOW_LINKS)
                } catch (_: java.nio.file.NoSuchFileException) { null }
                if (attributes != null) {
                    if (attributes.isDirectory) {
                        // The walk does not follow links beyond this tab's owned directory.
                        java.nio.file.Files.walk(path).use { paths ->
                            paths.sorted(Comparator.reverseOrder()).forEach { java.nio.file.Files.delete(it) }
                        }
                    } else java.nio.file.Files.delete(path)
                }
                !java.nio.file.Files.exists(path)
            }.getOrDefault(false)
            succeeded = succeeded && deleted
        }
        return succeeded
    }

    fun createWorkspace(
        name: String = "New Workspace",
        emoji: String = "\u2620\uFE0F",
        theme: String = com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM,
    ): Workspace {
        requireMainThread()
        val validationError =
            com.flowlynx.browser.workspaces.WorkspaceManager.validateWorkspaceInput(name, emoji)
                ?: com.flowlynx.browser.workspaces.WorkspaceManager.validateTheme(theme)
        require(validationError == null) { validationError ?: "Invalid workspace" }
        val sanitizedTheme = com.flowlynx.browser.workspaces.WorkspaceManager.sanitizeTheme(theme)
        // Failing contrast blocks save: custom tints must pass in both modes.
        if (!com.flowlynx.browser.workspaces.WorkspaceTheme.isSystemTheme(sanitizedTheme)) {
            val lightOk = com.flowlynx.browser.workspaces.WorkspaceTheme.passesGate(sanitizedTheme, false)
            val darkOk = com.flowlynx.browser.workspaces.WorkspaceTheme.passesGate(sanitizedTheme, true)
            require(lightOk && darkOk) { "Tint contrast fails WCAG-AA; run Auto-Fix first" }
        }
        val validatedName = name.trim()
        val validatedEmoji = emoji.trim()
        runCatching { activeWorkspace() }.getOrNull()?.takeIf { !it.isPrivate }?.let {
            lastStandardWorkspaceId = it.id
        }
        runCatching { activeTabOrNull() }.getOrNull()?.let { previous ->
            try {
                requestCheckpoint(previous)
            } catch (_: Exception) {
            }
            previous.session?.let {
                try {
                    it.setActive(false)
                } catch (_: Exception) {
                }
            }
        }
        val newWorkspace = Workspace(
            name = validatedName,
            emoji = validatedEmoji,
            tabs = mutableListOf(),
            activeTabIndex = 0,
            theme = sanitizedTheme,
        )
        workspaces.add(newWorkspace)
        admitNewGlobalPurgeOwner(newWorkspace.id)
        workspaceIndex = workspaces.lastIndex
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged("")
        uiCallbacks?.onFocusUrlInput()
        return newWorkspace
    }

    /**
     * Create a RAM-only private workspace: stable UUID used as engine
     * contextId, private-mode sessions, validated label/emoji same as
     * standard. No Room/DataStore/file write; invalid input throws without
     * saving (callers show the accessible error).
     */
    fun createPrivateWorkspace(
        name: String = "Private",
        emoji: String = "\uD83D\uDD12",
        theme: String = com.flowlynx.browser.workspaces.WorkspaceTheme.THEME_SYSTEM,
    ): Workspace {
        requireMainThread()
        val validationError =
            com.flowlynx.browser.workspaces.WorkspaceManager.validateWorkspaceInput(name, emoji)
                ?: com.flowlynx.browser.workspaces.WorkspaceManager.validateTheme(theme)
        require(validationError == null) { validationError ?: "Invalid workspace" }
        val sanitizedPrivateTheme =
            com.flowlynx.browser.workspaces.WorkspaceManager.sanitizeTheme(theme)
        // Failing contrast blocks save: same both-mode gate as standard create.
        if (!com.flowlynx.browser.workspaces.WorkspaceTheme.isSystemTheme(sanitizedPrivateTheme)) {
            val lightOk = com.flowlynx.browser.workspaces.WorkspaceTheme.passesGate(sanitizedPrivateTheme, false)
            val darkOk = com.flowlynx.browser.workspaces.WorkspaceTheme.passesGate(sanitizedPrivateTheme, true)
            require(lightOk && darkOk) { "Tint contrast fails WCAG-AA; run Auto-Fix first" }
        }
        // RAM-only gate: never durably write private identity.
        if (tabCoordinator.shouldRejectPrivateWorkspaceWrite(true)) {
            // Gate documents intent; creation continues RAM-only with no
            // durable write below (no repository/preferences call for private).
        }
        val validatedName = name.trim()
        val validatedEmoji = emoji.trim()
        runCatching { activeWorkspace() }.getOrNull()?.takeIf { !it.isPrivate }?.let {
            lastStandardWorkspaceId = it.id
        }
        runCatching { activeTabOrNull() }.getOrNull()?.let { previous ->
            try {
                requestCheckpoint(previous)
            } catch (_: Exception) {
            }
            previous.session?.let {
                try {
                    it.setActive(false)
                } catch (_: Exception) {
                }
            }
        }
        val privateWorkspace = Workspace(
            name = validatedName,
            emoji = validatedEmoji,
            tabs = mutableListOf(),
            activeTabIndex = 0,
            isPrivate = true,
            theme = sanitizedPrivateTheme,
        )
        workspaces.add(privateWorkspace)
        admitNewGlobalPurgeOwner(privateWorkspace.id)
        workspaceIndex = workspaces.lastIndex
        syncPrivateWorkspaceNotification()
        notifyToolbarState()
        uiCallbacks?.onUrlChanged("")
        uiCallbacks?.onFocusUrlInput()
        return privateWorkspace
    }

    /**
     * Explicit confirmed close of a private workspace: fences writers,
     * deactivates, closes every session on Main with media/wake-lock release,
     * purges RAM pointers/snapshots/previews, deletes stray files, and leaves
     * no disk artifact or durable marker. Ordinary backgrounding retains RAM;
     * process death discards without callback. Returns false when unknown.
     */
    fun closePrivateWorkspace(workspaceId: UUID): Boolean {
        if (workspaceId in movingWorkspaceIds) return false
        requireMainThread()
        val position = workspaces.indexOfFirst { it.id == workspaceId }
        if (position == -1) return false
        val victim = workspaces[position]
        if (!victim.isPrivate) return false
        if (!tabCoordinator.canClosePrivateWorkspace()) return false
        val wsId = workspaceId.toString()
        // Fence first: stale callbacks/files can never resurrect closed rows.
        tabCoordinator.fenceWorkspaceDelete(wsId)
        val wasActive = position == workspaceIndex
        // Main: pause audio, deactivate, close every resident session.
        for (tab in victim.tabs.toList()) {
            try {
                pauseAndReleasePinForClosing(tab.id)
            } catch (_: Exception) {
            }
            tab.generation += 1
            tab.pendingDelete = true
            tab.pendingDismiss = false
            tab.latestStateCopy = null
            pendingCheckpoints.remove(tab.id)
            try {
                tab.session?.setActive(false)
            } catch (_: Exception) {
            }
            try {
                tab.session?.close()
            } catch (_: Exception) {
            }
            tab.session = null
            clearNavigationAbility(tab.id)
            // No disk artifact: delete any stray checkpoint/temp/legacy file.
            try {
                cleanupTabFiles(tab.id)
            } catch (_: Exception) {
            }
            try {
                recoveryStorage?.delete(tab.id.toString())
            } catch (_: Exception) {
            }
        }
        for (entry in pendingDismissals.filter { it.workspaceId == workspaceId }) {
            try {
                pauseAndReleasePinForClosing(entry.tab.id)
            } catch (_: Exception) {
            }
            entry.tab.generation += 1
            entry.tab.pendingDelete = true
            entry.tab.pendingDismiss = false
            entry.tab.latestStateCopy = null
            pendingCheckpoints.remove(entry.tab.id)
            try {
                entry.tab.session?.setActive(false)
            } catch (_: Exception) {
            }
            try {
                entry.tab.session?.close()
            } catch (_: Exception) {
            }
            entry.tab.session = null
            clearNavigationAbility(entry.tab.id)
            try {
                cleanupTabFiles(entry.tab.id)
            } catch (_: Exception) {
            }
            try {
                recoveryStorage?.delete(entry.tab.id.toString())
            } catch (_: Exception) {
            }
        }
        // Spec 4.3: a private-workspace close drops every victim preview
        // reference immediately (RAM-only, like standard hard closes).
        // Spec 6.3: the private close also drops its RAM-only permission
        // overrides (store + coherence cache); sessions already retired
        // above released their live grants.
        for (tab in victim.tabs.toList()) dropTabPreview(tab.id)
        permissionDecisionCache.keys.removeAll { it.workspaceId == wsId }
        metadataScope.launch {
            runCatching { permissionStore?.clearWorkspace(wsId, isPrivate = true) }
        }
        for (entry in pendingDismissals.filter { it.workspaceId == workspaceId }) {
            dropTabPreview(entry.tab.id)
        }
        pendingDismissals.removeAll { it.workspaceId == workspaceId }
        pendingWorkspaceOrders.remove(workspaceId)
        workspaces.removeAt(position)
        // Fence served its purge purpose; release it so the id cannot leak
        // into future writer decisions. Callers drop the closed id from any
        // activity RAM selection map (see MainActivity.evictWorkspaceSelectionRam).
        tabCoordinator.unfenceWorkspace(wsId)
        // Selection fixup: prefer the previously active standard workspace
        // (and its active tab), falling back to the first standard workspace
        // by order. Private close never touches DataStore pointers.
        if (workspaces.none { it.isPrivate }) {
            if (privateDownloads.isNotEmpty()) {
                privateDownloads.clear()
                uiCallbacks?.onDownloadsChanged()
            }
        }
        syncPrivateWorkspaceNotification()
        if (workspaces.isEmpty()) {
            workspaceIndex = 0
            notifyToolbarState()
            try {
                uiCallbacks?.onUrlChanged("")
            } catch (_: Exception) {
            }
            try {
                uiCallbacks?.onFocusUrlInput()
            } catch (_: Exception) {
            }
            return true
        } else if (wasActive) {
            val standardWorkspaces = workspaces.filterNot { it.isPrivate }
            val preferredId = com.flowlynx.browser.privacy.PrivateWorkspaceNotificationPolicy
                .resolveReturnStandardWorkspaceId(
                    remainingStandardIds = standardWorkspaces.map { it.id.toString() },
                    lastStandardWorkspaceId = lastStandardWorkspaceId?.toString(),
                )
            val resolvedIndex = preferredId?.let { id ->
                workspaces.indexOfFirst { !it.isPrivate && it.id.toString() == id }
            } ?: -1
            val firstStandard = workspaces.indexOfFirst { !it.isPrivate }
            workspaceIndex = when {
                resolvedIndex != -1 -> resolvedIndex
                firstStandard != -1 -> firstStandard
                else -> 0
            }
        } else if (position < workspaceIndex) {
            workspaceIndex = (workspaceIndex - 1).coerceIn(workspaces.indices)
        } else {
            workspaceIndex = workspaceIndex.coerceIn(workspaces.indices)
        }
        for (workspace in workspaces) {
            workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(
                0, maxOf(0, workspace.tabs.size - 1),
            )
        }
        if (wasActive && hasTabs()) {
            activateForeground()
        }
        notifyToolbarState()
        try {
            uiCallbacks?.onUrlChanged(activeWorkspace().activeTabOrNull()?.currentUrl ?: "")
        } catch (_: Exception) {
            uiCallbacks?.onUrlChanged("")
        }
        if (!hasTabs()) uiCallbacks?.onFocusUrlInput()
        // No durable work: no tombstone, no cascade, no pointer fixup, no
        // Gecko context-clear awaitable (void clear is standard-delete only).
        // Stray private files already swept above; cold-start sweep covers rest.
        return true
    }

    /**
     * Isolated timed workspace switch: checkpoint + deactivate the old view
     * before attaching the target, attach resident tabs without reload
     * (live scroll/forms preserved), restore suspended tabs asynchronously
     * with honest Restoring/Reloading/empty states, and persist only standard
     * per-workspace selection. Chrome/selection updates synchronously on the
     * 150 ms path; restore work continues async. Empty targets open zero
     * sessions with URL entry usable. Every session keeps its workspace UUID
     * as engine `contextId` (private adds `usePrivateMode(true)`) configured
     * before `open(runtime)`; recovery never replays state into another
     * context/privacy class. Nonvisible tabs stay `setActive(false)` while
     * the single bounded audio pin continues under `setActive(false)`.
     */
    fun switchToWorkspace(newIndex: Int) {
        requireMainThread()
        if (newIndex == workspaceIndex) return
        if (newIndex !in workspaces.indices) return
        val chromeStart = SystemClock.elapsedRealtime()
        runCatching { activeWorkspace() }.getOrNull()?.takeIf { !it.isPrivate }?.let {
            lastStandardWorkspaceId = it.id
        }
        // Deactivate/release the old foreground before attaching the target.
        runCatching { activeTabOrNull() }.getOrNull()?.let { previous ->
            try {
                requestCheckpoint(previous)
            } catch (_: Exception) {
            }
            deactivateBackgroundSessionIfAllowed(previous)
        }
        workspaceIndex = newIndex
        val workspace = activeWorkspace()
        if (!workspace.isPrivate) {
            lastStandardWorkspaceId = workspace.id
        }
        if (workspace.tabs.isEmpty()) {
            // An empty workspace owns no synthetic tab and opens no engine session.
            notifyToolbarState()
            persistMetadataSnapshot()
            uiCallbacks?.onUrlChanged("")
            uiCallbacks?.onRecoveryLoading(null)
            uiCallbacks?.onEmptyRecoveryChanged(true)
            uiCallbacks?.onFocusUrlInput()
            recordWorkspaceSwitchTiming(chromeStart)
            return
        }
        // Per-workspace selection memory with first-by-order fallback; each
        // workspace keeps its own selected tab, never another's pointer.
        workspace.activeTabIndex = com.flowlynx.browser.workspaces.WorkspaceManager
            .resolveWorkspaceTabIndex(workspace.tabs.size, workspace.activeTabIndex)
        val target = workspace.activeTabOrNull()
        if (target == null) {
            notifyToolbarState()
            persistMetadataSnapshot()
            uiCallbacks?.onUrlChanged("")
            uiCallbacks?.onRecoveryLoading(null)
            uiCallbacks?.onEmptyRecoveryChanged(true)
            uiCallbacks?.onFocusUrlInput()
            recordWorkspaceSwitchTiming(chromeStart)
            return
        }
        target.lastActiveSeq = ++activeSeq
        val targetIsPrivate = workspace.isPrivate || target.isPrivate
        val hasCheckpoint = try {
            checkpointFile(target.id).isFile
        } catch (_: Exception) {
            false
        }
        when (val decision = StartupRecovery.decideWorkspaceSwitch(
            hasTab = true,
            hasSession = target.session != null,
            isPrivate = targetIsPrivate,
            hasCheckpointFile = hasCheckpoint,
            hasLiveStateCopy = !target.latestStateCopy.isNullOrEmpty(),
            currentUrl = target.currentUrl,
            fallbackUrl = target.recoveryFallbackUrl,
        )) {
            StartupRecovery.WorkspaceSwitchRestore.Resident -> {
                // Resident attach without reload: live scroll/forms preserved.
                // Deactivate-before-activate: background sessions off, foreground on.
                activateForeground()
                uiCallbacks?.onEmptyRecoveryChanged(false)
                uiCallbacks?.onRecoveryLoading(
                    currentRecoveryLoadingText(),
                )
            }
            StartupRecovery.WorkspaceSwitchRestore.CheckpointRestore -> {
                // Chrome/selection posts stay on the synchronous 150 ms path;
                // the blocking session work below never delays them.
                notifyToolbarState()
                persistMetadataSnapshot()
                uiCallbacks?.onUrlChanged(target.currentUrl)
                uiCallbacks?.onRecoveryLoading(loadingTextFor(RecoveryQuality.CHECKPOINT))
                uiCallbacks?.onEmptyRecoveryChanged(false)
                recordWorkspaceSwitchTiming(chromeStart)
                val restoreStart = SystemClock.elapsedRealtime()
                val session = try {
                    ensureSessionForTab(workspace, target)
                } catch (_: Exception) {
                    null
                } finally {
                    recordSuspendedRestoreTiming(restoreStart)
                }
                // restoreAfterOpen (async, same-context/generation-gated) owns
                // navigation; corrupt/mismatch falls back to safe-URL reload
                // or the empty card there. A null session corrects the chrome.
                if (session == null) {
                    uiCallbacks?.onRecoveryLoading(null)
                    uiCallbacks?.onEmptyRecoveryChanged(true)
                }
                activateForeground()
                if (target.session == null) uiCallbacks?.onFocusUrlInput()
                return
            }
            is StartupRecovery.WorkspaceSwitchRestore.Reload -> {
                target.currentUrl = decision.safeUrl
                target.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                target.recoveryFallbackUrl = SafeNavigationUrl.produce(decision.safeUrl).orEmpty()
                // Chrome/selection posts stay on the synchronous 150 ms path;
                // the blocking session work below never delays them.
                notifyToolbarState()
                persistMetadataSnapshot()
                uiCallbacks?.onUrlChanged(target.currentUrl)
                uiCallbacks?.onRecoveryLoading(loadingTextFor(RecoveryQuality.RELOAD_ONLY))
                uiCallbacks?.onEmptyRecoveryChanged(false)
                recordWorkspaceSwitchTiming(chromeStart)
                val restoreStart = SystemClock.elapsedRealtime()
                val session = try {
                    ensureSessionForTab(workspace, target)
                } catch (_: Exception) {
                    null
                } finally {
                    recordSuspendedRestoreTiming(restoreStart)
                }
                // ensureSessionForTab skips restoreAfterOpen when no
                // checkpoint/live copy exists, so the honest reload below is
                // the navigation. Private targets always take this path (never
                // opaque checkpoint state), so a checkpoint file must not
                // suppress their reload.
                if (session != null && (!hasCheckpoint || targetIsPrivate ||
                        StartupRecovery.requiresLiveAddressReload(target.currentUrl))) {
                    try {
                        loadRecoveryUrl(workspace, target, session, decision.safeUrl)
                    } catch (_: Exception) {
                        uiCallbacks?.onRecoveryLoading(null)
                        uiCallbacks?.onEmptyRecoveryChanged(true)
                    }
                }
                if (session == null) {
                    target.recoveryQuality = RecoveryQuality.NONE
                    uiCallbacks?.onRecoveryLoading(null)
                    uiCallbacks?.onEmptyRecoveryChanged(true)
                }
                activateForeground()
                if (target.session == null) uiCallbacks?.onFocusUrlInput()
                return
            }
            StartupRecovery.WorkspaceSwitchRestore.Empty -> {
                if (target.currentUrl.isNotEmpty()) target.currentUrl = ""
                target.recoveryQuality = RecoveryQuality.NONE
                uiCallbacks?.onRecoveryLoading(null)
                uiCallbacks?.onEmptyRecoveryChanged(true)
            }
        }
        notifyToolbarState()
        // Standard-only pointer persist (async off Main): private selections
        // stay RAM-only via projectStandardSnapshot + pointer gates.
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(target.currentUrl)
        if (target.session == null) uiCallbacks?.onFocusUrlInput()
        recordWorkspaceSwitchTiming(chromeStart)
    }

    // --- Standard workspace management (story 2.1). ---
    //
    // In-sheet create/rename/reorder with validated labels plus confirmed
    // deletion backed by coordinated tombstone cleanup. All in-memory ops
    // are Main-confined; durable work runs serialized off Main. Deletion of
    // the last standard workspace is blocked, including under concurrent
    // commands (Main confinement serializes the decision; the IO gate
    // rechecks before cascading).

    /** First validation error for the pair, or null when both validate. Nothing saves on error. */
    fun validateWorkspaceInput(name: String, emoji: String): String? =
        com.flowlynx.browser.workspaces.WorkspaceManager.validateWorkspaceInput(name, emoji)

    /**
     * Order-stable rename plus emoji edit. Invalid input is rejected with
     * prior values kept; selection never moves on rename alone. In-place
     * standard/private conversion is forbidden (no privacy param here).
     * A null theme preserves the saved palette (Cancel semantics); a
     * non-null theme must validate and pass WCAG-AA in both modes or the
     * save is blocked. Private theme edits stay RAM-only.
     */
    fun renameWorkspace(
        workspaceId: UUID,
        name: String,
        emoji: String,
        theme: String? = null,
    ): Boolean {
        requireMainThread()
        if (validateWorkspaceInput(name, emoji) != null) return false
        val nextTheme: String? = theme?.let {
            if (com.flowlynx.browser.workspaces.WorkspaceManager.validateTheme(it) != null) return false
            val sanitized = com.flowlynx.browser.workspaces.WorkspaceManager.sanitizeTheme(it)
            if (!com.flowlynx.browser.workspaces.WorkspaceTheme.isSystemTheme(sanitized)) {
                val lightOk =
                    com.flowlynx.browser.workspaces.WorkspaceTheme.passesGate(sanitized, false)
                val darkOk =
                    com.flowlynx.browser.workspaces.WorkspaceTheme.passesGate(sanitized, true)
                if (!lightOk || !darkOk) return false
            }
            sanitized
        }
        val workspace = workspaces.firstOrNull { it.id == workspaceId } ?: return false
        // Private renames stay RAM-only: never trigger a durable snapshot.
        if (workspace.isPrivate) {
            val trimmedName = name.trim()
            val trimmedEmoji = emoji.trim()
            val resolvedTheme = nextTheme ?: workspace.theme
            if (workspace.name == trimmedName && workspace.emoji == trimmedEmoji &&
                workspace.theme == resolvedTheme
            ) {
                return true
            }
            workspace.name = trimmedName
            workspace.emoji = trimmedEmoji
            workspace.theme = resolvedTheme
            notifyToolbarState()
            return true
        }
        val trimmedName = name.trim()
        val trimmedEmoji = emoji.trim()
        val resolvedTheme = nextTheme ?: workspace.theme
        if (workspace.name == trimmedName && workspace.emoji == trimmedEmoji &&
            workspace.theme == resolvedTheme
        ) {
            return true
        }
        workspace.name = trimmedName
        workspace.emoji = trimmedEmoji
        workspace.theme = resolvedTheme
        notifyToolbarState()
        persistMetadataSnapshot()
        val repository = metadataRepository
        if (repository != null) {
            metadataScope.launch {
                runCatching {
                    tabCoordinator.serialized {
                        // Fenced workspaces never accept metadata writes.
                        if (tabCoordinator.isWorkspaceFenced(workspaceId.toString())) return@serialized
                        repository.renameWorkspace(
                            workspaceId.toString(),
                            trimmedName,
                            trimmedEmoji,
                            resolvedTheme,
                        )
                    }
                }
            }
        }
        return true
    }

    /**
     * Stable reorder by position: ids, ownership, and the active selection
     * are preserved; only order commits. Durable reorder covers standard
     * workspaces only; private order stays RAM-only.
     */
    fun reorderWorkspaces(fromIndex: Int, toIndex: Int) {
        requireMainThread()
        if (fromIndex !in workspaces.indices || toIndex !in workspaces.indices) return
        if (fromIndex == toIndex) return
        val activeId = runCatching { activeWorkspace().id }.getOrNull()
        val moved = workspaces.removeAt(fromIndex)
        workspaces.add(toIndex, moved)
        if (activeId != null) {
            val pos = workspaces.indexOfFirst { it.id == activeId }
            if (pos != -1) workspaceIndex = pos
        }
        workspaceIndex = workspaceIndex.coerceIn(workspaces.indices)
        notifyToolbarState()
        persistMetadataSnapshot()
        val repository = metadataRepository
        if (repository != null) {
            val ordered = workspaces.filterNot { it.isPrivate }.map { it.id.toString() }
            metadataScope.launch {
                runCatching {
                    tabCoordinator.serialized { repository.reorderWorkspaces(ordered) }
                }
            }
        }
    }

    /**
     * Confirmed deletion with no tab Undo window. Hides the workspace/tabs
     * immediately behind a durable tombstone that fences every writer,
     * stops audio, closes all resident sessions on Main, removes
     * recovery/temp/legacy-preview files on IO, requests a void Gecko
     * context clear before the DAO cascade, and clears active-tab/Inbox
     * pointers with first-by-order fallback. Returns false (blocking) when
     * this is the last standard workspace or the id is unknown.
     */
    fun deleteWorkspace(workspaceId: UUID): Boolean {
        if (workspaceId in movingWorkspaceIds) return false
        requireMainThread()
        val position = workspaces.indexOfFirst { it.id == workspaceId }
        if (position == -1) return false
        val victim = workspaces[position]
        // Private closes never touch durable tombstones: RAM-only purge path.
        if (victim.isPrivate) return closePrivateWorkspace(workspaceId)
        // Last-standard-workspace guard is standard-scoped (private rows ignored).
        val standardCount = workspaces.count { !it.isPrivate }
        if (com.flowlynx.browser.workspaces.WorkspaceManager.shouldBlockStandardDelete(standardCount)) return false
        if (!tabCoordinator.canDeleteWorkspace(standardCount)) return false
        val wsId = workspaceId.toString()
        val wasActive = position == workspaceIndex
        // Fence first: stale callbacks/files can never resurrect deleted rows.
        tabCoordinator.fenceWorkspaceDelete(wsId)
        // Snapshot live flags before the Main close loop so a durable-guard
        // abort can restore the workspace with live (not dead) tabs.
        val victimTabStates = (victim.tabs +
            pendingDismissals.filter { it.workspaceId == workspaceId }.map { it.tab })
            .distinctBy { it.id }
            .map { tab ->
                DeletedTabState(
                    tab = tab,
                    pendingDelete = tab.pendingDelete,
                    generation = tab.generation,
                    session = tab.session,
                    latestStateCopy = tab.latestStateCopy,
                )
            }
        // Main: stop audio, close every resident session, hide immediately.
        val victimTabIds = (victim.tabs.map { it.id } +
            pendingDismissals.filter { it.workspaceId == workspaceId }.map { it.tab.id })
            .distinct()
        for (tab in victim.tabs.toList()) {
            try {
                pauseAndReleasePinForClosing(tab.id)
            } catch (_: Exception) {
            }
            tab.generation += 1
            tab.pendingDelete = true
            tab.pendingDismiss = false
            tab.latestStateCopy = null
            pendingCheckpoints.remove(tab.id)
            try {
                tab.session?.setActive(false)
            } catch (_: Exception) {
            }
            try {
                tab.session?.close()
            } catch (_: Exception) {
            }
            tab.session = null
            clearNavigationAbility(tab.id)
        }
        for (entry in pendingDismissals.filter { it.workspaceId == workspaceId }) {
            try {
                pauseAndReleasePinForClosing(entry.tab.id)
            } catch (_: Exception) {
            }
            entry.tab.generation += 1
            entry.tab.pendingDelete = true
            entry.tab.pendingDismiss = false
            entry.tab.latestStateCopy = null
            pendingCheckpoints.remove(entry.tab.id)
            try {
                entry.tab.session?.setActive(false)
            } catch (_: Exception) {
            }
            try {
                entry.tab.session?.close()
            } catch (_: Exception) {
            }
            entry.tab.session = null
            clearNavigationAbility(entry.tab.id)
        }
        // Spec 4.3: a deleted workspace drops every victim preview reference.
        for (tabId in victimTabIds) dropTabPreview(tabId)
        // Workspace deletes carry no tab Undo window: drop holds outright.
        pendingDismissals.removeAll { it.workspaceId == workspaceId }
        pendingWorkspaceOrders.remove(workspaceId)
        // Spec 6.3: the deleted workspace's overrides die with it (durable
        // rows fall to the coordinated cascade below).
        permissionDecisionCache.keys.removeAll { it.workspaceId == wsId }
        workspaces.removeAt(position)
        // Selection fixup: a deleted active workspace falls back to the
        // first remaining standard workspace by order; otherwise the
        // selection shifts to track the same workspace.
        workspaceIndex = when {
            workspaces.isEmpty() -> 0
            wasActive -> 0
            position < workspaceIndex -> (workspaceIndex - 1).coerceIn(workspaces.indices)
            else -> workspaceIndex.coerceIn(workspaces.indices)
        }
        for (workspace in workspaces) {
            workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(
                0, maxOf(0, workspace.tabs.size - 1),
            )
        }
        notifyToolbarState()
        persistMetadataSnapshot()
        try {
            uiCallbacks?.onUrlChanged(activeWorkspace().activeTabOrNull()?.currentUrl ?: "")
        } catch (_: Exception) {
            uiCallbacks?.onUrlChanged("")
        }
        if (!hasTabs()) uiCallbacks?.onFocusUrlInput()
        // IO under the serialized gate: tombstone, files, void context
        // clear, cascade, pointer/Inbox fixup. Failures keep the hidden
        // marker for retry and never resurrect.
        val repository = metadataRepository
        val preferences = appPreferences
        metadataScope.launch {
            runCatching {
                tabCoordinator.serialized {
                    if (repository == null) return@serialized
                    // Durable tombstone first so an interruption replays.
                    try {
                        repository.markWorkspaceForDeletion(wsId)
                    } catch (_: Exception) {
                    }
                    // Defense in depth for concurrent commands: never
                    // cascade the last durable standard row.
                    val durable = try {
                        repository.listWorkspacesOrdered()
                    } catch (_: Exception) {
                        null
                    }
                    if (durable == null) {
                        // Unreadable durable state: never cascade blind. Keep
                        // the hidden tombstone and retry on the next attempt.
                        try {
                            repository.bumpWorkspaceMarkerAttempts(wsId)
                        } catch (_: Exception) {
                        }
                        return@serialized
                    }
                    if (durable.none { it.id == wsId }) {
                        // Already gone: finish pointers/marker only.
                        finishWorkspaceDeletePointers(preferences, wsId)
                        try {
                            repository.clearWorkspaceMarker(wsId)
                        } catch (_: Exception) {
                        }
                        return@serialized
                    }
                    if (durable.size <= 1 && durable.any { it.id == wsId }) {
                        // Last durable row wins the race: abort the cascade,
                        // keep the tombstone hidden for retry, and restore
                        // the in-memory entry on Main to avoid divergence.
                        try {
                            repository.bumpWorkspaceMarkerAttempts(wsId)
                        } catch (_: Exception) {
                        }
                        withContext(Dispatchers.Main) {
                            runCatching { restoreWorkspaceAfterAbortedDelete(victim, position, victimTabStates) }
                        }
                        return@serialized
                    }
                    for (tabId in victimTabIds) {
                        try {
                            cleanupTabFiles(tabId)
                        } catch (_: Exception) {
                        }
                    }
                    // Void Gecko context clear: fire-and-forget request, never
                    // presented as awaitable completion (no such API exists).
                    requestGeckoContextClear(wsId)
                    try {
                        repository.deletePendingDismissesForWorkspace(wsId)
                    } catch (_: Exception) {
                    }
                    try {
                        repository.deleteWorkspace(wsId)
                    } catch (_: Exception) {
                        try {
                            repository.bumpWorkspaceMarkerAttempts(wsId)
                        } catch (_: Exception) {
                        }
                        return@serialized
                    }
                    finishWorkspaceDeletePointers(preferences, wsId)
                    try {
                        repository.clearWorkspaceMarker(wsId)
                    } catch (_: Exception) {
                        try {
                            repository.bumpWorkspaceMarkerAttempts(wsId)
                        } catch (_: Exception) {
                        }
                    }
                }
            }.onFailure {
                if (repository != null) {
                    runCatching { repository.bumpWorkspaceMarkerAttempts(wsId) }
                }
            }
        }
        return true
    }

    /** Restore an in-memory workspace when the durable last-row guard aborts. Must run on Main. */
    private fun restoreWorkspaceAfterAbortedDelete(
        victim: Workspace,
        position: Int,
        tabStates: List<DeletedTabState>,
    ) {
        tabCoordinator.unfenceWorkspace(victim.id.toString())
        for (state in tabStates) {
            state.tab.pendingDelete = state.pendingDelete
            state.tab.generation = state.generation
            state.tab.session = state.session
            state.tab.latestStateCopy = state.latestStateCopy
        }
        val at = position.coerceIn(0, workspaces.size)
        if (workspaces.none { it.id == victim.id }) {
            workspaces.add(at, victim)
        }
        workspaceIndex = workspaceIndex.coerceIn(workspaces.indices)
        notifyToolbarState()
        persistMetadataSnapshot()
    }

    private suspend fun finishWorkspaceDeletePointers(
        preferences: AppPreferences?,
        wsId: String,
    ) {
        if (preferences == null) return
        // Remaining order is the durable order minus the deleted id; when
        // durable reads fail, fall back to the in-memory order.
        val remaining = try {
            metadataRepository?.listWorkspacesOrdered()?.map { it.id }
                ?.filterNot { it == wsId }
        } catch (_: Exception) {
            null
        } ?: workspaces.map { it.id.toString() }
        try {
            preferences.clearWorkspacePointerState(wsId, remaining)
        } catch (_: Exception) {
        }
    }

    /**
     * Void Gecko context-clear request for a deleted workspace id. There is
     * deliberately no awaitable completion: the result is never observed,
     * so this is a fire-and-forget request issued before the DAO cascade.
     * Never throws.
     */
    private fun requestGeckoContextClear(contextId: String) {
        try {
            runCatching { runtime.storageController.clearDataForSessionContext(contextId) }
        } catch (_: Exception) {
        }
    }

    // --- Durable browsing-data purge. ---
    // Ordered admission -> standard marker commit -> Main retirement -> observed engine completion
    // -> strict local cleanup -> marker removal. Replay owns the same coordinator gate and body.

    /** Sanitized last purge failure (count-free outcome code); null means no recorded failure. */
    @Volatile var lastBrowsingDataPurgeError: String? = null
        private set

    private var lastConfirmedPurge: BrowsingDataPurge.ConfirmedPurge? = null
    fun lastPurgeSelection(): BrowsingDataPurge.Selection? = lastConfirmedPurge?.selection
    fun lastConfirmedPurge(): BrowsingDataPurge.ConfirmedPurge? = lastConfirmedPurge

    // The real two-private-context probe retained cookies and localStorage in both contexts.
    // This RAM-only test seam never enables a capability in production.
    internal var privateGlobalVerified: Boolean = false
        set(value) { requireMainThread(); field = value; publishPurgeCapability() }
    private val mutablePurgeCapability = kotlinx.coroutines.flow.MutableStateFlow(
        BrowsingDataPurge.CapabilityState(false, false))
    val purgeCapability: StateFlow<BrowsingDataPurge.CapabilityState> = mutablePurgeCapability
    private fun publishPurgeCapability() {
        mutablePurgeCapability.value = BrowsingDataPurge.CapabilityState(
            workspaces.any { it.isPrivate }, privateGlobalVerified)
    }

    data class PurgeOutcome(val success: Boolean, val errorCode: String? = null)
    private class PurgeRejected(val reason: String) : Exception()
    @Volatile private var purgingWorkspaceIds: Set<UUID> = emptySet()
        set(value) {
            field = value
            invalidateStaleSitePermission()
        }
    private val purgeAdmissionCounts = mutableMapOf<UUID, Int>()
    private class GlobalPurgeAdmission(val ids: MutableSet<UUID>)
    private val globalPurgeAdmissions = mutableSetOf<GlobalPurgeAdmission>()

    private fun admitNewGlobalPurgeOwner(id: UUID) {
        globalPurgeAdmissions.forEach { admission ->
            if (admission.ids.add(id)) purgeAdmissionCounts[id] = (purgeAdmissionCounts[id] ?: 0) + 1
        }
        if (globalPurgeAdmissions.isNotEmpty()) purgingWorkspaceIds = purgingWorkspaceIds + id
    }

    internal var purgeBoundary: (suspend (String) -> Unit)? = null
    internal var purgeEngineClear: (suspend (Long) -> Boolean)? = null
    internal var purgeEngineResult: ((Long) -> GeckoResult<Void>?)? = null

    fun confirmBrowsingDataPurge(
        categories: Set<BrowsingDataPurge.Category>,
        scope: BrowsingDataPurge.Scope,
        closeOpenTabs: Boolean = false,
    ): BrowsingDataPurge.ConfirmedPurge {
        requireMainThread()
        val target = if (scope == BrowsingDataPurge.Scope.ALL_WORKSPACES) BrowsingDataPurge.Target.All
            else BrowsingDataPurge.Target.Workspace(activeWorkspace().id)
        return BrowsingDataPurge.ConfirmedPurge(categories, target, closeOpenTabs)
    }

    fun clearBrowsingData(
        categories: Set<BrowsingDataPurge.Category>, scope: BrowsingDataPurge.Scope,
        onDone: ((Boolean) -> Unit)? = null,
    ) {
        requireMainThread()
        if (workspaces.isEmpty()) {
            lastBrowsingDataPurgeError = "purge-unavailable"
            runCatching { onDone?.invoke(false) }
            return
        }
        clearBrowsingData(confirmBrowsingDataPurge(categories, scope), onDone)
    }

    fun clearBrowsingData(operation: BrowsingDataPurge.ConfirmedPurge, onDone: ((Boolean) -> Unit)? = null) {
        clearConfirmedBrowsingData(operation) { onDone?.invoke(it.success) }
    }

    /** Outcome and retry belong to this operation even if another submission supersedes it. */
    fun clearConfirmedBrowsingData(operation: BrowsingDataPurge.ConfirmedPurge, onDone: ((PurgeOutcome) -> Unit)? = null) {
        requireMainThread()
        lastConfirmedPurge = operation // Includes blocked confirmations (7.6 P2).
        fun publish(outcome: PurgeOutcome) {
            if (lastConfirmedPurge === operation) {
                lastBrowsingDataPurgeError = outcome.errorCode
                if (outcome.errorCode == BrowsingDataPurge.TARGET_MISSING) lastConfirmedPurge = null
            }
            runCatching { onDone?.invoke(outcome) }
        }
        fun validate(categories: Set<BrowsingDataPurge.Category>, closeTabs: Boolean = operation.closeOpenTabs) {
            val target = operation.target
            if (target is BrowsingDataPurge.Target.Workspace && workspaces.none { it.id == target.id })
                throw PurgeRejected(BrowsingDataPurge.TARGET_MISSING)
            val support = BrowsingDataPurge.supportFor(BrowsingDataPurge.Selection(categories, operation.scope, closeTabs),
                workspaces.any { it.isPrivate }, privateGlobalVerified)
            if (support is BrowsingDataPurge.Support.Blocked) throw PurgeRejected(support.reasonCode)
        }
        try { validate(operation.categories, operation.closeOpenTabs) } catch (error: PurgeRejected) {
            publish(PurgeOutcome(false, error.reason)); return
        }
        if (movingWorkspaceIds.isNotEmpty() || workspaces.isEmpty()) {
            publish(PurgeOutcome(false, "purge-unavailable")); return
        }
        val target = operation.target
        fun liveTargets() = workspaces.filter { target is BrowsingDataPurge.Target.All ||
            it.id == (target as BrowsingDataPurge.Target.Workspace).id }
        val targets = liveTargets()
        var standardIds = targets.filterNot { it.isPrivate }.map { it.id.toString() }
        var privateIds = targets.filter { it.isPrivate }.map { it.id }
        val initialIds = targets.map { it.id }.toSet()
        val admittedIds = initialIds.toMutableSet()
        var guardedAtAdmission = purgingWorkspaceIds.intersect(admittedIds)
        var managedIds = admittedIds.toSet()
        admittedIds.forEach { purgeAdmissionCounts[it] = (purgeAdmissionCounts[it] ?: 0) + 1 }
        val globalAdmission = if (target is BrowsingDataPurge.Target.All) GlobalPurgeAdmission(admittedIds).also {
            globalPurgeAdmissions.add(it)
        } else null
        purgingWorkspaceIds = purgingWorkspaceIds + admittedIds
        lastBrowsingDataPurgeError = null
        val scopeKey = if (target is BrowsingDataPurge.Target.All) BrowsingDataPurge.ALL_SCOPE_KEY
            else (target as BrowsingDataPurge.Target.Workspace).id.toString()
        var committed = false
        var markerSettled = false
        var effectiveCategories = operation.categories
        var effectiveCloseTabs = operation.closeOpenTabs
        var success = false
        var failureCode = "purge-incomplete"
        val completed = AtomicBoolean(false)
        suspend fun finish() {
            if (!completed.compareAndSet(false, true)) return
            withContext(NonCancellable + Dispatchers.Main) {
                val reconcileDurable = standardIds.isNotEmpty() || scopeKey == BrowsingDataPurge.ALL_SCOPE_KEY ||
                    guardedAtAdmission.isNotEmpty() || globalPurgeAdmissions.isNotEmpty()
                // Ordinary scoped private admission is RAM-only. Preserve durable reconciliation
                // for existing or concurrent global/past-admission guards.
                var remaining = if (!reconcileDurable) emptyList() else withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { metadataRepository?.listBrowsingDataPurgeMarkers().orEmpty() }.getOrNull()
                }
                if (success) try { validate(effectiveCategories, effectiveCloseTabs) } catch (error: PurgeRejected) {
                    success = false
                    failureCode = error.reason
                    if (committed && markerSettled) {
                        // A live owner may arrive during marker-removal IO. Restore the obligation
                        // before releasing admission; an unsupported committed run cannot erase debt.
                        remaining = withContext(NonCancellable + Dispatchers.IO) {
                            runCatching {
                                checkNotNull(metadataRepository).markBrowsingDataPurge(scopeKey,
                                    BrowsingDataPurge.markerBitsFor(effectiveCategories, effectiveCloseTabs))
                                metadataRepository!!.listBrowsingDataPurgeMarkers()
                            }.getOrNull()
                        }
                    }
                }
                globalAdmission?.let { globalPurgeAdmissions.remove(it) }
                managedIds = managedIds + admittedIds
                admittedIds.forEach { id ->
                    val next = (purgeAdmissionCounts[id] ?: 1) - 1
                    if (next == 0) purgeAdmissionCounts.remove(id) else purgeAdmissionCounts[id] = next
                }
                val outstandingMarkers = remaining
                if (outstandingMarkers != null) {
                    purgingWorkspaceIds = (purgingWorkspaceIds - managedIds) +
                        managedIds.filter { id -> outstandingMarkers.any { it.id == id.toString() || it.id == BrowsingDataPurge.ALL_SCOPE_KEY } } +
                        purgeAdmissionCounts.keys
                } else if (success || !committed) {
                    purgingWorkspaceIds = (purgingWorkspaceIds - managedIds) + guardedAtAdmission + purgeAdmissionCounts.keys
                }
                // New standard owners may have been deferred solely by this admission, even if no marker committed.
                if (metadataSnapshotDeferred && (committed || remaining?.any {
                        it.id == scopeKey || it.id == BrowsingDataPurge.ALL_SCOPE_KEY
                    } == true || workspaces.any { !it.isPrivate && it.id in admittedIds && it.id !in initialIds })) {
                    metadataSnapshotDeferred = false
                    runCatching { persistMetadataSnapshot() }
                }
                runCatching { notifyToolbarState() }
                runCatching { uiCallbacks?.onUrlChanged(activeWorkspace().activeTabOrNull()?.currentUrl ?: "") }
                publish(PurgeOutcome(success, if (success) null else failureCode))
            }
        }
        enqueuePendingDismissStorage(onCancelledBeforeStart = { finish() }) {
            try {
                tabCoordinator.serialized {
                    val repository = metadataRepository
                    val priorBits = if (standardIds.isNotEmpty() || target is BrowsingDataPurge.Target.All)
                        checkNotNull(repository).listBrowsingDataPurgeMarkers().firstOrNull { it.id == scopeKey }?.categories ?: 0
                        else 0
                    val mergedBits = priorBits or BrowsingDataPurge.markerBitsFor(operation.categories, operation.closeOpenTabs)
                    var effective = BrowsingDataPurge.categoriesFromBits(mergedBits)
                    var closeTabs = BrowsingDataPurge.hasCloseOpenTabsBit(mergedBits)
                    effectiveCategories = effective
                    effectiveCloseTabs = closeTabs
                    withContext(Dispatchers.Main) {
                        validate(effective, closeTabs) // Queue waits may change target existence or live capabilities.
                        standardIds = liveTargets().filterNot { it.isPrivate }.map { it.id.toString() }
                        privateIds = liveTargets().filter { it.isPrivate }.map { it.id }
                    }
                    if (standardIds.isNotEmpty()) {
                        checkNotNull(repository).markBrowsingDataPurge(scopeKey, BrowsingDataPurge.markerBitsFor(operation.categories, operation.closeOpenTabs))
                        committed = true
                        val savedBits = repository.listBrowsingDataPurgeMarkers().first { it.id == scopeKey }.categories
                        effective = BrowsingDataPurge.categoriesFromBits(savedBits)
                        closeTabs = BrowsingDataPurge.hasCloseOpenTabsBit(savedBits)
                        effectiveCategories = effective
                        effectiveCloseTabs = closeTabs
                        purgeBoundary?.invoke("marker-committed")
                    }
                    success = executeBrowsingDataPurgeAlreadyLocked(scopeKey, standardIds, privateIds, effective,
                        closeOpenTabs = closeTabs,
                        validateFresh = { validate(effective, closeTabs) }, onOwners = { ids ->
                            guardedAtAdmission = guardedAtAdmission + purgingWorkspaceIds.intersect(ids - admittedIds)
                            managedIds = managedIds + ids
                        })
                    if (success && standardIds.isNotEmpty()) {
                        purgeBoundary?.invoke("before-marker-removal")
                        // Owners born after local cleanup are guarded and empty; capability still must be valid.
                        withContext(Dispatchers.Main) { validate(effective, closeTabs) }
                        val outstanding = repository!!.completeBrowsingDataPurge(scopeKey,
                            BrowsingDataPurge.markerBitsFor(effective, closeTabs))
                        markerSettled = true
                        if (outstanding.any { it.id == scopeKey || it.id == BrowsingDataPurge.ALL_SCOPE_KEY ||
                                standardIds.contains(it.id) }) success = false
                    }
                }
            } catch (error: PurgeRejected) {
                success = false; failureCode = error.reason
            } catch (error: kotlinx.coroutines.CancellationException) {
                success = false; throw error
            } catch (_: Exception) {
                success = false
            } finally { finish() }
        }
    }

    /** Caller owns the coordinator gate. Live execution and restart replay use identical phases. */
    private suspend fun executeBrowsingDataPurgeAlreadyLocked(
        scopeKey: String,
        standardIds: List<String>,
        privateIds: List<UUID>,
        categories: Set<BrowsingDataPurge.Category>,
        closeOpenTabs: Boolean = false,
        validateFresh: (() -> Unit)? = null,
        onOwners: (Set<UUID>) -> Unit = {},
    ): Boolean {
        val repository = metadataRepository
        check(categories.isNotEmpty() || closeOpenTabs) { "Unknown purge obligation" }
        val history = BrowsingDataPurge.shouldClearHistoryUrls(categories)
        val shouldCloseTabs = BrowsingDataPurge.shouldCloseOpenTabs(closeOpenTabs)
        val clearDurableUrls = BrowsingDataPurge.shouldClearDurableTabUrls(categories, closeOpenTabs)
        val inventory = if (standardIds.isEmpty()) emptySet() else checkNotNull(repository).purgeInventory(BrowsingDataPurge.ALL_SCOPE_KEY)
        var cleanupStandardIds = if (scopeKey == BrowsingDataPurge.ALL_SCOPE_KEY && standardIds.isNotEmpty()) {
            (standardIds + inventory.map { it.workspaceId } + checkNotNull(repository).listWorkspacesOrdered().map { it.id }).distinct()
        } else standardIds
        val knownOwners = inventory.associate { it.tabId to it.workspaceId }.toMutableMap()
        val ownedIds = inventory.filter { scopeKey == BrowsingDataPurge.ALL_SCOPE_KEY || it.workspaceId == scopeKey }.map { it.tabId }.toMutableSet()
        var cleanupPrivateIds = privateIds
        var retirementOk = true
        withContext(Dispatchers.Main) {
            validateFresh?.invoke()
            if (scopeKey == BrowsingDataPurge.ALL_SCOPE_KEY) {
                cleanupStandardIds = (cleanupStandardIds + workspaces.filterNot { it.isPrivate }.map { it.id.toString() }).distinct()
                if (validateFresh != null) cleanupPrivateIds = workspaces.filter { it.isPrivate }.map { it.id }
            }
            fun attempt(block: () -> Unit): Boolean = try { block(); true } catch (_: Exception) { retirementOk = false; false }
            val ids = cleanupStandardIds.map { UUID.fromString(it) }.toSet() + cleanupPrivateIds
            onOwners(ids)
            purgingWorkspaceIds = purgingWorkspaceIds + ids
            if (BrowsingDataPurge.shouldClearSiteData(categories)) ids.forEach {
                permissionPublicationEpochs[it] = (permissionPublicationEpochs[it] ?: 0L) + 1
            }
            workspaces.filterNot { it.isPrivate }.forEach { workspace ->
                workspace.tabs.filterNot { it.isPrivate }.forEach { knownOwners[it.id.toString()] = workspace.id.toString() }
            }
            val tabs = workspaces.filter { it.id in ids }.flatMap { it.tabs } +
                pendingDismissals.filter { it.workspaceId in ids }.map { it.tab }
            for (tab in tabs.distinctBy { it.id }) {
                if (!tab.isPrivate) ownedIds.add(tab.id.toString())
                tab.generation += 1
                tab.latestStateCopy = null
                pendingCheckpoints.remove(tab.id)
                tab.session?.let { cancelRecovery(it) }
                val retired = tab.session
                attempt { pauseAndReleasePinForClosing(tab.id) }
                attempt { retired?.setActive(false) }
                if (attempt { retired?.close() }) tab.session = null
                attempt { clearNavigationAbility(tab.id) }
                if (BrowsingDataPurge.shouldClearPreviews(categories) || shouldCloseTabs) attempt { dropTabPreview(tab.id) }
                if (shouldCloseTabs) {
                    tab.currentUrl = ""
                    tab.title = ""
                    tab.recoveryFallbackUrl = ""
                    tab.checkpointRevision = 0
                    tab.recoveryQuality = RecoveryQuality.NONE
                    tab.isSecure = null
                    tab.isOffline = false
                    tab.isCrashed = false
                    tab.certBlocked = false
                    tab.hasCachedCopy = false
                    tab.restoreFailed = false
                    tab.loadFailed = false
                    tab.isReloading = false
                    tab.retryInFlight = false
                } else if (history) {
                    // Clear back-forward history & saved checkpoints without closing the live tab.
                    val preservedUrl = com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
                        tab.currentUrl, tab.recoveryFallbackUrl,
                    )
                    tab.checkpointRevision = 0
                    tab.hasCachedCopy = false
                    tab.recoveryFallbackUrl = preservedUrl ?: ""
                    tab.recoveryQuality = if (preservedUrl != null) RecoveryQuality.RELOAD_ONLY else RecoveryQuality.NONE
                }
            }
            if (BrowsingDataPurge.shouldClearSiteData(categories)) {
                attempt { permissionDecisionCache.keys.removeAll { it.workspaceId in cleanupStandardIds || it.workspaceId in cleanupPrivateIds.map(UUID::toString) } }
            }
        }
        purgeBoundary?.invoke("sessions-retired")
        var engineOk = true
        if (scopeKey == BrowsingDataPurge.ALL_SCOPE_KEY && BrowsingDataPurge.needsGlobalEngineClear(categories)) {
            val flags = BrowsingDataPurge.globalEngineFlagsFor(categories)
            engineOk = purgeEngineClear?.let { clear ->
                withContext(Dispatchers.Main) { validateFresh?.invoke(); withTimeout(8_000) { clear(flags) } }
            } ?: withContext(Dispatchers.Main) {
                validateFresh?.invoke()
                requestGeckoGlobalClear(flags)?.let {
                    purgeBoundary?.invoke("engine-dispatched")
                    awaitGeckoClearResult(it)
                } ?: false
            }
        } else if (BrowsingDataPurge.needsWorkspaceEngineClear(categories)) {
            // The context API is void and clears bundled categories. Neither dispatch nor a global
            // fallback can establish completion for this obligation.
            engineOk = false
        }
        purgeBoundary?.invoke("engine-settled")
        withContext(Dispatchers.Main) {
            validateFresh?.invoke()
            if (scopeKey == BrowsingDataPurge.ALL_SCOPE_KEY) {
                cleanupStandardIds = (cleanupStandardIds + workspaces.filterNot { it.isPrivate }.map { it.id.toString() }).distinct()
                if (validateFresh != null) cleanupPrivateIds = workspaces.filter { it.isPrivate }.map { it.id }
                onOwners(cleanupStandardIds.map { UUID.fromString(it) }.toSet() + cleanupPrivateIds)
            }
        }
        if (cleanupStandardIds.isNotEmpty()) {
            if (clearDurableUrls) checkNotNull(repository).clearPurgeHistoryUrls(scopeKey)
            if (history) {
                withContext(Dispatchers.Main) { lastRecordedHistoryByTab.clear() }
                checkNotNull(repository).clearGlobalHistory(scopeKey)
            }
            purgeBoundary?.invoke("metadata-cleaned")
            if (BrowsingDataPurge.shouldClearSiteData(categories)) {
                val store = checkNotNull(permissionStore) { "Permission store unavailable" }
                cleanupStandardIds.forEach { store.clearWorkspace(it) }
            }
            val storage = checkNotNull(recoveryStorage) { "Recovery storage unavailable" }
            val legacyDirectories = listOf(File(filesDir, "sessions"))
            ownedIds.addAll(storage.ownedArtifactTabIds(scopeKey.takeUnless { it == BrowsingDataPurge.ALL_SCOPE_KEY },
                knownOwners, legacyDirectories, temporaryOnly = !(history || shouldCloseTabs)))
            var filesOk = true
            for (tabId in ownedIds) {
                val deleted = if (history || shouldCloseTabs) {
                    // Attempt both stores even when one path fails, then retain the obligation.
                    val local = cleanupTabFiles(UUID.fromString(tabId))
                    val checkpoint = storage.delete(tabId)
                    local && checkpoint
                } else storage.deleteTemporaryArtifacts(tabId, legacyDirectories)
                filesOk = filesOk && deleted
            }
            check(filesOk) { "Artifact deletion failed" }
            purgeBoundary?.invoke("files-cleaned")
        }
        if (BrowsingDataPurge.shouldClearSiteData(categories) && cleanupPrivateIds.isNotEmpty()) {
            val store = checkNotNull(permissionStore) { "Permission store unavailable" }
            cleanupPrivateIds.forEach { store.clearWorkspace(it.toString(), isPrivate = true) }
        }
        purgeBoundary?.invoke("local-cleaned")
        if (!engineOk || !retirementOk) {
            if (standardIds.isNotEmpty()) checkNotNull(repository).bumpBrowsingDataPurgeMarkerAttempts(scopeKey)
            return false
        }
        return true
    }

    fun retryBrowsingDataPurge(onDone: ((Boolean) -> Unit)? = null) {
        requireMainThread()
        val operation = lastConfirmedPurge
        if (operation == null) { runCatching { onDone?.invoke(false) }; return }
        clearBrowsingData(operation, onDone)
    }

    fun retryBrowsingDataPurge(operation: BrowsingDataPurge.ConfirmedPurge, onDone: ((PurgeOutcome) -> Unit)? = null) {
        clearConfirmedBrowsingData(operation, onDone)
    }

    /**
     * Flagged global engine clear limited to the selected categories.
     * Returns the engine result for bounded off-Main observation; never
     * throws. Callers never claim completion from dispatch alone.
     */
    private fun requestGeckoGlobalClear(flags: Long): GeckoResult<Void>? {
        return try {
            purgeEngineResult?.let { return it(flags) }
            runtime.storageController.clearData(flags)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Bounded off-Main observation of a flagged engine clear: true only on
     * verified engine success. Timeouts and engine exceptions are failures
     * (callers keep the hidden marker and offer retry).
     */
    private suspend fun awaitGeckoClearResult(result: GeckoResult<Void>): Boolean = try {
        withTimeout(8_000) {
            suspendCancellableCoroutine { continuation ->
                result.accept({ if (continuation.isActive) continuation.resumeWith(Result.success(true)) },
                    { if (continuation.isActive) continuation.resumeWith(Result.success(false)) })
            }
        }
    } catch (_: TimeoutCancellationException) {
        false
    }

    suspend fun replayBrowsingDataPurgeMarkersBeforeExpose() {
        tabCoordinator.serialized { replayBrowsingDataPurgeMarkersAlreadyLocked() }
    }

    private suspend fun replayBrowsingDataPurgeMarkersAlreadyLocked() {
        val repository = checkNotNull(metadataRepository) { "Metadata unavailable" }
        val markers = repository.listBrowsingDataPurgeMarkers().sortedBy { if (it.id == BrowsingDataPurge.ALL_SCOPE_KEY) 0 else 1 }
        for (candidate in markers) {
            val marker = repository.listBrowsingDataPurgeMarkers().firstOrNull { it.id == candidate.id } ?: continue
            val standardIds = if (marker.id == BrowsingDataPurge.ALL_SCOPE_KEY) {
                (repository.listWorkspacesOrdered().map { it.id } + repository.purgeInventory(marker.id).map { it.workspaceId }).distinct()
            } else listOf(marker.id)
            var managedIds = standardIds.map { UUID.fromString(it) }.toSet()
            val markerCategories = BrowsingDataPurge.categoriesFromBits(marker.categories)
            val markerCloseTabs = BrowsingDataPurge.hasCloseOpenTabsBit(marker.categories)
            val success = executeBrowsingDataPurgeAlreadyLocked(marker.id, standardIds, emptyList(),
                markerCategories, closeOpenTabs = markerCloseTabs) { managedIds = managedIds + it }
            check(success) { "Purge replay incomplete" }
            purgeBoundary?.invoke("before-marker-removal")
            val remaining = repository.completeBrowsingDataPurge(marker.id,
                BrowsingDataPurge.markerBitsFor(markerCategories, markerCloseTabs))
            check(remaining.none { it.id == marker.id }) { "Unknown purge obligation remains" }
            withContext(Dispatchers.Main) {
                purgingWorkspaceIds = (purgingWorkspaceIds - managedIds) + managedIds.filter { id ->
                    remaining.any { it.id == id.toString() || it.id == BrowsingDataPurge.ALL_SCOPE_KEY }
                } + purgeAdmissionCounts.keys
            }
        }
    }

    data class BackupImportOutcome(
        val workspacesImported: Int,
        val tabsImported: Int,
        val settingsApplied: Boolean,
    )

    /**
     * Build a strictly privacy-scrubbed v1.4.0 JSON backup document from live
     * RAM state. Private workspaces, private tabs, pending-delete/dismiss holds,
     * and unsafe/credential-bearing URLs are unconditionally excluded.
     */
    fun buildBackupDocument(
        appVersion: String,
        options: com.flowlynx.browser.storage.BackupCodec.ExportOptions,
        settings: com.flowlynx.browser.storage.BackupCodec.BackupSettings?,
    ): com.flowlynx.browser.storage.BackupCodec.BackupDocument {
        requireMainThread()
        val sourceWorkspaces = workspaces.mapIndexed { idx, ws ->
            com.flowlynx.browser.storage.BackupCodec.SourceWorkspace(
                name = ws.name,
                icon = ws.emoji,
                theme = ws.theme,
                sortOrder = idx,
                isPrivate = ws.isPrivate,
                tabs = ws.tabs.map { tab ->
                    com.flowlynx.browser.storage.BackupCodec.SourceTab(
                        rawUrl = tab.currentUrl.ifBlank { tab.recoveryFallbackUrl },
                        title = tab.title,
                        isPrivate = ws.isPrivate || tab.isPrivate,
                        hidden = tab.pendingDelete || tab.pendingDismiss,
                        isPinned = tab.isSharedPinned,
                    )
                },
            )
        }
        return com.flowlynx.browser.storage.BackupCodec.buildDocument(
            appVersion = appVersion,
            exportedAtEpochMs = System.currentTimeMillis(),
            sourceWorkspaces = sourceWorkspaces,
            sourceSettings = settings,
            options = options,
        )
    }

    /**
     * Apply a validated [com.flowlynx.browser.storage.BackupCodec.BackupDocument]
     * using either [ImportMode.MERGE] (append cleanly alongside current workspaces)
     * or [ImportMode.REPLACE] (replace standard workspaces while preserving any
     * active RAM-only Private Workspaces). Imported tabs start suspended with
     * `RELOAD_ONLY` so restoring many tabs never causes a session spike.
     */
    fun applyBackupDocument(
        doc: com.flowlynx.browser.storage.BackupCodec.BackupDocument,
        mode: com.flowlynx.browser.storage.BackupCodec.ImportMode,
    ): BackupImportOutcome {
        requireMainThread()
        var importedWorkspaces = 0
        var importedTabs = 0

        if (doc.workspaces.isNotEmpty()) {
            val newWorkspaces = doc.workspaces.map { bw ->
                val tabs = bw.tabs.map { bt ->
                    importedTabs++
                    Tab(
                        id = UUID.randomUUID(),
                        session = null,
                        title = bt.title,
                        currentUrl = bt.url,
                        isPrivate = false,
                        recoveryQuality = RecoveryQuality.RELOAD_ONLY,
                        recoveryFallbackUrl = bt.url,
                        isSharedPinned = bt.pinned,
                    )
                }.toMutableList()
                importedWorkspaces++
                Workspace(
                    id = UUID.randomUUID(),
                    name = bw.name,
                    emoji = bw.icon.ifBlank { "♥" },
                    theme = bw.theme,
                    isPrivate = false,
                    tabs = tabs,
                    activeTabIndex = 0,
                )
            }

            if (mode == com.flowlynx.browser.storage.BackupCodec.ImportMode.REPLACE) {
                // Close sessions on old standard workspaces cleanly; keep any active Private workspaces untouched.
                val privateWorkspaces = workspaces.filter { it.isPrivate }
                val oldStandard = workspaces.filterNot { it.isPrivate }
                for (oldWs in oldStandard) {
                    for (tab in oldWs.tabs) {
                        pauseAndReleasePinForClosing(tab.id)
                        dropTabPreview(tab.id)
                        tab.session?.let { sess ->
                            runCatching { sess.setActive(false) }
                            runCatching { sess.close() }
                        }
                        tab.session = null
                    }
                }
                workspaces.clear()
                workspaces.addAll(newWorkspaces)
                workspaces.addAll(privateWorkspaces)
                workspaceIndex = 0
            } else {
                // MERGE: insert imported standard workspaces right before any trailing Private workspaces.
                val insertAt = workspaces.indexOfFirst { it.isPrivate }.let { if (it == -1) workspaces.size else it }
                workspaces.addAll(insertAt, newWorkspaces)
                workspaceIndex = insertAt.coerceIn(0, (workspaces.size - 1).coerceAtLeast(0))
            }

            val activeWs = activeWorkspace()
            val activeTab = activeWs.activeTabOrNull()
            if (activeTab != null && tabCoordinator.shouldAdmitSuspendedForeground(
                    hasForegroundTab = true,
                    hasLiveSession = activeTab.session != null,
                    isPendingDelete = activeTab.pendingDelete,
                    isPendingDismiss = activeTab.pendingDismiss,
                )
            ) {
                admitSuspendedForegroundTab(activeWs, activeTab)
            }
            activateForeground()
            notifyToolbarState()
            persistMetadataSnapshot()
            uiCallbacks?.onUrlChanged(activeWs.activeTabOrNull()?.currentUrl ?: "")
        }

        return BackupImportOutcome(
            workspacesImported = importedWorkspaces,
            tabsImported = importedTabs,
            settingsApplied = doc.settings != null,
        )
    }

    fun activateForeground() {
        requireMainThread()
        invalidateStaleSitePermission()
        val foreground = if (workspaces.isEmpty()) null else activeTabOrNull()?.session
        val sessions = (workspaces.flatMap { it.tabs } + pendingDismissals.map { it.tab })
            .mapNotNull { it.session }.distinct()
        // Empty and suspended foregrounds also deactivate non-playing sessions.
        for (session in sessions) {
            if (session !== foreground && !shouldKeepSessionActiveInBackground(session)) {
                runCatching { session.setActive(false) }
            }
        }
        if (foreground != null) runCatching { foreground.setActive(true) }
        syncWebExtensionActiveTab(foreground)
    }

    fun visibleTabCount(): Int = try {
        activeWorkspace().tabs.count { !it.pendingDelete && !it.pendingDismiss }
    } catch (_: Exception) {
        0
    }

    fun notifyToolbarState() {
        invalidateStaleSitePermission()
        publishPurgeCapability()
        if (workspaces.isEmpty()) return
        val workspace = activeWorkspace()
        val count = workspace.tabs.count { !it.pendingDelete && !it.pendingDismiss }
        uiCallbacks?.onToolbarStateChanged(workspace.emoji, count, workspace.theme, workspace.isPrivate)
        notifyNavigationState()
    }

    /**
     * Merge one navigation-delegate ability update into the per-tab map and,
     * when it belongs to the foreground tab, publish the new Back/Forward
     * enabled state. Stale callbacks after close/evict are rejected; missing
     * state leaves buttons disabled. Main-confined (delegate is @UiThread).
     */
    fun onDelegateHistoryChanged(session: GeckoSession, back: Boolean?, forward: Boolean?) {
        val found = workspaces.flatMap { it.tabs }.firstOrNull { it.session === session }
            ?: pendingDismissals.map { it.tab }.firstOrNull { it.session === session }
            ?: return
        if (found.pendingDelete || found.pendingDismiss) return
        val prev = navigationAbility[found.id]
        val next = NavigationDockConfig.mergeHistoryAbility(prev?.first, prev?.second, back, forward)
        navigationAbility[found.id] = next
        if (runCatching { activeTabOrNull()?.id == found.id }.getOrDefault(false)) {
            canGoBack = next.first
            canGoForward = next.second
            uiCallbacks?.onNavigationStateChanged(next.first, next.second)
        }
    }

    /** Publish the foreground tab's delegate-derived Back/Forward state. */
    fun notifyNavigationState() {
        val active = runCatching { activeTabOrNull() }.getOrNull()
        val stored = if (active != null) navigationAbility[active.id] else null
        // Missing entry (fresh tab or post-cleanup) resolves to disabled.
        val (back, fwd) = NavigationDockConfig.mergeHistoryAbility(
            stored?.first, stored?.second, null, null,
        )
        canGoBack = back
        canGoForward = fwd
        uiCallbacks?.onNavigationStateChanged(back, fwd)
    }

    /**
     * Forget delegate history for a retired tab id (close/commit/delete/
     * evict). When the cleared id was foreground, re-publish so the surface
     * drops to disabled instead of showing the dead tab's ability.
     * Main-confined; callers retire sessions on Main.
     */
    fun clearNavigationAbility(tabId: UUID) {
        if (navigationAbility.remove(tabId) == null) return
        val activeId = runCatching { activeTabOrNull()?.id }.getOrNull()
        if (activeId == tabId) notifyNavigationState()
    }

    private fun findTab(sess: GeckoSession): Pair<Workspace?, Int> {
        for (workspace in workspaces) {
            val index = workspace.tabs.indexOfFirst { it.session == sess }
            if (index != -1) return workspace to index
        }
        // Pending-dismiss holds retain live sessions for Undo; stale engine
        // callbacks from them resolve via findTabById, never via visible index.
        return null to -1
    }

    private fun requireMainThread() {
        if (Looper.getMainLooper() != null &&
            Looper.myLooper() != Looper.getMainLooper()
        ) {
            throw IllegalStateException("Must be called on the main thread")
        }
    }

    // --- v1.5.1 Global Browsing History ---

    suspend fun listGlobalHistory(): List<com.flowlynx.browser.history.GlobalHistoryPolicy.GlobalHistoryItem> {
        val repo = metadataRepository ?: return emptyList()
        return runCatching { repo.listGlobalHistory() }.getOrDefault(emptyList())
    }

    fun deleteGlobalHistoryEntry(id: String) {
        val repo = metadataRepository ?: return
        metadataScope.launch {
            runCatching { repo.deleteGlobalHistoryEntry(id) }
        }
    }

    // --- v1.5.1 M3 Expressive Download Manager ---

    suspend fun ensureDownloadsHydrated() {
        if (downloadsHydratedFromDb) return
        val repo = metadataRepository ?: return
        val rows = runCatching { repo.listDownloadEntries() }.getOrDefault(emptyList())
        withContext(Dispatchers.Main) {
            if (!downloadsHydratedFromDb) {
                downloadsHydratedFromDb = true
                val existingIds = standardDownloads.map { it.id }.toSet()
                for (row in rows) {
                    if (row.id in existingIds) continue
                    val status = com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadStatus
                        .fromWire(row.status)
                    standardDownloads.add(
                        com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadItem(
                            id = row.id,
                            systemDownloadId = row.systemDownloadId,
                            fileName = row.fileName,
                            mimeType = row.mimeType,
                            originHost = row.originHost,
                            bytesDownloaded = if (status == com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadStatus.SUCCESSFUL) {
                                row.totalBytes.coerceAtLeast(0L)
                            } else {
                                0L
                            },
                            totalBytes = row.totalBytes,
                            status = status,
                            createdAtEpochMs = row.createdAtEpochMs,
                            localUri = row.localUri,
                            isPrivate = false,
                            fileMissing = false,
                            canRetry = false,
                        ),
                    )
                }
            }
        }
        withContext(Dispatchers.Main) {
            refreshDownloadsFromSystem()
        }
    }

    fun registerEnqueuedDownload(
        request: com.flowlynx.browser.downloads.WebDownloadRequest,
        systemDownloadId: Long,
    ): com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadItem {
        requireMainThread()
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val originHost = com.flowlynx.browser.downloads.DownloadManagerPolicy.sanitizeOriginHost(request.url)
        val item = com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadItem(
            id = id,
            systemDownloadId = systemDownloadId,
            fileName = request.fileName,
            mimeType = request.mimeType,
            originHost = originHost,
            bytesDownloaded = 0L,
            totalBytes = -1L,
            status = com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadStatus.PENDING,
            createdAtEpochMs = now,
            localUri = null,
            isPrivate = request.isPrivate,
            fileMissing = false,
            canRetry = !request.isPrivate,
        )
        if (request.isPrivate) {
            privateDownloads.add(0, item)
        } else {
            standardDownloads.add(0, item)
            sessionDownloadRetryMap[id] = request
            persistStandardDownloadItem(item)
        }
        uiCallbacks?.onDownloadsChanged()
        startDownloadPollingIfNeeded()
        return item
    }

    private fun persistStandardDownloadItem(
        item: com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadItem,
    ) {
        if (item.isPrivate) return
        val repo = metadataRepository ?: return
        val entity = com.flowlynx.browser.storage.DownloadEntryEntity(
            id = item.id,
            systemDownloadId = item.systemDownloadId,
            fileName = item.fileName,
            mimeType = item.mimeType,
            originHost = item.originHost,
            totalBytes = item.totalBytes,
            status = item.status.wireValue,
            createdAtEpochMs = item.createdAtEpochMs,
            localUri = item.localUri,
        )
        metadataScope.launch {
            runCatching { repo.saveDownloadEntry(entity, isPrivate = false) }
        }
    }

    fun getDownloadsPanelState(
        isPrivateWorkspace: Boolean,
    ): com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadsPanelState {
        requireMainThread()
        return com.flowlynx.browser.downloads.DownloadManagerPolicy.buildPanelState(
            standardItems = standardDownloads.toList(),
            privateItems = privateDownloads.toList(),
            isPrivateWorkspace = isPrivateWorkspace,
        )
    }

    fun activeDownloadsCount(isPrivateWorkspace: Boolean): Int {
        requireMainThread()
        return getDownloadsPanelState(isPrivateWorkspace).activeCount
    }

    fun retryRequestForDownload(id: String): com.flowlynx.browser.downloads.WebDownloadRequest? {
        requireMainThread()
        return sessionDownloadRetryMap[id]
    }

    fun cancelDownload(id: String): Boolean {
        requireMainThread()
        val dm = runCatching { getSystemService(android.app.DownloadManager::class.java) }.getOrNull()
        val stdIdx = standardDownloads.indexOfFirst { it.id == id }
        if (stdIdx >= 0) {
            val item = standardDownloads[stdIdx]
            if (item.systemDownloadId > 0L) {
                runCatching { dm?.remove(item.systemDownloadId) }
            }
            val updated = item.copy(
                status = com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadStatus.CANCELLED,
            )
            standardDownloads[stdIdx] = updated
            persistStandardDownloadItem(updated)
            uiCallbacks?.onDownloadsChanged()
            return true
        }
        val privIdx = privateDownloads.indexOfFirst { it.id == id }
        if (privIdx >= 0) {
            val item = privateDownloads[privIdx]
            if (item.systemDownloadId > 0L) {
                runCatching { dm?.remove(item.systemDownloadId) }
            }
            privateDownloads[privIdx] = item.copy(
                status = com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadStatus.CANCELLED,
            )
            uiCallbacks?.onDownloadsChanged()
            return true
        }
        return false
    }

    fun removeDownloadEntry(id: String, isPrivate: Boolean) {
        requireMainThread()
        sessionDownloadRetryMap.remove(id)
        if (isPrivate) {
            privateDownloads.removeAll { it.id == id }
        } else {
            standardDownloads.removeAll { it.id == id }
            metadataScope.launch {
                runCatching { metadataRepository?.deleteDownloadEntry(id) }
            }
        }
        uiCallbacks?.onDownloadsChanged()
    }

    fun clearCompletedDownloads(isPrivate: Boolean) {
        requireMainThread()
        if (isPrivate) {
            val retained = com.flowlynx.browser.downloads.DownloadManagerPolicy
                .itemsAfterClearCompleted(privateDownloads)
            privateDownloads.clear()
            privateDownloads.addAll(retained)
        } else {
            val retained = com.flowlynx.browser.downloads.DownloadManagerPolicy
                .itemsAfterClearCompleted(standardDownloads)
            val removedIds = standardDownloads.map { it.id }.toSet() - retained.map { it.id }.toSet()
            removedIds.forEach { sessionDownloadRetryMap.remove(it) }
            standardDownloads.clear()
            standardDownloads.addAll(retained)
            metadataScope.launch {
                runCatching { metadataRepository?.clearCompletedDownloadEntries() }
            }
        }
        uiCallbacks?.onDownloadsChanged()
    }

    fun refreshDownloadsFromSystem() {
        requireMainThread()
        val allItems = standardDownloads.toList() + privateDownloads.toList()
        if (allItems.isEmpty()) return
        val dm = runCatching { getSystemService(android.app.DownloadManager::class.java) }.getOrNull() ?: return
        val idsToQuery = allItems.map { it.systemDownloadId }.filter { it > 0L }.distinct()
        if (idsToQuery.isEmpty()) return

        metadataScope.launch {
            data class QueriedRow(
                val systemId: Long,
                val status: com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadStatus,
                val bytesDownloaded: Long,
                val totalBytes: Long,
                val localUri: String?,
                val mimeType: String?,
            )
            val snapshot = mutableMapOf<Long, QueriedRow>()
            runCatching {
                val query = android.app.DownloadManager.Query().setFilterById(*idsToQuery.toLongArray())
                dm.query(query)?.use { cursor ->
                    val idCol = cursor.getColumnIndex(android.app.DownloadManager.COLUMN_ID)
                    val statusCol = cursor.getColumnIndex(android.app.DownloadManager.COLUMN_STATUS)
                    val soFarCol = cursor.getColumnIndex(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val totalCol = cursor.getColumnIndex(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    val uriCol = cursor.getColumnIndex(android.app.DownloadManager.COLUMN_LOCAL_URI)
                    val mimeCol = cursor.getColumnIndex(android.app.DownloadManager.COLUMN_MEDIA_TYPE)
                    while (cursor.moveToNext()) {
                        val sysId = if (idCol >= 0) cursor.getLong(idCol) else continue
                        val statusInt = if (statusCol >= 0) cursor.getInt(statusCol) else 16
                        val soFar = if (soFarCol >= 0) cursor.getLong(soFarCol) else 0L
                        val total = if (totalCol >= 0) cursor.getLong(totalCol) else -1L
                        val localUri = if (uriCol >= 0) cursor.getString(uriCol) else null
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol) else null
                        val contentUri = runCatching { dm.getUriForDownloadedFile(sysId)?.toString() }.getOrNull()
                        snapshot[sysId] = QueriedRow(
                            systemId = sysId,
                            status = com.flowlynx.browser.downloads.DownloadManagerPolicy
                                .fromAndroidDownloadStatus(statusInt),
                            bytesDownloaded = soFar.coerceAtLeast(0L),
                            totalBytes = total,
                            localUri = contentUri ?: localUri,
                            mimeType = mime,
                        )
                    }
                }
            }
            val missingById = mutableMapOf<String, Boolean>()
            for (item in allItems) {
                val q = snapshot[item.systemDownloadId]
                val resolvedStatus = q?.status ?: item.status
                val resolvedUri = q?.localUri ?: item.localUri
                if (resolvedStatus == com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadStatus.SUCCESSFUL) {
                    val exists = verifyLocalDownloadExists(resolvedUri)
                    missingById[item.id] = !exists
                } else {
                    missingById[item.id] = false
                }
            }
            withContext(Dispatchers.Main) {
                var changed = false
                fun updateList(
                    list: MutableList<com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadItem>,
                    persist: Boolean,
                ) {
                    for (i in list.indices) {
                        val cur = list[i]
                        val q = snapshot[cur.systemDownloadId]
                        val nextMissing = missingById[cur.id] ?: cur.fileMissing
                        val updated = if (q != null) {
                            cur.copy(
                                status = if (cur.status == com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadStatus.CANCELLED) {
                                    cur.status
                                } else {
                                    q.status
                                },
                                bytesDownloaded = q.bytesDownloaded,
                                totalBytes = if (q.totalBytes > 0L) q.totalBytes else cur.totalBytes,
                                localUri = q.localUri ?: cur.localUri,
                                mimeType = cur.mimeType ?: q.mimeType,
                                fileMissing = nextMissing,
                                canRetry = !cur.isPrivate && sessionDownloadRetryMap.containsKey(cur.id),
                            )
                        } else {
                            val fallbackStatus = if (cur.status.isActive) {
                                com.flowlynx.browser.downloads.DownloadManagerPolicy.DownloadStatus.CANCELLED
                            } else {
                                cur.status
                            }
                            cur.copy(
                                status = fallbackStatus,
                                fileMissing = nextMissing,
                                canRetry = !cur.isPrivate && sessionDownloadRetryMap.containsKey(cur.id),
                            )
                        }
                        if (updated != cur) {
                            list[i] = updated
                            changed = true
                            if (persist) persistStandardDownloadItem(updated)
                        }
                    }
                }
                updateList(standardDownloads, persist = true)
                updateList(privateDownloads, persist = false)
                if (changed) uiCallbacks?.onDownloadsChanged()
                val anyActive = standardDownloads.any { it.status.isActive } ||
                    privateDownloads.any { it.status.isActive }
                if (!anyActive) {
                    downloadPollJob?.cancel()
                    downloadPollJob = null
                }
            }
        }
    }

    private fun verifyLocalDownloadExists(rawUri: String?): Boolean {
        if (rawUri.isNullOrBlank()) return false
        return runCatching {
            val uri = android.net.Uri.parse(rawUri)
            when (uri.scheme?.lowercase()) {
                "file" -> uri.path?.let { File(it).exists() } == true
                "content" -> contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } == true
                else -> false
            }
        }.getOrDefault(false)
    }

    fun setDownloadsPanelVisible(visible: Boolean) {
        requireMainThread()
        downloadsPanelVisible = visible
        if (visible) {
            refreshDownloadsFromSystem()
            startDownloadPollingIfNeeded()
        } else {
            downloadPollJob?.cancel()
            downloadPollJob = null
        }
    }

    private fun startDownloadPollingIfNeeded() {
        if (!downloadsPanelVisible) return
        val anyActive = standardDownloads.any { it.status.isActive } ||
            privateDownloads.any { it.status.isActive }
        if (!anyActive) return
        if (downloadPollJob?.isActive == true) return
        downloadPollJob = startupScope.launch {
            while (downloadsPanelVisible) {
                delay(1_000L)
                if (!downloadsPanelVisible) break
                val stillActive = standardDownloads.any { it.status.isActive } ||
                    privateDownloads.any { it.status.isActive }
                if (!stillActive) break
                refreshDownloadsFromSystem()
            }
        }
    }

    // --- v1.5.1 OS "Close all private workspaces" notification & wipe ---

    fun hasLivePrivateWorkspaces(): Boolean =
        workspaces.any { it.isPrivate }

    fun syncPrivateWorkspaceNotification() {
        val count = workspaces.count { it.isPrivate }
        com.flowlynx.browser.privacy.PrivateWorkspaceNotificationManager.syncNotification(this, count)
        val serviceIntent = android.content.Intent(
            this,
            com.flowlynx.browser.privacy.PrivateWorkspaceTaskService::class.java,
        )
        if (count > 0 && isActivityForeground) {
            runCatching { startService(serviceIntent) }
        } else if (count == 0) {
            runCatching { stopService(serviceIntent) }
        }
    }

    /**
     * Close EVERY open private workspace in RAM, wipe all private sessions,
     * previews, permissions, media playback, and RAM-only private downloads,
     * cancel the OS notification, and return to the previously active standard
     * workspace and tab if the user was currently in Private Mode.
     *
     * Returns true if the active foreground workspace switched from Private back
     * to a Standard workspace.
     */
    fun closeAllPrivateWorkspaces(
        fromNotification: Boolean = false,
        fromTaskRemoval: Boolean = false,
    ): Boolean {
        requireMainThread()
        val privateIds = workspaces.filter { it.isPrivate }.map { it.id }
        if (privateIds.isEmpty()) {
            com.flowlynx.browser.privacy.PrivateWorkspaceNotificationManager.cancelNotification(this)
            return false
        }
        val wasInPrivate = runCatching { activeWorkspace().isPrivate }.getOrDefault(false)
        for (id in privateIds) {
            runCatching { closePrivateWorkspace(id) }
        }
        if (privateDownloads.isNotEmpty()) {
            privateDownloads.clear()
            uiCallbacks?.onDownloadsChanged()
        }
        com.flowlynx.browser.privacy.PrivateWorkspaceNotificationManager.cancelNotification(this)
        runCatching {
            stopService(
                android.content.Intent(
                    this,
                    com.flowlynx.browser.privacy.PrivateWorkspaceTaskService::class.java,
                ),
            )
        }
        if (!fromTaskRemoval && wasInPrivate && !runCatching { activeWorkspace().isPrivate }.getOrDefault(true)) {
            if (hasTabs()) {
                activateForeground()
            }
            notifyToolbarState()
            uiCallbacks?.onUrlChanged(activeWorkspace().activeTabOrNull()?.currentUrl ?: "")
            return true
        }
        return false
    }

    /**
     * Called by [PrivateWorkspaceNotificationReceiver] when the user taps the
     * OS "Close all private workspaces" notification.
     *
     * - Cold-dead process (zero private workspaces): cancels stale notification
     *   immediately without initializing GeckoRuntime.
     * - Backgrounded app: silently wipes all private workspaces without opening
     *   MainActivity.
     * - Foregrounded app: wipes all private workspaces and notifies MainActivity
     *   to attach the restored previous standard workspace & tab.
     */
    fun handleCloseAllPrivateWorkspacesFromNotification() {
        val runAction: () -> Unit = {
            val action = com.flowlynx.browser.privacy.PrivateWorkspaceNotificationPolicy.resolveTapAction(
                hasLivePrivateWorkspaces = hasLivePrivateWorkspaces(),
                isAppInForeground = isActivityForeground,
            )
            when (action) {
                com.flowlynx.browser.privacy.PrivateWorkspaceNotificationPolicy.NotificationTapResolution.CANCEL_STALE_ONLY -> {
                    com.flowlynx.browser.privacy.PrivateWorkspaceNotificationManager.cancelNotification(this)
                }
                com.flowlynx.browser.privacy.PrivateWorkspaceNotificationPolicy.NotificationTapResolution.BACKGROUND_SILENT_WIPE -> {
                    closeAllPrivateWorkspaces(fromNotification = true)
                }
                com.flowlynx.browser.privacy.PrivateWorkspaceNotificationPolicy.NotificationTapResolution.FOREGROUND_WIPE_AND_RETURN -> {
                    val returnedToStandard = closeAllPrivateWorkspaces(fromNotification = true)
                    uiCallbacks?.onPrivateWorkspacesClosedFromNotification(returnedToStandard)
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runAction()
        } else {
            Handler(Looper.getMainLooper()).post(runAction)
        }
    }

    fun handleTaskRemovedPrivateCleanup() {
        val runAction: () -> Unit = {
            if (hasLivePrivateWorkspaces()) {
                closeAllPrivateWorkspaces(fromTaskRemoval = true)
            } else {
                com.flowlynx.browser.privacy.PrivateWorkspaceNotificationManager.cancelNotification(this)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runAction()
        } else {
            Handler(Looper.getMainLooper()).post(runAction)
        }
    }

    companion object {
        private const val TAG = "FlowlynxApp"

        /** Bound on retained engine snapshot copies; oversized copies skip checkpointing. */
        const val MAX_STATE_COPY_CHARS: Int = 500_000

        @JvmStatic
        fun toSearchUrl(query: String): String? = NavigationRouter.toSearchUrl(query)

        @JvmStatic
        fun toSearchUrl(query: String, template: String): String? =
            NavigationRouter.toSearchUrl(query, template)

        @JvmStatic
        fun resolveNavigationUrl(rawInput: String): String? =
            NavigationRouter.resolveNavigationUrl(rawInput)

        @JvmStatic
        fun resolveNavigationUrl(rawInput: String, template: String): String? =
            NavigationRouter.resolveNavigationUrl(rawInput, template)
    }

    /**
     * Spec 6.1 Main-thread routing with the stored search template. Volatile
     * read only; the raw input and resulting query never reach durable stores
     * (durable fallbacks still pass through [SafeNavigationUrl], which strips
     * query/fragment).
     */
    fun resolveNavigationUrlForInput(rawInput: String): String? =
        NavigationRouter.resolveNavigationUrl(rawInput, searchTemplate)
}
