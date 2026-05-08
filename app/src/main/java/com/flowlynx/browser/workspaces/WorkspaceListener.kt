package com.flowlynx.browser.workspaces

import org.mozilla.geckoview.GeckoSession

interface WorkspaceListener {
    fun onWorkspacesSwitch(workspace: GeckoSession)

    fun onWorkspacesCreation(workspaces: GeckoSession)

    fun onWorkspacesCount(numWorkspaces: Int)
}