package com.flowlynx.browser.toolbar

interface ToolbarListener {
    fun onGoCLicked(url: String)
    fun onBackClicked()
    fun onWorkspaceSwitch()
    fun onMenuClick()
    fun onWorkspaceCreation()
}