package com.flowlynx.browser.workspaces

import org.mozilla.geckoview.GeckoSession

class Workspaces {
    var listener : WorkspaceListener? = null;
    private val workspaces = mutableListOf<GeckoSession>()
    private var activeIndex = 0

    fun onWorkspaceSwitch(workspace: Int) {
        if (workspace in 0..<workspaces.size) {
            activeIndex = workspace
            listener?.onWorkspacesSwitch(workspaces[activeIndex])
        }
    }

    fun onWorkspaceCreation(workspace: GeckoSession) {
        activeIndex = workspaces.size
        workspaces.add(activeIndex, workspace)
        listener?.onWorkspacesCreation(workspaces[activeIndex])
    }

    fun numWorkspaces() {
        listener?.onWorkspacesCount(workspaces.size)
    }
}