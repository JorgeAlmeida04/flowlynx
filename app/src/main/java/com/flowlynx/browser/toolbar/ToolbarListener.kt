package com.flowlynx.browser.toolbar

interface ToolbarListener {
    fun onGoCLicked(url: String)
    fun onBackClicked()
    fun onMenuClick()
    fun onTabsClick()
    fun onWorkspaceClick()
}