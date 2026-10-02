package com.flowlynx

import android.os.Bundle
import android.widget.Toast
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
    private var recoveryStatus: android.widget.TextView? = null
    private var emptyRecoveryCard: android.view.View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DynamicColors.applyToActivityIfAvailable(this)
        setContentView(R.layout.activity_main)

        coordinator = application as FlowlynxApp
        coordinator.ensureDefaultWorkspace()
        coordinator.uiCallbacks = this

        geckoView = findViewById(R.id.my_geckoview)
        recoveryStatus = findViewById(R.id.recovery_status)
        emptyRecoveryCard = findViewById(R.id.empty_recovery_card)
        findViewById<android.view.View>(R.id.btn_recovery_close)?.setOnClickListener {
            showEmptyRecovery(false)
            try {
                toolbarFragment.focusUrlInput()
            } catch (_: Exception) {
            }
        }
        toolbarFragment =
            supportFragmentManager.findFragmentById(R.id.toolbar_fragment) as ToolbarFragment
        toolbarFragment.listener = this

        attachActiveSession()
        toolbarFragment.updateUrlText(coordinator.activeTabOrNull()?.currentUrl ?: "")
        toolbarFragment.updateToolbarButtons(
            coordinator.activeWorkspace().emoji,
            coordinator.visibleTabCount()
        )
        if (coordinator.activeTabOrNull()?.session == null) {
            toolbarFragment.focusUrlInput()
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

    private fun attachSession(session: GeckoSession?) {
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

    private fun attachActiveSession() {
        attachSession(coordinator.activeTabOrNull()?.session)
        refreshRecoveryUi()
    }

    private fun refreshToolbar() {
        val workspace = coordinator.activeWorkspace()
        toolbarFragment.updateUrlText(coordinator.activeTabOrNull()?.currentUrl ?: "")
        toolbarFragment.updateToolbarButtons(workspace.emoji, coordinator.visibleTabCount())
        refreshRecoveryUi()
    }

    /** Honest loading text by actual recovery quality; empty card when NONE. */
    private fun refreshRecoveryUi() {
        val tab = coordinator.activeTabOrNull()
        val quality = tab?.recoveryQuality
        val text = quality?.let { coordinator.loadingTextFor(it) }
        showRecoveryLoading(text)
        val showEmpty = tab != null && tab.session == null &&
            (quality == null || quality == com.flowlynx.browser.recovery.RecoveryQuality.NONE)
        showEmptyRecovery(showEmpty)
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
        coordinator.navigate(url)
        attachActiveSession()
        refreshToolbar()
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
        )
        sheet.show(supportFragmentManager, "TabsSheet")
    }

    override fun onWorkspaceClick() {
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

    override fun onFocusUrlInput() {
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

    override fun onRecoveryLoading(text: String?) {
        showRecoveryLoading(text)
    }

    override fun onEmptyRecoveryChanged(show: Boolean) {
        showEmptyRecovery(show)
    }
}
