package com.flowlynx.browser.workspaces

import org.mozilla.geckoview.GeckoSession

data class Workspace(
    val session: GeckoSession,
    var currentUrl: String = ""
)
