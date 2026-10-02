package com.flowlynx.browser.workspaces

import com.flowlynx.browser.tabs.Tab
import java.util.UUID

data class Workspace(
    val name: String,
    var emoji: String,
    val tabs: MutableList<Tab> = mutableListOf(),
    var activeTabIndex: Int = 0,
    val id: UUID = UUID.randomUUID()
)
