package com.flowlynx.browser.workspaces

import org.mozilla.geckoview.GeckoSession

data class Tab(
    val session: GeckoSession,
    var currentUrl: String = ""
)
