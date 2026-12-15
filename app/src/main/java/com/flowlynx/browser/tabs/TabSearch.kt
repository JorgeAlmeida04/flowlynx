package com.flowlynx.browser.tabs

import com.flowlynx.browser.storage.SafeNavigationUrl
import java.util.Locale

/**
 * Pure-JVM CAP-4 cross-workspace Tab Search contract.
 *
 * All data is volatile RAM-only and derived from the live in-memory workspace
 * graph plus existing sanitized [com.flowlynx.browser.history.HistoryInspector]
 * snapshots. No persistence, logging, or raw URL is ever surfaced: matching
 * uses title/domain/workspace/owner, history URLs are revalidated through
 * [SafeNavigationUrl] (query/fragment/userinfo removed), and deduped/capped.
 *
 * Ordering: open tabs (standard workspaces in order, then active private tabs
 * badged `Private`), pins (omitted in Private), then history (typed query
 * only, deduped safe URLs, max [HISTORY_MAX]).
 */
object TabSearch {

    const val QUERY_MAX_LENGTH: Int = TabsSheet.FILTER_MAX_LENGTH

    const val HISTORY_MAX: Int = 8

    const val NO_MATCH_MESSAGE: String = "No matching tabs, pins, or history"

    /** Distinct prompt shown for an empty result set while the query is blank. */
    const val BLANK_QUERY_MESSAGE: String = "Search open tabs, pins, and history"

    /** Alias used by empty-state helpers/tests. */
    const val EMPTY_MESSAGE: String = NO_MATCH_MESSAGE

    const val BADGE_PRIVATE: String = "Private"
    const val BADGE_PIN: String = "Pin"
    const val BADGE_HISTORY: String = "History"
    const val BADGE_PRIVATE_HISTORY: String = "Private History"

    enum class Kind {
        TAB,
        PIN,
        HISTORY,
    }

    data class WorkspaceInput(
        val id: String,
        val name: String,
        val isPrivate: Boolean = false,
        val tabs: List<TabInput> = emptyList(),
    )

    data class TabInput(
        val tabId: String,
        val title: String,
        val domain: String,
        val isPrivate: Boolean = false,
    )

    data class PinInput(
        val tabId: String,
        val title: String,
        val domain: String,
        val ownerWorkspaceId: String,
        val ownerName: String,
        val isPrivate: Boolean = false,
    )

    data class HistoryInput(
        val tabId: String,
        val title: String,
        val domain: String,
        val safeUrl: String,
        val isPrivate: Boolean = false,
        val workspaceId: String? = null,
        val workspaceName: String = "",
        val ownerName: String = "",
    )

    data class Result(
        val kind: Kind,
        val id: String,
        val tabId: String = "",
        val workspaceId: String? = null,
        val title: String,
        val domain: String,
        val badge: String,
        val safeUrl: String? = null,
        val ownerName: String = "",
        val workspaceName: String = "",
        val isPrivate: Boolean = false,
    )

    /** Volatile query sanitization: trim + hard bound; never persisted/logged. */
    fun sanitizeQuery(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        return raw.trim().take(QUERY_MAX_LENGTH)
    }

    fun normalizeQuery(raw: String?): String = sanitizeQuery(raw).lowercase(Locale.ROOT)

    /** Case-insensitive substring match across any candidate field; blank matches all. */
    fun matches(query: String, vararg fields: String?): Boolean {
        val q = normalizeQuery(query)
        if (q.isEmpty()) return true
        return fields.any { field -> field?.lowercase(Locale.ROOT)?.contains(q) == true }
    }

    fun matchesResult(
        query: String,
        title: String,
        domain: String,
        workspace: String? = null,
        owner: String? = null,
    ): Boolean = matches(query, title, domain, workspace, owner)

    fun badgeForTab(workspaceName: String, isPrivate: Boolean): String =
        if (isPrivate) BADGE_PRIVATE else workspaceName.trim().ifEmpty { "Workspace" }

    fun badgeForPrivateTab(): String = BADGE_PRIVATE

    fun badgeForPin(): String = BADGE_PIN

    fun badgeForHistory(isPrivate: Boolean = false): String =
        if (isPrivate) BADGE_PRIVATE_HISTORY else BADGE_HISTORY

    fun labelFor(result: Result): String = result.badge

    fun descriptionFor(result: Result): String = when (result.kind) {
        Kind.TAB -> "Open ${if (result.isPrivate) "private " else ""}tab ${result.title} in ${result.badge}"
        Kind.PIN -> "Open pinned tab ${result.title} from ${result.ownerName}"
        Kind.HISTORY -> if (result.isPrivate) {
            "Open private history item ${result.title}"
        } else {
            "Open history item ${result.title}"
        }
    }

    /**
     * Cross-workspace search over the current volatile presentation.
     *
     * [activeWorkspaceId]/[activeIsPrivate] identify the workspace the over-
     * view belongs to; [secure] gates private RAM tabs/history (`FLAG_SECURE`
     * enforced). Standard searches never include private workspaces/tabs/
     * history; private searches omit pins and expose only secure-gated
     * private RAM entries alongside the standard workspaces.
     */
    fun search(
        query: String,
        workspaces: List<WorkspaceInput>,
        activeWorkspaceId: String? = null,
        activeIsPrivate: Boolean = false,
        secure: Boolean = true,
        pins: List<PinInput> = emptyList(),
        history: List<HistoryInput> = emptyList(),
    ): List<Result> {
        val raw = sanitizeQuery(query)
        val typed = raw.isNotEmpty()
        val activeWorkspace = workspaces.firstOrNull { it.id == activeWorkspaceId }
        val privateActive = activeIsPrivate || activeWorkspace?.isPrivate == true
        val results = ArrayList<Result>()

        // 1. Open tabs: standard workspaces in order. Private workspaces/tabs
        // never leak into a standard search.
        for (ws in workspaces) {
            if (ws.isPrivate) continue
            for (tab in ws.tabs) {
                if (tab.isPrivate) continue
                val domain = tab.domain.trim()
                val title = tab.title.trim().ifEmpty { domain.ifEmpty { "New Tab" } }
                val badge = badgeForTab(ws.name, isPrivate = false)
                if (matches(raw, title, domain, ws.name)) {
                    results += Result(
                        kind = Kind.TAB,
                        id = tab.tabId,
                        tabId = tab.tabId,
                        workspaceId = ws.id,
                        title = title,
                        domain = domain,
                        badge = badge,
                        workspaceName = ws.name,
                        isPrivate = false,
                    )
                }
            }
        }

        // 2. Active private workspace tabs, only in Private Mode and only
        // when the secure flag is enforced. Badged "Private".
        if (privateActive && secure) {
            val privateCandidates = if (activeWorkspace?.isPrivate == true) {
                listOf(activeWorkspace)
            } else {
                emptyList()
            }
            for (ws in privateCandidates) {
                if (!ws.isPrivate) continue
                for (tab in ws.tabs) {
                    val domain = tab.domain.trim()
                    val title = tab.title.trim().ifEmpty { domain.ifEmpty { "New Tab" } }
                    if (matches(raw, title, domain, ws.name)) {
                        results += Result(
                            kind = Kind.TAB,
                            id = tab.tabId,
                            tabId = tab.tabId,
                            workspaceId = ws.id,
                            title = title,
                            domain = domain,
                            badge = BADGE_PRIVATE,
                            workspaceName = ws.name,
                            isPrivate = true,
                        )
                    }
                }
            }
        }

        // 3. Shared pins: omitted entirely in Private Mode.
        if (!privateActive) {
            for (pin in pins) {
                if (pin.isPrivate) continue
                val domain = pin.domain.trim()
                val title = pin.title.trim().ifEmpty { domain.ifEmpty { "New Tab" } }
                if (matches(raw, title, domain, pin.ownerName)) {
                    results += Result(
                        kind = Kind.PIN,
                        id = pin.tabId,
                        tabId = pin.tabId,
                        workspaceId = pin.ownerWorkspaceId,
                        title = title,
                        domain = domain,
                        badge = BADGE_PIN,
                        ownerName = pin.ownerName,
                        workspaceName = pin.ownerName,
                        isPrivate = false,
                    )
                }
            }
        }

        // 4. History: typed query only, revalidated safe URLs, deduped, cap 8.
        if (typed) {
            val seen = HashSet<String>()
            var count = 0
            for (entry in history) {
                if (count >= HISTORY_MAX) break
                if (entry.isPrivate && (!privateActive || !secure)) continue
                val safe = SafeNavigationUrl.produce(entry.safeUrl) ?: continue
                val domain = SafeNavigationUrl.domainLabel(safe).trim()
                if (domain.isEmpty()) continue
                val title = entry.title.trim().ifEmpty { domain }
                if (!matches(raw, title, domain, entry.workspaceName, entry.ownerName)) continue
                if (!seen.add(safe)) continue
                results += Result(
                    kind = Kind.HISTORY,
                    id = safe,
                    tabId = entry.tabId,
                    workspaceId = entry.workspaceId,
                    title = title,
                    domain = domain,
                    badge = badgeForHistory(entry.isPrivate),
                    safeUrl = safe,
                    ownerName = entry.ownerName,
                    workspaceName = entry.workspaceName,
                    isPrivate = entry.isPrivate,
                )
                count++
            }
        }
        return results
    }

    /**
     * Local-filter empty state helper: accounts for matching shared pins so a
     * pin-only match never shows a false "No matching tabs" message.
     */
    fun localFilterEmptyMessage(
        query: String,
        filteredTabs: Int,
        filteredPins: Int,
    ): String? {
        if (sanitizeQuery(query).isEmpty()) return null
        if (filteredTabs > 0 || filteredPins > 0) return null
        return TabsSheet.FILTER_EMPTY_MESSAGE
    }

    fun filterEmptyMessage(
        query: String,
        filteredTabs: Int,
        filteredPins: Int,
    ): String? = localFilterEmptyMessage(query, filteredTabs, filteredPins)

    fun resultMessage(results: List<Result>, query: String): String? {
        if (results.isNotEmpty()) return null
        return if (sanitizeQuery(query).isEmpty()) BLANK_QUERY_MESSAGE else NO_MATCH_MESSAGE
    }
}
