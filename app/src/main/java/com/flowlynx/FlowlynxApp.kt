package com.flowlynx

import android.app.Application
import android.os.Looper
import android.util.Log
import com.flowlynx.browser.NavigationRouter
import com.flowlynx.browser.recovery.AndroidKeystoreCrypto
import com.flowlynx.browser.recovery.RecoveryQuality
import com.flowlynx.browser.recovery.RecoveryStorage
import com.flowlynx.browser.recovery.SessionCheckpointSanitizer
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.BrowserDatabase
import com.flowlynx.browser.storage.MetadataRepository
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.storage.TabSnapshot
import com.flowlynx.browser.storage.WorkspaceEntity
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.tabs.TabSessionCoordinator
import com.flowlynx.browser.workspaces.Workspace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import java.io.File
import java.util.Collections
import java.util.UUID

class FlowlynxApp : Application() {

    interface UiCallbacks {
        fun onUrlChanged(url: String?)
        fun onToolbarStateChanged(emoji: String, tabCount: Int)
        fun onFocusUrlInput()
        fun onDuplicateBlocked(reason: String)
        fun onRecoveryLoading(text: String?)
        fun onEmptyRecoveryChanged(show: Boolean)
    }

    var uiCallbacks: UiCallbacks? = null

    val runtime: GeckoRuntime by lazy { GeckoRuntime.create(this) }

    val workspaces = mutableListOf<Workspace>()
    var workspaceIndex: Int = 0

    val metadataScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var metadataRepository: MetadataRepository? = null
        private set
    var appPreferences: AppPreferences? = null
        private set
    var storedWorkspaces: StateFlow<List<WorkspaceEntity>>? = null
        private set

    val tabCoordinator = TabSessionCoordinator()
    private var poolOverride: Int = 0
    private var activeSeq: Long = 0L

    /** Exact pinned engine build checkpoint support is enabled for. */
    val engineBuild: String = SessionCheckpointSanitizer.SUPPORTED_ENGINE_BUILD

    var recoveryStorage: RecoveryStorage? = null
        private set
    private val pendingCheckpoints: MutableSet<UUID> =
        Collections.synchronizedSet(mutableSetOf())

    /** Snapshot of Main-confined tab fields taken before off-Main checkpoint IO. */
    private data class CheckpointWork(
        val tabId: UUID,
        val workspaceId: UUID,
        val generation: Long,
        val rawCopy: String,
        val currentUrl: String,
        val isPrivate: Boolean,
        val pendingDelete: Boolean,
    )

    fun sessionsDir(): File = File(noBackupFilesDir, "sessions")

    fun checkpointFile(tabId: UUID): File = File(sessionsDir(), "${tabId}.state")

    fun effectiveSessionBound(): Int = tabCoordinator.effectiveBound(poolOverride)

    override fun onCreate() {
        super.onCreate()
        ensureDefaultWorkspace()
        initRecoveryStorage()
        initMetadataStore()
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
        checkpointAllResident()
        persistMetadataSnapshot()
    }

    /** Coalesced commit for every resident tab with a snapshot copy. */
    fun checkpointAllResident() {
        requireMainThread()
        for (workspace in workspaces) {
            for (tab in workspace.tabs) {
                if (!tab.latestStateCopy.isNullOrEmpty() && !tab.pendingDelete && !tab.isPrivate) {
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

    private fun initMetadataStore() {
        val repository = try {
            MetadataRepository(BrowserDatabase.create(this).browserDao())
        } catch (_: Exception) {
            Log.w(TAG, "metadata database unavailable; continuing with in-memory workspaces")
            null
        } ?: return
        metadataRepository = repository
        appPreferences = try {
            AppPreferences(this)
        } catch (_: Exception) {
            Log.w(TAG, "preferences store unavailable; using built-in defaults")
            null
        }
        storedWorkspaces = repository.observeWorkspaces()
            .stateIn(metadataScope, SharingStarted.Eagerly, emptyList())
        val seedId = workspaces.firstOrNull()?.id?.toString()
        val seedName = workspaces.firstOrNull()?.name ?: "Default"
        val seedEmoji = workspaces.firstOrNull()?.emoji ?: "\uD83D\uDCBC"
        metadataScope.launch {
            runCatching { repository.seedDefaultWorkspace(seedId, seedName, seedEmoji) }
            runCatching { appPreferences?.ensureActiveWorkspacePointer(seedId) }
            runCatching { replayDeletionMarkersBeforeExpose() }
            // Pool override may only lower the bound below 3, never raise it.
            try {
                appPreferences?.maxActiveSessions?.collect { poolOverride = it }
            } catch (_: Exception) {
            }
        }
    }

    /** Replay durable deletion markers before tabs are exposed; retry failed cleanup. */
    suspend fun replayDeletionMarkersBeforeExpose() {
        val repository = metadataRepository ?: return
        for (workspace in workspaces) {
            val hidden: Set<String> = try {
                repository.replayDeletionMarkers(workspace.id.toString())
            } catch (_: Exception) {
                continue
            }
            if (hidden.isEmpty()) continue
            // Never resurrect: drop tombstoned tabs from memory, retry file cleanup on IO.
            val tombstoned = workspace.tabs.filter { it.id.toString() in hidden }
            workspace.tabs.removeAll(tombstoned.toSet())
            for (tab in tombstoned) {
                withContext(Dispatchers.Main) {
                    try {
                        tab.session?.close()
                    } catch (_: Exception) {
                    }
                    tab.session = null
                }
                cleanupTabFiles(tab.id)
                try {
                    repository.bumpMarkerAttempts(tab.id.toString())
                } catch (_: Exception) {
                }
            }
            workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(
                0, maxOf(0, workspace.tabs.size - 1),
            )
        }
    }

    private data class PersistedWorkspace(
        val id: String,
        val name: String,
        val emoji: String,
        val sortOrder: Int,
        val tabs: List<TabSnapshot>,
        val activeTabId: String?,
    )

    fun persistMetadataSnapshot() {
        val repository = metadataRepository ?: return
        val preferences = appPreferences
        val snapshot = workspaces.mapIndexed { index, workspace ->
            val visible = workspace.tabs.filterNot { it.pendingDelete }
            val activeId = workspace.activeTabOrNull()?.id?.toString()
            PersistedWorkspace(
                id = workspace.id.toString(),
                name = workspace.name,
                emoji = workspace.emoji,
                sortOrder = index,
                tabs = visible.map { tab ->
                    val safe = SafeNavigationUrl.produce(tab.currentUrl) ?: ""
                    TabSnapshot(safe, SafeNavigationUrl.domainLabel(safe), stableId = tab.id.toString())
                },
                activeTabId = activeId,
            )
        }
        val activeId = workspaces.getOrNull(workspaceIndex)?.id?.toString()
        metadataScope.launch {
            runCatching {
                tabCoordinator.serialized {
                    snapshot.forEach { persisted ->
                        val rowIds = repository.saveWorkspaceSnapshot(
                            persisted.id,
                            persisted.name,
                            persisted.emoji,
                            WorkspaceEntity.THEME_SYSTEM,
                            persisted.sortOrder,
                            persisted.tabs,
                        )
                        val visibleIds = persisted.tabs.mapNotNull { it.stableId }
                        val activeRowId = persisted.activeTabId?.let { stable ->
                            val position = visibleIds.indexOf(stable)
                            if (position != -1) rowIds.getOrNull(position) else null
                        } ?: rowIds.firstOrNull()
                        preferences?.setActiveTabId(persisted.id, activeRowId)
                    }
                    if (activeId != null) preferences?.setActiveWorkspaceId(activeId)
                }
            }
        }
    }

    fun ensureDefaultWorkspace() {
        requireMainThread()
        if (workspaces.isNotEmpty()) return
        val default = Workspace(
            name = "Default",
            emoji = "\uD83D\uDCBC",
            tabs = mutableListOf(),
            activeTabIndex = 0,
        )
        workspaces.add(default)
        workspaceIndex = 0
        // Empty entry: no session allocated until navigation.
        default.tabs.add(Tab(currentUrl = ""))
        default.activeTabIndex = 0
    }

    fun activeWorkspace(): Workspace {
        check(workspaces.isNotEmpty()) { "No workspace available" }
        workspaceIndex = workspaceIndex.coerceIn(workspaces.indices)
        return workspaces[workspaceIndex]
    }

    fun hasTabs(): Boolean = try {
        activeWorkspace().tabs.any { !it.pendingDelete }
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
        workspaces.sumOf { ws -> ws.tabs.count { it.session != null && !it.pendingDelete } }

    fun createNewSession(contextId: UUID, owner: Tab? = null): GeckoSession {
        requireMainThread()
        val settings = GeckoSessionSettings.Builder()
            .contextId(contextId.toString())
            .build()
        val newSession = GeckoSession(settings)
        val ownerId = owner?.id
        val creationGeneration = owner?.generation ?: 0L
        newSession.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                sess: GeckoSession,
                url: String?,
                p2: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                p3: Boolean,
            ) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace != null && tabIndex != -1) {
                    val tab = workspace.tabs[tabIndex]
                    // Generation gate: stale callbacks after close are rejected.
                    if (tab.pendingDelete) return
                    if (ownerId != null && tab.id != ownerId) return
                    if (tab.generation != creationGeneration) return
                    tab.currentUrl = url ?: ""
                }
                if (runCatching { sess == activeTabOrNull()?.session }.getOrDefault(false)) {
                    uiCallbacks?.onUrlChanged(url)
                    // Committed location: any recovery loading state is resolved.
                    uiCallbacks?.onRecoveryLoading(null)
                }
            }
        }
        newSession.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(sess: GeckoSession, title: String?) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace != null && tabIndex != -1) {
                    val tab = workspace.tabs[tabIndex]
                    if (tab.pendingDelete) return
                    if (ownerId != null && tab.id != ownerId) return
                    if (tab.generation != creationGeneration) return
                    tab.title = title ?: ""
                }
            }
        }
        newSession.progressDelegate = object : GeckoSession.ProgressDelegate {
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
                    workspace.tabs[tabIndex]
                } else if (owner != null) {
                    owner
                } else {
                    return
                }
                if (tab.pendingDelete) return
                if (ownerId != null && tab.id != ownerId) return
                if (tab.generation != creationGeneration) return
                if (tab.isPrivate) return
                tab.latestStateCopy = copyString
            }
        }
        newSession.open(runtime)
        return newSession
    }

    /**
     * Coalesced checkpoint request: marks [tab] pending and drains the queue
     * off Main under the coordinator [TabSessionCoordinator.serialized] gate.
     * Snapshot copy already happened on Main; sanitization, crypto, and file
     * work run off Main with no indefinite wait for a new callback.
     */
    fun requestCheckpoint(tab: Tab) {
        requireMainThread()
        if (tab.pendingDelete || tab.isPrivate) return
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
                    // Downgrade must not leave a stale checkpoint behind.
                    runCatching { storage.delete(work.tabId.toString()) }
                    markReloadOnly(work)
                }
                is SessionCheckpointSanitizer.Result.Allowed -> {
                    val checkpoint = sanitized.checkpoint
                    // Re-verify the owner/generation gate on Main before committing.
                    val gateOk = withContext(Dispatchers.Main) {
                        val cur = findTabById(work.tabId)?.second
                        cur != null && tabCoordinator.shouldCommitCheckpoint(
                            hasSanitizedState = true,
                            isPrivate = cur.isPrivate,
                            tabGeneration = cur.generation,
                            writeGeneration = work.generation,
                            pendingDelete = cur.pendingDelete,
                        )
                    }
                    if (!gateOk) {
                        runCatching { storage.delete(work.tabId.toString()) }
                        markReloadOnly(work)
                        continue
                    }
                    val outcome = try {
                        storage.commit(
                            tabId = work.tabId.toString(),
                            workspaceId = work.workspaceId.toString(),
                            generation = work.generation,
                            isPrivate = false,
                            sanitizedState = checkpoint.sanitizedState,
                            isLive = {
                                val cur = runCatching { findTabById(work.tabId)?.second }.getOrNull()
                                cur != null && cur.generation == work.generation &&
                                    !cur.pendingDelete && !cur.isPrivate
                            },
                        )
                    } catch (_: Exception) {
                        RecoveryStorage.CommitResult.Failed("commit-threw")
                    }
                    withContext(Dispatchers.Main) {
                        val cur = findTabById(work.tabId)?.second
                        if (cur == null || cur.generation != work.generation || cur.pendingDelete) {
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
            if (cur.generation != work.generation || cur.pendingDelete) return@withContext
            cur.recoveryQuality = RecoveryQuality.RELOAD_ONLY
            cur.recoveryFallbackUrl = SafeNavigationUrl.produce(cur.currentUrl) ?: ""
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
        val storage = recoveryStorage
        val targetSession = session
        val qualityHint = tab.recoveryQuality
        val hintedText = loadingTextFor(qualityHint.takeIf { it != RecoveryQuality.NONE })
        if (hintedText != null) uiCallbacks?.onRecoveryLoading(hintedText)
        if (storage == null) {
            fallbackReloadOrEmpty(workspace, tab, session)
            return
        }
        metadataScope.launch {
            val loaded = try {
                tabCoordinator.serialized {
                    storage.load(
                        tabId = tab.id.toString(),
                        workspaceId = workspace.id.toString(),
                        generation = tab.generation,
                        engineBuild = engineBuild,
                        isPrivate = tab.isPrivate,
                    )
                }
            } catch (_: Exception) {
                RecoveryStorage.LoadResult.Miss("load-threw")
            }
            withContext(Dispatchers.Main) {
                // Restore only into the live original owner/generation/session.
                val live = findTabById(tab.id)?.second
                if (live == null || live !== tab || live.pendingDelete ||
                    live.generation != tab.generation || live.session !== targetSession
                ) {
                    return@withContext
                }
                when (loaded) {
                    is RecoveryStorage.LoadResult.Hit -> {
                        val restored = tryRestoreEngineState(session, loaded.sanitizedState)
                        if (restored) {
                            tab.recoveryQuality = RecoveryQuality.CHECKPOINT
                            tab.recoveryFallbackUrl = loaded.safeFallbackUrl
                            uiCallbacks?.onRecoveryLoading(loadingTextFor(RecoveryQuality.CHECKPOINT))
                            uiCallbacks?.onEmptyRecoveryChanged(false)
                        } else {
                            // Compatible state unusable: honest safe-URL reload.
                            tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                            val safe = SafeNavigationUrl.revalidate(loaded.safeFallbackUrl)
                                ?: SafeNavigationUrl.revalidate(tab.currentUrl)
                            if (safe != null) {
                                tab.recoveryFallbackUrl = safe
                                try {
                                    session.loadUri(safe)
                                } catch (_: Exception) {
                                }
                                tab.currentUrl = safe
                                uiCallbacks?.onRecoveryLoading(loadingTextFor(RecoveryQuality.RELOAD_ONLY))
                                uiCallbacks?.onEmptyRecoveryChanged(false)
                            } else {
                                tab.recoveryFallbackUrl = ""
                                uiCallbacks?.onRecoveryLoading(null)
                                uiCallbacks?.onEmptyRecoveryChanged(true)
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
            session.restoreState(state)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun fallbackReloadOrEmpty(workspace: Workspace, tab: Tab, session: GeckoSession) {
        // Must run on Main; callers guarantee Main.
        val safe = SafeNavigationUrl.revalidate(tab.currentUrl.ifEmpty { null })
            ?: SafeNavigationUrl.revalidate(tab.recoveryFallbackUrl.ifEmpty { null })
        if (safe != null) {
            tab.recoveryQuality = RecoveryQuality.RELOAD_ONLY
            tab.recoveryFallbackUrl = safe
            try {
                session.loadUri(safe)
            } catch (_: Exception) {
            }
            tab.currentUrl = safe
            uiCallbacks?.onRecoveryLoading(loadingTextFor(RecoveryQuality.RELOAD_ONLY))
            uiCallbacks?.onEmptyRecoveryChanged(false)
        } else {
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
            uiCallbacks?.onRecoveryLoading(null)
            // Empty recovery card retains URL input and Close (no safe URL here).
            uiCallbacks?.onEmptyRecoveryChanged(true)
            if (tab.session == null) uiCallbacks?.onFocusUrlInput()
        }
    }

    fun loadingTextFor(quality: RecoveryQuality?): String? = when (quality) {
        RecoveryQuality.CHECKPOINT -> "Restoring page…"
        RecoveryQuality.RELOAD_ONLY -> "Reloading page…"
        else -> null
    }

    private fun findTabById(tabId: UUID): Pair<Workspace, Tab>? {
        for (workspace in workspaces) {
            for (tab in workspace.tabs) {
                if (tab.id == tabId) return workspace to tab
            }
        }
        return null
    }

    /** Ensure [tab] has a live session, evicting the oldest inactive one at the bound. */
    private fun ensureSessionForTab(workspace: Workspace, tab: Tab): GeckoSession? {
        if (tab.session != null || tab.pendingDelete) return tab.session
        val bound = effectiveSessionBound()
        if (residentSessionCount() >= bound) {
            val activeId = activeTabOrNull()?.id
            val victim = workspaces
                .flatMap { it.tabs }
                .filter { it.session != null && !it.pendingDelete && it.id != tab.id && it.id != activeId }
                .minByOrNull { it.lastActiveSeq }
                ?: workspaces.flatMap { it.tabs }
                    .firstOrNull { it.session != null && !it.pendingDelete && it.id != tab.id && it.id != activeId }
                ?: return null
            // Checkpoint the victim before eviction when a snapshot exists.
            try {
                requestCheckpoint(victim)
            } catch (_: Exception) {
            }
            // Victim close completes before the replacement opens.
            try {
                victim.session?.setActive(false)
            } catch (_: Exception) {
            }
            try {
                victim.session?.close()
            } catch (_: Exception) {
            }
            victim.session = null
        }
        val session = try {
            createNewSession(workspace.id, tab)
        } catch (_: Exception) {
            return null
        }
        tab.session = session
        // Restore-after-open: compatible checkpoint or safe-URL fallback.
        // open(runtime) has completed inside createNewSession before this call.
        if (tab.latestStateCopy != null || checkpointFile(tab.id).isFile) {
            try {
                restoreAfterOpen(workspace, tab, session)
            } catch (_: Exception) {
            }
        }
        return session
    }

    fun navigate(input: String) {
        requireMainThread()
        val target = resolveNavigationUrl(input) ?: return
        var workspace = activeWorkspace()
        var tab = workspace.activeTabOrNull()
        if (tab == null) {
            // Empty workspace: create the entry, then navigate it.
            val fresh = Tab(currentUrl = "")
            workspace.tabs.add(fresh)
            workspace.activeTabIndex = workspace.tabs.lastIndex
            tab = fresh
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
        tab.session?.setActive(true)
        try {
            session.loadUri(target)
        } catch (_: Exception) {
        }
        tab.currentUrl = target
        tab.lastActiveSeq = ++activeSeq
    }

    fun goBack() {
        requireMainThread()
        try {
            activeTabOrNull()?.session?.goBack()
        } catch (_: Exception) {
        }
    }

    fun goForward() {
        requireMainThread()
        try {
            activeTabOrNull()?.session?.goForward()
        } catch (_: Exception) {
        }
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
            previous.session?.let {
                try {
                    it.setActive(false)
                } catch (_: Exception) {
                }
            }
        }
        val newTab = Tab(currentUrl = "")
        workspace.tabs.add(newTab)
        workspace.activeTabIndex = workspace.tabs.lastIndex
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
        val visible = workspace.tabs.filterNot { it.pendingDelete }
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
            try {
                previous.session?.setActive(false)
            } catch (_: Exception) {
            }
        }
        val duplicate = Tab(currentUrl = safe)
        // Insert directly after the source, then activate it.
        val sourcePos = workspace.tabs.indexOfFirst { it.id == source.id }
        if (sourcePos != -1) {
            workspace.tabs.add(sourcePos + 1, duplicate)
            workspace.activeTabIndex = sourcePos + 1
        } else {
            workspace.tabs.add(duplicate)
            workspace.activeTabIndex = workspace.tabs.lastIndex
        }
        duplicate.lastActiveSeq = ++activeSeq
        // Fresh same-context navigation using only the safe URL (no history/form/scroll).
        val session = ensureSessionForTab(workspace, duplicate)
        if (session != null) {
            try {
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

    fun switchToTab(newTabIndex: Int) {
        requireMainThread()
        val workspace = activeWorkspace()
        if (newTabIndex !in workspace.tabs.indices) return
        val target = workspace.tabs[newTabIndex]
        if (target.pendingDelete) return
        if (workspace.activeTabIndex in workspace.tabs.indices) {
            if (newTabIndex == workspace.activeTabIndex) return
            workspace.activeTabOrNull()?.let { previous ->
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
        }
        workspace.activeTabIndex = newTabIndex
        // Nonresident tabs: prefer encrypted checkpoint restore; else safe-URL
        // reload; no safe URL -> empty card with URL input.
        if (target.session == null) {
            val hasCheckpoint = try {
                checkpointFile(target.id).isFile
            } catch (_: Exception) {
                false
            }
            if (hasCheckpoint || target.recoveryQuality == RecoveryQuality.CHECKPOINT) {
                val session = ensureSessionForTab(workspace, target)
                // restoreAfterOpen (async) owns navigation; show honest loading text now.
                if (session == null) {
                    uiCallbacks?.onRecoveryLoading(null)
                    uiCallbacks?.onEmptyRecoveryChanged(true)
                } else {
                    uiCallbacks?.onRecoveryLoading(loadingTextFor(RecoveryQuality.CHECKPOINT))
                }
            } else {
                val safe = SafeNavigationUrl.revalidate(target.currentUrl.ifEmpty { null })
                    ?: SafeNavigationUrl.revalidate(target.recoveryFallbackUrl.ifEmpty { null })
                if (safe != null) {
                    target.currentUrl = safe
                    target.recoveryQuality = RecoveryQuality.RELOAD_ONLY
                    target.recoveryFallbackUrl = safe
                    val session = ensureSessionForTab(workspace, target)
                    if (session != null && !checkpointFile(target.id).isFile) {
                        try {
                            session.loadUri(safe)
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
        } else {
            uiCallbacks?.onEmptyRecoveryChanged(false)
            uiCallbacks?.onRecoveryLoading(
                loadingTextFor(target.recoveryQuality.takeIf { it != RecoveryQuality.NONE }),
            )
        }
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
     * Permanent close with generation gate + durable deletion marker.
     * Session cleanup runs on Main, file cleanup on IO, then row/pointer
     * removal. Closing the last tab exposes the empty workspace (zero sessions).
     */
    fun closeTab(tabIndex: Int) {
        requireMainThread()
        val workspace = activeWorkspace()
        if (tabIndex !in workspace.tabs.indices) return
        val tabToClose = workspace.tabs[tabIndex]
        if (tabToClose.pendingDelete) return
        val closingActive = tabIndex == workspace.activeTabIndex
        val tabId = tabToClose.id.toString()
        val workspaceId = workspace.id.toString()
        // Invalidate generations so stale callbacks are rejected; hide immediately.
        tabToClose.generation += 1
        tabToClose.pendingDelete = true
        tabToClose.latestStateCopy = null
        pendingCheckpoints.remove(tabToClose.id)
        if (closingActive) {
            try {
                tabToClose.session?.setActive(false)
            } catch (_: Exception) {
            }
        }
        try {
            tabToClose.session?.close()
        } catch (_: Exception) {
        }
        tabToClose.session = null
        workspace.tabs.removeAt(tabIndex)
        if (workspace.tabs.isEmpty()) {
            workspace.activeTabIndex = 0
        } else {
            if (closingActive) {
                workspace.activeTabIndex = maxOf(0, tabIndex - 1)
                    .coerceIn(workspace.tabs.indices)
            } else if (tabIndex < workspace.activeTabIndex) {
                workspace.activeTabIndex -= 1
            }
            workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(workspace.tabs.indices)
            if (closingActive) {
                workspace.tabs.getOrNull(workspace.activeTabIndex)?.let {
                    it.lastActiveSeq = ++activeSeq
                    try {
                        it.session?.setActive(true)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(workspace.activeTabOrNull()?.currentUrl ?: "")
        if (!hasTabs()) uiCallbacks?.onFocusUrlInput()
        // Durable marker first, then files on IO, then row removal; failures stay tombstoned.
        val repository = metadataRepository
        if (repository != null) {
            metadataScope.launch {
                runCatching {
                    tabCoordinator.serialized {
                        repository.markTabForDeletion(tabId, workspaceId)
                        cleanupTabFiles(tabToClose.id)
                        repository.removeDeletedTabRow(tabId)
                        repository.clearDeletionMarker(tabId)
                    }
                }.onFailure {
                    runCatching { repository.bumpMarkerAttempts(tabId) }
                }
            }
        }
    }

    private fun cleanupTabFiles(tabId: UUID) {
        // Ciphertext-only checkpoints under noBackupFilesDir; never backed up.
        try {
            File(sessionsDir(), "${tabId}.state").delete()
        } catch (_: Exception) {
        }
        try {
            File(sessionsDir(), "${tabId}.state.tmp").delete()
        } catch (_: Exception) {
        }
        // Legacy migration: old filesDir/sessions locations.
        try {
            val legacyDir = File(filesDir, "sessions/${tabId}")
            if (legacyDir.exists()) legacyDir.deleteRecursively()
        } catch (_: Exception) {
        }
        try {
            File(File(filesDir, "sessions"), "${tabId}.state").delete()
        } catch (_: Exception) {
        }
    }

    fun createWorkspace(
        name: String = "New Workspace",
        emoji: String = "\u2620\uFE0F",
    ): Workspace {
        requireMainThread()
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
            name = name,
            emoji = emoji,
            tabs = mutableListOf(),
            activeTabIndex = 0,
        )
        workspaces.add(newWorkspace)
        workspaceIndex = workspaces.lastIndex
        val newTab = Tab(currentUrl = "")
        newWorkspace.tabs.add(newTab)
        newWorkspace.activeTabIndex = 0
        newTab.lastActiveSeq = ++activeSeq
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(newTab.currentUrl)
        uiCallbacks?.onFocusUrlInput()
        return newWorkspace
    }

    fun switchToWorkspace(newIndex: Int) {
        requireMainThread()
        if (newIndex == workspaceIndex) return
        if (newIndex !in workspaces.indices) return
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
        workspaceIndex = newIndex
        val workspace = activeWorkspace()
        if (workspace.tabs.isEmpty()) {
            workspace.tabs.add(Tab(currentUrl = ""))
            workspace.activeTabIndex = 0
        } else {
            workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(workspace.tabs.indices)
        }
        activeTabOrNull()?.let {
            it.lastActiveSeq = ++activeSeq
            try {
                it.session?.setActive(true)
            } catch (_: Exception) {
            }
        }
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(activeTabOrNull()?.currentUrl ?: "")
        if (activeTabOrNull()?.session == null) uiCallbacks?.onFocusUrlInput()
    }

    fun activateForeground() {
        requireMainThread()
        if (workspaces.isEmpty()) return
        val foreground = activeTabOrNull()?.session ?: return
        for (workspace in workspaces) {
            for (tab in workspace.tabs) {
                val sess = tab.session ?: continue
                if (sess != foreground) {
                    try {
                        sess.setActive(false)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        try {
            foreground.setActive(true)
        } catch (_: Exception) {
        }
    }

    fun visibleTabCount(): Int = try {
        activeWorkspace().tabs.count { !it.pendingDelete }
    } catch (_: Exception) {
        0
    }

    fun notifyToolbarState() {
        if (workspaces.isEmpty()) return
        val workspace = activeWorkspace()
        val count = workspace.tabs.count { !it.pendingDelete }
        uiCallbacks?.onToolbarStateChanged(workspace.emoji, count)
    }

    private fun findTab(sess: GeckoSession): Pair<Workspace?, Int> {
        for (workspace in workspaces) {
            val index = workspace.tabs.indexOfFirst { it.session == sess }
            if (index != -1) return workspace to index
        }
        return null to -1
    }

    private fun requireMainThread() {
        if (Looper.getMainLooper() != null &&
            Looper.myLooper() != Looper.getMainLooper()
        ) {
            throw IllegalStateException("Must be called on the main thread")
        }
    }

    companion object {
        private const val TAG = "FlowlynxApp"

        /** Bound on retained engine snapshot copies; oversized copies skip checkpointing. */
        const val MAX_STATE_COPY_CHARS: Int = 500_000

        @JvmStatic
        fun toSearchUrl(query: String): String = NavigationRouter.toSearchUrl(query)

        @JvmStatic
        fun resolveNavigationUrl(rawInput: String): String? =
            NavigationRouter.resolveNavigationUrl(rawInput)
    }
}
