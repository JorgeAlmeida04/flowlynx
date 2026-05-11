package com.flowlynx.browser.workspaces

data class Workspace(
    val name: String,
    val tabs: MutableList<Tab> = mutableListOf(),
    var activeTabIndex: Int = 0
)
