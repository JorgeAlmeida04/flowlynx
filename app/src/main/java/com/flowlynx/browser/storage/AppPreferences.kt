package com.flowlynx.browser.storage

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.flowlynxStore by preferencesDataStore(name = AppPreferences.STORE_NAME)

/**
 * Non-sensitive app config plus last-standard UUID pointers, persisted
 * asynchronously and exposed as reactive state. Stored workspace/tab UUIDs
 * are hints only: [resolvePointer] falls back to first-by-order when a
 * pointer is missing or stale, and an empty workspace means no session.
 */
class AppPreferences(private val context: Context) {

    companion object {
        const val STORE_NAME = "flowlynx_prefs"

        val ACTIVE_WORKSPACE_ID = stringPreferencesKey("active_workspace_id")
        const val ACTIVE_TAB_KEY_PREFIX = "active_tab_"
        fun activeTabKey(workspaceId: String) = stringPreferencesKey(ACTIVE_TAB_KEY_PREFIX + workspaceId)

        val DEFAULT_INBOX_WORKSPACE_ID = stringPreferencesKey("default_inbox_workspace_id")
        val TAB_SWITCHER_MODE = stringPreferencesKey("tab_switcher_mode")
        val EXTERNAL_INTENT_ROUTING = stringPreferencesKey("external_intent_routing")
        val DEFAULT_SEARCH_ENGINE_URL = stringPreferencesKey("default_search_engine_url")
        val DESKTOP_SITE_DEFAULT = booleanPreferencesKey("desktop_site_default")
        val MAX_ACTIVE_SESSIONS = intPreferencesKey("max_active_sessions")
        val SIDE_RAIL_POSITION = stringPreferencesKey("side_rail_position")

        const val SIDE_RAIL_LEFT = "LEFT"
        const val SIDE_RAIL_RIGHT = "RIGHT"

        const val DEFAULT_TAB_SWITCHER_MODE = "COMPACT_LIST"
        const val TAB_SWITCHER_COMPACT_LIST = "COMPACT_LIST"
        const val TAB_SWITCHER_VISUAL_CARDS = "VISUAL_CARDS"
        const val DEFAULT_EXTERNAL_INTENT_ROUTING = "ACTIVE_WORKSPACE"

        /** External-link routing modes: active workspace, designated Inbox, or one-shot prompt. */
        const val ROUTING_ACTIVE_WORKSPACE = "ACTIVE_WORKSPACE"
        const val ROUTING_DEFAULT_INBOX = "DEFAULT_INBOX"
        const val ROUTING_PROMPT = "PROMPT"
        const val DEFAULT_SEARCH_ENGINE_URL_VALUE = "https://duckduckgo.com/?q={searchTerms}"
        const val DEFAULT_DESKTOP_SITE = false

        /** 0 means no pool override (Automatic). */
        const val DEFAULT_MAX_ACTIVE_SESSIONS = 0

        /** Stored pool override range: 0 = Automatic, else 3..10 requested. */
        const val MAX_POOL_OVERRIDE = 10

        /** Null unless the stored value is exactly LEFT or RIGHT. */
        fun sanitizeSideRailPosition(value: String?): String? =
            when (value) {
                SIDE_RAIL_LEFT -> SIDE_RAIL_LEFT
                SIDE_RAIL_RIGHT -> SIDE_RAIL_RIGHT
                else -> null
            }

        /**
         * Global layout choice for the wide (>= 600 dp) sidebar. An absent
         * or invalid value falls back to the leading edge: LEFT in LTR,
         * RIGHT in RTL. Never stores URIs or private IDs (LEFT/RIGHT only).
         */
        fun resolveSideRailPosition(stored: String?, isRtl: Boolean): String =
            sanitizeSideRailPosition(stored)
                ?: if (isRtl) SIDE_RAIL_RIGHT else SIDE_RAIL_LEFT

        /** Input clamp 0..10; tier clamp happens at resolve time via policy. */
        fun clampPoolOverride(value: Int): Int = value.coerceIn(0, MAX_POOL_OVERRIDE)

        /**
         * Resolve the stored override against the device tier: Automatic (0)
         * stays 0; manual values above the tier clamp downward, never raise.
         */
        fun resolvePoolOverrideForTier(stored: Int, deviceTier: Int): Int {
            if (stored <= 0) return 0
            val tier = deviceTier.coerceIn(3, MAX_POOL_OVERRIDE)
            return minOf(clampPoolOverride(stored), tier)
        }

        /**
         * Invalid pointers fall back to first-by-order; empty input yields
         * null so callers show URL entry with zero sessions opened.
         */
        fun resolvePointer(orderedIds: List<String>, stored: String?): String? {
            if (stored != null && orderedIds.contains(stored)) return stored
            return orderedIds.firstOrNull()
        }

        /** Private pointers are never stored: true means reject before DataStore. */
        fun shouldRejectPrivatePointer(isPrivate: Boolean): Boolean = isPrivate

        /** Selecting private leaves last-standard pointers unchanged. */
        fun shouldUpdatePointersOnSelect(isPrivate: Boolean): Boolean = !isPrivate

        /**
         * Pure next-value for the active-workspace pointer: a private
         * selection never changes the last-standard pointer. The DataStore
         * writers below delegate here so the rule stays unit-testable.
         */
        fun nextActiveWorkspacePointer(
            current: String?,
            requested: String?,
            isPrivate: Boolean,
        ): String? = if (isPrivate) current else requested

        /** Pure next-value for a per-workspace tab pointer: private never changes it. */
        fun nextActiveTabPointer(
            current: String?,
            requested: String?,
            isPrivate: Boolean,
        ): String? = if (isPrivate) current else requested

        /**
         * Spec 4.1 switcher-mode sanitizer: unknown/blank values fall back to
         * `COMPACT_LIST`. Unit-testable with no Android deps. Never persists
         * titles, URLs, or previews — mode tokens only.
         */
        fun sanitizeTabSwitcherMode(raw: String?): String =
            when (raw?.trim()) {
                TAB_SWITCHER_COMPACT_LIST -> TAB_SWITCHER_COMPACT_LIST
                TAB_SWITCHER_VISUAL_CARDS -> TAB_SWITCHER_VISUAL_CARDS
                else -> TAB_SWITCHER_COMPACT_LIST
            }

        /** Resolved global mode for sheet init; absent/invalid -> COMPACT_LIST. */
        fun resolveTabSwitcherMode(stored: String?): String =
            sanitizeTabSwitcherMode(stored)

        /**
         * Spec 3.5 routing-mode sanitizer: unknown/blank modes fall back to
         * the active workspace. Unit-testable with no Android deps.
         */
        fun sanitizeExternalRouting(raw: String?): String =
            ExternalIntentRouting.sanitizeRoutingMode(raw)

        /** Private IDs are never a valid Inbox: true means reject before DataStore. */
        fun shouldRejectInboxPointer(isPrivate: Boolean): Boolean =
            ExternalIntentRouting.shouldRejectInboxPointer(isPrivate)

        /**
         * Pure next-value for the Inbox pointer: a private selection never
         * changes the durable pointer. The DataStore writers delegate here.
         */
        fun nextInboxPointer(
            current: String?,
            requested: String?,
            isPrivate: Boolean,
        ): String? = ExternalIntentRouting.nextInboxPointer(current, requested, isPrivate)
    }

    val activeWorkspaceId: Flow<String?> =
        context.flowlynxStore.data.map { it[ACTIVE_WORKSPACE_ID] }

    fun activeTabId(workspaceId: String): Flow<String?> =
        context.flowlynxStore.data.map { it[activeTabKey(workspaceId)] }

    val defaultInboxWorkspaceId: Flow<String?> =
        context.flowlynxStore.data.map { it[DEFAULT_INBOX_WORKSPACE_ID] }

    val tabSwitcherMode: Flow<String> =
        context.flowlynxStore.data.map { sanitizeTabSwitcherMode(it[TAB_SWITCHER_MODE]) }

    val externalIntentRouting: Flow<String> =
        context.flowlynxStore.data.map { it[EXTERNAL_INTENT_ROUTING] ?: DEFAULT_EXTERNAL_INTENT_ROUTING }

    val defaultSearchEngineUrl: Flow<String> =
        context.flowlynxStore.data.map { it[DEFAULT_SEARCH_ENGINE_URL] ?: DEFAULT_SEARCH_ENGINE_URL_VALUE }

    val desktopSiteDefault: Flow<Boolean> =
        context.flowlynxStore.data.map { it[DESKTOP_SITE_DEFAULT] ?: DEFAULT_DESKTOP_SITE }

    val maxActiveSessions: Flow<Int> =
        context.flowlynxStore.data.map { it[MAX_ACTIVE_SESSIONS] ?: DEFAULT_MAX_ACTIVE_SESSIONS }

    val sideRailPosition: Flow<String?> =
        context.flowlynxStore.data.map { it[SIDE_RAIL_POSITION] }

    /** Stored LEFT/RIGHT override, or null when absent/invalid. */
    suspend fun storedSideRailPosition(): String? =
        sanitizeSideRailPosition(sideRailPosition.first())

    /** Leading-edge default when absent: LEFT in LTR, RIGHT in RTL. */
    suspend fun resolvedSideRailPosition(isRtl: Boolean): String =
        resolveSideRailPosition(sideRailPosition.first(), isRtl)

    /** Persist the global sidebar anchor; invalid values are ignored. */
    suspend fun setSideRailPosition(position: String) {
        val sanitized = sanitizeSideRailPosition(position) ?: return
        editPreferences { it[SIDE_RAIL_POSITION] = sanitized }
    }

    suspend fun setActiveWorkspaceId(workspaceId: String?, isPrivate: Boolean = false) = editPreferences {
        // Never store private ACTIVE_WORKSPACE_ID: the pure next-value keeps
        // the last-standard pointer unchanged.
        val next = nextActiveWorkspacePointer(it[ACTIVE_WORKSPACE_ID], workspaceId, isPrivate)
        if (next == null) it.remove(ACTIVE_WORKSPACE_ID) else it[ACTIVE_WORKSPACE_ID] = next
    }

    suspend fun setActiveTabId(workspaceId: String, tabId: String?, isPrivate: Boolean = false) = editPreferences {
        // Never store private active_tab_<uuid>.
        val key = activeTabKey(workspaceId)
        val next = nextActiveTabPointer(it[key], tabId, isPrivate)
        if (next == null) it.remove(key) else it[key] = next
    }

    /** Guarded Inbox writer: private IDs never reach durable settings. */
    suspend fun setDefaultInboxWorkspaceId(workspaceId: String?, isPrivate: Boolean) = editPreferences {
        val next = nextInboxPointer(it[DEFAULT_INBOX_WORKSPACE_ID], workspaceId, isPrivate)
        if (next == null) it.remove(DEFAULT_INBOX_WORKSPACE_ID) else it[DEFAULT_INBOX_WORKSPACE_ID] = next
    }

    /** Resolved read for sheet init; unknown/blank -> COMPACT_LIST. */
    suspend fun resolvedTabSwitcherMode(): String =
        resolveTabSwitcherMode(context.flowlynxStore.data.map { it[TAB_SWITCHER_MODE] }.first())

    suspend fun setTabSwitcherMode(mode: String) =
        editPreferences { it[TAB_SWITCHER_MODE] = sanitizeTabSwitcherMode(mode) }

    suspend fun setExternalIntentRouting(routing: String) = editPreferences {
        it[EXTERNAL_INTENT_ROUTING] = sanitizeExternalRouting(routing)
    }

    suspend fun setDefaultSearchEngineUrl(url: String) = editPreferences { it[DEFAULT_SEARCH_ENGINE_URL] = url }

    suspend fun setDesktopSiteDefault(enabled: Boolean) = editPreferences { it[DESKTOP_SITE_DEFAULT] = enabled }

    suspend fun setMaxActiveSessions(max: Int) = editPreferences {
        it[MAX_ACTIVE_SESSIONS] = clampPoolOverride(max)
    }

    suspend fun resolvedActiveWorkspaceId(orderedIds: List<String>): String? =
        resolvePointer(orderedIds, activeWorkspaceId.first())

    suspend fun resolvedActiveTabId(workspaceId: String, orderedTabIds: List<String>): String? =
        resolvePointer(orderedTabIds, activeTabId(workspaceId).first())

    suspend fun ensureActiveWorkspacePointer(defaultId: String?) {
        if (activeWorkspaceId.first().isNullOrBlank() && !defaultId.isNullOrEmpty()) {
            setActiveWorkspaceId(defaultId)
        }
    }

    /**
     * Post-delete pointer fixup: drop the per-workspace tab pointer for the
     * deleted workspace, move the active pointer to the first remaining
     * standard workspace by order (or remove it when nothing remains), and
     * clear the Inbox pointer when it named the deleted workspace.
     */
    suspend fun clearWorkspacePointerState(
        deletedWorkspaceId: String,
        remainingOrderedIds: List<String>,
    ) = editPreferences { prefs ->
        prefs.remove(activeTabKey(deletedWorkspaceId))
        if (prefs[ACTIVE_WORKSPACE_ID] == deletedWorkspaceId) {
            val fallback = resolvePointer(remainingOrderedIds, null)
            if (fallback != null) {
                prefs[ACTIVE_WORKSPACE_ID] = fallback
            } else {
                prefs.remove(ACTIVE_WORKSPACE_ID)
            }
        }
        if (prefs[DEFAULT_INBOX_WORKSPACE_ID] == deletedWorkspaceId) {
            prefs.remove(DEFAULT_INBOX_WORKSPACE_ID)
        }
    }

    private suspend fun editPreferences(block: (MutablePreferences) -> Unit) =
        withContext(Dispatchers.IO) {
            context.flowlynxStore.edit(block)
        }
}
