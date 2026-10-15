package com.flowlynx.browser.permissions

/** Main-confined lifetime of one engine request, including its Android handoff. */
class PermissionRequestState {
    enum class Stage { LOOKUP, NATIVE_CONSENT, OS_HANDOFF, TERMINAL }

    var stage: Stage = Stage.LOOKUP
        private set

    val isTerminal: Boolean get() = stage == Stage.TERMINAL

    fun beginNativeConsent(): Boolean {
        if (stage != Stage.LOOKUP) return false
        stage = Stage.NATIVE_CONSENT
        return true
    }

    fun beginOsHandoff(): Boolean {
        if (stage != Stage.NATIVE_CONSENT) return false
        stage = Stage.OS_HANDOFF
        return true
    }

    /** A positive button dismisses the native dialog while Android owns the request. */
    fun shouldCancelOnNativeDismiss(): Boolean = stage == Stage.NATIVE_CONSENT

    /** Call before publishing decisions or invoking any engine callback. */
    fun claimTerminal(): Boolean {
        if (isTerminal) return false
        stage = Stage.TERMINAL
        return true
    }
}
