package com.flowlynx

import android.app.Application
import android.os.Looper
import android.util.Log
import com.flowlynx.browser.NavigationRouter
import com.flowlynx.browser.storage.AppPreferences
import com.flowlynx.browser.storage.BrowserDatabase
import com.flowlynx.browser.storage.MetadataRepository
import com.flowlynx.browser.storage.SafeNavigationUrl
import com.flowlynx.browser.storage.TabSnapshot
import com.flowlynx.browser.storage.WorkspaceEntity
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.workspaces.Workspace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import java.util.UUID

class FlowlynxApp : Application() {

    interface UiCallbacks {
        fun onUrlChanged(url: String?)
        fun onToolbarStateChanged(emoji: String, tabCount: Int)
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

    override fun onCreate() {
        super.onCreate()
        ensureDefaultWorkspace()
        initMetadataStore()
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
        }
    }

    private data class PersistedWorkspace(
        val id: String,
        val name: String,
        val emoji: String,
        val sortOrder: Int,
        val tabs: List<TabSnapshot>,
        val activeTabIndex: Int
    )

    fun persistMetadataSnapshot() {
        val repository = metadataRepository ?: return
        val preferences = appPreferences
        val snapshot = workspaces.mapIndexed { index, workspace ->
            PersistedWorkspace(
                id = workspace.id.toString(),
                name = workspace.name,
                emoji = workspace.emoji,
                sortOrder = index,
                tabs = workspace.tabs.map { tab ->
                    val safe = SafeNavigationUrl.produce(tab.currentUrl) ?: ""
                    TabSnapshot(safe, SafeNavigationUrl.domainLabel(safe))
                },
                activeTabIndex = workspace.activeTabIndex
            )
        }
        val activeId = workspaces.getOrNull(workspaceIndex)?.id?.toString()
        metadataScope.launch {
            runCatching {
                snapshot.forEach { persisted ->
                    val rowIds = repository.saveWorkspaceSnapshot(
                        persisted.id,
                        persisted.name,
                        persisted.emoji,
                        WorkspaceEntity.THEME_SYSTEM,
                        persisted.sortOrder,
                        persisted.tabs
                    )
                    val activeRowId = if (rowIds.isEmpty()) {
                        null
                    } else {
                        rowIds.getOrNull(persisted.activeTabIndex.coerceIn(rowIds.indices))
                    }
                    preferences?.setActiveTabId(persisted.id, activeRowId)
                }
                if (activeId != null) preferences?.setActiveWorkspaceId(activeId)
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
            activeTabIndex = 0
        )
        workspaces.add(default)
        workspaceIndex = 0
        val tab = Tab(createNewSession(default.id), "")
        default.tabs.add(tab)
        default.activeTabIndex = 0
        tab.session.setActive(true)
    }

    fun activeWorkspace(): Workspace {
        check(workspaces.isNotEmpty()) { "No workspace available" }
        workspaceIndex = workspaceIndex.coerceIn(workspaces.indices)
        return workspaces[workspaceIndex]
    }

    fun activeTab(): Tab {
        val workspace = activeWorkspace()
        check(workspace.tabs.isNotEmpty()) { "No tab available" }
        workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(workspace.tabs.indices)
        return workspace.tabs[workspace.activeTabIndex]
    }

    fun createNewSession(contextId: UUID): GeckoSession {
        requireMainThread()
        val settings = GeckoSessionSettings.Builder()
            .contextId(contextId.toString())
            .build()
        val newSession = GeckoSession(settings)
        newSession.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(
                sess: GeckoSession,
                url: String?,
                p2: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
                p3: Boolean
            ) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace != null && tabIndex != -1) {
                    workspace.tabs[tabIndex].currentUrl = url ?: ""
                }
                if (runCatching { sess == activeTab().session }.getOrDefault(false)) {
                    uiCallbacks?.onUrlChanged(url)
                }
            }
        }
        newSession.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(sess: GeckoSession, title: String?) {
                val (workspace, tabIndex) = findTab(sess)
                if (workspace != null && tabIndex != -1) {
                    workspace.tabs[tabIndex].title = title ?: ""
                }
            }
        }
        newSession.open(runtime)
        return newSession
    }

    fun navigate(input: String) {
        requireMainThread()
        val target = resolveNavigationUrl(input) ?: return
        val tab = activeTab()
        tab.session.loadUri(target)
        tab.currentUrl = target
    }

    fun goBack() {
        requireMainThread()
        activeTab().session.goBack()
    }

    fun goForward() {
        requireMainThread()
        activeTab().session.goForward()
    }

    fun createTab(): Tab {
        requireMainThread()
        val workspace = activeWorkspace()
        val newTab = Tab(createNewSession(workspace.id), "")
        workspace.tabs.getOrNull(workspace.activeTabIndex)?.session?.setActive(false)
        workspace.tabs.add(newTab)
        workspace.activeTabIndex = workspace.tabs.lastIndex
        newTab.session.setActive(true)
        notifyToolbarState()
        persistMetadataSnapshot()
        return newTab
    }

    fun switchToTab(newTabIndex: Int) {
        requireMainThread()
        val workspace = activeWorkspace()
        if (newTabIndex !in workspace.tabs.indices) return
        if (workspace.activeTabIndex in workspace.tabs.indices) {
            if (newTabIndex == workspace.activeTabIndex) return
            workspace.tabs[workspace.activeTabIndex].session.setActive(false)
        }
        workspace.activeTabIndex = newTabIndex
        workspace.tabs[newTabIndex].session.setActive(true)
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(workspace.tabs[newTabIndex].currentUrl)
    }

    fun closeTab(tabIndex: Int) {
        requireMainThread()
        val workspace = activeWorkspace()
        if (tabIndex !in workspace.tabs.indices) return
        val tabToClose = workspace.tabs[tabIndex]
        val closingActive = tabIndex == workspace.activeTabIndex
        if (closingActive) {
            tabToClose.session.setActive(false)
        }
        tabToClose.session.close()
        workspace.tabs.removeAt(tabIndex)
        if (workspace.tabs.isEmpty()) {
            val newTab = Tab(createNewSession(workspace.id), "")
            workspace.tabs.add(newTab)
            workspace.activeTabIndex = 0
            newTab.session.setActive(true)
        } else {
            if (closingActive) {
                workspace.activeTabIndex = maxOf(0, tabIndex - 1)
                workspace.tabs[workspace.activeTabIndex].session.setActive(true)
            } else if (tabIndex < workspace.activeTabIndex) {
                workspace.activeTabIndex -= 1
            }
        }
        workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(workspace.tabs.indices)
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(workspace.tabs[workspace.activeTabIndex].currentUrl)
    }

    fun createWorkspace(
        name: String = "New Workspace",
        emoji: String = "\u2620\uFE0F"
    ): Workspace {
        requireMainThread()
        runCatching { activeTab() }.getOrNull()?.session?.setActive(false)
        val newWorkspace = Workspace(
            name = name,
            emoji = emoji,
            tabs = mutableListOf(),
            activeTabIndex = 0
        )
        workspaces.add(newWorkspace)
        workspaceIndex = workspaces.lastIndex
        val newTab = Tab(createNewSession(newWorkspace.id), "")
        newWorkspace.tabs.add(newTab)
        newWorkspace.activeTabIndex = 0
        newTab.session.setActive(true)
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(newTab.currentUrl)
        return newWorkspace
    }

    fun switchToWorkspace(newIndex: Int) {
        requireMainThread()
        if (newIndex == workspaceIndex) return
        if (newIndex !in workspaces.indices) return
        runCatching { activeTab() }.getOrNull()?.session?.setActive(false)
        workspaceIndex = newIndex
        val workspace = activeWorkspace()
        if (workspace.tabs.isEmpty()) {
            val newTab = Tab(createNewSession(workspace.id), "")
            workspace.tabs.add(newTab)
            workspace.activeTabIndex = 0
        } else {
            workspace.activeTabIndex = workspace.activeTabIndex.coerceIn(workspace.tabs.indices)
        }
        activeTab().session.setActive(true)
        notifyToolbarState()
        persistMetadataSnapshot()
        uiCallbacks?.onUrlChanged(activeTab().currentUrl)
    }

    fun activateForeground() {
        requireMainThread()
        if (workspaces.isEmpty()) return
        if (activeWorkspace().tabs.isEmpty()) return
        val foreground = activeTab().session
        for (workspace in workspaces) {
            for (tab in workspace.tabs) {
                if (tab.session != foreground) {
                    tab.session.setActive(false)
                }
            }
        }
        foreground.setActive(true)
    }

    fun notifyToolbarState() {
        if (workspaces.isEmpty()) return
        val workspace = activeWorkspace()
        uiCallbacks?.onToolbarStateChanged(workspace.emoji, workspace.tabs.size)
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

        @JvmStatic
        fun toSearchUrl(query: String): String = NavigationRouter.toSearchUrl(query)

        @JvmStatic
        fun resolveNavigationUrl(rawInput: String): String? =
            NavigationRouter.resolveNavigationUrl(rawInput)
    }
}
