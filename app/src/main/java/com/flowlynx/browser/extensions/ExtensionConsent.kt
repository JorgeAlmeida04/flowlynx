package com.flowlynx.browser.extensions

import org.mozilla.geckoview.WebExtension

/**
 * Spec 5.1 consent payloads for the engine install prompt.
 *
 * Kept separate from [ExtensionInstaller], which must stay free of GeckoView
 * imports for JVM unit tests. Allow grants the install while private browsing
 * and data collection stay denied by default; deny refuses everything.
 * Covered by `ExtensionConsentTest` in androidTest.
 */
object ExtensionConsent {

    /** Consent payload: install granted iff [allow]; private/data denied. */
    fun responseFor(allow: Boolean): WebExtension.PermissionPromptResponse =
        WebExtension.PermissionPromptResponse(allow, false, false)
}
