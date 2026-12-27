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

    /** Consent payload: install granted iff [allow]; private/data denied by default. */
    fun responseFor(allow: Boolean): WebExtension.PermissionPromptResponse =
        responseFor(allow = allow, allowPrivateBrowsing = false)

    /**
     * Consent payload with explicit private-browsing authorization.
     * Denying the install always forces private browsing and data collection off.
     */
    fun responseFor(
        allow: Boolean,
        allowPrivateBrowsing: Boolean,
    ): WebExtension.PermissionPromptResponse =
        WebExtension.PermissionPromptResponse(allow, allow && allowPrivateBrowsing, false)
}
