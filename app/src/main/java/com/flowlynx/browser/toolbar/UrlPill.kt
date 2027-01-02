package com.flowlynx.browser.toolbar

import com.flowlynx.browser.NavigationRouter
import com.flowlynx.browser.storage.SafeNavigationUrl

/**
 * Pure URL-pill policy for spec 3.2 (collapsed domain pill + in-place submit).
 *
 * Keeps the I/O matrix unit-testable without Android: lock derivation,
 * submit classification, Back-cancel, editor-drag isolation, and the
 * no-persistence contract. View code in [ToolbarFragment] and routing in
 * `MainActivity` delegate here without forking paths.
 */
object UrlPill {

    /** Tap-to-expand budget: focused input + keyboard within this long. */
    const val EXPAND_BUDGET_MILLIS: Long = 100L

    enum class LockState { NONE, SECURE, NOT_SECURE }

    /**
     * Action taken when tapping the trailing `X` button in the expanded URL editor:
     * - [CLEAR_TEXT]: when the field has any text, clear it while keeping editor focus
     *   and the soft keyboard open so the user can immediately type a new URL/search.
     * - [DISMISS_EDITOR]: when the field is already empty, close the URL editor and
     *   dismiss the keyboard.
     */
    enum class EditorCloseAction { CLEAR_TEXT, DISMISS_EDITOR }

    fun resolveEditorCloseAction(currentDraft: String?): EditorCloseAction =
        if (!currentDraft.isNullOrEmpty()) EditorCloseAction.CLEAR_TEXT else EditorCloseAction.DISMISS_EDITOR

    sealed interface SubmitDecision {
        /** Empty/whitespace: silent collapse, no navigation, no session. */
        data object NoopCollapse : SubmitDecision

        /** Resolved target to navigate via `FlowlynxApp.navigate`. */
        data class Navigate(val target: String) : SubmitDecision

        /** Non-empty input the router cannot resolve: brief local error, no nav. */
        data object RouterError : SubmitDecision
    }

    /** Collapsed label: origin domain only, never the full URL/query. */
    fun domainLabelFor(currentUrl: String?): String {
        if (currentUrl.isNullOrBlank()) return ""
        val safe = SafeNavigationUrl.produce(currentUrl.trim())
            ?: SafeNavigationUrl.revalidate(currentUrl.trim())
            ?: return ""
        return SafeNavigationUrl.domainLabel(safe)
    }

    /** Scheme-derived lock state: HTTPS secure / HTTP not-secure / else none. */
    fun lockStateFor(currentUrl: String?): LockState =
        lockStateFor(currentUrl, null)

    /**
     * Spec 6.3 engine-truthful lock state: a non-null [engineSecure] signal
     * (the tab's last `onSecurityChange.isSecure`) wins over the scheme;
     * null falls back to the scheme-derived state so fresh tabs without a
     * signal still render.
     */
    fun lockStateFor(currentUrl: String?, engineSecure: Boolean?): LockState {
        if (engineSecure == true) return LockState.SECURE
        if (engineSecure == false) return LockState.NOT_SECURE
        val raw = currentUrl?.trim()?.lowercase() ?: return LockState.NONE
        if (raw.isEmpty()) return LockState.NONE
        return when {
            raw.startsWith("https://") -> LockState.SECURE
            raw.startsWith("http://") -> LockState.NOT_SECURE
            else -> LockState.NONE
        }
    }

    /**
     * Origin-dialog message: picks the state line by domain + lock, then
     * combines it with the domain through the caller's localized `template`
     * (the `origin_dialog_message` resource, `%1$s` domain + `%2$s` state) so
     * word order stays localizable. Empty domain yields [noSite] alone.
     */
    fun originMessage(
        domain: String,
        lock: LockState,
        secure: String,
        notSecure: String,
        noSite: String,
        template: String = "%1\$s\n%2\$s",
    ): String {
        if (domain.isEmpty()) return noSite
        val state = when (lock) {
            LockState.SECURE -> secure
            LockState.NOT_SECURE -> notSecure
            LockState.NONE -> noSite
        }
        return try {
            String.format(template, domain, state)
        } catch (_: Exception) {
            noSite
        }
    }

    /** Classify raw editor input per the I/O matrix (default template). */
    fun classifySubmit(rawInput: String?): SubmitDecision =
        classifySubmit(rawInput, NavigationRouter.DEFAULT_SEARCH_TEMPLATE)

    /** Spec 6.1 template-threaded classification; reuses the router, no fork. */
    fun classifySubmit(rawInput: String?, template: String): SubmitDecision {
        if (rawInput.isNullOrBlank()) return SubmitDecision.NoopCollapse
        val resolved = try {
            NavigationRouter.resolveNavigationUrl(rawInput, template)
        } catch (_: Exception) {
            null
        } ?: return SubmitDecision.RouterError
        return SubmitDecision.Navigate(resolved)
    }

    /**
     * Test seam for the router-null branch: a null resolved target for
     * non-blank input must surface as [SubmitDecision.RouterError], never
     * navigation. Production reaches this via [classifySubmit].
     */
    fun decisionForResolved(rawInput: String?, resolved: String?): SubmitDecision {
        if (rawInput.isNullOrBlank()) return SubmitDecision.NoopCollapse
        if (resolved == null) return SubmitDecision.RouterError
        return SubmitDecision.Navigate(resolved)
    }

    /** First Back while expanded cancels editing; never touches history. */
    fun shouldConsumeBack(isExpanded: Boolean): Boolean = isExpanded

    /**
     * Horizontal text-selection/cursor drags are owned by the editor and must
     * never reach scrub/switch detectors. View code calls
     * `requestDisallowInterceptTouchEvent(true)` and returns false so the
     * editor still handles the gesture.
     */
    fun consumesEditorTouch(): Boolean = true

    /**
     * Spec 3.3 scrub preview label: floating volatile title/domain for the
     * previewed tab. Domain-only fallback (never full URL/query); callers
     * prefer the tab title when present and fall back here. Volatile: never
     * persisted, matching [shouldPersistInputInSavedState].
     */
    fun scrubPreviewLabelFor(url: String?): String = domainLabelFor(url)

    /** Scrub needs at least two ordered tabs; a single tab never scrubs. */
    fun isScrubbable(tabCount: Int): Boolean = DockGestures.isScrubbable(tabCount)

    /**
     * Query and full input text stay volatile: never in saved state,
     * DataStore, Room, files, or logs. View code sets `saveEnabled=false` on
     * the editor and never writes input text to bundles/prefs.
     */
    fun shouldPersistInputInSavedState(): Boolean = false
}
