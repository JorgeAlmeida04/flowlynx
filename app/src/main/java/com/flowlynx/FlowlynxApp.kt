package com.flowlynx

import android.app.Application
import android.os.Looper
import com.flowlynx.browser.NavigationRouter
import com.flowlynx.browser.tabs.Tab
import com.flowlynx.browser.workspaces.Workspace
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

    override fun onCreate() {
        super.onCreate()
        ensureDefaultWorkspace()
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
        @JvmStatic
        fun toSearchUrl(query: String): String = NavigationRouter.toSearchUrl(query)

        @JvmStatic
        fun resolveNavigationUrl(rawInput: String): String? =
            NavigationRouter.resolveNavigationUrl(rawInput)
    }
}
