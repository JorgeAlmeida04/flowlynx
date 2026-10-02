package com.flowlynx

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.flowlynx.browser.tabs.TabsSheet
import com.flowlynx.browser.toolbar.ToolbarFragment
import com.flowlynx.browser.toolbar.ToolbarListener
import com.flowlynx.browser.workspaces.WorkspaceSheet
import com.google.android.material.color.DynamicColors
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

class MainActivity : AppCompatActivity(), ToolbarListener, FlowlynxApp.UiCallbacks {

    private lateinit var coordinator: FlowlynxApp
    private lateinit var geckoView: GeckoView
    private lateinit var toolbarFragment: ToolbarFragment

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DynamicColors.applyToActivityIfAvailable(this)
        setContentView(R.layout.activity_main)

        coordinator = application as FlowlynxApp
        coordinator.ensureDefaultWorkspace()
        coordinator.uiCallbacks = this

        geckoView = findViewById(R.id.my_geckoview)
        toolbarFragment =
            supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment
        toolbarFragment.listener = this

        attachSession(coordinator.activeTab().session)
        toolbarFragment.updateUrlText(coordinator.activeTab().currentUrl)
        toolbarFragment.updateToolbarButtons(
            coordinator.activeWorkspace().emoji,
            coordinator.activeWorkspace().tabs.size
        )
        if (coordinator.activeTab().currentUrl.isEmpty()) {
            coordinator.navigate("https://duckduckgo.com")
        }
    }

    override fun onResume() {
        super.onResume()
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
        if (::coordinator.isInitialized) {
            try {
                coordinator.activateForeground()
            } catch (_: Exception) {
            }
        }
    }

    override fun onDestroy() {
        if (::coordinator.isInitialized && coordinator.uiCallbacks === this) {
            coordinator.uiCallbacks = null
        }
        if (::toolbarFragment.isInitialized && toolbarFragment.listener === this) {
            toolbarFragment.listener = null
        }
        if (::geckoView.isInitialized) {
            try {
                geckoView.session?.setActive(false)
            } catch (_: Exception) {
            }
            try {
                geckoView.releaseSession()
            } catch (_: Exception) {
            }
        }
        super.onDestroy()
    }

    private fun attachSession(session: GeckoSession) {
        val current = try {
            geckoView.session
        } catch (_: Exception) {
            null
        }
        if (current != null && current !== session) {
            try {
                current.setActive(false)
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

    private fun refreshToolbar() {
        val workspace = coordinator.activeWorkspace()
        toolbarFragment.updateUrlText(coordinator.activeTab().currentUrl)
        toolbarFragment.updateToolbarButtons(workspace.emoji, workspace.tabs.size)
    }

    override fun onGoCLicked(url: String) {
        coordinator.navigate(url)
    }

    override fun onBackClicked() {
        coordinator.goBack()
    }

    override fun onForwardClicked() {
        coordinator.goForward()
    }

    override fun onMenuClick() {
    }

    override fun onTabsClick() {
        val sheet = TabsSheet(
            tabs = coordinator.activeWorkspace().tabs,
            onTabSelected = { index ->
                coordinator.switchToTab(index)
                attachSession(coordinator.activeTab().session)
                refreshToolbar()
            },
            onNewTabClicked = {
                coordinator.createTab()
                attachSession(coordinator.activeTab().session)
                refreshToolbar()
            },
            onTabClosed = { index ->
                val closingActive =
                    index == coordinator.activeWorkspace().activeTabIndex
                val closingSession = coordinator.activeWorkspace().tabs.getOrNull(index)?.session
                coordinator.closeTab(index)
                if (closingActive && closingSession != null && geckoView.session === closingSession) {
                    geckoView.releaseSession()
                }
                attachSession(coordinator.activeTab().session)
                refreshToolbar()
            }
        )
        sheet.show(supportFragmentManager, "TabsSheet")
    }

    override fun onWorkspaceClick() {
        val sheet = WorkspaceSheet(
            workspaces = coordinator.workspaces,
            activeWorkspaceIndex = coordinator.workspaceIndex,
            onWorkspaceSwitched = { index ->
                coordinator.switchToWorkspace(index)
                attachSession(coordinator.activeTab().session)
                refreshToolbar()
            },
            onNewWorkspaceClicked = {
                coordinator.createWorkspace()
                attachSession(coordinator.activeTab().session)
                refreshToolbar()
            }
        )
        sheet.show(supportFragmentManager, "WorkspacesSheet")
    }

    override fun onUrlChanged(url: String?) {
        runOnUiThread {
            toolbarFragment.updateUrlText(url)
        }
    }

    override fun onToolbarStateChanged(emoji: String, tabCount: Int) {
        runOnUiThread {
            toolbarFragment.updateToolbarButtons(emoji, tabCount)
        }
    }
}
