package com.flowlynx.browser.storage

import java.net.URI

/**
 * Pure-JVM external web-link routing decisions for spec 3.5.
 *
 * No Android/Gecko types: mode sanitization, strict external URL validation,
 * destination resolution, and the standard-only Inbox guard all stay
 * unit-testable. `AppPreferences` and `FlowlynxApp` delegate here so durable
 * writers and session admission reuse one policy.
 */
object ExternalIntentRouting {

    const val MODE_ACTIVE = "ACTIVE_WORKSPACE"
    const val MODE_INBOX = "DEFAULT_INBOX"
    const val MODE_PROMPT = "PROMPT"

    /** Unknown/blank modes fall back to the active workspace. */
    fun sanitizeRoutingMode(raw: String?): String = when (raw) {
        MODE_ACTIVE, MODE_INBOX, MODE_PROMPT -> raw
        else -> MODE_ACTIVE
    }

    /**
     * Pure next-value for the Inbox pointer: a private selection never changes
     * the durable pointer (null clears it). Mirrors the active-pointer rule.
     */
    fun nextInboxPointer(current: String?, requested: String?, isPrivate: Boolean): String? =
        if (isPrivate) current else requested

    /** True means reject before DataStore: private IDs are never an Inbox. */
    fun shouldRejectInboxPointer(isPrivate: Boolean): Boolean = isPrivate

    /**
     * Strict external validation: full `http(s)` URI only, no userinfo, valid
     * host. Returns the trimmed full URI (query/fragment preserved for the
     * live load) or null for malformed input. Never a search fallback:
     * malformed input is an error, never an implicit launch.
     */
    fun validateExternalUrl(raw: String?): String? {
        val input = raw?.trim() ?: return null
        if (input.isEmpty()) return null
        if (input.any { it.isWhitespace() }) return null
        val uri = try {
            URI(input)
        } catch (_: Exception) {
            return null
        }
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.userInfo != null) return null
        val authority = uri.authority ?: return null
        if ("@" in authority) return null
        val host = try {
            uri.host
        } catch (_: Exception) {
            null
        } ?: return null
        if (host.isEmpty()) return null
        return input
    }

    sealed interface ExternalDestination {
        data class ToWorkspace(val workspaceId: String) : ExternalDestination
        data object Prompt : ExternalDestination
        data object None : ExternalDestination
    }

    /**
     * Destination resolution over standard workspaces only.
     *
     * - ACTIVE: active id when still present, else first standard by order.
     * - INBOX: designated standard id when still present, else Prompt
     *   (link preserved, never dropped).
     * - PROMPT: always Prompt when at least one standard workspace exists.
     * - Empty standard order yields None (error, no tab).
     */
    fun resolveDestination(
        sanitizedMode: String,
        inboxId: String?,
        orderedStandardIds: List<String>,
        activeId: String?,
    ): ExternalDestination {
        if (orderedStandardIds.isEmpty()) return ExternalDestination.None
        return when (sanitizedMode) {
            MODE_PROMPT -> ExternalDestination.Prompt
            MODE_INBOX -> {
                if (inboxId != null && orderedStandardIds.contains(inboxId)) {
                    ExternalDestination.ToWorkspace(inboxId)
                } else {
                    ExternalDestination.Prompt
                }
            }
            else -> {
                if (activeId != null && orderedStandardIds.contains(activeId)) {
                    ExternalDestination.ToWorkspace(activeId)
                } else {
                    ExternalDestination.ToWorkspace(orderedStandardIds.first())
                }
            }
        }
    }
}
