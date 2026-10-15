package com.flowlynx

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import com.flowlynx.browser.recovery.ProcessStartup
import com.flowlynx.browser.recovery.StartupStatus
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.lifecycleScope
import com.flowlynx.browser.extensions.ExtensionConsent
import com.flowlynx.browser.extensions.ExtensionInstaller
import com.flowlynx.browser.extensions.ExtensionPopupGuard
import com.flowlynx.browser.extensions.ExtensionPopupSheet
import com.flowlynx.browser.settings.PoolSettingsRow
import com.flowlynx.browser.settings.DesktopSettingsRow
import com.flowlynx.browser.settings.SearchSettingsRow
import com.flowlynx.browser.settings.ClearBrowsingDataRow
import com.flowlynx.browser.storage.BrowsingDataPurge
import com.flowlynx.browser.permissions.SitePermissions
import com.flowlynx.browser.permissions.SiteSettingsRow
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.toolbar.DockCallbacks
import com.flowlynx.browser.toolbar.DockGestures
import com.flowlynx.browser.toolbar.DockState
import com.flowlynx.browser.toolbar.DockTabEntry
import com.flowlynx.browser.toolbar.NavigationDockConfig
import com.flowlynx.browser.toolbar.SideRail
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import kotlin.coroutines.resume
import com.flowlynx.browser.tabs.TabSessionCoordinator
import com.flowlynx.browser.tabs.TabPreviewCache
import com.flowlynx.browser.tabs.TabsSheet
import com.flowlynx.browser.history.HistoryInspector
import com.flowlynx.browser.history.HistorySheet
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import com.flowlynx.browser.workspaces.WorkspaceSheet
import com.google.android.material.color.DynamicColors
import com.google.android.material.snackbar.Snackbar
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

class MainActivity : AppCompatActivity(), ToolbarListener, FlowlynxApp.UiCallbacks {

    private lateinit var coordinator: FlowlynxApp
    private lateinit var geckoView: GeckoView
    private lateinit var toolbarFragment: ToolbarFragment
    private var startupCompose: ComposeView? = null
    private var externalDispatchJob: Job? = null
    private var pendingExternalPrompt: com.google.android.material.bottomsheet.BottomSheetDialogFragment? = null
    private fun browserActionsReady(): Boolean =
        ::coordinator.isInitialized && coordinator.isStartupReady && coordinator.ownsUi(this)

    override fun onUiReplaced() {
        interruptSitePermission()
        if (::geckoView.isInitialized) {
            runCatching { geckoView.session?.setActive(false) }
            runCatching { geckoView.releaseSession() }
        }
    }

    private var recoveryStatus: android.widget.TextView? = null
    private var emptyRecoveryCard: android.view.View? = null
    private var recoveryText: android.widget.TextView? = null
    private var recoveryRetry: android.view.View? = null
    private var recoveryCached: android.view.View? = null
    /** Cert dialog identity: shown once per blocked tab/generation. */
    private var certDialogKey: String? = null
    private var certDialog: androidx.appcompat.app.AlertDialog? = null
    private var poolDialogShown: Boolean = false
    private var searchDialogShown: Boolean = false
    /** Spec 6.2 Desktop Site dialog: one at a time, never stacked. */
    private var desktopDialogShown: Boolean = false
    /** Spec 6.4 Clear Browsing Data selection dialog: one at a time, never stacked. */
    private var clearBrowsingDataDialogShown: Boolean = false
    private var sidebarContainer: android.widget.FrameLayout? = null
    private var sidebarCompose: ComposeView? = null
    /** Latest stored LEFT/RIGHT override; null means leading-edge default. */
    private var storedSideRail: String? = null
    /** Single rolling Undo banner: at most one, reset per dismissal. */
    private var undoSnackbar: Snackbar? = null
    /**
     * Per-workspace selected-tab RAM map (private selections never reach
     * DataStore/Bundle; standard pointers stay owned by AppPreferences).
     */
    private val workspaceTabSelectionRam: MutableMap<String, Int> = mutableMapOf()
    /** Sanitized log tag for the extension install path (outcome codes only). */
    private val extTag = "FlowlynxExtensions"
    /** Spec 5.1 install guards: one entry dialog, one consent, one install. */
    private var extensionDialogShown: Boolean = false
    private var extensionConsentShown: Boolean = false
    private var extensionInstallActive: Boolean = false
    private var extensionCancelToasted: Boolean = false
    /** Set by an explicit consent-button choice before dismiss fires. */
    private var extensionConsentChoiceMade: Boolean = false
    private var extensionDialog: androidx.appcompat.app.AlertDialog? = null
    private var extensionConsentDialog: androidx.appcompat.app.AlertDialog? = null
    private var pendingStaging: java.io.File? = null
    private var pendingPromptResult: GeckoResult<WebExtension.PermissionPromptResponse>? = null
    private val extensionPromptGuard = ExtensionInstaller.SinglePromptGuard()
    /**
     * Spec 5.3 single bounded popup: exactly one auxiliary popup session
     * independent of the browser-tab resident pool. The slot binds one
     * extension id; [popupOpen] gates the exactly-once Main-thread
     * deactivate/detach/close so double-teardown is a no-op; [popupGeneration]
     * fences stale engine callbacks after teardown.
     */
    private val extensionPopupSlot = ExtensionPopupGuard.PopupSlot()
    private var popupSession: GeckoSession? = null
    private var popupExtensionId: String? = null
    private var popupOpen: Boolean = false
    private var popupGeneration: Long = 0L
    private var popupSheet: ExtensionPopupSheet? = null
    private var popupGeckoView: GeckoView? = null
    /** No-popup fallback after `Action.click()`; cancelled when the engine calls back. */
    private var popupFallbackJob: Job? = null
    /** Engine-owned actions per extension id; never duplicated or persisted. */
    private val extensionActions: MutableMap<String, WebExtension.Action> = mutableMapOf()
    private val extensionById: MutableMap<String, WebExtension> = mutableMapOf()
    private val extensionPopupActionDelegate = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(
            extension: WebExtension,
            session: GeckoSession?,
            action: WebExtension.Action,
        ) {
            onExtensionAction(extension, action)
        }

        override fun onPageAction(
            extension: WebExtension,
            session: GeckoSession?,
            action: WebExtension.Action,
        ) {
            onExtensionAction(extension, action)
        }

        override fun onTogglePopup(
            extension: WebExtension,
            action: WebExtension.Action,
        ): GeckoResult<GeckoSession>? = onPopupRequested(extension, action)

        override fun onOpenPopup(
            extension: WebExtension,
            action: WebExtension.Action,
        ): GeckoResult<GeckoSession>? = onPopupRequested(extension, action)
    }

    /**
     * System picker for a local `.xpi`. Picker cancel delivers null and
     * leaves nothing installed; no traversal (staged names are sanitized).
     */
    private val xpiPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            onXpiPicked(uri)
        }

    private var permissionDialog: androidx.appcompat.app.AlertDialog? = null
    private var permissionDialogRequest: FlowlynxApp.PermissionPromptRequest? = null
    private var siteSettingsDialogShown: Boolean = false

    companion object {
        // A new process never reuses an old process's launcher identity.
        private val PERMISSION_RESULT_KEY = "site-permission-os:${java.util.UUID.randomUUID()}"
        // Only launcher routing primitives, in process RAM. No request, origin, URI or decision
        // enters saved instance state, even when private UI recreation clears the Bundle.
        private var permissionResultRouting: Bundle? = null
        private var permissionResultRoutingOwner: FlowlynxApp.OsPermissionHandoff? = null
    }

    private var ownedOsPermissionHandoff: FlowlynxApp.OsPermissionHandoff? = null
    private var osPermissionLauncher = registerOsPermissionLauncher()

    private fun registerOsPermissionLauncher(): androidx.activity.result.ActivityResultLauncher<Array<String>> =
        activityResultRegistry.register(PERMISSION_RESULT_KEY, ActivityResultContracts.RequestMultiplePermissions()) {
            val app = application as FlowlynxApp
            val expected = ownedOsPermissionHandoff
            // AndroidX retires its launched key after this callback returns. Keep the slot
            // reserved until then, and bind the posted completion to the exact old slot.
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (expected == null || app.osPermissionHandoff !== expected) return@post
                val pending = app.drainOsPermissionHandoff() ?: return@post
                ownedOsPermissionHandoff = null
                (app.uiCallbacks as? MainActivity)?.takeIf { it.ownedOsPermissionHandoff === pending }
                    ?.ownedOsPermissionHandoff = null
                if (permissionResultRoutingOwner === pending) {
                    permissionResultRouting = null
                    permissionResultRoutingOwner = null
                }
                rotateOsPermissionLauncher()
                (app.uiCallbacks as? MainActivity)?.takeIf { it !== this }?.rotateOsPermissionLauncher()
                if (!pending.request.state.isTerminal) {
                    val allowed = SitePermissions.osPermissionsFor(pending.request.capabilities).all(::isPermissionGranted)
                    // Android reports Back/cancellation as denied permissions on some releases.
                    // Only explicit native Deny changes site consent; failed OS approval preserves it.
                    pending.respond(if (allowed) FlowlynxApp.PromptChoice.ALLOW else FlowlynxApp.PromptChoice.CANCEL)
                    if (!allowed) Toast.makeText(this, getString(R.string.permission_os_denied), Toast.LENGTH_SHORT).show()
                }
            }
        }

    private fun rotateOsPermissionLauncher() {
        osPermissionLauncher.unregister()
        osPermissionLauncher = registerOsPermissionLauncher()
    }

    private fun retainPermissionResultRouting() {
        if (!::coordinator.isInitialized) return
        val owned = ownedOsPermissionHandoff ?: return
        if (coordinator.osPermissionHandoff !== owned) return
        val registry = Bundle()
        activityResultRegistry.onSaveInstanceState(registry)
        val keys = registry.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS") ?: return
        val codes = registry.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS") ?: return
        val index = keys.indexOf(PERMISSION_RESULT_KEY)
        if (index < 0 || index >= codes.size) return
        permissionResultRoutingOwner = owned
        permissionResultRouting = Bundle().apply {
            putStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS", arrayListOf(PERMISSION_RESULT_KEY))
            putIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS", arrayListOf(codes[index]))
            putStringArrayList("KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS", arrayListOf(PERMISSION_RESULT_KEY))
            putBundle("KEY_COMPONENT_ACTIVITY_PENDING_RESULT", Bundle())
        }
    }

    /** Merge the retained permission primitives without replacing other launcher state. */
    private fun restorePermissionResultRouting(retained: Bundle) {
        val retainedKeys = retained.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS") ?: return
        val retainedCodes = retained.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS") ?: return
        if (retainedKeys != arrayListOf(PERMISSION_RESULT_KEY) || retainedCodes.size != 1) return
        val current = Bundle()
        activityResultRegistry.onSaveInstanceState(current)
        val keys = current.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS") ?: arrayListOf()
        val codes = current.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS") ?: arrayListOf()
        val index = keys.indexOf(PERMISSION_RESULT_KEY)
        if (index >= 0) codes[index] = retainedCodes.single()
        else { keys.add(PERMISSION_RESULT_KEY); codes.add(retainedCodes.single()) }
        val launched = current.getStringArrayList("KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS") ?: arrayListOf()
        if (PERMISSION_RESULT_KEY !in launched) launched.add(PERMISSION_RESULT_KEY)
        current.putStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS", keys)
        current.putIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS", codes)
        current.putStringArrayList("KEY_COMPONENT_ACTIVITY_LAUNCHED_KEYS", launched)
        // current's pending results and every unrelated registered/launched key stay intact.
        activityResultRegistry.onRestoreInstanceState(current)
    }

    private fun retireFinishingPermissionHandoff() {
        val owned = ownedOsPermissionHandoff ?: return
        if (!isFinishing || coordinator.osPermissionHandoff !== owned) return
        coordinator.drainOsPermissionHandoff()
        ownedOsPermissionHandoff = null
        if (permissionResultRoutingOwner === owned) {
            permissionResultRouting = null
            permissionResultRoutingOwner = null
        }
    }

    override fun onPermissionRequestCancelled(request: FlowlynxApp.PermissionPromptRequest) {
        if (permissionDialogRequest?.state !== request.state) return
        permissionDialogRequest = null
        permissionDialog?.dismiss()
        permissionDialog = null
    }

    private fun interruptSitePermission() {
        if (::coordinator.isInitialized && coordinator.ownsUi(this)) coordinator.cancelPendingSitePermission()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DynamicColors.applyToActivityIfAvailable(this)
        setContentView(R.layout.activity_main)

        coordinator = application as FlowlynxApp
        if (coordinator.osPermissionHandoff != null &&
            permissionResultRoutingOwner === coordinator.osPermissionHandoff) {
            ownedOsPermissionHandoff = coordinator.osPermissionHandoff
            permissionResultRouting?.let(::restorePermissionResultRouting)
        }
        coordinator.ensureDefaultWorkspace()
        coordinator.uiCallbacks?.takeIf { it !== this }?.onUiReplaced()
        coordinator.uiCallbacks = this
        coordinator.permissionPrompter = { request, respond ->
            showSitePermissionPrompt(request, respond)
        }
        // Spec 4.3: install the bounded RAM-only preview budget before any
        // capture can run; capture stays disabled until this is configured.
        try {
            TabPreviewCache.configure()
        } catch (_: Exception) {
        }

        geckoView = findViewById(R.id.my_geckoview)
        recoveryStatus = findViewById(R.id.recovery_status)
        emptyRecoveryCard = findViewById(R.id.empty_recovery_card)
        recoveryText = findViewById(R.id.empty_recovery_text)
        recoveryRetry = findViewById(R.id.btn_recovery_retry)
        recoveryCached = findViewById(R.id.btn_recovery_cached)
        sidebarContainer = findViewById(R.id.sidebar_container)
        sidebarCompose = findViewById(R.id.sidebar_compose)
        findViewById<android.view.View>(R.id.btn_recovery_close)?.setOnClickListener {
            showEmptyRecovery(false)
            try {
                toolbarFragment.focusUrlInput()
            } catch (_: Exception) {
            }
        }
        findViewById<android.view.View>(R.id.btn_recovery_retry)?.setOnClickListener {
            onRecoveryRetryClicked()
        }
        findViewById<android.view.View>(R.id.btn_recovery_cached)?.setOnClickListener {
            onRecoveryCachedClicked()
        }
        toolbarFragment =
            supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment
        toolbarFragment.listener = this
        toolbarFragment.setStartupReady(coordinator.isStartupReady)
        installStartupStatus()
        try {
            onBackPressedDispatcher.addCallback(this, orderedBackCallback)
        } catch (_: Exception) {
        }

        // Fast interactive path: toolbar/URL input render immediately from
        // in-memory state without waiting for Room/DataStore/file IO,
        // network, or background hydration (800 ms reference target excludes
        // page completion and full DOM recovery).
        attachActiveSession()
        toolbarFragment.updateUrlText(coordinator.activeTabOrNull()?.currentUrl ?: "")
        toolbarFragment.updateToolbarButtons(
            coordinator.activeWorkspace().emoji,
            coordinator.visibleTabCount(),
            coordinator.activeWorkspace().theme,
            coordinator.activeWorkspace().isPrivate,
        )
        if (browserActionsReady() && coordinator.activeTabOrNull()?.session == null) {
            toolbarFragment.focusUrlInput()
        }
        // Rotation destroys the banner but the batch lives in the Application:
        // re-show while a batch is pending (no-op otherwise).
        if (coordinator.pendingDismissCount() > 0) {
            showUndoSnackbar()
        }
        // Adaptive surface: width class + persisted side-rail anchor. The
        // Application-scoped coordinator (single runtime, workspaces,
        // selection) survives rotation/fold, so rebind keeps the selected
        // tab/workspace stable with no new runtime/session/reload; the old
        // view binding releases before the new one attaches (attachSession).
        applyAdaptiveLayout()
        observeSideRailPreference()
        // Claimed deliveries outlive any individual Activity waiter.
        if (savedInstanceState == null) {
            claimAndClearExternalDelivery(intent)?.let(coordinator::retainExternalDelivery)
        }
        lifecycleScope.launch { coordinator.performColdStartRecovery() }
        lifecycleScope.launch {
            coordinator.startupState.collect { state ->
                if (!coordinator.ownsUi(this@MainActivity)) return@collect
                val ready = state == ProcessStartup.State.Completed
                toolbarFragment.setStartupReady(ready)
                findViewById<View>(R.id.root_horizontal).importantForAccessibility =
                    if (ready) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                startupCompose?.visibility = if (ready) View.GONE else View.VISIBLE
                applyAdaptiveLayout()
                if (ready) {
                    attachActiveSession()
                    refreshToolbar()
                    if (coordinator.activeTabOrNull()?.session == null) toolbarFragment.focusUrlInput()
                    dispatchPendingExternalDeliveries()
                }
            }
        }
    }

    private fun installStartupStatus() {
        val content = findViewById<android.widget.FrameLayout>(android.R.id.content)
        startupCompose = ComposeView(this).also { status ->
            status.isSaveEnabled = false
            status.isClickable = true
            status.isFocusable = true
            content.addView(status, android.widget.FrameLayout.LayoutParams(-1, -1))
            status.setContent {
                val state by coordinator.startupState.collectAsState()
                StartupStatus(state) { lifecycleScope.launch { coordinator.processStartup.retry() } }
            }
            status.visibility = if (coordinator.isStartupReady) View.GONE else View.VISIBLE
        }
        findViewById<View>(R.id.root_horizontal).importantForAccessibility =
            if (coordinator.isStartupReady) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        claimAndClearExternalDelivery(intent)?.let(coordinator::retainExternalDelivery)
        dispatchPendingExternalDeliveries()
    }

    private fun dispatchPendingExternalDeliveries() {
        if (!browserActionsReady() || externalDispatchJob?.isActive == true) return
        if (supportFragmentManager.isStateSaved ||
            !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) return
        externalDispatchJob = lifecycleScope.launch {
            while (browserActionsReady()) {
                val delivery = coordinator.pendingExternalDelivery() ?: break
                handleExternalIntent(delivery)
                if (!browserActionsReady()) break
                coordinator.consumeExternalDelivery(delivery)
            }
        }
    }

    /**
     * Delivery-scoped claim for one incoming intent: returns the VIEW
     * delivery to route and synchronously clears the activity intent so the
     * same delivery is never routed twice. Non-VIEW intents return null and
     * leave the activity intent untouched. The raw URI is never persisted,
     * logged, or written to saved state.
     */
    private fun claimAndClearExternalDelivery(incoming: Intent?): Intent? {
        if (incoming?.action != Intent.ACTION_VIEW) return null
        val claimed = try {
            Intent(incoming)
        } catch (_: Exception) {
            incoming
        }
        try {
            setIntent(Intent(incoming).setAction(Intent.ACTION_MAIN).setData(null))
        } catch (_: Exception) {
        }
        return claimed
    }

    /**
     * Spec 3.5 single-dispatch router for a claimed cold or warm `ACTION_VIEW`
     * delivery. Malformed input is a local error with no tab and no launch.
     */
    private suspend fun handleExternalIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val dataString = try {
            intent.dataString ?: intent.data?.toString()
        } catch (_: Exception) {
            null
        } ?: return
        val validated = com.flowlynx.browser.storage.ExternalIntentRouting
            .validateExternalUrl(dataString)
        if (validated == null) {
            try {
                Toast.makeText(this, getString(R.string.external_link_invalid), Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
            return
        }
        kotlinx.coroutines.coroutineScope {
            val prefs = coordinator.appPreferences
            val modeRaw = try {
                prefs?.externalIntentRouting?.first()
            } catch (_: Exception) {
                null
            } ?: AppPreferences.DEFAULT_EXTERNAL_INTENT_ROUTING
            val inboxId = try {
                prefs?.defaultInboxWorkspaceId?.first()
            } catch (_: Exception) {
                null
            }
            val dest = try {
                coordinator.resolveExternalDestination(modeRaw, inboxId)
            } catch (_: Exception) {
                com.flowlynx.browser.storage.ExternalIntentRouting.ExternalDestination.Prompt
            }
            if (!browserActionsReady() || isFinishing || isDestroyed) return@coroutineScope
            when (dest) {
                is com.flowlynx.browser.storage.ExternalIntentRouting.ExternalDestination.ToWorkspace -> {
                    val uuid = try {
                        java.util.UUID.fromString(dest.workspaceId)
                    } catch (_: Exception) {
                        null
                    }
                    if (uuid == null) {
                        showExternalPrompt(validated)
                        return@coroutineScope
                    }
                    val opened = try {
                        coordinator.openExternalTab(validated, uuid)
                    } catch (_: Exception) {
                        null
                    }
                    if (opened == null) {
                        // Deleted/ineligible destination: fall back to choice
                        // without losing the link.
                        showExternalPrompt(validated)
                        return@coroutineScope
                    }
                    attachActiveSession()
                    refreshToolbar()
                }
                is com.flowlynx.browser.storage.ExternalIntentRouting.ExternalDestination.Prompt -> {
                    showExternalPrompt(validated)
                }
                is com.flowlynx.browser.storage.ExternalIntentRouting.ExternalDestination.None -> {
                    try {
                        Toast.makeText(
                            this@MainActivity,
                            getString(R.string.external_no_destination),
                            Toast.LENGTH_SHORT,
                        ).show()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    /**
     * Spec 3.5 one-shot destination sheet: exactly one surface via
     * [showSingleSheet] with Cancel/Open in the same sheet. Cancel creates
     * no tab. Standard workspaces only; no eligible destination is a local
     * error with no tab. Source label is domain-only, never the full URI.
     */
    private suspend fun showExternalPrompt(fullValidatedUrl: String) {
        val rows = com.flowlynx.browser.workspaces.MoveDestinationSheet
            .externalRowsFor(coordinator.workspaces)
        if (rows.isEmpty()) {
            try {
                Toast.makeText(this, getString(R.string.external_no_destination), Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
            return
        }
        val safe = com.flowlynx.browser.storage.SafeNavigationUrl.produce(fullValidatedUrl)
        val domain = com.flowlynx.browser.storage.SafeNavigationUrl.domainLabel(safe)
        val sourceLabel = domain.ifEmpty { getString(R.string.side_rail_new_tab) }
        suspendCancellableCoroutine<Unit> { continuation ->
            var choiceMade = false
            val sheet = com.flowlynx.browser.workspaces.MoveDestinationSheet(
                sourceLabel = sourceLabel,
                destinations = rows,
                onConfirm = { destId ->
                    if (!continuation.isActive || !browserActionsReady() || choiceMade) return@MoveDestinationSheet
                    choiceMade = true
                    val uuid = try {
                        java.util.UUID.fromString(destId)
                    } catch (_: Exception) {
                        null
                    } ?: return@MoveDestinationSheet
                    val opened = try {
                        coordinator.openExternalTab(fullValidatedUrl, uuid)
                    } catch (_: Exception) {
                        null
                    }
                    if (opened == null) {
                        try {
                            Toast.makeText(
                                this,
                                getString(R.string.external_no_destination),
                                Toast.LENGTH_SHORT,
                            ).show()
                        } catch (_: Exception) {
                        }
                        return@MoveDestinationSheet
                    }
                    attachActiveSession()
                    refreshToolbar()
                },
                onCancel = {
                    if (!continuation.isActive || !browserActionsReady() || choiceMade) return@MoveDestinationSheet
                    choiceMade = true
                    // Cancel creates nothing; focus returns to the invoking
                    // surface (toolbar/url entry stays as it was).
                    try {
                        refreshToolbar()
                    } catch (_: Exception) {
                    }
                },
                titlePrefix = try {
                    getString(R.string.external_prompt_title)
                } catch (_: Exception) {
                    "Open link in"
                },
                confirmLabel = try {
                    getString(R.string.external_prompt_open)
                } catch (_: Exception) {
                    "Open"
                },
                cancelLabel = try {
                    getString(R.string.external_prompt_cancel)
                } catch (_: Exception) {
                    "Cancel"
                },
            )
            pendingExternalPrompt = sheet
            val callbacks = object : androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
                override fun onFragmentDetached(
                    manager: androidx.fragment.app.FragmentManager,
                    fragment: androidx.fragment.app.Fragment,
                ) {
                    if (fragment !== sheet) return
                    manager.unregisterFragmentLifecycleCallbacks(this)
                    if (pendingExternalPrompt === sheet) pendingExternalPrompt = null
                    // Destruction/configuration cancellation retains the head
                    // delivery; the replacement activity owns its next prompt.
                    if (continuation.isActive && browserActionsReady() &&
                        !isChangingConfigurations && !isFinishing && !isDestroyed) {
                        continuation.resume(Unit)
                    }
                }
            }
            supportFragmentManager.registerFragmentLifecycleCallbacks(callbacks, false)
            continuation.invokeOnCancellation {
                runOnUiThread {
                    supportFragmentManager.unregisterFragmentLifecycleCallbacks(callbacks)
                    if (pendingExternalPrompt === sheet) pendingExternalPrompt = null
                    runCatching { sheet.dismissAllowingStateLoss() }
                }
            }
            try {
                visibleSheet()?.dismissAllowingStateLoss()
                sheet.show(supportFragmentManager, "MoveDestinationSheet")
            } catch (error: Exception) {
                supportFragmentManager.unregisterFragmentLifecycleCallbacks(callbacks)
                pendingExternalPrompt = null
                // Keep the head delivery for the next resumed attachment.
                continuation.cancel()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::coordinator.isInitialized) coordinator.setPermissionUiActive(this, true)
        try {
            val current =
                supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as? ToolbarFragment
            if (current != null) {
                toolbarFragment = current
            }
        } catch (_: Exception) {
        }
        if (::toolbarFragment.isInitialized) {
            toolbarFragment.listener = this
        }
        if (browserActionsReady()) {
            try {
                coordinator.activateForeground()
            } catch (_: Exception) {
            }
        }
        applyAdaptiveLayout()
        dispatchPendingExternalDeliveries()
    }

    override fun onPause() {
        // Android permission UI intentionally pauses us. Other UI loss cancels native consent.
        if (::coordinator.isInitialized && coordinator.osPermissionHandoff == null) coordinator.setPermissionUiActive(this, false)
        super.onPause()
    }

    override fun onStop() {
        // A translucent permission dialog only pauses the Activity; backgrounding interrupts it.
        if (::coordinator.isInitialized) coordinator.setPermissionUiActive(this, false)
        super.onStop()
    }

    override fun onDestroy() {
        retireFinishingPermissionHandoff()
        retainPermissionResultRouting()
        osPermissionLauncher.unregister()
        val ownedUi = ::coordinator.isInitialized && coordinator.releaseUi(this)
        siteSettingsDialogShown = false
        runCatching { permissionDialog?.dismiss() }
        permissionDialog = null
        permissionDialogRequest = null
        try {
            certDialog?.dismiss()
        } catch (_: Exception) {
        }
        certDialog = null
        certDialogKey = null
        // Spec 5.1: Activity loss releases the pending install prompt without
        // stalling it and dismisses extension dialogs. In-flight staging is
        // left for the engine result callbacks, which own its cleanup;
        // orphans from killed processes are swept when the Extensions
        // surface opens or a new stage begins. The shared runtime itself
        // survives in the Application.
        if (extensionPromptGuard.tryResolve()) {
            try {
                pendingPromptResult?.complete(ExtensionConsent.responseFor(false))
            } catch (_: Exception) {
            }
            pendingPromptResult = null
        }
        extensionConsentShown = false
        extensionDialogShown = false
        try {
            extensionDialog?.dismiss()
        } catch (_: Exception) {
        }
        extensionDialog = null
        try {
            extensionConsentDialog?.dismiss()
        } catch (_: Exception) {
        }
        extensionConsentDialog = null
        extensionInstallActive = false
        pendingStaging = null
        // Spec 5.3: Activity loss ends popup ownership. The auxiliary session
        // deactivates/detaches/closes exactly once on Main; the shared runtime
        // itself survives in the Application.
        closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
        if (::toolbarFragment.isInitialized && toolbarFragment.listener === this) {
            toolbarFragment.listener = null
        }
        if (::geckoView.isInitialized) {
            try {
                if (ownedUi) geckoView.session?.setActive(false)
            } catch (_: Exception) {
            }
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
        }
        startupCompose?.disposeComposition()
        try {
            sidebarCompose?.disposeComposition()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun attachSession(session: GeckoSession?) {
        // FLAG_SECURE precedes the first private frame: enable before attach
        // when the active workspace is private, retain while any private
        // content/preview is visible.
        updateSecureFlag()
        if (session == null) {
            try {
                geckoView.session?.setActive(false)
            } catch (_: Exception) {
            }
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
            return
        }
        val current = try {
            geckoView.session
        } catch (_: Exception) {
            null
        }
        // Release-before-attach ordering: deactivate the old foreground and
        // release the old view before attaching/activating the target, so a
        // switch never shows two sessions at once.
        if (current != null && current !== session) {
            // Spec 4.3: capture the deactivating foreground tab's RAM-only
            // preview before its pixels leave the view (best-effort; a miss
            // renders the domain-plus-fallback icon instead).
            capturePreviewForSession(current)
            try {
                current.setActive(false)
            } catch (_: Exception) {
            }
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
        }
        try {
            if (geckoView.session !== session) {
                geckoView.setSession(session)
            }
        } catch (_: Exception) {
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
            try {
                geckoView.setSession(session)
            } catch (_: Exception) {
                return
            }
        }
        try {
            session.setActive(true)
        } catch (_: Exception) {
        }
    }

    /**
     * Spec 4.3 preview capture on foreground-tab deactivation: best-effort
     * RAM-only snapshot of the outgoing view into the preconfigured
     * byte-budget LRU. Ineligible surfaces (unmeasured, degenerate, no live
     * tab) or non-truthful pixels (a uniform blank frame) leave the card
     * without a preview; browsing never blocks.
     */
    private fun capturePreviewForSession(outgoing: GeckoSession) {
        try {
            if (!TabPreviewCache.isCaptureEnabled) return
            val tab = findTabBySession(outgoing) ?: return
            val view = try {
                if (::geckoView.isInitialized) geckoView else return
            } catch (_: Exception) {
                return
            }
            val surfaceWidth = try {
                view.width
            } catch (_: Exception) {
                0
            }
            val surfaceHeight = try {
                view.height
            } catch (_: Exception) {
                0
            }
            if (!TabPreviewCache.isEligibleForCapture(
                    surfaceWidth,
                    surfaceHeight,
                    hasSession = true,
                    isCaptureEnabled = TabPreviewCache.isCaptureEnabled,
                )
            ) {
                return
            }
            val (drawWidth, drawHeight) = TabPreviewCache.scaledDimensions(surfaceWidth, surfaceHeight)
            if (drawWidth <= 0 || drawHeight <= 0) return
            // Any capture failure (including OOM) recycles and falls back to
            // the domain-plus-fallback icon; tab switch never crashes here.
            val bitmap = try {
                android.graphics.Bitmap.createBitmap(
                    drawWidth,
                    drawHeight,
                    android.graphics.Bitmap.Config.ARGB_8888,
                )
            } catch (_: Throwable) {
                return
            } ?: return
            var drawn = false
            try {
                val canvas = android.graphics.Canvas(bitmap)
                canvas.scale(
                    drawWidth.toFloat() / surfaceWidth.toFloat(),
                    drawHeight.toFloat() / surfaceHeight.toFloat(),
                )
                view.draw(canvas)
                drawn = true
            } catch (_: Throwable) {
                drawn = false
            }
            if (!drawn || isUniformBitmap(bitmap)) {
                try {
                    bitmap.recycle()
                } catch (_: Throwable) {
                }
                return
            }
            val stored = try {
                TabPreviewCache.putOnDeactivate(tab.id, bitmap, tab.isPrivate)
            } catch (_: Throwable) {
                false
            }
            if (!stored) {
                try {
                    bitmap.recycle()
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun findTabBySession(session: GeckoSession): com.flowlynx.browser.tabs.Tab? {
        return try {
            for (workspace in coordinator.workspaces) {
                for (tab in workspace.tabs) {
                    if (tab.session === session) return tab
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Blank-frame guard: a uniform capture carries no page signal (e.g. an
     * uncomposited surface placeholder), so it is dropped instead of cached
     * as a misleading preview. Sampling is bounded; the uniformity decision
     * itself is the pure [TabPreviewCache.isBlankCapture] helper.
     */
    private fun isUniformBitmap(bitmap: android.graphics.Bitmap): Boolean {
        return try {
            val width = bitmap.width
            val height = bitmap.height
            if (width <= 0 || height <= 0) return true
            val first = bitmap.getPixel(0, 0)
            val stepX = maxOf(1, width / 32)
            val stepY = maxOf(1, height / 32)
            val sampled = ArrayList<Int>(1024)
            var y = 0
            while (y < height) {
                var x = 0
                while (x < width) {
                    sampled.add(bitmap.getPixel(x, y))
                    x += stepX
                }
                y += stepY
            }
            TabPreviewCache.isBlankCapture(width, height, first, sampled.toIntArray())
        } catch (_: Throwable) {
            true
        }
    }

    private fun attachActiveSession() {
        if (!browserActionsReady()) return
        // Spec 5.3: tab/workspace/selection changes end popup ownership.
        closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
        rememberWorkspaceSelectionRam()
        attachSession(coordinator.activeTabOrNull()?.session)
        refreshRecoveryUi()
    }

    /**
     * FLAG_SECURE wiring: enabled before the first private frame and retained
     * while any private content/preview is visible (active private workspace
     * or active private tab). Fail closed: lookup failure defaults to secure.
     * Ordinary backgrounding retains RAM state (no purge here).
     */
    private fun updateSecureFlag(forceSecure: Boolean = false): Boolean {
        val activePrivate = try {
            val ws = coordinator.workspaces.getOrNull(coordinator.workspaceIndex)
                ?: return try {
                    setSecure(true)
                    true
                } catch (_: Exception) {
                    false
                }
            ws.isPrivate || ws.activeTabOrNull()?.isPrivate == true
        } catch (_: Exception) {
            true
        }
        val secure = forceSecure || activePrivate
        setSecure(secure)
        return secure
    }

    private fun setSecure(secure: Boolean) {
        try {
            if (secure) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            }
        } catch (_: Exception) {
        }
    }

    /** Record the per-workspace selected-tab index in RAM only. */
    private fun rememberWorkspaceSelectionRam() {
        try {
            val ws = coordinator.workspaces.getOrNull(coordinator.workspaceIndex) ?: return
            workspaceTabSelectionRam[ws.id.toString()] = ws.activeTabIndex
        } catch (_: Exception) {
        }
    }

    /** Drop a closed workspace id from the RAM selection map. */
    fun evictWorkspaceSelectionRam(workspaceId: String) {
        try {
            workspaceTabSelectionRam.remove(workspaceId)
        } catch (_: Exception) {
        }
    }

    /** Invoking Back/Forward control for focus-return on history dismiss. */
    private var historyInvokerViewId: Int = R.id.btn_back

    /** Invoking tab-badge control for focus-return on switcher dismiss. */
    private var tabsInvokerViewId: Int = R.id.btn_tabs

    /**
     * Spec 3.4 single ordered Activity Back handler: cancel the expanded
     * editor first, else dismiss the open sheet, else go back in page
     * history, else leave Back to the system (leave/background). No
     * screen-edge or Predictive Back interception; cancelled gestures arrive
     * as no call and change nothing.
     */
    private val orderedBackCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (!browserActionsReady()) {
                isEnabled = false
                try {
                    onBackPressedDispatcher.onBackPressed()
                } finally {
                    isEnabled = true
                }
                return
            }
            val editorExpanded = try {
                toolbarFragment.isExpanded()
            } catch (_: Exception) {
                false
            }
            val sheetVisible = visibleSheet() != null
            val canGoBack = try {
                coordinator.canGoBack
            } catch (_: Exception) {
                false
            }
            when (HistoryInspector.resolveBack(editorExpanded, sheetVisible, canGoBack)) {
                HistoryInspector.BackResolution.CANCEL_EDITOR -> {
                    try {
                        toolbarFragment.cancelExpandedInput()
                    } catch (_: Exception) {
                    }
                }
                HistoryInspector.BackResolution.DISMISS_SHEET -> dismissVisibleSheet()
                HistoryInspector.BackResolution.GO_BACK -> {
                    try {
                        coordinator.goBack()
                    } catch (_: Exception) {
                    }
                }
                HistoryInspector.BackResolution.SYSTEM -> {
                    // System owns Back: temporarily yield so the press falls
                    // through to leave/background, then re-arm for the next press.
                    isEnabled = false
                    try {
                        onBackPressedDispatcher.onBackPressed()
                    } catch (_: Exception) {
                    }
                    try {
                        isEnabled = true
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    /**
     * The single visible transient sheet, if any. History, tabs, workspace,
     * and move pickers share this lookup so [showSingleSheet] never stacks.
     */
    private fun visibleSheet(): com.google.android.material.bottomsheet.BottomSheetDialogFragment? {
        val tags = listOf("HistorySheet", "TabsSheet", "WorkspacesSheet", "MoveDestinationSheet", "ExtensionPopupSheet")
        for (tag in tags) {
            try {
                val found = supportFragmentManager.findFragmentByTag(tag)
                    as? com.google.android.material.bottomsheet.BottomSheetDialogFragment
                if (found != null && found.isAdded && !found.isRemoving) return found
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun dismissVisibleSheet() {
        val sheet = visibleSheet() ?: return
        try {
            sheet.dismissAllowingStateLoss()
        } catch (_: Exception) {
        }
        focusHistoryInvoker()
    }

    /**
     * Single-sheet invariant: dismiss any open sheet before showing the next
     * one, so transient sheets never stack. Shows nothing when the second
     * show cannot commit.
     */
    private fun showSingleSheet(
        sheet: com.google.android.material.bottomsheet.BottomSheetDialogFragment,
        tag: String,
    ) {
        try {
            visibleSheet()?.dismissAllowingStateLoss()
        } catch (_: Exception) {
        }
        try {
            sheet.show(supportFragmentManager, tag)
        } catch (_: Exception) {
        }
    }

    /** Focus returns to the invoking Back/Forward control on dismissal. */
    private fun focusHistoryInvoker() {
        runOnUiThread {
            try {
                findViewById<View>(historyInvokerViewId)?.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    /** No private ID/label/tab/pointer in saved-instance-state. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        retainPermissionResultRouting()
        // Privacy: query/full input text never enters saved state. The editor
        // is saveEnabled=false (tool_bar.xml + ToolbarFragment), and no input
        // text is written here; only view-hierarchy state without the editor
        // survives. Defensive removals below cover any custom keys.
        try {
            outState.remove("url_bar")
            outState.remove("query")
            outState.remove("url_input")
        } catch (_: Exception) {
        }
        try {
            val activePrivate = coordinator.workspaces
                .getOrNull(coordinator.workspaceIndex)?.isPrivate == true
            if (activePrivate || pendingExternalPrompt != null) {
                // Private content and pending external prompts live only in
                // application RAM; omit their view/fragment saved state.
                outState.clear()
            }
        } catch (_: Exception) {
        }
    }

    private fun refreshToolbar() {
        val workspace = coordinator.activeWorkspace()
        toolbarFragment.updateUrlText(coordinator.activeTabOrNull()?.currentUrl ?: "")
        // Spec 6.3: tab switches carry no new engine signal, so push the
        // newly active tab's last signal (or null fallback) instead of
        // showing the previous tab's lock state.
        try {
            toolbarFragment.updateSecurityState(coordinator.activeTabOrNull()?.isSecure)
        } catch (_: Exception) {
        }
        toolbarFragment.updateToolbarButtons(
            workspace.emoji,
            coordinator.visibleTabCount(),
            workspace.theme,
            workspace.isPrivate,
        )
        toolbarFragment.updateNavigationEnabled(coordinator.canGoBack, coordinator.canGoForward)
        refreshRecoveryUi()
        applyAdaptiveLayout()
    }

    /** Wide (>= 600 dp) renders the sidebar; compact renders the bottom dock. */
    private fun isWideLayout(): Boolean {
        val widthDp = try {
            resources.configuration.screenWidthDp
        } catch (_: Exception) {
            0
        }
        return NavigationDockConfig.isWide(widthDp)
    }

    private fun isRtlLayout(): Boolean {
        return try {
            resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        } catch (_: Exception) {
            false
        }
    }

    private fun observeSideRailPreference() {
        val prefs = coordinator.appPreferences ?: return
        lifecycleScope.launch {
            try {
                prefs.sideRailPosition.collect { stored ->
                    storedSideRail = AppPreferences.sanitizeSideRailPosition(stored)
                    if (!isFinishing && !isDestroyed) applyAdaptiveLayout()
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Single reachable surface per width class: compact shows the bottom
     * dock fragment; wide hides it and shows the LEFT/RIGHT sidebar with
     * full-height web viewport. Anchors per stored SIDE_RAIL_POSITION with
     * leading-edge default when absent/invalid.
     */
    private fun applyAdaptiveLayout() {
        val wide = isWideLayout()
        val toolbarView = try {
            findViewById<View>(R.id.toolbar_fragment)
        } catch (_: Exception) {
            null
        }
        val container = sidebarContainer
        val compose = sidebarCompose
        if (!wide || container == null || compose == null) {
            try {
                container?.visibility = View.GONE
            } catch (_: Exception) {
            }
            try {
                toolbarView?.visibility = View.VISIBLE
            } catch (_: Exception) {
            }
            return
        }
        try {
            toolbarView?.visibility = View.GONE
        } catch (_: Exception) {
        }
        try {
            container.visibility = View.VISIBLE
        } catch (_: Exception) {
        }
        // Anchor LEFT/RIGHT: index 0 = left in LTR, end = right. Reorder the
        // single sidebar child within the horizontal root per preference,
        // skipping the detach/attach cycle when the order is already right.
        try {
            val resolved = NavigationDockConfig.resolveSideRailPosition(storedSideRail, isRtlLayout())
            val root = findViewById<android.widget.LinearLayout>(R.id.root_horizontal)
            val main = findViewById<View>(R.id.main_column)
            if (root != null && main != null) {
                val sidebarIndex = root.indexOfChild(container)
                val mainIndex = root.indexOfChild(main)
                val wantSidebarFirst = resolved != AppPreferences.SIDE_RAIL_RIGHT
                val sidebarFirst = sidebarIndex != -1 && mainIndex != -1 && sidebarIndex < mainIndex
                if (wantSidebarFirst != sidebarFirst) {
                    root.removeView(container)
                    root.removeView(main)
                    if (resolved == AppPreferences.SIDE_RAIL_RIGHT) {
                        root.addView(main)
                        root.addView(container)
                    } else {
                        root.addView(container)
                        root.addView(main)
                    }
                }
            }
            container.contentDescription = getString(
                if (resolved == AppPreferences.SIDE_RAIL_RIGHT) {
                    R.string.side_rail_position_right
                } else {
                    R.string.side_rail_position_left
                },
            )
        } catch (_: Exception) {
        }
        renderSideRail()
    }

    /** Wide sidebar content: same commands as the dock, no forked actions. */
    private fun renderSideRail() {
        val compose = sidebarCompose ?: return
        val workspace = try {
            coordinator.activeWorkspace()
        } catch (_: Exception) {
            return
        }
        val tabs = try {
            workspace.tabs.filterNot { it.pendingDelete || it.pendingDismiss }
        } catch (_: Exception) {
            emptyList()
        }
        val activeId = try {
            workspace.activeTabOrNull()?.id
        } catch (_: Exception) {
            null
        }
        val resolved = NavigationDockConfig.resolveSideRailPosition(storedSideRail, isRtlLayout())
        val state = DockState(
            interactionsEnabled = browserActionsReady(),
            url = try {
                coordinator.activeTabOrNull()?.currentUrl ?: ""
            } catch (_: Exception) {
                ""
            },
            workspaceEmoji = workspace.emoji,
            workspaceName = workspace.name,
            tabCount = tabs.size,
            activeTabIndex = workspace.activeTabIndex,
            canGoBack = coordinator.canGoBack,
            canGoForward = coordinator.canGoForward,
            sideRailPosition = resolved,
            workspaceIndex = try {
                coordinator.workspaceIndex
            } catch (_: Exception) {
                0
            },
            workspaceCount = try {
                coordinator.workspaces.size
            } catch (_: Exception) {
                1
            },
        )
        val entries = tabs.map { tab ->
            DockTabEntry(
                id = tab.id.toString(),
                title = tab.title.ifEmpty {
                    com.flowlynx.browser.storage.SafeNavigationUrl.domainLabel(
                        com.flowlynx.browser.storage.SafeNavigationUrl.produce(tab.currentUrl),
                    ).ifEmpty { getString(R.string.side_rail_new_tab) }
                },
                isSelected = tab.id == activeId,
            )
        }
        val callbacks = DockCallbacks(
            onBack = { onBackClicked() },
            onForward = { onForwardClicked() },
            onBackLongPress = { onBackLongPress() },
            onForwardLongPress = { onForwardLongPress() },
            onUrlClick = {
                try {
                    toolbarFragment.focusUrlInput()
                } catch (_: Exception) {
                }
            },
            onWorkspaceClick = { onWorkspaceClick() },
            onWorkspaceLongPress = { onWorkspaceLongPress() },
            onTabsClick = { onTabsClick() },
            onTabsLongPress = { onTabsLongPress() },
            onMenuClick = { onMenuClick() },
            onTabSelected = { index ->
                // The strip lists visible tabs only; resolve the stable id
                // back to the full workspace index (pending holds shift
                // filtered positions, so the row position is never valid
                // input to switchToTab).
                val tabId = entries.getOrNull(index)?.id ?: return@DockCallbacks
                val fullIndex = workspace.tabs.indexOfFirst { it.id.toString() == tabId }
                if (fullIndex == -1) return@DockCallbacks
                coordinator.switchToTab(fullIndex)
                attachActiveSession()
                refreshToolbar()
            },
            onNewTab = {
                coordinator.createTab()
                attachActiveSession()
                refreshToolbar()
            },
            onPreviousTab = { onPreviousTab() },
            onNextTab = { onNextTab() },
            onPreviousWorkspace = { onPreviousWorkspace() },
            onNextWorkspace = { onNextWorkspace() },
        )
        try {
            compose.setContent {
                val localizedBadge = try {
                    resources.getQuantityString(
                        R.plurals.badge_announcement,
                        tabs.size,
                        tabs.size,
                        workspace.name,
                    )
                } catch (_: Exception) {
                    NavigationDockConfig.badgeAnnouncement(tabs.size, workspace.name)
                }
                SideRail(
                    state = state,
                    tabs = entries,
                    callbacks = callbacks,
                    badgeDescription = localizedBadge,
                )
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Spec 3.6 recovery surfaces: empty emoji/title card, failed-restore
     * card, offline Retry (+ conditional cached), crash RELOAD TAB, and the
     * blocking cert warning. Dock/URL/workspace/close stay live on every
     * surface; one-sheet invariant and ordered Back are untouched.
     */
    private fun refreshRecoveryUi() {
        val tab = coordinator.activeTabOrNull()
        val quality = tab?.recoveryQuality
        val hasSession = tab?.session != null
        // Suspended targets show async Restoring/Reloading treatment (same
        // honest text the switch command posts); resident targets show live
        // loading text only; NONE shows the empty card with URL input.
        val text = if (tab != null && !hasSession &&
            (quality == com.flowlynx.browser.recovery.RecoveryQuality.CHECKPOINT ||
                quality == com.flowlynx.browser.recovery.RecoveryQuality.RELOAD_ONLY)
        ) {
            suspendedTextFor(hasSession, quality)
        } else {
            quality?.let { coordinator.loadingTextFor(it) }
        }
        showRecoveryLoading(text)
        val hasSafe = try {
            com.flowlynx.browser.storage.SafeNavigationUrl.revalidate(
                tab?.currentUrl?.ifEmpty { null },
            ) ?: com.flowlynx.browser.storage.SafeNavigationUrl.revalidate(
                tab?.recoveryFallbackUrl?.ifEmpty { null },
            )
        } catch (_: Exception) {
            null
        } != null
        val surface = com.flowlynx.browser.recovery.ErrorRecovery.selectSurface(
            hasTab = tab != null,
            hasSession = hasSession,
            isOffline = tab?.isOffline == true,
            isCrashed = tab?.isCrashed == true,
            certBlocked = tab?.certBlocked == true,
            restoreFailed = tab?.restoreFailed == true,
            hasSafeUrl = hasSafe,
        )
        when (surface) {
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.EMPTY -> {
                setRecoveryCard(
                    show = true,
                    text = getString(R.string.recovery_empty_emoji_title) + "\n" +
                        getString(R.string.recovery_empty_body),
                    description = getString(R.string.recovery_empty_title),
                    retryLabel = null,
                    showCached = false,
                )
            }
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.FAILED_RESTORE -> {
                // Never claims preserved state; URL input + Close stay usable.
                setRecoveryCard(
                    show = true,
                    text = getString(R.string.recovery_failed_title) + "\n" +
                        getString(R.string.recovery_failed_body),
                    description = getString(R.string.recovery_failed_title),
                    retryLabel = null,
                    showCached = false,
                )
            }
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.OFFLINE -> {
                // Bundled local page is loaded in-engine; Retry reloads the
                // safe destination (only when one resolves), cached only
                // when actually held.
                val offerCached = com.flowlynx.browser.recovery.ErrorRecovery
                    .shouldOfferCachedCopy(tab?.hasCachedCopy == true)
                val retrySafe = com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
                    tab?.currentUrl, tab?.recoveryFallbackUrl,
                )
                setRecoveryCard(
                    show = true,
                    text = getString(R.string.recovery_offline_title) + "\n" +
                        getString(R.string.recovery_offline_body),
                    description = getString(R.string.recovery_offline_title),
                    retryLabel = retrySafe?.let { getString(R.string.recovery_retry) },
                    showCached = offerCached,
                )
            }
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.CRASHED -> {
                // Identity-preserving RELOAD TAB (no second runtime/session),
                // offered only when a safe destination resolves.
                val retrySafe = com.flowlynx.browser.recovery.ErrorRecovery.resolveRetryUrl(
                    tab?.currentUrl, tab?.recoveryFallbackUrl,
                )
                setRecoveryCard(
                    show = true,
                    text = getString(R.string.recovery_crash_title) + "\n" +
                        getString(R.string.recovery_crash_body),
                    description = getString(R.string.recovery_crash_title),
                    retryLabel = retrySafe?.let { getString(R.string.recovery_reload_tab) },
                    showCached = false,
                )
            }
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.CERT_BLOCKED -> {
                // Tonal blocking warning: safe Go Back + explicit unsafe
                // Proceed live in the card; the dialog mirrors them once.
                setRecoveryCard(
                    show = true,
                    text = getString(R.string.recovery_cert_title) + "\n" +
                        getString(R.string.recovery_cert_body),
                    description = getString(R.string.recovery_cert_title),
                    retryLabel = getString(R.string.recovery_cert_go_back),
                    showCached = true,
                    cachedLabel = getString(R.string.recovery_cert_proceed),
                )
                maybeShowCertDialog(tab)
            }
            com.flowlynx.browser.recovery.ErrorRecovery.Surface.LIVE -> {
                setRecoveryCard(show = false)
            }
        }
        // Single dismiss path: leaving the blocked state retires the dialog
        // key, and a showing dialog is dismissed before the key clears so it
        // never leaks over live content.
        if (surface != com.flowlynx.browser.recovery.ErrorRecovery.Surface.CERT_BLOCKED) {
            if (certDialogKey != null) {
                try {
                    certDialog?.dismiss()
                } catch (_: Exception) {
                }
                certDialog = null
                certDialogKey = null
            }
        }
    }

    /** Single writer for the recovery card: copy, contentDescription, buttons. */
    private fun setRecoveryCard(
        show: Boolean,
        text: String = "",
        description: String = "",
        retryLabel: String? = null,
        showCached: Boolean = false,
        cachedLabel: String? = null,
    ) {
        runOnUiThread {
            val card = emptyRecoveryCard ?: return@runOnUiThread
            card.visibility = if (show) android.view.View.VISIBLE else android.view.View.GONE
            if (!show) return@runOnUiThread
            try {
                recoveryText?.text = text
                if (description.isNotEmpty()) recoveryText?.contentDescription = description
            } catch (_: Exception) {
            }
            try {
                val retry = recoveryRetry as? android.widget.Button
                if (retryLabel != null) {
                    retry?.text = retryLabel
                    retry?.contentDescription = retryLabel
                    retry?.tooltipText = retryLabel
                    retry?.visibility = android.view.View.VISIBLE
                } else {
                    retry?.visibility = android.view.View.GONE
                }
            } catch (_: Exception) {
            }
            try {
                val cached = recoveryCached as? android.widget.Button
                val label = cachedLabel ?: try {
                    getString(R.string.recovery_cached)
                } catch (_: Exception) {
                    "View cached version"
                }
                if (showCached) {
                    cached?.text = label
                    cached?.contentDescription = label
                    cached?.tooltipText = label
                    cached?.visibility = android.view.View.VISIBLE
                } else {
                    cached?.visibility = android.view.View.GONE
                }
            } catch (_: Exception) {
            }
        }
    }

    /** Recovery Retry button: offline Retry, crash RELOAD, or cert Go Back. */
    private fun onRecoveryRetryClicked() {
        val tab = try {
            coordinator.activeTabOrNull()
        } catch (_: Exception) {
            null
        } ?: return
        try {
            when {
                tab.certBlocked -> {
                    coordinator.certGoBack(tab.id)
                    attachActiveSession()
                    refreshToolbar()
                }
                tab.isCrashed -> {
                    coordinator.reloadCrashedTab(tab.id)
                    attachActiveSession()
                    refreshToolbar()
                }
                tab.isOffline -> {
                    coordinator.retryOffline(tab.id)
                    attachActiveSession()
                    refreshToolbar()
                }
                tab.loadFailed -> {
                    coordinator.retryDestination(tab.id)
                    attachActiveSession()
                    refreshToolbar()
                }
                else -> {
                    try {
                        toolbarFragment.focusUrlInput()
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    /** Cached button: offline cached copy, or explicit unsafe Proceed on cert. */
    private fun onRecoveryCachedClicked() {
        val tab = try {
            coordinator.activeTabOrNull()
        } catch (_: Exception) {
            null
        } ?: return
        try {
            if (tab.certBlocked) {
                // Engine-unsupported bypass stays blocked with explanation.
                val proceeded = coordinator.certProceed(tab.id)
                if (!proceeded) {
                    try {
                        android.widget.Toast.makeText(
                            this,
                            getString(R.string.recovery_cert_unsupported),
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    } catch (_: Exception) {
                    }
                }
                refreshToolbar()
                return
            }
            if (tab.isOffline) {
                coordinator.openCachedCopy(tab.id)
                attachActiveSession()
                refreshToolbar()
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Blocking cert warning dialog: Go Back (Recommended) is safe and
     * default; Proceed (Unsafe) is explicit and stays blocked with an
     * explanation when the engine cannot bypass. Cancel/dismiss never
     * bypasses TLS. Shown once per blocked tab/generation.
     */
    private fun maybeShowCertDialog(tab: com.flowlynx.browser.tabs.Tab?) {
        if (tab == null) return
        val key = tab.id.toString() + ":" + tab.generation
        if (certDialogKey == key) return
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            // One-sheet invariant: dismiss any open sheet first.
            try {
                visibleSheet()?.dismissAllowingStateLoss()
            } catch (_: Exception) {
            }
            certDialogKey = key
            val domain = try {
                val safe = com.flowlynx.browser.storage.SafeNavigationUrl.produce(tab.currentUrl)
                    ?: com.flowlynx.browser.storage.SafeNavigationUrl.revalidate(tab.recoveryFallbackUrl)
                com.flowlynx.browser.storage.SafeNavigationUrl.domainLabel(safe)
            } catch (_: Exception) {
                ""
            }
            val message = try {
                getString(R.string.recovery_cert_body) +
                    if (domain.isNotEmpty()) "\n$domain" else ""
            } catch (_: Exception) {
                "The site’s certificate could not be verified."
            }
            try {
                certDialog?.dismiss()
            } catch (_: Exception) {
            }
            val dialog = MaterialAlertDialogBuilder(this)
                .setTitle(
                    try {
                        getString(R.string.recovery_cert_title)
                    } catch (_: Exception) {
                        "This connection is not trusted"
                    },
                )
                .setMessage(message)
                .setPositiveButton(
                    try {
                        getString(R.string.recovery_cert_go_back)
                    } catch (_: Exception) {
                        "Go Back (Recommended)"
                    },
                ) { d, _ ->
                    try {
                        coordinator.certGoBack(tab.id)
                    } catch (_: Exception) {
                    }
                    try {
                        d.dismiss()
                    } catch (_: Exception) {
                    }
                    certDialogKey = null
                    certDialog = null
                    attachActiveSession()
                    refreshToolbar()
                }
                .setNegativeButton(
                    try {
                        getString(R.string.recovery_cert_proceed)
                    } catch (_: Exception) {
                        "Proceed (Unsafe)"
                    },
                ) { d, _ ->
                    val proceeded = try {
                        coordinator.certProceed(tab.id)
                    } catch (_: Exception) {
                        false
                    }
                    if (!proceeded) {
                        try {
                            android.widget.Toast.makeText(
                                this,
                                getString(R.string.recovery_cert_unsupported),
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        } catch (_: Exception) {
                        }
                    }
                    // Stays blocked: retain the key exactly like the cancel
                    // path so the dialog does not loop; the card buttons
                    // remain the re-entry point.
                    certDialogKey = key
                    certDialog = null
                    try {
                        d.dismiss()
                    } catch (_: Exception) {
                    }
                    refreshToolbar()
                }
                .setOnCancelListener {
                    try {
                        coordinator.dismissCertWarning(tab.id)
                    } catch (_: Exception) {
                    }
                    // Cancel never bypasses: the block stays and the dialog key
                    // is retained so nothing re-loops; the card remains the
                    // re-entry point.
                    certDialogKey = key
                    certDialog = null
                    refreshToolbar()
                }
                .create()
            certDialog = dialog
            try {
                dialog.show()
            } catch (_: Exception) {
                certDialogKey = null
                certDialog = null
            }
        }
    }

    private fun showRecoveryLoading(text: String?) {
        runOnUiThread {
            val view = recoveryStatus ?: return@runOnUiThread
            if (text.isNullOrEmpty()) {
                view.visibility = android.view.View.GONE
            } else {
                view.text = text
                view.contentDescription = text
                view.visibility = android.view.View.VISIBLE
            }
        }
    }

    private fun showEmptyRecovery(show: Boolean) {
        runOnUiThread {
            val card = emptyRecoveryCard ?: return@runOnUiThread
            card.visibility = if (show) android.view.View.VISIBLE else android.view.View.GONE
        }
    }

    override fun onGoCLicked(url: String) {
        if (!browserActionsReady()) return
        // Empty/whitespace is a silent no-op: no navigation, no session.
        if (url.isBlank()) return
        val resolved = try {
            // Spec 6.1: route through the stored search template. The raw
            // input stays volatile; only the template is durable.
            coordinator.resolveNavigationUrlForInput(url)
        } catch (_: Exception) {
            null
        }
        if (resolved == null) {
            // Router-null: brief local error, stays expanded, no navigation.
            showSubmitError()
            return
        }
        coordinator.navigate(url)
        attachActiveSession()
        refreshToolbar()
    }

    /** Router-null error surface: brief message, editor stays expanded. */
    private fun showSubmitError() {
        // Single surface for the event: the fragment owns the Snackbar so the
        // host never stacks a second banner for the same submit.
        try {
            toolbarFragment.showSubmitError()
        } catch (_: Exception) {
        }
    }

    /**
     * Basic origin dialog from the lock/info target: domain + secure state +
     * Close. No permission toggles (Story 6.3 owns those). Domain only, never
     * the full URL/query.
     */
    override fun onSecurityInfoClicked() {
        if (!browserActionsReady()) return
        showSiteSettings()
    }

    override fun onSecurityStateChanged(isSecure: Boolean?) {
        runOnUiThread {
            try {
                toolbarFragment.updateSecurityState(isSecure)
            } catch (_: Exception) {
            }
        }
    }

    private fun isPermissionGranted(permission: String): Boolean {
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

    /**
     * Spec 6.3 native prompt: one surface names origin + capability with Deny
     * and Allow-while-using-app. Stored ALLOW skips the dialog (OS check
     * only); otherwise the dialog gates the OS flow. Cancel preserves prior
     * state (no write). Exactly one response per request.
     */
    private fun showSitePermissionPrompt(
        request: FlowlynxApp.PermissionPromptRequest,
        respond: (FlowlynxApp.PromptChoice) -> Unit,
    ) {
        runOnUiThread {
            if (isFinishing || isDestroyed || !coordinator.ownsUi(this) ||
                !coordinator.isPermissionRequestCurrent(request) || permissionDialogRequest != null ||
                coordinator.osPermissionHandoff != null) {
                respond(FlowlynxApp.PromptChoice.CANCEL)
                return@runOnUiThread
            }
            val needed = SitePermissions.osPermissionsFor(request.capabilities)
            fun allowAfterOsCheck() {
                if (!coordinator.isPermissionRequestCurrent(request)) {
                    respond(FlowlynxApp.PromptChoice.CANCEL)
                    return
                }
                val missing = needed.filterNot(::isPermissionGranted).toMutableList()
                if (missing.isEmpty()) {
                    respond(FlowlynxApp.PromptChoice.ALLOW)
                    return
                }
                // Android 12+ requires coarse and fine to be requested together.
                if ("android.permission.ACCESS_FINE_LOCATION" in missing) {
                    missing.add("android.permission.ACCESS_COARSE_LOCATION")
                }
                if (!coordinator.reserveOsPermissionHandoff(request, respond)) {
                    respond(FlowlynxApp.PromptChoice.CANCEL)
                    return
                }
                ownedOsPermissionHandoff = coordinator.osPermissionHandoff
                try {
                    osPermissionLauncher.launch(missing.toTypedArray())
                } catch (_: Exception) {
                    coordinator.drainOsPermissionHandoff()
                    ownedOsPermissionHandoff = null
                    rotateOsPermissionLauncher()
                    respond(FlowlynxApp.PromptChoice.CANCEL)
                }
            }
            if (request.storedAllow) {
                allowAfterOsCheck()
                return@runOnUiThread
            }
            val label = SitePermissions.capabilityLabel(request.capabilities)
            permissionDialogRequest = request
            try {
                val dialog = MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.permission_prompt_title, request.origin, label))
                    .setMessage(getString(R.string.permission_prompt_body, request.origin, label))
                    .setNegativeButton(getString(R.string.permission_deny)) { _, _ ->
                        respond(FlowlynxApp.PromptChoice.DENY)
                    }
                    .setPositiveButton(getString(R.string.permission_allow_while_using)) { _, _ ->
                        allowAfterOsCheck()
                    }
                    .setOnCancelListener {
                        if (request.state.shouldCancelOnNativeDismiss()) respond(FlowlynxApp.PromptChoice.CANCEL)
                    }
                    .setOnDismissListener {
                        if (permissionDialogRequest?.state === request.state) {
                            permissionDialogRequest = null
                            permissionDialog = null
                        }
                        // Positive-button dismissal during handoff belongs to Android now.
                        if (request.state.shouldCancelOnNativeDismiss()) respond(FlowlynxApp.PromptChoice.CANCEL)
                    }
                    .create()
                permissionDialog = dialog
                dialog.show()
            } catch (_: Exception) {
                permissionDialogRequest = null
                permissionDialog = null
                respond(FlowlynxApp.PromptChoice.CANCEL)
            }
        }
    }

    /**
     * Spec 6.3 Site Settings from the lock icon: truthful security state plus
     * Allow/Block/Reset per capability for the current origin. Reset returns
     * to Ask; Block/Reset revocation stops active access via
     * [FlowlynxApp.setSitePermission]. Cancel changes nothing.
     */
    private fun showSiteSettings() {
        if (siteSettingsDialogShown) return
        val tab = try {
            coordinator.activeTabOrNull()
        } catch (_: Exception) {
            null
        }
        val current = try {
            tab?.currentUrl ?: ""
        } catch (_: Exception) {
            ""
        }
        val origin = SafeNavigationUrl.originOf(current)
        val workspace = try {
            coordinator.activeWorkspace()
        } catch (_: Exception) {
            null
        } ?: return
        siteSettingsDialogShown = true
        lifecycleScope.launch {
            val workspaceId = workspace.id.toString()
            val isPrivate = workspace.isPrivate || tab?.isPrivate == true
            val initial: Map<SitePermissions.Capability, SitePermissions.Decision> = try {
                coordinator.siteDecisionsFor(workspaceId, origin, isPrivate)
            } catch (_: Exception) {
                emptyMap()
            }
            if (isFinishing || isDestroyed) {
                siteSettingsDialogShown = false
                return@launch
            }
            val secure = try {
                tab?.isSecure
            } catch (_: Exception) {
                null
            }
            val engineSecure = secure
                ?: com.flowlynx.browser.toolbar.UrlPill.lockStateFor(current, tab?.isSecure).let {
                    when (it) {
                        com.flowlynx.browser.toolbar.UrlPill.LockState.SECURE -> true
                        com.flowlynx.browser.toolbar.UrlPill.LockState.NOT_SECURE -> false
                        else -> null
                    }
                }
            val securityLabel = when {
                origin == null -> getString(R.string.origin_dialog_no_site)
                engineSecure == true -> getString(R.string.origin_dialog_secure)
                engineSecure == false -> getString(R.string.origin_dialog_not_secure)
                else -> getString(R.string.origin_dialog_no_site)
            }
            val titleOrigin = origin ?: getString(R.string.origin_dialog_no_site)
            val pending = initial.toMutableMap()
            var settingsDialog: androidx.appcompat.app.AlertDialog? = null
            val composeView = ComposeView(this@MainActivity).apply {
                setContent {
                    var states by androidx.compose.runtime.remember {
                        androidx.compose.runtime.mutableStateOf<Map<SitePermissions.Capability, SitePermissions.Decision?>>(pending.toMap())
                    }
                    SiteSettingsRow(
                        securityLabel = "$titleOrigin — $securityLabel",
                        states = states,
                        onDecision = { capability, decision ->
                            if (origin == null) return@SiteSettingsRow
                            if (decision == null) pending.remove(capability) else pending[capability] = decision
                            states = pending.toMap()
                            lifecycleScope.launch {
                                runCatching {
                                    coordinator.setSitePermission(
                                        workspaceId, origin, capability, decision, tab?.id, isPrivate,
                                    )
                                }
                            }
                        },
                        actionsEnabled = origin != null,
                    )
                }
            }
            settingsDialog = MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(getString(R.string.site_settings_title))
                .setView(composeView)
                .setPositiveButton(getString(R.string.site_settings_done), null)
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener {
                    siteSettingsDialogShown = false
                    try {
                        composeView.disposeComposition()
                    } catch (_: Exception) {
                    }
                }
                .create()
            settingsDialog?.show()
        }
    }

    override fun onBackClicked() {
        if (!browserActionsReady()) return
        // Tap navigates once only when delegate-derived state allows; the
        // buttons stay disabled otherwise via updateNavigationEnabled.
        try {
            if (coordinator.canGoBack) coordinator.goBack()
        } catch (_: Exception) {
        }
    }

    override fun onForwardClicked() {
        if (!browserActionsReady()) return
        try {
            if (coordinator.canGoForward) coordinator.goForward()
        } catch (_: Exception) {
        }
    }

    /**
     * Spec 3.4 long-press: one chronological history sheet for the active
     * tab; entries navigate the same session via delta-stepped
     * goBack/goForward and focus returns to the invoker on dismissal.
     */
    override fun onBackLongPress() {
        if (!browserActionsReady()) return
        showHistorySheet(R.id.btn_back)
    }

    override fun onForwardLongPress() {
        if (!browserActionsReady()) return
        showHistorySheet(R.id.btn_forward)
    }

    private fun showHistorySheet(invokerViewId: Int) {
        // Record the invoker before anything fallible: every exit path below
        // must return focus to the control that opened the sheet.
        historyInvokerViewId = invokerViewId
        val tab = try {
            coordinator.activeTabOrNull()
        } catch (_: Exception) {
            null
        } ?: return
        val tabId = tab.id
        val snapshot = try {
            coordinator.historyEntriesFor(tabId)
        } catch (_: Exception) {
            return
        }
        val sheet = HistorySheet.newInstance(snapshot).apply {
            onEntrySelected = entry@{ index ->
                // Navigate from the shown snapshot's position (never
                // re-parsed), so selection cannot drift from the sheet.
                val target = snapshot.entries.getOrNull(index) ?: run {
                    focusHistoryInvoker()
                    return@entry
                }
                try {
                    coordinator.goToHistoryIndex(tabId, snapshot, index)
                } catch (_: Exception) {
                }
                focusHistoryInvoker()
                // Recovery-state announcement: identity of the landed entry.
                try {
                    val label = target.domain.ifEmpty { getString(R.string.side_rail_new_tab) }
                    announceForToolbar(
                        getString(R.string.history_sheet_entry_desc, label),
                    )
                } catch (_: Exception) {
                }
            }
            onDismissed = { focusHistoryInvoker() }
        }
        showSingleSheet(sheet, "HistorySheet")
    }

    override fun onMenuClick() {
        if (!browserActionsReady()) return
        showOverflowMenu()
    }

    /**
     * Workspace pill long-press: fast switcher built on the existing
     * workspace command layer (same labels as the manager sheet, no fork).
     * Tap (onWorkspaceClick) still opens the full manager.
     */
    override fun onWorkspaceLongPress() {
        if (!browserActionsReady()) return
        val names = coordinator.workspaces.map { "${it.emoji} ${it.name}" }.toTypedArray()
        if (names.isEmpty()) {
            onWorkspaceClick()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.workspace_fast_switcher_title))
            .setSingleChoiceItems(names, coordinator.workspaceIndex) { dialog, which ->
                dialog.dismiss()
                if (which != coordinator.workspaceIndex) {
                    coordinator.switchToWorkspace(which)
                    attachActiveSession()
                    refreshToolbar()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * Spec 3.3 region-locked gesture routing. Scrub/switch release reuse the
     * existing switch commands with full-index resolution, deactivate-before-
     * activate attach, and toolbar refresh; TalkBack single actions invoke the
     * same commands with identity/state announcements.
     */

    /** Visible (non-retired) tabs of the active workspace, in order. */
    private fun visibleWorkspaceTabs(): List<com.flowlynx.browser.tabs.Tab> {
        return try {
            coordinator.activeWorkspace().tabs.filterNot { it.pendingDelete || it.pendingDismiss }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Full workspace indices of the visible tabs, in order. */
    private fun visibleFullIndices(): List<Int> {
        return try {
            val tabs = coordinator.activeWorkspace().tabs
            tabs.indices.filter { i -> !tabs[i].pendingDelete && !tabs[i].pendingDismiss }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Volatile scrub preview: tab title when present, else domain-only via
     * the pill domain policy (never the full URL/query). RAM-only, never
     * persisted.
     */
    override fun scrubPreviewLabel(stepsFromStart: Int): String? {
        return try {
            val workspace = coordinator.activeWorkspace()
            val targetFull = DockGestures.scrubFullIndex(
                visibleFullIndices(),
                workspace.activeTabIndex,
                stepsFromStart,
            ) ?: return null
            val tab = workspace.tabs.getOrNull(targetFull) ?: return null
            tab.title.ifBlank {
                com.flowlynx.browser.toolbar.UrlPill.scrubPreviewLabelFor(tab.currentUrl)
            }.ifBlank { getString(R.string.side_rail_new_tab) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Scrub release: activate the previewed tab exactly once. Cancel and
     * return-to-start restore with no activation (the pill text is never
     * mutated during scrub; the preview is a separate volatile view).
     */
    override fun onPillScrubCommit(stepsFromStart: Int) {
        if (!browserActionsReady()) return
        try {
            val workspace = coordinator.activeWorkspace()
            if (!DockGestures.shouldCommitScrub(
                    stepsFromStart,
                    cancelled = false,
                    visibleWorkspaceTabs().size,
                )
            ) {
                return
            }
            val targetFull = DockGestures.scrubFullIndex(
                visibleFullIndices(),
                workspace.activeTabIndex,
                stepsFromStart,
            ) ?: return
            if (targetFull == workspace.activeTabIndex) return
            coordinator.switchToTab(targetFull)
            attachActiveSession()
            refreshToolbar()
            announceTabSwitch(targetFull)
        } catch (_: Exception) {
        }
    }

    override fun onPillScrubCancel() {
        if (!browserActionsReady()) return
        // No-op by contract: nothing activated, nothing to restore.
    }

    /**
     * Outer-dock release: one adjacent workspace in order. Boundary/cancel
     * performs no switch (and no haptic); a real switch posts selection and
     * chrome on the synchronous path with a CONFIRM haptic. Suspended
     * targets show the same async recovery treatment as the manager switch.
     */
    override fun onWorkspaceSwipe(direction: Int) {
        if (!browserActionsReady()) return
        try {
            val target = DockGestures.adjacentWorkspaceIndex(
                coordinator.workspaceIndex,
                direction,
                coordinator.workspaces.size,
            ) ?: return
            coordinator.switchToWorkspace(target)
            attachActiveSession()
            refreshToolbar()
            try {
                toolbarFragment.playConfirmHaptic()
            } catch (_: Exception) {
            }
            announceWorkspaceSwitch(target)
        } catch (_: Exception) {
        }
    }

    /**
     * Upward dock/badge swipe: route to the existing tab-selection surface.
     * The axis lock guarantees no horizontal action commits with it.
     */
    override fun onDockSwipeUp() {
        if (!browserActionsReady()) return
        onTabsClick()
    }

    /** TalkBack/keyboard single actions: same commands, same announcements. */
    override fun onPreviousTab() {
        if (!browserActionsReady()) return
        onPillScrubCommit(-1)
    }

    override fun onNextTab() {
        if (!browserActionsReady()) return
        onPillScrubCommit(1)
    }

    override fun onPreviousWorkspace() {
        if (!browserActionsReady()) return
        onWorkspaceSwipe(-1)
    }

    override fun onNextWorkspace() {
        if (!browserActionsReady()) return
        onWorkspaceSwipe(1)
    }

    private fun announceForToolbar(text: String) {
        try {
            findViewById<View>(android.R.id.content)?.announceForAccessibility(text)
        } catch (_: Exception) {
        }
    }

    /** Identity/state announcement: "Tab N of M, title/domain". */
    private fun announceTabSwitch(fullIndex: Int) {
        try {
            val visibleFull = visibleFullIndices()
            val position = visibleFull.indexOf(fullIndex)
            if (position < 0) return
            val tab = coordinator.activeWorkspace().tabs.getOrNull(fullIndex) ?: return
            val label = tab.title.ifBlank {
                com.flowlynx.browser.toolbar.UrlPill.scrubPreviewLabelFor(tab.currentUrl)
            }.ifBlank { getString(R.string.side_rail_new_tab) }
            announceForToolbar(getString(R.string.announce_tab, position + 1, visibleFull.size, label))
        } catch (_: Exception) {
        }
    }

    /** Identity/state announcement: workspace name with order position. */
    private fun announceWorkspaceSwitch(index: Int) {
        try {
            val workspaces = coordinator.workspaces
            val target = workspaces.getOrNull(index) ?: return
            val name = target.name.ifBlank { getString(R.string.desc_workspace) }
            announceForToolbar(getString(R.string.announce_workspace, name, index + 1, workspaces.size))
        } catch (_: Exception) {
        }
    }

    /**
     * Tab badge long-press: New Tab / New Private Workspace / Close All Tabs.
     * Tap (onTabsClick) still opens the existing tab selection controls.
     */
    override fun onTabsLongPress() {
        if (!browserActionsReady()) return
        val items = arrayOf(
            getString(R.string.badge_menu_new_tab),
            getString(R.string.badge_menu_new_private),
            getString(R.string.badge_menu_close_all),
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.badge_menu_title))
            .setItems(items) { dialog, which ->
                dialog.dismiss()
                when (which) {
                    0 -> {
                        coordinator.createTab()
                        attachActiveSession()
                        refreshToolbar()
                    }
                    1 -> {
                        try {
                            coordinator.createPrivateWorkspace()
                        } catch (e: Exception) {
                            val msg = e.message?.takeIf { it.isNotBlank() }
                                ?: "Could not create workspace."
                            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                        }
                        attachActiveSession()
                        refreshToolbar()
                    }
                    else -> {
                        val activeSession = coordinator.activeTabOrNull()?.session
                        coordinator.closeAllTabs()
                        if (activeSession != null) {
                            try {
                                if (geckoView.session === activeSession) geckoView.releaseSession()
                            } catch (_: Exception) {
                            }
                        }
                        attachActiveSession()
                        refreshToolbar()
                    }
                }
            }
            .show()
    }

    /**
     * Overflow menu: `Move Tab to Workspace…`, `Sidebar position`, the
     * resident-pool override, external-link routing mode, Inbox
     * designation, plus the Extensions entry. One dialog, no stacked
     * modals; destination pickers open only after this dialog dismisses.
     *
     * Spec 6.2: the Desktop site entry carries a check mark matching the
     * active tab's actual mode and opens the Desktop settings surface.
     */
    private fun showOverflowMenu() {
        val desktopChecked = try {
            coordinator.activeTabOrNull()?.desktopSite == true
        } catch (_: Exception) {
            false
        }
        val desktopLabel = if (desktopChecked) "✓ Desktop site" else "Desktop site"
        val items = arrayOf(
            getString(R.string.overflow_move_tab),
            getString(R.string.overflow_sidebar_position),
            "Resident sessions",
            "Search provider",
            desktopLabel,
            getString(R.string.external_routing_title),
            getString(R.string.external_inbox_title),
            getString(R.string.clear_browsing_data_title),
            getString(R.string.extensions_title),
        )
        MaterialAlertDialogBuilder(this)
            .setTitle("Menu")
            .setItems(items) { dialog, which ->
                dialog.dismiss()
                when (which) {
                    0 -> showMoveForActiveTab()
                    1 -> showSideRailPositionPicker()
                    2 -> showPoolSettings()
                    3 -> showSearchSettings()
                    4 -> showDesktopSettings()
                    5 -> showRoutingModePicker()
                    6 -> showInboxPicker()
                    7 -> showClearBrowsingDataSettings()
                    else -> showExtensionsDialog()
                }
            }
            .show()
    }

    /** Spec 3.5 routing-mode picker: Active / Inbox / Prompt, sanitized on write. */
    private fun showRoutingModePicker() {
        val prefs = coordinator.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val stored = try {
                prefs.externalIntentRouting.first()
            } catch (_: Exception) {
                AppPreferences.DEFAULT_EXTERNAL_INTENT_ROUTING
            }
            if (isFinishing || isDestroyed) return@launch
            val sanitized = AppPreferences.sanitizeExternalRouting(stored)
            val options = arrayOf(
                getString(R.string.external_routing_active),
                getString(R.string.external_routing_inbox),
                getString(R.string.external_routing_prompt),
            )
            val modes = arrayOf(
                AppPreferences.ROUTING_ACTIVE_WORKSPACE,
                AppPreferences.ROUTING_DEFAULT_INBOX,
                AppPreferences.ROUTING_PROMPT,
            )
            val checked = modes.indexOf(sanitized).takeIf { it >= 0 } ?: 0
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(getString(R.string.external_routing_title))
                .setSingleChoiceItems(options, checked) { dialog, which ->
                    dialog.dismiss()
                    val next = modes.getOrNull(which) ?: AppPreferences.ROUTING_ACTIVE_WORKSPACE
                    lifecycleScope.launch {
                        runCatching { prefs.setExternalIntentRouting(next) }
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    /**
     * Spec 3.5 Inbox designation picker: standard workspaces only plus a
     * clear entry. Private IDs never persist (standard-only list with the
     * guarded writer).
     */
    private fun showInboxPicker() {
        val prefs = coordinator.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            val standards = try {
                coordinator.workspaces.filterNot { it.isPrivate }
            } catch (_: Exception) {
                emptyList()
            }
            val current = try {
                prefs.defaultInboxWorkspaceId.first()
            } catch (_: Exception) {
                null
            }
            if (isFinishing || isDestroyed) return@launch
            val noneLabel = try {
                getString(R.string.external_inbox_none)
            } catch (_: Exception) {
                "No Inbox"
            }
            val options = mutableListOf(noneLabel)
            val ids = mutableListOf<String?>(null)
            for (ws in standards) {
                val emoji = ws.emoji.ifEmpty { "•" }
                val name = ws.name.ifEmpty { getString(R.string.desc_workspace) }
                options.add("$emoji $name")
                ids.add(ws.id.toString())
            }
            val checked = ids.indexOf(current).takeIf { it >= 0 } ?: 0
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(getString(R.string.external_inbox_title))
                .setSingleChoiceItems(options.toTypedArray(), checked) { dialog, which ->
                    dialog.dismiss()
                    val next = ids.getOrNull(which)
                    lifecycleScope.launch {
                        // Standard-only by construction; guarded writer keeps
                        // private IDs out even if the list ever drifts.
                        runCatching { prefs.setDefaultInboxWorkspaceId(next, isPrivate = false) }
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    /**
     * Global LEFT/RIGHT sidebar anchor (wide viewports) reusing the
     * single-choice dialog pattern. Persists via
     * [AppPreferences.setSideRailPosition]; absent value keeps the
     * leading-edge default.
     */
    private fun showSideRailPositionPicker() {
        val prefs = coordinator.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        val options = arrayOf(
            getString(R.string.side_rail_position_left),
            getString(R.string.side_rail_position_right),
        )
        val current = NavigationDockConfig.resolveSideRailPosition(storedSideRail, isRtlLayout())
        val checked = if (current == AppPreferences.SIDE_RAIL_RIGHT) 1 else 0
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.overflow_sidebar_position))
            .setSingleChoiceItems(options, checked) { dialog, which ->
                dialog.dismiss()
                val next = if (which == 1) {
                    AppPreferences.SIDE_RAIL_RIGHT
                } else {
                    AppPreferences.SIDE_RAIL_LEFT
                }
                lifecycleScope.launch {
                    runCatching { prefs.setSideRailPosition(next) }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Move picker for the active tab (single-surface, source unchanged until confirm). */
    private fun showMoveForActiveTab() {
        val workspace = try {
            coordinator.activeWorkspace()
        } catch (_: Exception) {
            return
        }
        val tab = try {
            workspace.activeTabOrNull()
        } catch (_: Exception) {
            null
        } ?: return
        showMovePicker(listOf(tab.id), moveLabelFor(tab))
    }

    /** Domain-only source label; titles can carry queries/PII, so never use them. */
    private fun moveLabelFor(tab: com.flowlynx.browser.tabs.Tab): String {
        val safe = com.flowlynx.browser.storage.SafeNavigationUrl.produce(tab.currentUrl)
            ?: com.flowlynx.browser.storage.SafeNavigationUrl.revalidate(
                tab.recoveryFallbackUrl.ifEmpty { null },
            )
        val domain = com.flowlynx.browser.storage.SafeNavigationUrl.domainLabel(safe)
        return domain.ifEmpty { "New Tab" }
    }

    /**
     * Single-surface Move destination picker with the account/reset notice
     * and Cancel/Move in the same sheet. Batch ids serialize per tab with a
     * count-only summary (no browsing data).
     */
    private fun showMovePicker(sourceTabIds: List<java.util.UUID>, sourceLabel: String) {
        val firstId = sourceTabIds.firstOrNull() ?: return
        // Resolve the true owner workspace of the first tab, not the active
        // workspace: cross-workspace entries must keep their own privacy class.
        val ownerWorkspace = coordinator.workspaces
            .firstOrNull { ws -> ws.tabs.any { it.id == firstId } }
            ?: try {
                coordinator.activeWorkspace()
            } catch (_: Exception) {
                return
            }
        val sourceTab = ownerWorkspace.tabs.firstOrNull { it.id == firstId } ?: return
        val sourceIsPrivate = sourceTab.isPrivate || ownerWorkspace.isPrivate
        val rows = com.flowlynx.browser.workspaces.MoveDestinationSheet.rowsFor(
            workspaces = coordinator.workspaces,
            sourceWorkspaceId = ownerWorkspace.id.toString(),
            sourceIsPrivate = sourceIsPrivate,
            sourceUrl = sourceTab.currentUrl,
        )
        val sheet = com.flowlynx.browser.workspaces.MoveDestinationSheet(
            sourceLabel = sourceLabel,
            destinations = rows,
            onConfirm = { destId ->
                val destUuid = try {
                    java.util.UUID.fromString(destId)
                } catch (_: Exception) {
                    null
                } ?: return@MoveDestinationSheet
                // Confirm-time revalidation: source may have navigated or been
                // retired while the picker was open; never commit stale state.
                val liveOwner = coordinator.workspaces
                    .firstOrNull { ws -> ws.tabs.any { it.id == firstId } }
                    ?: return@MoveDestinationSheet
                val liveTab = liveOwner.tabs.firstOrNull { it.id == firstId }
                    ?: return@MoveDestinationSheet
                val dest = coordinator.workspaces.firstOrNull { it.id == destUuid }
                    ?: return@MoveDestinationSheet
                val safe = com.flowlynx.browser.storage.SafeNavigationUrl
                    .produce(liveTab.currentUrl)
                val blockReason = com.flowlynx.browser.workspaces.WorkspaceManager.moveBlockReason(
                    sameWorkspace = liveOwner.id == dest.id,
                    sourceIsPrivate = liveTab.isPrivate || liveOwner.isPrivate,
                    destIsPrivate = dest.isPrivate,
                    hasSafeUrl = safe != null,
                )
                if (blockReason != null) {
                    try {
                        Toast.makeText(this, blockReason, Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                    }
                    return@MoveDestinationSheet
                }
                lifecycleScope.launch {
                    val outcome = try {
                        coordinator.moveTabsToWorkspace(sourceTabIds, destUuid)
                    } catch (_: Exception) {
                        FlowlynxApp.MoveOutcome(0, sourceTabIds.size)
                    }
                    attachActiveSession()
                    refreshToolbar()
                    val summary = com.flowlynx.browser.workspaces.WorkspaceManager
                        .batchMoveSummary(outcome.succeeded, outcome.failed)
                    try {
                        Toast.makeText(this@MainActivity, summary, Toast.LENGTH_SHORT).show()
                    } catch (_: Exception) {
                    }
                }
            },
        )
        showSingleSheet(sheet, "MoveDestinationSheet")
    }

    /** Overflow menu entry: downward-only resident-pool override (UX-DR25). */
    private fun showPoolSettings() {
        if (poolDialogShown) return
        val app = coordinator
        val prefs = app.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        poolDialogShown = true
        lifecycleScope.launch {
            val stored = try {
                prefs.maxActiveSessions.first()
            } catch (_: Exception) {
                AppPreferences.DEFAULT_MAX_ACTIVE_SESSIONS
            }
            val tier = app.deviceTier
            val latched = app.pressureLatched
            val composeView = ComposeView(this@MainActivity).apply {
                setContent {
                    // Stateful so the radio recomposes immediately on write
                    // without waiting for the DataStore flow round-trip.
                    var current by remember(stored) { mutableStateOf(stored) }
                    PoolSettingsRow(
                        storedOverride = current,
                        deviceTier = tier,
                        pressureLatched = latched,
                        onOverrideChange = { next ->
                            current = next
                            lifecycleScope.launch {
                                runCatching { prefs.setMaxActiveSessions(next) }
                            }
                        },
                    )
                }
            }
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle("Resident sessions")
                .setView(composeView)
                .setPositiveButton("Done", null)
                .setOnDismissListener {
                    poolDialogShown = false
                    try {
                        composeView.disposeComposition()
                    } catch (_: Exception) {
                    }
                }
                .show()
        }
    }

    /**
     * Spec 6.1 search-provider dialog: DuckDuckGo (default), Startpage,
     * Google, SearXNG endpoint, or one custom template. Writes happen only on
     * Save through the guarded [AppPreferences.setDefaultSearchEngineUrl];
     * invalid input shows an inline error and never persists, and Cancel
     * preserves the prior valid choice. Raw queries never pass through here.
     */
    private fun showSearchSettings() {
        if (searchDialogShown) return
        val prefs = coordinator.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        searchDialogShown = true
        lifecycleScope.launch {
            val stored = try {
                prefs.defaultSearchEngineUrl.first()
            } catch (_: Exception) {
                AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE
            }
            if (isFinishing || isDestroyed) {
                searchDialogShown = false
                return@launch
            }
            var pending = AppPreferences.resolveSearchTemplate(stored)
            var searchValid = true
            var searchDialog: androidx.appcompat.app.AlertDialog? = null
            val composeView = ComposeView(this@MainActivity).apply {
                setContent {
                    SearchSettingsRow(
                        initialTemplate = stored,
                        onPendingChange = { pending = it },
                        onValidityChange = { valid ->
                            searchValid = valid
                            try {
                                searchDialog?.getButton(
                                    androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE,
                                )?.isEnabled = valid
                            } catch (_: Exception) {
                            }
                        },
                    )
                }
            }
            searchDialog = MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle("Search provider")
                .setView(composeView)
                .setPositiveButton("Save") { _, _ ->
                    val toSave = pending
                    lifecycleScope.launch {
                        runCatching { prefs.setDefaultSearchEngineUrl(toSave) }
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener {
                    searchDialogShown = false
                    searchDialog = null
                    try {
                        composeView.disposeComposition()
                    } catch (_: Exception) {
                    }
                }
                .create()
            // Save starts enabled (the opening selection is always a valid
            // template) and tracks field validity above, so an invalid
            // visible field can never be saved.
            searchDialog?.setOnShowListener {
                try {
                    searchDialog?.getButton(
                        androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE,
                    )?.isEnabled = searchValid
                } catch (_: Exception) {
                }
            }
            searchDialog?.show()
        }
    }

    /**
     * Spec 6.2 Desktop Site dialog: per-tab toggle (checked reflects the
     * active tab's actual mode) plus the global default for new tabs.
     * Both values stay pending until Save; Cancel preserves prior state.
     * Save writes the default via [AppPreferences.setDesktopSiteDefault] and
     * applies a changed per-tab mode (session rebuild + reload), then
     * rebinds the view to the rebuilt session.
     */
    private fun showDesktopSettings() {
        if (desktopDialogShown) return
        val prefs = coordinator.appPreferences
        if (prefs == null) {
            Toast.makeText(this, "Settings unavailable right now.", Toast.LENGTH_SHORT).show()
            return
        }
        desktopDialogShown = true
        lifecycleScope.launch {
            val stored = try {
                prefs.desktopSiteDefault.first()
            } catch (_: Exception) {
                AppPreferences.DEFAULT_DESKTOP_SITE
            }
            val openedTab = try {
                coordinator.activeTabOrNull()
            } catch (_: Exception) {
                null
            }
            if (isFinishing || isDestroyed) {
                desktopDialogShown = false
                return@launch
            }
            val openedTabId = openedTab?.id
            var pendingDefault = stored
            var pendingTabMode = openedTab?.desktopSite == true
            var desktopDialog: androidx.appcompat.app.AlertDialog? = null
            val composeView = ComposeView(this@MainActivity).apply {
                setContent {
                    // Stateful so the switches recompose immediately while
                    // the pending values below gate the Save-time writes.
                    var tabMode by remember { mutableStateOf(pendingTabMode) }
                    var defaultMode by remember { mutableStateOf(pendingDefault) }
                    DesktopSettingsRow(
                        tabDesktopSite = tabMode,
                        onTabDesktopSiteChange = { next ->
                            tabMode = next
                            pendingTabMode = next
                        },
                        desktopDefault = defaultMode,
                        onDesktopDefaultChange = { next ->
                            defaultMode = next
                            pendingDefault = next
                        },
                        tabAvailable = openedTab != null,
                    )
                }
            }
            desktopDialog = MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle("Desktop site")
                .setView(composeView)
                .setPositiveButton("Save") { _, _ ->
                    val toSaveDefault = pendingDefault
                    val toApplyTab = pendingTabMode
                    lifecycleScope.launch {
                        // Spec 6.2: refresh the volatile default cache on a
                        // confirmed write so sessions built right after Save
                        // see it without waiting for the collector round-trip.
                        if (runCatching { prefs.setDesktopSiteDefault(toSaveDefault) }.isSuccess) {
                            coordinator.updateDesktopSiteDefaultCache(toSaveDefault)
                        }
                    }
                    // Apply a changed per-tab mode to the dialog-opened tab
                    // by id: a mid-dialog tab switch never inherits it, and
                    // the opened tab never silently drops it. The view
                    // rebinds only when that tab is still foreground.
                    val targetId = openedTabId
                    if (targetId != null) {
                        val applied = runCatching {
                            coordinator.setTabDesktopSiteById(targetId, toApplyTab)
                        }.getOrDefault(false)
                        if (applied) {
                            val foreground = try {
                                coordinator.activeTabOrNull()
                            } catch (_: Exception) {
                                null
                            }
                            if (foreground?.id == targetId) attachActiveSession()
                            refreshToolbar()
                        }
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener {
                    desktopDialogShown = false
                    desktopDialog = null
                    try {
                        composeView.disposeComposition()
                    } catch (_: Exception) {
                    }
                }
                .create()
            desktopDialog?.show()
        }
    }

    /**
     * Spec 6.4 Clear Browsing Data selection dialog: category checkboxes
     * plus Active/All scope with a live effects preview. The selection stays
     * pending until Continue; Cancel writes nothing and preserves prior
     * state. Continue opens the effects confirmation (never stacked: this
     * dialog dismisses first).
     */
    private fun showClearBrowsingDataSettings() {
        if (clearBrowsingDataDialogShown) return
        clearBrowsingDataDialogShown = true
        coordinator.notifyToolbarState()
        val activeName = try {
            coordinator.activeWorkspace().name
        } catch (_: Exception) {
            null
        }
        var pendingCategories: Set<BrowsingDataPurge.Category> = emptySet()
        var pendingScope: BrowsingDataPurge.Scope = BrowsingDataPurge.Scope.ACTIVE_WORKSPACE
        var selectDialog: androidx.appcompat.app.AlertDialog? = null
        val composeView = ComposeView(this@MainActivity).apply {
            setContent {
                // Stateful so checkboxes/radios recompose immediately while
                // the pending values below gate the Confirm-time purge.
                var selected by remember { mutableStateOf(pendingCategories) }
                var scope by remember { mutableStateOf(pendingScope) }
                val capability by coordinator.purgeCapability.collectAsState()
                val supported = BrowsingDataPurge.isSelectionCommittable(
                    BrowsingDataPurge.Selection(selected, scope), capability.privateWorkspaceOpen, capability.privateGlobalVerified)
                SideEffect {
                    selectDialog?.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)?.isEnabled = supported
                }
                ClearBrowsingDataRow(
                    selected = selected,
                    scope = scope,
                    activeWorkspaceName = activeName,
                    onSelectionChange = { categories, nextScope ->
                        selected = categories
                        scope = nextScope
                        pendingCategories = categories
                        pendingScope = nextScope
                    },
                    capability = capability,
                )
            }
        }
        selectDialog = MaterialAlertDialogBuilder(this@MainActivity)
            .setTitle(getString(R.string.clear_browsing_data_title))
            .setView(composeView)
            .setPositiveButton(getString(R.string.clear_browsing_data_continue)) { _, _ ->
                showClearBrowsingDataConfirm(pendingCategories, pendingScope)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener {
                clearBrowsingDataDialogShown = false
                selectDialog = null
                try {
                    composeView.disposeComposition()
                } catch (_: Exception) {
                }
            }
            .create()
        // Continue starts disabled (no category checked: Cancel/no-op) and
        // tracks checkbox validity above, so an empty selection is never run.
        selectDialog?.setOnShowListener {
            try {
                selectDialog?.getButton(
                    androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE,
                )?.isEnabled = false
            } catch (_: Exception) {
            }
        }
        selectDialog?.show()
    }

    /**
     * Spec 6.4 purge confirmation: lists the chosen effects for the pending
     * selection. Confirm runs the fenced coordinator purge; Cancel changes
     * nothing. Failures offer retry and never claim completion.
     */
    private fun showClearBrowsingDataConfirm(
        categories: Set<BrowsingDataPurge.Category>,
        scope: BrowsingDataPurge.Scope,
    ) {
        if (categories.isEmpty()) return
        if (isFinishing || isDestroyed) return
        val operation = try { coordinator.confirmBrowsingDataPurge(categories, scope) } catch (_: Exception) { return }
        val activeName = (operation.target as? BrowsingDataPurge.Target.Workspace)?.let { target ->
            coordinator.workspaces.firstOrNull { it.id == target.id }?.name
        }
        val effects = BrowsingDataPurge.confirmationEffects(
            BrowsingDataPurge.Selection(categories, scope),
            activeName,
        )
        MaterialAlertDialogBuilder(this@MainActivity)
            .setTitle(getString(R.string.clear_browsing_data_confirm_title))
            .setMessage(effects.joinToString(separator = "\n• ", prefix = "• "))
            .setPositiveButton(getString(R.string.clear_browsing_data_clear)) { _, _ ->
                runBrowsingDataPurge(operation)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Callbacks capture immutable operation identity and their own outcome. */
    private fun runBrowsingDataPurge(operation: BrowsingDataPurge.ConfirmedPurge, retry: Boolean = false) {
        try {
            val done: (FlowlynxApp.PurgeOutcome) -> Unit = { outcome ->
                onBrowsingDataPurgeDone(outcome, operation)
            }
            if (retry) coordinator.retryBrowsingDataPurge(operation, done)
            else coordinator.clearConfirmedBrowsingData(operation, done)
        } catch (_: Exception) {
            showBrowsingDataPurgeFailed(operation, "purge-incomplete")
        }
    }

    private fun onBrowsingDataPurgeDone(outcome: FlowlynxApp.PurgeOutcome, operation: BrowsingDataPurge.ConfirmedPurge) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            if (outcome.success) {
                attachActiveSession()
                refreshToolbar()
                Toast.makeText(this, getString(R.string.clear_browsing_data_cleared), Toast.LENGTH_SHORT).show()
            } else showBrowsingDataPurgeFailed(operation, outcome.errorCode)
        }
    }

    private fun showBrowsingDataPurgeFailed(operation: BrowsingDataPurge.ConfirmedPurge, errorCode: String?) {
        if (isFinishing || isDestroyed) return
        val workspaceName = (operation.target as? BrowsingDataPurge.Target.Workspace)?.let { target ->
            coordinator.workspaces.firstOrNull { it.id == target.id }?.name
        }
        val effects = BrowsingDataPurge.confirmationEffects(operation.selection, workspaceName)
        val message = getString(com.flowlynx.browser.settings.blockedReasonResource(errorCode ?: "purge-incomplete")) +
            "\n\n" + effects.joinToString(separator = "\n• ", prefix = "• ")
        val builder = MaterialAlertDialogBuilder(this@MainActivity)
            .setTitle(getString(R.string.clear_browsing_data_failed_title))
            .setMessage(message)
            .setNegativeButton(android.R.string.cancel, null)
        if (errorCode != BrowsingDataPurge.TARGET_MISSING) {
            builder.setPositiveButton(getString(R.string.clear_browsing_data_retry)) { _, _ ->
                runBrowsingDataPurge(operation, retry = true)
            }
        }
        builder.show()
    }

    /**
     * Spec 5.1 Extensions surface: engine-owned installed list plus a direct
     * HTTPS `.xpi` URL field and a system-picker entry. One dialog, never
     * stacked over sheets; an install starts only from a verified URI.
     */
    private fun showExtensionsDialog() {
        if (extensionDialogShown) return
        extensionDialogShown = true
        lifecycleScope.launch {
            val inFlight = pendingStaging
            withContext(Dispatchers.IO) {
                ExtensionInstaller.sweepStaleStaging(cacheDir, inFlight)
            }
            val installed = queryInstalledExtensionRows()
            val installedExts = queryInstalledExtensions()
            refreshExtensionActionDelegates(installedExts)
            // Engine-owned rows paired with stable ids for per-row Open
            // actions; labels only, never duplicated or persisted.
            val installedRows = installedExts.mapNotNull { ext ->
                try {
                    val meta = ext.metaData
                    val label = ExtensionInstaller.formatInstalledRow(meta.name, ext.id, meta.enabled)
                    if (label != null) label to ext.id else null
                } catch (_: Exception) {
                    null
                }
            }
            if (isFinishing || isDestroyed) {
                extensionDialogShown = false
                return@launch
            }
            val summary = if (installed.isEmpty()) {
                getString(R.string.extensions_no_installed)
            } else {
                val shown = installed.take(20)
                buildString {
                    append(getString(R.string.extensions_installed, installed.size))
                    for (row in shown) {
                        append("\n• ").append(row)
                    }
                    val rest = installed.size - shown.size
                    if (rest > 0) {
                        append("\n").append(resources.getQuantityString(R.plurals.extensions_more, rest, rest))
                    }
                }
            }
            val padding = (16 * resources.displayMetrics.density).toInt()
            val container = android.widget.LinearLayout(this@MainActivity).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(padding, 0, padding, 0)
            }
            val installedView = android.widget.TextView(this@MainActivity).apply {
                text = summary
            }
            container.addView(installedView)
            // Per-row Open popup action: one 48 dp button per installed
            // extension. No toolbar layout change; the popup itself opens in
            // the single bounded sheet (never stacked here).
            val density = resources.displayMetrics.density
            val openLabel = try {
                getString(R.string.extensions_open_popup)
            } catch (_: Exception) {
                "Open"
            }
            for ((label, extId) in installedRows) {
                val rowLayout = android.widget.LinearLayout(this@MainActivity).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
                val rowText = android.widget.TextView(this@MainActivity).apply {
                    text = try {
                        getString(R.string.extensions_installed_row, label)
                    } catch (_: Exception) {
                        label
                    }
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        0,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f,
                    )
                }
                val openButton = android.widget.Button(this@MainActivity).apply {
                    text = openLabel
                    contentDescription = try {
                        getString(R.string.extensions_popup_open_desc, label)
                    } catch (_: Exception) {
                        "Open $label popup"
                    }
                    minimumHeight = (48 * density).toInt()
                    setOnClickListener {
                        try {
                            extensionDialog?.dismiss()
                        } catch (_: Exception) {
                        }
                        openExtensionPopup(extId)
                    }
                }
                rowLayout.addView(rowText)
                rowLayout.addView(openButton)
                container.addView(rowLayout)
            }
            val input = android.widget.EditText(this@MainActivity).apply {
                hint = getString(R.string.extensions_url_hint)
                setSingleLine(true)
                inputType = android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_URI
            }
            container.addView(input)
            val ublockDesc = android.widget.TextView(this@MainActivity).apply {
                text = getString(R.string.extensions_ublock_desc)
            }
            val ublockButton = android.widget.Button(this@MainActivity).apply {
                text = getString(R.string.extensions_install_ublock)
            }
            ublockButton.setOnClickListener {
                if (extensionInstallActive) {
                    toastShort(getString(R.string.extensions_busy))
                    return@setOnClickListener
                }
                try {
                    extensionDialog?.dismiss()
                } catch (_: Exception) {
                }
                onBundledUblockClicked()
            }
            container.addView(ublockDesc)
            container.addView(ublockButton)
            try {
                extensionDialog?.dismiss()
            } catch (_: Exception) {
            }
            extensionDialog = MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(getString(R.string.extensions_title))
                .setMessage(getString(R.string.extensions_intro))
                .setView(container)
                .setPositiveButton(getString(R.string.extensions_install)) { dialog, _ ->
                    val raw = try {
                        input.text?.toString()
                    } catch (_: Exception) {
                        null
                    }
                    // Validate before dismissing so a rejection keeps the
                    // dialog open with the typed text retained for correction.
                    val verified = ExtensionInstaller.validateRemoteXpiUrl(raw)
                    if (verified == null) {
                        Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_INVALID_URL)
                        toastShort(getString(R.string.extensions_invalid_url))
                        return@setPositiveButton
                    }
                    dialog.dismiss()
                    beginExtensionInstall(verified, staging = null)
                }
                .setNeutralButton(getString(R.string.extensions_pick_file)) { dialog, _ ->
                    dialog.dismiss()
                    launchXpiPicker()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener {
                    extensionDialogShown = false
                    extensionDialog = null
                }
                .show()
        }
    }

    /** Engine-owned installed/active state; never duplicated or persisted. */
    private suspend fun queryInstalledExtensionRows(): List<String> {
        val extensions = try {
            suspendInstalledExtensions()
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        return extensions.mapNotNull { ext ->
            try {
                val meta = ext.metaData
                ExtensionInstaller.formatInstalledRow(meta.name, ext.id, meta.enabled)
            } catch (_: Exception) {
                null
            }
        }
    }

    private suspend fun suspendInstalledExtensions(): List<WebExtension>? =
        suspendCancellableCoroutine { cont ->
            try {
                coordinator.runtime.webExtensionController.list().accept(
                    { value ->
                        if (!cont.isCompleted) cont.resume(value ?: emptyList())
                    },
                    { _ ->
                        if (!cont.isCompleted) cont.resume(null)
                    },
                )
            } catch (_: Exception) {
                if (!cont.isCompleted) cont.resume(null)
            }
        }

    /** Engine-owned installed extensions; never duplicated or persisted. */
    private suspend fun queryInstalledExtensions(): List<WebExtension> {
        return try {
            suspendInstalledExtensions()
        } catch (_: Exception) {
            null
        } ?: emptyList()
    }

    /**
     * Spec 5.3 pinned-engine popup wiring: one shared `ActionDelegate` per
     * installed extension on the single `FlowlynxApp.runtime`. Never a second
     * runtime; engine-owned actions are tracked in memory only.
     */
    private fun refreshExtensionActionDelegates(extensions: List<WebExtension>) {
        for (ext in extensions) {
            try {
                val id = ext.id ?: continue
                extensionById[id] = ext
                ext.setActionDelegate(extensionPopupActionDelegate)
            } catch (_: Exception) {
            }
        }
    }

    /** Track the latest engine-owned default action per extension id. */
    private fun onExtensionAction(extension: WebExtension, action: WebExtension.Action) {
        try {
            val id = extension.id ?: return
            extensionById[id] = extension
            extensionActions[id] = action
        } catch (_: Exception) {
        }
    }

    /**
     * Per-row Open popup action from the Extensions surface. The stored
     * engine action click asks the engine for the popup URI; the engine then
     * calls [onPopupRequested], which opens the single bounded sheet.
     * Extensions with no known action show a safe notice immediately, and a
     * click with no engine callback falls back to the same notice.
     */
    private fun openExtensionPopup(extensionId: String) {
        val action = try {
            extensionActions[extensionId]
        } catch (_: Exception) {
            null
        }
        if (action == null || !extensionById.containsKey(extensionId)) {
            Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_UNSUPPORTED)
            toastShort(getString(R.string.extensions_popup_unsupported))
            return
        }
        val requestGeneration = popupGeneration
        try {
            action.click()
        } catch (_: Exception) {
            Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
            toastShort(getString(R.string.extensions_popup_failed))
            return
        }
        // No-popup fallback: an action without a popup URI never calls back.
        // A stale generation means a popup opened (or another request ran),
        // so only the unchanged generation with no bound slot shows notice.
        // The job is cancelled when the engine calls back (or the popup
        // closes), so a slow engine never fires a spurious notice.
        try {
            popupFallbackJob?.cancel()
        } catch (_: Exception) {
        }
        popupFallbackJob = lifecycleScope.launch {
            try {
                kotlinx.coroutines.delay(ExtensionPopupGuard.OPEN_FALLBACK_DELAY_MILLIS)
            } catch (_: Exception) {
                return@launch
            }
            if (isFinishing || isDestroyed) return@launch
            try {
                if (coordinator.tabCoordinator.isStaleCallback(popupGeneration, requestGeneration)) return@launch
                if (extensionPopupSlot.current() == extensionId) return@launch
                Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_UNSUPPORTED)
                toastShort(getString(R.string.extensions_popup_unsupported))
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Pinned-engine popup delegate: render at most one auxiliary popup
     * session in the single bounded bottom sheet on the existing runtime.
     * Runs on Main (open before attach); null means no popup is displayed.
     */
    private fun onPopupRequested(
        extension: WebExtension,
        action: WebExtension.Action,
    ): GeckoResult<GeckoSession>? {
        val extId = try {
            extension.id
        } catch (_: Exception) {
            null
        }
        if (extId.isNullOrBlank()) {
            Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
            toastShort(getString(R.string.extensions_popup_failed))
            return null
        }
        // The engine called back: a pending no-popup fallback must never fire.
        try {
            popupFallbackJob?.cancel()
        } catch (_: Exception) {
        }
        popupFallbackJob = null
        try {
            onExtensionAction(extension, action)
        } catch (_: Exception) {
        }
        // Private authorization + secure-window rules gate rendering before
        // any session opens: standard popups never expose private content.
        // Private access is default-deny (install path), so a private context
        // denies until an explicit authorization surface exists.
        val isPrivateContext = try {
            val workspace = coordinator.activeWorkspace()
            val tabPrivate = try {
                workspace.activeTabOrNull()?.isPrivate == true
            } catch (_: Exception) {
                true
            }
            ExtensionPopupGuard.isPrivateContext(workspace.isPrivate, tabPrivate)
        } catch (_: Exception) {
            true
        }
        if (!ExtensionPopupGuard.canRenderPopup(isPrivateContext, allowedInPrivate = false)) {
            Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_DENIED_PRIVATE)
            toastShort(getString(R.string.extensions_popup_private_denied))
            return null
        }
        // Exactly one auxiliary popup: replacing dismisses the old sheet and
        // closes the prior session before another opens; a re-request for the
        // open popup is a no-op. The old sheet's dismiss callback is
        // generation-fenced (see showPopupSheet), so replacing never kills
        // the new popup.
        val decision = extensionPopupSlot.acquireOrReplace(extId)
        if (decision is ExtensionPopupGuard.AcquireResult.AlreadyOpen) {
            val current = popupSession
            return if (current != null && popupOpen) GeckoResult.fromValue(current) else null
        }
        if (decision is ExtensionPopupGuard.AcquireResult.Replaced) {
            val oldSheet = popupSheet
            popupSheet = null
            if (oldSheet != null) {
                try {
                    oldSheet.dismissAllowingStateLoss()
                } catch (_: Exception) {
                }
            }
            teardownPopupSession()
        }
        if (decision is ExtensionPopupGuard.AcquireResult.Rejected) {
            toastShort(getString(R.string.extensions_popup_failed))
        }
        ExtensionPopupGuard.outcomeForAcquire(decision)?.let { outcome ->
            Log.w(extTag, "extension_popup:$outcome")
        }
        if (decision is ExtensionPopupGuard.AcquireResult.Rejected) {
            return null
        }
        val session = try {
            GeckoSession()
        } catch (_: Exception) {
            null
        }
        if (session == null) {
            extensionPopupSlot.release(extId)
            Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
            toastShort(getString(R.string.extensions_popup_failed))
            return null
        }
        session.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onCloseRequest(session: GeckoSession) {
                // Engine-initiated close (popup JS window.close()).
                runOnUiThread {
                    closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
                }
            }
        }
        try {
            session.open(coordinator.runtime)
        } catch (_: Exception) {
            extensionPopupSlot.release(extId)
            try {
                session.close()
            } catch (_: Exception) {
            }
            Log.w(extTag, "extension_popup:" + ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
            toastShort(getString(R.string.extensions_popup_failed))
            return null
        }
        popupSession = session
        popupExtensionId = extId
        popupOpen = true
        popupGeneration++
        // FLAG_SECURE precedes the first frame; the gate above already denied
        // private contexts, so this retains standard state.
        try {
            updateSecureFlag()
        } catch (_: Exception) {
        }
        if (!showPopupSheet(extId, session)) {
            closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
            toastShort(getString(R.string.extensions_popup_failed))
            return null
        }
        try {
            session.setActive(true)
        } catch (_: Exception) {
            closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_FAILED)
            toastShort(getString(R.string.extensions_popup_failed))
            return null
        }
        // The engine sets isExtensionPopup and loads the popup URI into the
        // returned session; attachment above precedes that load.
        return GeckoResult.fromValue(session)
    }

    /**
     * Attach the popup session to a fresh view in the single bounded sheet
     * via [showSingleSheet]. False when the sheet cannot be shown.
     */
    private fun showPopupSheet(extensionId: String, session: GeckoSession): Boolean {
        return try {
            val title = try {
                val label = extensionById[extensionId]?.metaData?.name?.trim()
                    .takeUnless { it.isNullOrEmpty() } ?: extensionId
                ExtensionInstaller.formatInstalledRow(label, extensionId, true) ?: extensionId
            } catch (_: Exception) {
                extensionId
            }
            val closeLabel = try {
                getString(R.string.extensions_popup_close)
            } catch (_: Exception) {
                "Close"
            }
            val view = GeckoView(this).apply {
                contentDescription = title
            }
            try {
                view.setSession(session)
            } catch (_: Exception) {
                return false
            }
            popupGeckoView = view
            // Generation-fenced dismissal: only the currently owned sheet may
            // end the popup. A replaced sheet's late dismiss carries a stale
            // generation and is a no-op, so replacing never kills the new
            // popup; teardown itself bumps the generation.
            val sheetGeneration = popupGeneration
            val sheet = ExtensionPopupSheet(
                popupTitle = title,
                closeLabel = closeLabel,
                onDismissed = {
                    if (!coordinator.tabCoordinator.isStaleCallback(popupGeneration, sheetGeneration)) {
                        closeExtensionPopup(ExtensionPopupGuard.OUTCOME_POPUP_CLOSED)
                    }
                },
            )
            sheet.setPopupView(view)
            popupSheet = sheet
            showSingleSheet(sheet, "ExtensionPopupSheet")
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Idempotent ownership end: dismissal, tab/workspace switch, disable/
     * error, or Activity loss. The auxiliary session deactivates/detaches/
     * closes exactly once on Main; double-teardown is a no-op. Safe to call
     * from any thread; no popup state is persisted.
     */
    private fun closeExtensionPopup(outcome: String) {
        try {
            if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
                runOnUiThread { closeExtensionPopup(outcome) }
                return
            }
        } catch (_: Exception) {
        }
        if (!popupOpen && popupSession == null && popupSheet == null &&
            !extensionPopupSlot.isOpen()
        ) {
            return
        }
        popupGeneration++
        val owned = popupOpen
        popupOpen = false
        try {
            popupFallbackJob?.cancel()
        } catch (_: Exception) {
        }
        popupFallbackJob = null
        val id = popupExtensionId
        popupExtensionId = null
        extensionPopupSlot.release(id)
        teardownPopupSession(owned)
        val sheet = popupSheet
        popupSheet = null
        if (sheet != null) {
            try {
                sheet.dismissAllowingStateLoss()
            } catch (_: Exception) {
            }
        }
        try {
            updateSecureFlag()
        } catch (_: Exception) {
        }
        if (owned || id != null) {
            Log.w(extTag, "extension_popup:$outcome")
        }
    }

    /**
     * Exactly-once auxiliary session close: deactivate/detach/close on Main.
     * Runs only when [owned] (the single open binding); stale or repeated
     * calls detach the view at most, never double-close.
     */
    private fun teardownPopupSession(owned: Boolean = popupOpen) {
        val session = popupSession
        popupSession = null
        val view = popupGeckoView
        popupGeckoView = null
        try {
            view?.releaseSession()
        } catch (_: Exception) {
        }
        if (session == null || !owned) return
        try {
            session.setActive(false)
        } catch (_: Exception) {
        }
        try {
            session.close()
        } catch (_: Exception) {
        }
    }

    private fun launchXpiPicker() {
        if (extensionInstallActive) {
            toastShort(getString(R.string.extensions_busy))
            return
        }
        try {
            xpiPickerLauncher.launch(arrayOf("*/*"))
        } catch (_: Exception) {
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_STAGING_FAILED)
            toastShort(getString(R.string.extensions_picker_unavailable))
        }
    }

    /** Picker result: cancel leaves nothing installed; files stage bounded. */
    private fun onXpiPicked(uri: Uri?) {
        if (uri == null) return
        if (extensionInstallActive) {
            toastShort(getString(R.string.extensions_busy))
            return
        }
        lifecycleScope.launch {
            val staged = withContext(Dispatchers.IO) { stagePickedXpi(uri) }
            if (isFinishing || isDestroyed) {
                ExtensionInstaller.deleteStaging(staged?.file)
                return@launch
            }
            if (staged == null) return@launch
            if (!staged.nameOk) {
                ExtensionInstaller.deleteStaging(staged.file)
                Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_INVALID_URL)
                toastShort(getString(R.string.extensions_pick_xpi))
                return@launch
            }
            beginExtensionInstall(ExtensionInstaller.fileInstallUri(staged.file), staged.file)
        }
    }

    private data class StagedXpi(val file: java.io.File, val nameOk: Boolean)

    /** Bounded cache copy of the picked file. Call off Main. Never throws. */
    private fun stagePickedXpi(uri: Uri): StagedXpi? {
        // A new stage begins: sweep orphans from killed processes while
        // preserving any in-flight copy the engine may still be reading.
        ExtensionInstaller.sweepStaleStaging(cacheDir, pendingStaging)
        val displayName = try {
            contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index != -1 && cursor.moveToFirst()) cursor.getString(index) else null
            }
        } catch (_: Exception) {
            null
        }
        val nameOk = displayName == null ||
            displayName.trim().endsWith(".xpi", ignoreCase = true)
        val dest = try {
            ExtensionInstaller.stagingFile(cacheDir, displayName)
        } catch (_: Exception) {
            null
        } ?: run {
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_STAGING_FAILED)
            toastShort(getString(R.string.extensions_unreadable))
            return null
        }
        val stream = try {
            contentResolver.openInputStream(uri)
        } catch (_: Exception) {
            null
        } ?: run {
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_STAGING_FAILED)
            toastShort(getString(R.string.extensions_unreadable))
            return null
        }
        val result = try {
            stream.use { ExtensionInstaller.copyBounded(it, dest) }
        } catch (_: Exception) {
            ExtensionInstaller.deleteStaging(dest)
            ExtensionInstaller.CopyResult.IoError
        }
        return when (result) {
            is ExtensionInstaller.CopyResult.Success -> StagedXpi(dest, nameOk)
            ExtensionInstaller.CopyResult.TooLarge -> {
                Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_OVERSIZED)
                toastShort(getString(R.string.extensions_too_large))
                null
            }
            ExtensionInstaller.CopyResult.IoError -> {
                Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_STAGING_FAILED)
                toastShort(getString(R.string.extensions_unreadable))
                null
            }
        }
    }

    /**
     * Spec 5.2 bundled uBlock Origin entry: duplicate skip via engine-owned
     * list, asset staging off Main, then the shared `beginExtensionInstall`
     * + consent/busy/teardown path. No network fetch, no second runtime.
     */
    private fun onBundledUblockClicked() {
        if (extensionInstallActive) {
            toastShort(getString(R.string.extensions_busy))
            return
        }
        // Claim the whole stage-plus-install window synchronously: the
        // bundled copy targets a fixed path, so a second run must be
        // rejected before any IO starts. Reserve the dest so a concurrent
        // sweep (e.g. reopening the dialog) preserves the in-flight copy.
        extensionInstallActive = true
        extensionCancelToasted = false
        pendingStaging = try {
            ExtensionInstaller.bundledStagingFile(cacheDir)
        } catch (_: Exception) {
            null
        }
        lifecycleScope.launch {
            var staged: java.io.File? = null
            var handedOff = false
            try {
                val installed = try {
                    suspendInstalledExtensions()
                } catch (_: Exception) {
                    null
                }
                val ids = installed?.mapNotNull { ext ->
                    try {
                        ext.id
                    } catch (_: Exception) {
                        null
                    }
                } ?: emptyList()
                if (ExtensionInstaller.shouldSkipBundledInstall(ids)) {
                    Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_ALREADY_INSTALLED)
                    toastShort(getString(R.string.extensions_ublock_already))
                    return@launch
                }
                staged = withContext(Dispatchers.IO) { stageBundledUblock() }
                if (isFinishing || isDestroyed) return@launch
                val target = staged ?: return@launch
                // Atomic handoff on Main: release the claim so the shared
                // install path accepts it (no suspension can interleave, so
                // no second run slips in). It owns the flag, reservation,
                // and teardown from here; the finally below stands down.
                staged = null
                extensionInstallActive = false
                handedOff = true
                beginExtensionInstall(ExtensionInstaller.fileInstallUri(target), target)
            } finally {
                // The install never started (skip, staging failure,
                // activity gone, or scope cancelled): release the window
                // and delete any staged copy so nothing is orphaned.
                if (!handedOff) {
                    extensionInstallActive = false
                    pendingStaging = null
                    ExtensionInstaller.deleteStaging(staged)
                }
            }
        }
    }

    /**
     * Bounded cache copy of the bundled asset. Call off Main. Never throws;
     * missing/corrupt assets surface the bundled invalid notice with staging
     * cleaned so the browser stays usable.
     */
    private fun stageBundledUblock(): java.io.File? {
        // A new stage begins: sweep orphans from killed processes while
        // preserving any in-flight copy the engine may still be reading.
        ExtensionInstaller.sweepStaleStaging(cacheDir, pendingStaging)
        val dest = try {
            ExtensionInstaller.bundledStagingFile(cacheDir)
        } catch (_: Exception) {
            null
        } ?: run {
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_STAGING_FAILED)
            toastShort(getString(R.string.extensions_ublock_missing))
            return null
        }
        val stream = try {
            assets.open(ExtensionInstaller.UBLOCK_ASSET_PATH)
        } catch (_: Exception) {
            ExtensionInstaller.deleteStaging(dest)
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_MISSING_ASSET)
            toastShort(getString(R.string.extensions_ublock_missing))
            return null
        }
        val result = try {
            stream.use { ExtensionInstaller.copyAssetBounded(it, dest) }
        } catch (_: Exception) {
            ExtensionInstaller.deleteStaging(dest)
            ExtensionInstaller.CopyResult.IoError
        }
        return when (result) {
            is ExtensionInstaller.CopyResult.Success -> dest
            else -> {
                val outcome = ExtensionInstaller.outcomeForBundledCopy(result)
                Log.w(extTag, "extension_install:$outcome")
                toastShort(
                    if (outcome == ExtensionInstaller.OUTCOME_OVERSIZED) {
                        getString(R.string.extensions_too_large)
                    } else {
                        getString(R.string.extensions_ublock_missing)
                    },
                )
                null
            }
        }
    }

    /**
     * Start the engine install from the verified URI on the shared runtime.
     * Never a second runtime; file IO already happened off Main.
     */
    private fun beginExtensionInstall(uriString: String, staging: java.io.File?) {
        if (extensionInstallActive) {
            toastShort(getString(R.string.extensions_busy))
            ExtensionInstaller.deleteStaging(staging)
            return
        }
        extensionInstallActive = true
        extensionCancelToasted = false
        pendingStaging = staging
        // Consent must be wired before the engine can prompt; without it an
        // install could proceed with no dialog, so abort instead.
        if (!ensureExtensionPromptDelegate()) {
            pendingStaging = null
            extensionInstallActive = false
            ExtensionInstaller.deleteStaging(staging)
            Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_INSTALL_FAILED)
            toastShort(getString(R.string.extensions_failed))
            return
        }
        Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_INSTALL_STARTED)
        try {
            coordinator.runtime.webExtensionController.install(uriString).accept(
                { ext -> onExtensionInstallSuccess(ext) },
                { err -> onExtensionInstallFailure(err) },
            )
        } catch (_: Exception) {
            onExtensionInstallFailure(null)
        }
    }

    /**
     * Main-thread `PromptDelegate` wiring: one consent dialog per prompt.
     * Returns false when wiring throws so the install aborts with no
     * consent dialog rather than proceeding without one.
     */
    private fun ensureExtensionPromptDelegate(): Boolean {
        return try {
            coordinator.runtime.webExtensionController.setPromptDelegate(
                object : WebExtensionController.PromptDelegate {
                    override fun onInstallPromptRequest(
                        extension: WebExtension,
                        permissions: Array<String>,
                        origins: Array<String>,
                        dataCollectionPermissions: Array<String>,
                    ): GeckoResult<WebExtension.PermissionPromptResponse>? =
                        onEngineInstallPrompt(extension, permissions, origins, dataCollectionPermissions)
                },
            )
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun onEngineInstallPrompt(
        extension: WebExtension,
        permissions: Array<String>?,
        origins: Array<String>?,
        dataCollection: Array<String>?,
    ): GeckoResult<WebExtension.PermissionPromptResponse> {
        val pending = GeckoResult<WebExtension.PermissionPromptResponse>()
        if (extensionConsentShown) {
            // Single-prompt guard: a second prompt never stacks; deny it.
            try {
                pending.complete(ExtensionConsent.responseFor(false))
            } catch (_: Exception) {
                try {
                    pending.completeExceptionally(IllegalStateException("prompt_busy"))
                } catch (_: Exception) {
                }
            }
            return pending
        }
        extensionConsentShown = true
        extensionPromptGuard.reset()
        pendingPromptResult = pending
        val scopes = try {
            ExtensionInstaller.sanitizeScopes(permissions, origins, dataCollection)
        } catch (_: Exception) {
            emptyList()
        }
        val title = try {
            val raw = extension.metaData.name?.trim().takeUnless { it.isNullOrEmpty() }
                ?: getString(R.string.extensions_unknown_name)
            if (raw.length > 80) raw.take(80) else raw
        } catch (_: Exception) {
            getString(R.string.extensions_unknown_name)
        }
        val message = buildString {
            append(getString(R.string.extensions_consent_requests, title))
            if (scopes.isEmpty()) {
                append("\n").append(getString(R.string.extensions_consent_none))
            } else {
                for (scope in scopes) append("\n• ").append(scope)
            }
            append("\n\n").append(getString(R.string.extensions_consent_private_off))
        }
        runOnUiThread {
            if (isFinishing || isDestroyed) {
                resolveExtensionPrompt(allow = false)
                return@runOnUiThread
            }
            try {
                extensionConsentDialog?.dismiss()
            } catch (_: Exception) {
            }
            extensionConsentChoiceMade = false
            extensionConsentDialog = MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.extensions_consent_title))
                .setMessage(message)
                .setPositiveButton(getString(R.string.extensions_allow_install)) { dialog, _ ->
                    // Choice first: the synchronous dismiss listener below
                    // must not win the exactly-once guard over Allow.
                    extensionConsentChoiceMade = true
                    dialog.dismiss()
                    resolveExtensionPrompt(allow = true)
                }
                .setNegativeButton(android.R.string.cancel) { dialog, _ ->
                    extensionConsentChoiceMade = true
                    dialog.dismiss()
                    resolveExtensionPrompt(allow = false)
                }
                .setOnCancelListener {
                    if (!extensionConsentChoiceMade) resolveExtensionPrompt(allow = false)
                }
                .setOnDismissListener {
                    // Only an undecided dismissal denies; explicit choices
                    // already resolved exactly once through the guard.
                    if (!extensionConsentChoiceMade) resolveExtensionPrompt(allow = false)
                    extensionConsentDialog = null
                }
                .show()
        }
        return pending
    }

    /** Resolve the pending engine prompt exactly once; deny closes the loop. */
    private fun resolveExtensionPrompt(allow: Boolean) {
        val pending = pendingPromptResult
        if (!extensionPromptGuard.tryResolve()) return
        pendingPromptResult = null
        if (allow) {
            try {
                // Private access denied by default; data collection denied.
                pending?.complete(ExtensionConsent.responseFor(true))
            } catch (_: Exception) {
                try {
                    pending?.completeExceptionally(IllegalStateException("consent_failed"))
                } catch (_: Exception) {
                }
            }
        } else {
            extensionCancelToasted = true
            toastShort(getString(R.string.extensions_cancelled))
            dismissExtensionConsent()
            try {
                pending?.complete(ExtensionConsent.responseFor(false))
            } catch (_: Exception) {
                try {
                    pending?.completeExceptionally(IllegalStateException("consent_denied"))
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun dismissExtensionConsent() {
        extensionConsentShown = false
        try {
            extensionConsentDialog?.dismiss()
        } catch (_: Exception) {
        }
        extensionConsentDialog = null
    }

    private fun onExtensionInstallSuccess(extension: WebExtension?) {
        dismissExtensionConsent()
        finishExtensionAttempt()
        if (extension != null) {
            // Private access denied by default unless explicitly authorized.
            try {
                coordinator.runtime.webExtensionController
                    .setAllowedInPrivateBrowsing(extension, false)
            } catch (_: Exception) {
            }
            // Spec 5.3: newly installed extensions join the pinned popup
            // delegate on the same shared runtime.
            try {
                refreshExtensionActionDelegates(listOf(extension))
            } catch (_: Exception) {
            }
        }
        Log.w(extTag, "extension_install:" + ExtensionInstaller.OUTCOME_INSTALL_SUCCESS)
        toastShort(getString(R.string.extensions_installed_ok))
    }

    private fun onExtensionInstallFailure(error: Throwable?) {
        dismissExtensionConsent()
        finishExtensionAttempt()
        val outcome = try {
            val code = (error as? WebExtension.InstallException)?.code
            if (code != null) ExtensionInstaller.outcomeForInstallCode(code)
            else ExtensionInstaller.OUTCOME_INSTALL_FAILED
        } catch (_: Exception) {
            ExtensionInstaller.OUTCOME_INSTALL_FAILED
        }
        Log.w(extTag, "extension_install:$outcome")
        if (outcome == ExtensionInstaller.OUTCOME_CANCELLED && extensionCancelToasted) return
        toastShort(
            when (outcome) {
                ExtensionInstaller.OUTCOME_DOWNLOAD_FAILED ->
                    getString(R.string.extensions_download_failed)
                ExtensionInstaller.OUTCOME_INVALID_XPI ->
                    getString(R.string.extensions_invalid_xpi)
                ExtensionInstaller.OUTCOME_UNSUPPORTED ->
                    getString(R.string.extensions_unsupported)
                ExtensionInstaller.OUTCOME_CANCELLED,
                ExtensionInstaller.OUTCOME_DENIED,
                -> getString(R.string.extensions_cancelled)
                else -> getString(R.string.extensions_failed)
            },
        )
    }

    /** Idempotent teardown: staging deleted, install flag cleared. */
    private fun finishExtensionAttempt() {
        extensionInstallActive = false
        val staged = pendingStaging
        pendingStaging = null
        ExtensionInstaller.deleteStaging(staged)
    }

    private fun toastShort(text: String) {
        runOnUiThread {
            try {
                Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Honest suspended label from residency + recovery quality: a nonresident
     * tab with a checkpoint restores (`Restoring page…`), with only a safe
     * URL reloads (`Reloading page…`), otherwise it is simply suspended.
     * Matches the async treatment posted by the workspace-switch command.
     */
    private fun suspendedTextFor(
        hasSession: Boolean,
        quality: com.flowlynx.browser.recovery.RecoveryQuality?,
    ): String? = coordinator.loadingTextFor(quality)

    /**
     * Spec 4.1 dual-mode switcher entry: badge tap and dock UP swipe land
     * here. One bottom sheet (adaptive side sheet at >=600 dp) with a
     * persistent Compact List / Visual Cards toggle and neutral selectable
     * items. Replaces any open overlay via [showSingleSheet]; dismiss
     * restores focus without changing selection or spawning sessions.
     */
    override fun onTabsClick() {
        if (!browserActionsReady()) return
        // Remember the invoker for focus-return on dismiss. The toolbar badge
        // is the canonical invoker; dock UP swipes fall back to it as well.
        try {
            tabsInvokerViewId = findViewById<View>(R.id.btn_tabs)?.id ?: R.id.btn_tabs
        } catch (_: Exception) {
        }
        val workspace = try {
            coordinator.activeWorkspace()
        } catch (_: Exception) {
            return
        }
        val pins = try {
            coordinator.sharedPinEntries()
        } catch (_: Exception) {
            emptyList()
        }
        val prefs = coordinator.appPreferences
        lifecycleScope.launch {
            // Resolved global mode for sheet init; unknown/blank -> COMPACT_LIST.
            val initialMode = try {
                prefs?.resolvedTabSwitcherMode()
            } catch (_: Exception) {
                null
            } ?: AppPreferences.DEFAULT_TAB_SWITCHER_MODE
            if (isFinishing || isDestroyed) return@launch
            val activeId = try {
                coordinator.activeTabOrNull()?.id?.toString()
            } catch (_: Exception) {
                null
            }
            // Spec 4.3: FLAG_SECURE precedes any private preview rendering in
            // the cards below; without it private cards show the fallback.
            val secureEnforced = try {
                updateSecureFlag()
            } catch (_: Exception) {
                false
            }
            val sheet = TabsSheet(
                tabs = workspace.tabs,
                onTabSelected = { index ->
                    coordinator.switchToTab(index)
                    attachActiveSession()
                    refreshToolbar()
                },
                onNewTabClicked = {
                    coordinator.createTab()
                    attachActiveSession()
                    refreshToolbar()
                },
                onTabClosed = { index ->
                    val closingActive =
                        index == coordinator.activeWorkspace().activeTabIndex
                    val closingSession = coordinator.activeWorkspace().tabs.getOrNull(index)?.session
                    coordinator.closeTab(index)
                    if (closingActive && closingSession != null && geckoView.session === closingSession) {
                        try {
                            geckoView.releaseSession()
                        } catch (_: Exception) {
                        }
                    }
                    attachActiveSession()
                    refreshToolbar()
                    showUndoSnackbar()
                },
                onTabDuplicated = { index ->
                    coordinator.duplicateTab(index)
                    attachActiveSession()
                    refreshToolbar()
                },
                onTabMoved = { from, to ->
                    coordinator.moveTab(from, to)
                    refreshToolbar()
                },
                onCloseAllClicked = {
                    val activeSession = coordinator.activeTabOrNull()?.session
                    coordinator.closeAllTabs()
                    // Detach the released foreground view; empty workspace keeps URL focus.
                    if (activeSession != null) {
                        try {
                            if (geckoView.session === activeSession) geckoView.releaseSession()
                        } catch (_: Exception) {
                        }
                    }
                    attachActiveSession()
                    refreshToolbar()
                    showUndoSnackbar()
                },
                onPinTab = { index ->
                    val tab = coordinator.activeWorkspace().tabs.getOrNull(index)
                    if (tab != null) {
                        coordinator.pinTab(tab.id)
                        attachActiveSession()
                        refreshToolbar()
                    }
                },
                onUnpinTab = { index ->
                    // Unpin resolves the original tab even from a shared entry:
                    // shared rows are separate, so the index is always owned here.
                    val tab = coordinator.activeWorkspace().tabs.getOrNull(index)
                    if (tab != null) {
                        coordinator.unpinTab(tab.id)
                        refreshToolbar()
                    }
                },
                onRetryTab = { index ->
                    val tab = coordinator.activeWorkspace().tabs.getOrNull(index)
                    if (tab != null) {
                        coordinator.retryDestination(tab.id)
                        attachActiveSession()
                        refreshToolbar()
                    }
                },
                onMoveSingleRequest = { index ->
                    val tab = coordinator.activeWorkspace().tabs.getOrNull(index)
                    if (tab != null) {
                        showMovePicker(listOf(tab.id), moveLabelFor(tab))
                    }
                },
                onMoveBatchRequest = { indices ->
                    val ws = coordinator.activeWorkspace()
                    val ids = indices.mapNotNull { ws.tabs.getOrNull(it)?.id }
                    if (ids.isNotEmpty()) {
                        val label = if (ids.size == 1) {
                            moveLabelFor(ws.tabs.first { it.id == ids[0] })
                        } else {
                            "${ids.size} tabs"
                        }
                        showMovePicker(ids, label)
                    }
                },
                pinnedEntries = pins,
                onOpenPin = { tabId ->
                    val uuid = try {
                        java.util.UUID.fromString(tabId)
                    } catch (_: Exception) {
                        null
                    }
                    if (uuid != null) {
                        coordinator.openSharedPin(uuid)
                        attachActiveSession()
                        refreshToolbar()
                    }
                },
                isPrivateWorkspace = workspace.isPrivate,
                initialSwitcherMode = initialMode,
                activeTabId = activeId,
                privatePreviewsSecure = secureEnforced,
                onSwitcherModeChanged = { next ->
                    // Global persistence only: mode tokens, never search
                    // input, titles, URLs, or previews.
                    lifecycleScope.launch {
                        runCatching { prefs?.setTabSwitcherMode(next) }
                    }
                },
                onDismissed = { focusTabsInvoker() },
            )
            showSingleSheet(sheet, "TabsSheet")
        }
    }

    /** Focus returns to the badge invoker on switcher dismiss. */
    private fun focusTabsInvoker() {
        runOnUiThread {
            try {
                val view = findViewById<View>(tabsInvokerViewId)
                    ?: findViewById<View>(android.R.id.content)
                view?.requestFocus()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Single rolling Undo banner rooted at the Activity: `Tab closed · UNDO`
     * / `N tabs closed · UNDO ALL` for 4000 ms monotonic, reset per dismissal
     * with no overlapping banners. TalkBack announces the single banner once.
     */
    private fun showUndoSnackbar() {
        val count = try {
            coordinator.pendingDismissCount()
        } catch (_: Exception) {
            0
        }
        if (count <= 0) return
        val root = findViewById<android.view.View>(android.R.id.content) ?: return
        val banner = coordinator.undoBannerText()
        // Split banner into message + action for TalkBack-once announcement.
        val parts = banner.split(" · ")
        val message = parts.getOrNull(0) ?: banner
        val actionLabel = parts.getOrNull(1) ?: "UNDO"
        try {
            undoSnackbar?.dismiss()
        } catch (_: Exception) {
        }
        val bar = Snackbar.make(root, message, TabSessionCoordinator.UNDO_WINDOW_MILLIS.toInt())
        try {
            // Single announcement: message + action in one live-region event.
            bar.view.contentDescription = banner
        } catch (_: Exception) {
        }
        bar.setAction(actionLabel) {
            try {
                coordinator.undoPendingDismissals()
            } catch (_: Exception) {
            }
            attachActiveSession()
            refreshToolbar()
        }
        bar.addCallback(object : Snackbar.Callback() {
            override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                if (transientBottomBar !== undoSnackbar) return
                undoSnackbar = null
                // Commit ownership sits with the coordinator's monotonic timer:
                // only the banner timeout commits here. The action already
                // undid (empty batch), and swipe/manual/consecutive dismissals
                // (e.g. rotation, rolling reset) must not commit.
                if (event == DISMISS_EVENT_TIMEOUT) {
                    try {
                        coordinator.commitPendingDismissals()
                    } catch (_: Exception) {
                    }
                    attachActiveSession()
                    refreshToolbar()
                }
            }
        })
        undoSnackbar = bar
        try {
            bar.show()
        } catch (_: Exception) {
            undoSnackbar = null
        }
    }

    override fun onWorkspaceClick() {
        if (!browserActionsReady()) return
        // Mixed-sheet secure retention: any private row keeps FLAG_SECURE
        // while the sheet (with private previews/rows) is visible.
        val hasPrivateRow = coordinator.workspaces.any { it.isPrivate }
        if (hasPrivateRow) updateSecureFlag(forceSecure = true)
        val sheet = WorkspaceSheet(
            workspaces = coordinator.workspaces,
            activeWorkspaceIndex = coordinator.workspaceIndex,
            onWorkspaceSwitched = { index ->
                coordinator.switchToWorkspace(index)
                attachActiveSession()
                refreshToolbar()
            },
            onNewWorkspaceClicked = {
                coordinator.createWorkspace()
                attachActiveSession()
                refreshToolbar()
            },
            onCreateWorkspace = { name, emoji, theme ->
                try {
                    coordinator.createWorkspace(name, emoji, theme)
                } catch (e: Exception) {
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: "Could not create workspace."
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
                attachActiveSession()
                refreshToolbar()
            },
            onCreatePrivateWorkspace = { name, emoji, theme ->
                try {
                    coordinator.createPrivateWorkspace(name, emoji, theme)
                } catch (e: Exception) {
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: "Could not create workspace."
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
                attachActiveSession()
                refreshToolbar()
            },
            onRenameWorkspace = { index, name, emoji, theme ->
                val id = coordinator.workspaces.getOrNull(index)?.id
                if (id == null) {
                    Toast.makeText(this, "Workspace not found.", Toast.LENGTH_SHORT).show()
                } else if (!coordinator.renameWorkspace(id, name, emoji, theme)) {
                    Toast.makeText(this, "Could not save workspace.", Toast.LENGTH_SHORT).show()
                }
                refreshToolbar()
            },
            onMoveWorkspace = { from, to ->
                coordinator.reorderWorkspaces(from, to)
                refreshToolbar()
            },
            onDeleteWorkspace = { index ->
                val target = coordinator.workspaces.getOrNull(index)
                if (target == null) {
                    Toast.makeText(this, "Workspace not found.", Toast.LENGTH_SHORT).show()
                    false
                } else if (target.isPrivate) {
                    // Private confirm-close lives in-sheet; this path is a
                    // fallback that purges RAM-only with no disk artifact.
                    val isActiveTarget = index == coordinator.workspaceIndex
                    val doomed = target.tabs.mapNotNull { it.session }.toSet() +
                        setOfNotNull(coordinator.activeTabOrNull()?.session?.takeIf { isActiveTarget })
                    val closed = coordinator.closePrivateWorkspace(target.id)
                    if (!closed) {
                        Toast.makeText(this, "Could not close private workspace.", Toast.LENGTH_SHORT).show()
                        false
                    } else {
                        evictWorkspaceSelectionRam(target.id.toString())
                        try {
                            val current = geckoView.session
                            if (current != null && current in doomed) geckoView.releaseSession()
                        } catch (_: Exception) {
                        }
                        attachActiveSession()
                        refreshToolbar()
                        true
                    }
                } else {
                    val isActiveTarget = index == coordinator.workspaceIndex
                    val doomedSession = target.tabs.mapNotNull { it.session }.toSet() +
                        setOfNotNull(coordinator.activeTabOrNull()?.session?.takeIf { isActiveTarget })
                    val deleted = coordinator.deleteWorkspace(target.id)
                    if (!deleted) {
                        Toast.makeText(
                            this,
                            "Cannot delete the last workspace.",
                            Toast.LENGTH_SHORT,
                        ).show()
                        false
                    } else {
                        // Detach the view if it showed a session from the deleted workspace.
                        try {
                            val current = geckoView.session
                            if (current != null && current in doomedSession) {
                                geckoView.releaseSession()
                            }
                        } catch (_: Exception) {
                        }
                        attachActiveSession()
                        refreshToolbar()
                        true
                    }
                }
            },
            onClosePrivateWorkspace = { index ->
                val target = coordinator.workspaces.getOrNull(index)
                if (target == null) {
                    Toast.makeText(this, "Workspace not found.", Toast.LENGTH_SHORT).show()
                    false
                } else {
                    val isActiveTarget = index == coordinator.workspaceIndex
                    val doomed = target.tabs.mapNotNull { it.session }.toSet() +
                        setOfNotNull(coordinator.activeTabOrNull()?.session?.takeIf { isActiveTarget })
                    val closed = coordinator.closePrivateWorkspace(target.id)
                    if (!closed) {
                        Toast.makeText(this, "Could not close private workspace.", Toast.LENGTH_SHORT).show()
                        false
                    } else {
                        evictWorkspaceSelectionRam(target.id.toString())
                        try {
                            val current = geckoView.session
                            if (current != null && current in doomed) geckoView.releaseSession()
                        } catch (_: Exception) {
                        }
                        attachActiveSession()
                        refreshToolbar()
                        true
                    }
                }
            },
        )
        showSingleSheet(sheet, "WorkspacesSheet")
        try {
            // Mixed-sheet retention clears back to active-workspace state on dismiss.
            sheet.dialog?.setOnDismissListener { updateSecureFlag() }
        } catch (_: Exception) {
        }
    }

    override fun onUrlChanged(url: String?) {
        runOnUiThread {
            toolbarFragment.updateUrlText(url)
            renderSideRail()
        }
    }

    override fun onToolbarStateChanged(emoji: String, tabCount: Int, theme: String, isPrivate: Boolean) {
        runOnUiThread {
            toolbarFragment.updateToolbarButtons(emoji, tabCount, theme, isPrivate)
            renderSideRail()
        }
    }

    override fun onNavigationStateChanged(canGoBack: Boolean, canGoForward: Boolean) {
        runOnUiThread {
            try {
                toolbarFragment.updateNavigationEnabled(canGoBack, canGoForward)
            } catch (_: Exception) {
            }
            renderSideRail()
        }
    }

    override fun onFocusUrlInput() {
        if (!browserActionsReady()) return
        runOnUiThread {
            try {
                toolbarFragment.focusUrlInput()
            } catch (_: Exception) {
            }
        }
    }

    override fun onDuplicateBlocked(reason: String) {
        runOnUiThread {
            try {
                Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
            }
        }
    }

    override fun onExternalLinkRouted(workspaceName: String) {
        runOnUiThread {
            try {
                Toast.makeText(
                    this,
                    getString(R.string.external_opened_in, workspaceName),
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (_: Exception) {
            }
        }
    }

    override fun onRecoveryLoading(text: String?) {
        showRecoveryLoading(text)
    }

    override fun onEmptyRecoveryChanged(show: Boolean) {
        showEmptyRecovery(show)
    }

    override fun onErrorSurfaceChanged() {
        try {
            refreshRecoveryUi()
        } catch (_: Exception) {
        }
    }
}
