package com.flowlynx.browser.tabs

import org.mozilla.geckoview.GeckoSession

data class Tab(
    val session: GeckoSession,
    var currentUrl: String = "",
    var title: String = ""
)