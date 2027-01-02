package com.flowlynx.browser.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.flowlynx.browser.NavigationRouter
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
class AppPreferences(private val dataStore: DataStore<Preferences>) {

    /** Android entry point; unit tests inject a file-backed DataStore. */
    constructor(context: Context) : this(context.flowlynxStore)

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
        val HANDLE_SIDE = stringPreferencesKey("compact_handle_side")
        val HANDLE_HEIGHT = floatPreferencesKey("compact_handle_height")
        val AUTO_MORPH_BUBBLE = booleanPreferencesKey("auto_morph_bubble")
        val BUBBLE_ANCHORED = booleanPreferencesKey("bubble_anchored")
        val BUBBLE_MAGNETIC_SNAP = booleanPreferencesKey("bubble_magnetic_snap")
        val BUBBLE_SCROLL_UP_REVEAL = booleanPreferencesKey("bubble_scroll_up_reveal")
        val BUBBLE_ALPHA = floatPreferencesKey("bubble_idle_alpha")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val EXTRA_EXPRESSIVE_RADII = booleanPreferencesKey("extra_expressive_radii")
        val WIDE_TAB_LAYOUT_MODE = stringPreferencesKey("wide_tab_layout_mode")
        val ZEN_SIDEBAR_WIDTH_DP = floatPreferencesKey("zen_sidebar_width_dp")
        val APP_ICON_VARIANT = stringPreferencesKey("app_icon_variant")
        val APP_ICON_DARK = booleanPreferencesKey("app_icon_dark")
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val BACKGROUND_PLAY_ENABLED = booleanPreferencesKey("background_play_enabled")
        val AUTO_PIP_ENABLED = booleanPreferencesKey("auto_pip_enabled")
        val FULLSCREEN_ORIENTATION_MODE = stringPreferencesKey("fullscreen_orientation_mode")
        val AUTO_UPDATE_CHECK_ENABLED = booleanPreferencesKey("auto_update_check_enabled")
        val LAST_SEEN_VERSION_CODE = intPreferencesKey("last_seen_version_code")
        val LAST_UPDATE_CHECK_EPOCH_MS = longPreferencesKey("last_update_check_epoch_ms")
        val SHOW_ACTIVE_MEDIA_CHIP = booleanPreferencesKey("show_active_media_chip")
        val PAGE_ZOOM_FACTOR = floatPreferencesKey("page_zoom_factor")
        val HAPTIC_FEEDBACK_ENABLED = booleanPreferencesKey("haptic_feedback_enabled")
        val NOTIFICATION_OPT_IN_PILL_DISMISSED = booleanPreferencesKey("notification_opt_in_pill_dismissed")
        val NOTIFICATION_PERMISSION_REQUESTED = booleanPreferencesKey("notification_permission_requested")

        const val DEFAULT_BACKGROUND_PLAY_ENABLED = true
        const val DEFAULT_AUTO_PIP_ENABLED = true
        const val DEFAULT_SHOW_ACTIVE_MEDIA_CHIP = true
        const val DEFAULT_HAPTIC_FEEDBACK_ENABLED = true
        const val DEFAULT_PAGE_ZOOM_FACTOR = 1.0f
        const val MIN_PAGE_ZOOM_FACTOR = 0.80f
        const val MAX_PAGE_ZOOM_FACTOR = 1.50f
        const val PAGE_ZOOM_STEP = 0.05f
        const val DEFAULT_FULLSCREEN_ORIENTATION_MODE =
            com.flowlynx.browser.toolbar.FullscreenPolicy.DEFAULT_FULLSCREEN_ORIENTATION
        const val DEFAULT_AUTO_UPDATE_CHECK_ENABLED = true

        fun resolveShowActiveMediaChip(stored: Boolean?): Boolean =
            stored ?: DEFAULT_SHOW_ACTIVE_MEDIA_CHIP

        fun resolveHapticFeedbackEnabled(stored: Boolean?): Boolean =
            stored ?: DEFAULT_HAPTIC_FEEDBACK_ENABLED

        fun sanitizePageZoomFactor(raw: Float?): Float {
            if (raw == null || !raw.isFinite()) return DEFAULT_PAGE_ZOOM_FACTOR
            val clamped = raw.coerceIn(MIN_PAGE_ZOOM_FACTOR, MAX_PAGE_ZOOM_FACTOR)
            return kotlin.math.round(clamped * 20f) / 20f
        }

        fun resolvePageZoomFactor(stored: Float?): Float =
            sanitizePageZoomFactor(stored)

        fun stepPageZoomFactor(current: Float, deltaSteps: Int): Float {
            val base = sanitizePageZoomFactor(current)
            return sanitizePageZoomFactor(base + deltaSteps * PAGE_ZOOM_STEP)
        }

        fun formatPageZoomPercent(factor: Float): String =
            "${kotlin.math.round(sanitizePageZoomFactor(factor) * 100f).toInt()}%"

        fun resolveBackgroundPlayEnabled(stored: Boolean?): Boolean =
            stored ?: DEFAULT_BACKGROUND_PLAY_ENABLED

        fun resolveAutoPipEnabled(stored: Boolean?): Boolean =
            stored ?: DEFAULT_AUTO_PIP_ENABLED

        fun sanitizeFullscreenOrientationMode(raw: String?): String =
            com.flowlynx.browser.toolbar.FullscreenPolicy.sanitizeFullscreenOrientationMode(raw)

        fun resolveFullscreenOrientationMode(stored: String?): String =
            sanitizeFullscreenOrientationMode(stored)

        fun resolveAutoUpdateCheckEnabled(stored: Boolean?): Boolean =
            stored ?: DEFAULT_AUTO_UPDATE_CHECK_ENABLED

        fun sanitizeLastSeenVersionCode(stored: Int?): Int? =
            stored?.takeIf { it > 0 }

        fun sanitizeEpochMs(stored: Long?): Long =
            stored?.takeIf { it > 0L } ?: 0L

        const val WIDE_TAB_LAYOUT_CARD_VIEW = "CARD_VIEW"
        const val WIDE_TAB_LAYOUT_ZEN_SIDEBAR = "ZEN_SIDEBAR"
        const val DEFAULT_WIDE_TAB_LAYOUT_MODE = WIDE_TAB_LAYOUT_CARD_VIEW

        const val DEFAULT_ZEN_SIDEBAR_WIDTH_DP = 280f
        const val MIN_ZEN_SIDEBAR_WIDTH_DP = 220f
        const val MAX_ZEN_SIDEBAR_WIDTH_DP = 440f

        const val DEFAULT_HANDLE_HEIGHT = 0.6f
        const val DEFAULT_AUTO_MORPH_BUBBLE = true
        const val DEFAULT_BUBBLE_ANCHORED = false
        const val DEFAULT_BUBBLE_MAGNETIC_SNAP = true
        const val DEFAULT_BUBBLE_SCROLL_UP_REVEAL = false
        const val DEFAULT_BUBBLE_ALPHA = 0.62f
        const val MIN_BUBBLE_ALPHA = 0.20f
        const val MAX_BUBBLE_ALPHA = 1.0f
        const val THEME_MODE_SYSTEM = "system"
        const val THEME_MODE_LIGHT = "light"
        const val THEME_MODE_DARK = "dark"
        const val DEFAULT_THEME_MODE = THEME_MODE_SYSTEM
        const val DEFAULT_EXTRA_EXPRESSIVE_RADII = false

        fun sanitizeHandleHeight(value: Float): Float = if (value.isFinite()) value.coerceIn(0f, 1f) else DEFAULT_HANDLE_HEIGHT
        fun resolveAutoMorphBubble(stored: Boolean?): Boolean = stored ?: DEFAULT_AUTO_MORPH_BUBBLE
        fun resolveBubbleAnchored(stored: Boolean?): Boolean = stored ?: DEFAULT_BUBBLE_ANCHORED
        fun resolveBubbleMagneticSnap(stored: Boolean?): Boolean = stored ?: DEFAULT_BUBBLE_MAGNETIC_SNAP
        fun resolveBubbleScrollUpReveal(stored: Boolean?): Boolean = stored ?: DEFAULT_BUBBLE_SCROLL_UP_REVEAL
        fun sanitizeBubbleAlpha(raw: Float?): Float {
            if (raw == null || !raw.isFinite()) return DEFAULT_BUBBLE_ALPHA
            val clamped = raw.coerceIn(MIN_BUBBLE_ALPHA, MAX_BUBBLE_ALPHA)
            return kotlin.math.round(clamped * 100f) / 100f
        }
        fun resolveBubbleAlpha(stored: Float?): Float = sanitizeBubbleAlpha(stored)
        fun formatBubbleAlphaPercent(alpha: Float): String =
            "${kotlin.math.round(sanitizeBubbleAlpha(alpha) * 100f).toInt()}%"

        /** Sanitize theme mode token (`system`, `light`, `dark`); unknown/blank -> `system`. */
        fun sanitizeThemeMode(raw: String?): String = when (raw?.trim()?.lowercase()) {
            THEME_MODE_LIGHT -> THEME_MODE_LIGHT
            THEME_MODE_DARK -> THEME_MODE_DARK
            else -> THEME_MODE_SYSTEM
        }

        /** Resolved Theme Mode read; absent/invalid -> `system`. */
        fun resolveThemeMode(stored: String?): String = sanitizeThemeMode(stored)

        /** Resolved Extra-Expressive Radii read; absent -> `false`. */
        fun resolveExtraExpressiveRadii(stored: Boolean?): Boolean =
            stored ?: DEFAULT_EXTRA_EXPRESSIVE_RADII

        /** Sanitize big-screen tab layout token (`CARD_VIEW`, `ZEN_SIDEBAR`); unknown/blank -> `CARD_VIEW`. */
        fun sanitizeWideTabLayoutMode(raw: String?): String = when (raw?.trim()?.uppercase()) {
            WIDE_TAB_LAYOUT_ZEN_SIDEBAR -> WIDE_TAB_LAYOUT_ZEN_SIDEBAR
            else -> WIDE_TAB_LAYOUT_CARD_VIEW
        }

        /** Resolved big-screen tab layout mode; absent/invalid -> `CARD_VIEW`. */
        fun resolveWideTabLayoutMode(stored: String?): String = sanitizeWideTabLayoutMode(stored)

        /** Clamp Zen sidebar width preference in dp; non-finite/absent -> default 280dp. */
        fun sanitizeZenSidebarWidthDp(value: Float?): Float =
            if (value != null && value.isFinite()) {
                value.coerceIn(MIN_ZEN_SIDEBAR_WIDTH_DP, MAX_ZEN_SIDEBAR_WIDTH_DP)
            } else {
                DEFAULT_ZEN_SIDEBAR_WIDTH_DP
            }

        fun sanitizeAppIconVariant(raw: String?): String =
            com.flowlynx.browser.settings.AppIconPolicy.sanitizeVariant(raw)

        fun resolveAppIconDark(stored: Boolean?): Boolean =
            stored ?: com.flowlynx.browser.settings.AppIconPolicy.DEFAULT_ICON_DARK

        val SIDE_RAIL_POSITION = stringPreferencesKey("side_rail_position")

        const val SIDE_RAIL_LEFT = "LEFT"
        const val SIDE_RAIL_RIGHT = "RIGHT"
        const val DEFAULT_HANDLE_SIDE = SIDE_RAIL_RIGHT

        const val DEFAULT_TAB_SWITCHER_MODE = "COMPACT_LIST"
        const val TAB_SWITCHER_COMPACT_LIST = "COMPACT_LIST"
        const val TAB_SWITCHER_VISUAL_CARDS = "VISUAL_CARDS"
        const val DEFAULT_EXTERNAL_INTENT_ROUTING = "ACTIVE_WORKSPACE"

        /** External-link routing modes: active workspace, designated Inbox, or one-shot prompt. */
        const val ROUTING_ACTIVE_WORKSPACE = "ACTIVE_WORKSPACE"
        const val ROUTING_DEFAULT_INBOX = "DEFAULT_INBOX"
        const val ROUTING_PROMPT = "PROMPT"
        /** Spec 6.1 search provider presets. SearXNG is endpoint-derived (see [searxngTemplateFor]). */
        const val SEARCH_DUCKDUCKGO = NavigationRouter.DEFAULT_SEARCH_TEMPLATE
        const val SEARCH_STARTPAGE = "https://www.startpage.com/sp/search?query=%s"
        const val SEARCH_GOOGLE = "https://www.google.com/search?q=%s"

        const val DEFAULT_SEARCH_ENGINE_URL_VALUE = SEARCH_DUCKDUCKGO

        /** Legacy stored default using `{searchTerms}`; migrated to `%s` on read. */
        const val LEGACY_SEARCH_TERMS_TOKEN = "{searchTerms}"

        /** Placeholder required exactly once in every stored search template. */
        const val SEARCH_PLACEHOLDER = "%s"

        /**
         * Spec 6.1 template validator: single shared implementation in
         * [NavigationRouter.isValidSearchTemplate] (HTTP(S), exactly one
         * `%s` after the authority, no whitespace/fragment/userinfo, no
         * credential-like query params). Pure and unit-testable.
         */
        fun validateSearchTemplate(raw: String?): Boolean {
            if (raw == null) return false
            return NavigationRouter.isValidSearchTemplate(raw)
        }

        /** Null unless [raw] is a valid search template (migrates legacy `{searchTerms}`). */
        fun sanitizeSearchTemplate(raw: String?): String? {
            var input = raw?.trim() ?: return null
            if (LEGACY_SEARCH_TERMS_TOKEN in input) {
                input = input.replace(LEGACY_SEARCH_TERMS_TOKEN, SEARCH_PLACEHOLDER)
            }
            if (!validateSearchTemplate(input)) return null
            return input
        }

        /**
         * Resolved read for navigation init: legacy `{searchTerms}` migrates
         * to `%s`; absent/invalid falls back to DuckDuckGo.
         */
        fun resolveSearchTemplate(stored: String?): String =
            sanitizeSearchTemplate(stored) ?: SEARCH_DUCKDUCKGO

        /**
         * Pure next-value for the search-template pointer: an invalid request
         * retains the prior valid choice (null stays null so callers keep
         * their fallback). The DataStore writer delegates here.
         */
        fun nextSearchTemplate(current: String?, requested: String?): String? {
            val sanitized = sanitizeSearchTemplate(requested) ?: return current
            return sanitized
        }

        /**
         * Spec 6.1 query substitution: percent-encodes [query] exactly once
         * (`URLEncoder` with `+` rewritten to `%20`) into a valid [template];
         * an invalid template falls back to DuckDuckGo. Never logs or stores
         * the raw query.
         */
        fun resolveSearchUrl(template: String?, query: String): String {
            val effective = sanitizeSearchTemplate(template) ?: SEARCH_DUCKDUCKGO
            val encoded = try {
                java.net.URLEncoder.encode(query.trim(), "UTF-8").replace("+", "%20")
            } catch (_: Exception) {
                ""
            }
            return effective.replace(SEARCH_PLACEHOLDER, encoded)
        }

        /**
         * Spec 6.1 SearXNG endpoint validator: an HTTP(S) base URL with no
         * userinfo/credentials, query, or fragment. Pure and unit-testable.
         */
        fun validateSearxngEndpoint(raw: String?): Boolean {
            val input = raw?.trim()?.trimEnd('/') ?: return false
            if (input.isEmpty()) return false
            if (input.any { it.isWhitespace() }) return false
            if ("%s" in input || LEGACY_SEARCH_TERMS_TOKEN in input) return false
            val uri = try {
                java.net.URI(input)
            } catch (_: Exception) {
                return false
            }
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            if (uri.userInfo != null) return false
            val authority = uri.authority ?: return false
            if ("@" in authority) return false
            val host = uri.host ?: return false
            if (host.isEmpty()) return false
            if (uri.query != null || uri.fragment != null) return false
            return true
        }

        /** Null unless [raw] is a valid SearXNG endpoint base URL. */
        fun sanitizeSearxngEndpoint(raw: String?): String? {
            val input = raw?.trim()?.trimEnd('/') ?: return null
            if (!validateSearxngEndpoint(input)) return null
            return input
        }

        /**
         * Expands a validated SearXNG endpoint to its stored search template
         * `<endpoint>/search?q=%s` (trailing slash trimmed; one trailing
         * `/search` path stripped so an endpoint already rooted there does
         * not expand to `/search/search`); null when invalid.
         */
        fun searxngTemplateFor(endpoint: String?): String? {
            val sanitized = sanitizeSearxngEndpoint(endpoint)?.removeSuffix("/search") ?: return null
            val template = "$sanitized/search?q=%s"
            if (!validateSearchTemplate(template)) return null
            return template
        }
        const val DEFAULT_DESKTOP_SITE = false

        /**
         * Spec 6.2 resolved read for the global Desktop Site default:
         * absent means mobile layout (false). Pure and unit-testable; the
         * DataStore Flow below delegates here.
         */
        fun resolveDesktopSiteDefault(stored: Boolean?): Boolean =
            stored ?: DEFAULT_DESKTOP_SITE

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
        dataStore.data.map { it[ACTIVE_WORKSPACE_ID] }

    fun activeTabId(workspaceId: String): Flow<String?> =
        dataStore.data.map { it[activeTabKey(workspaceId)] }

    val defaultInboxWorkspaceId: Flow<String?> =
        dataStore.data.map { it[DEFAULT_INBOX_WORKSPACE_ID] }

    val tabSwitcherMode: Flow<String> =
        dataStore.data.map { sanitizeTabSwitcherMode(it[TAB_SWITCHER_MODE]) }

    val externalIntentRouting: Flow<String> =
        dataStore.data.map { it[EXTERNAL_INTENT_ROUTING] ?: DEFAULT_EXTERNAL_INTENT_ROUTING }

    val defaultSearchEngineUrl: Flow<String> =
        dataStore.data.map { resolveSearchTemplate(it[DEFAULT_SEARCH_ENGINE_URL]) }

    val desktopSiteDefault: Flow<Boolean> =
        dataStore.data.map { resolveDesktopSiteDefault(it[DESKTOP_SITE_DEFAULT]) }

    val maxActiveSessions: Flow<Int> =
        dataStore.data.map { it[MAX_ACTIVE_SESSIONS] ?: DEFAULT_MAX_ACTIVE_SESSIONS }

    val handlePosition: Flow<Pair<String, Float>> = dataStore.data.map {
        (sanitizeSideRailPosition(it[HANDLE_SIDE]) ?: SIDE_RAIL_RIGHT) to
            sanitizeHandleHeight(it[HANDLE_HEIGHT] ?: 0.6f)
    }

    val autoMorphBubble: Flow<Boolean> =
        dataStore.data.map { resolveAutoMorphBubble(it[AUTO_MORPH_BUBBLE]) }

    val bubbleAnchored: Flow<Boolean> =
        dataStore.data.map { resolveBubbleAnchored(it[BUBBLE_ANCHORED]) }

    val bubbleMagneticSnap: Flow<Boolean> =
        dataStore.data.map { resolveBubbleMagneticSnap(it[BUBBLE_MAGNETIC_SNAP]) }

    val bubbleScrollUpReveal: Flow<Boolean> =
        dataStore.data.map { resolveBubbleScrollUpReveal(it[BUBBLE_SCROLL_UP_REVEAL]) }

    val bubbleAlpha: Flow<Float> =
        dataStore.data.map { resolveBubbleAlpha(it[BUBBLE_ALPHA]) }

    val themeMode: Flow<String> =
        dataStore.data.map { resolveThemeMode(it[THEME_MODE]) }

    val extraExpressiveRadii: Flow<Boolean> =
        dataStore.data.map { resolveExtraExpressiveRadii(it[EXTRA_EXPRESSIVE_RADII]) }

    val wideTabLayoutMode: Flow<String> =
        dataStore.data.map { resolveWideTabLayoutMode(it[WIDE_TAB_LAYOUT_MODE]) }

    val zenSidebarWidthDp: Flow<Float> =
        dataStore.data.map { sanitizeZenSidebarWidthDp(it[ZEN_SIDEBAR_WIDTH_DP]) }

    /** Coalesced UI-chrome preference snapshot so MainActivity uses a single DataStore subscription. */
    data class ChromeUiPrefsSnapshot(
        val handleSide: String,
        val handleHeight: Float,
        val autoMorphBubble: Boolean,
        val bubbleAnchored: Boolean = DEFAULT_BUBBLE_ANCHORED,
        val bubbleMagneticSnap: Boolean,
        val bubbleScrollUpReveal: Boolean,
        val bubbleAlpha: Float,
        val themeMode: String,
        val extraExpressiveRadii: Boolean,
        val wideTabLayoutMode: String,
        val zenSidebarWidthDp: Float,
        val sideRailPosition: String?,
        val appIconVariant: String = com.flowlynx.browser.settings.AppIconPolicy.DEFAULT_ICON_VARIANT,
        val appIconDark: Boolean = com.flowlynx.browser.settings.AppIconPolicy.DEFAULT_ICON_DARK,
    )

    val chromeUiPrefs: Flow<ChromeUiPrefsSnapshot> = dataStore.data.map { prefs ->
        ChromeUiPrefsSnapshot(
            handleSide = sanitizeSideRailPosition(prefs[HANDLE_SIDE]) ?: DEFAULT_HANDLE_SIDE,
            handleHeight = sanitizeHandleHeight(prefs[HANDLE_HEIGHT] ?: DEFAULT_HANDLE_HEIGHT),
            autoMorphBubble = resolveAutoMorphBubble(prefs[AUTO_MORPH_BUBBLE]),
            bubbleAnchored = resolveBubbleAnchored(prefs[BUBBLE_ANCHORED]),
            bubbleMagneticSnap = resolveBubbleMagneticSnap(prefs[BUBBLE_MAGNETIC_SNAP]),
            bubbleScrollUpReveal = resolveBubbleScrollUpReveal(prefs[BUBBLE_SCROLL_UP_REVEAL]),
            bubbleAlpha = resolveBubbleAlpha(prefs[BUBBLE_ALPHA]),
            themeMode = resolveThemeMode(prefs[THEME_MODE]),
            extraExpressiveRadii = resolveExtraExpressiveRadii(prefs[EXTRA_EXPRESSIVE_RADII]),
            wideTabLayoutMode = resolveWideTabLayoutMode(prefs[WIDE_TAB_LAYOUT_MODE]),
            zenSidebarWidthDp = sanitizeZenSidebarWidthDp(prefs[ZEN_SIDEBAR_WIDTH_DP]),
            sideRailPosition = sanitizeSideRailPosition(prefs[SIDE_RAIL_POSITION]),
            appIconVariant = sanitizeAppIconVariant(prefs[APP_ICON_VARIANT]),
            appIconDark = resolveAppIconDark(prefs[APP_ICON_DARK]),
        )
    }

    /** One-shot initial appearance read for pre-composition hydration. */
    suspend fun readAppearanceSnapshot(): Pair<String, Boolean> {
        val stored = dataStore.data.first()
        return resolveThemeMode(stored[THEME_MODE]) to
            resolveExtraExpressiveRadii(stored[EXTRA_EXPRESSIVE_RADII])
    }

    suspend fun setHandlePosition(side: String, height: Float) {
        val safeSide = sanitizeSideRailPosition(side) ?: return
        editPreferences {
            it[HANDLE_SIDE] = safeSide
            it[HANDLE_HEIGHT] = sanitizeHandleHeight(height)
        }
    }

    suspend fun setAutoMorphBubble(enabled: Boolean) = editPreferences {
        it[AUTO_MORPH_BUBBLE] = enabled
    }

    suspend fun setBubbleAnchored(enabled: Boolean) = editPreferences {
        it[BUBBLE_ANCHORED] = enabled
    }

    suspend fun setBubbleMagneticSnap(enabled: Boolean) = editPreferences {
        it[BUBBLE_MAGNETIC_SNAP] = enabled
    }

    suspend fun setBubbleScrollUpReveal(enabled: Boolean) = editPreferences {
        it[BUBBLE_SCROLL_UP_REVEAL] = enabled
    }

    suspend fun setBubbleAlpha(alpha: Float) = editPreferences {
        it[BUBBLE_ALPHA] = sanitizeBubbleAlpha(alpha)
    }

    suspend fun setThemeMode(mode: String) = editPreferences {
        it[THEME_MODE] = sanitizeThemeMode(mode)
    }

    suspend fun setExtraExpressiveRadii(enabled: Boolean) = editPreferences {
        it[EXTRA_EXPRESSIVE_RADII] = enabled
    }

    suspend fun setWideTabLayoutMode(mode: String) = editPreferences {
        it[WIDE_TAB_LAYOUT_MODE] = sanitizeWideTabLayoutMode(mode)
    }

    suspend fun setZenSidebarWidthDp(widthDp: Float) = editPreferences {
        it[ZEN_SIDEBAR_WIDTH_DP] = sanitizeZenSidebarWidthDp(widthDp)
    }

    val appIconVariant: Flow<String> =
        dataStore.data.map { sanitizeAppIconVariant(it[APP_ICON_VARIANT]) }

    val appIconDark: Flow<Boolean> =
        dataStore.data.map { resolveAppIconDark(it[APP_ICON_DARK]) }

    val onboardingCompleted: Flow<Boolean?> =
        dataStore.data.map { it[ONBOARDING_COMPLETED] }

    suspend fun setOnboardingCompleted(completed: Boolean) = editPreferences {
        it[ONBOARDING_COMPLETED] = completed
    }

    fun onboardingCompletedFrom(prefs: Preferences): Boolean? =
        prefs[ONBOARDING_COMPLETED]

    val backgroundPlayEnabled: Flow<Boolean> =
        dataStore.data.map { resolveBackgroundPlayEnabled(it[BACKGROUND_PLAY_ENABLED]) }

    suspend fun setBackgroundPlayEnabled(enabled: Boolean) = editPreferences {
        it[BACKGROUND_PLAY_ENABLED] = enabled
    }

    val autoPipEnabled: Flow<Boolean> =
        dataStore.data.map { resolveAutoPipEnabled(it[AUTO_PIP_ENABLED]) }

    suspend fun setAutoPipEnabled(enabled: Boolean) = editPreferences {
        it[AUTO_PIP_ENABLED] = enabled
    }

    val showActiveMediaChip: Flow<Boolean> =
        dataStore.data.map { resolveShowActiveMediaChip(it[SHOW_ACTIVE_MEDIA_CHIP]) }

    suspend fun setShowActiveMediaChip(enabled: Boolean) = editPreferences {
        it[SHOW_ACTIVE_MEDIA_CHIP] = enabled
    }

    val hapticFeedbackEnabled: Flow<Boolean> =
        dataStore.data.map { resolveHapticFeedbackEnabled(it[HAPTIC_FEEDBACK_ENABLED]) }

    suspend fun setHapticFeedbackEnabled(enabled: Boolean) = editPreferences {
        it[HAPTIC_FEEDBACK_ENABLED] = enabled
    }

    val pageZoomFactor: Flow<Float> =
        dataStore.data.map { resolvePageZoomFactor(it[PAGE_ZOOM_FACTOR]) }

    suspend fun setPageZoomFactor(factor: Float) = editPreferences {
        it[PAGE_ZOOM_FACTOR] = sanitizePageZoomFactor(factor)
    }

    val fullscreenOrientationMode: Flow<String> =
        dataStore.data.map { resolveFullscreenOrientationMode(it[FULLSCREEN_ORIENTATION_MODE]) }

    suspend fun setFullscreenOrientationMode(mode: String) = editPreferences {
        it[FULLSCREEN_ORIENTATION_MODE] = sanitizeFullscreenOrientationMode(mode)
    }

    val autoUpdateCheckEnabled: Flow<Boolean> =
        dataStore.data.map { resolveAutoUpdateCheckEnabled(it[AUTO_UPDATE_CHECK_ENABLED]) }

    suspend fun setAutoUpdateCheckEnabled(enabled: Boolean) = editPreferences {
        it[AUTO_UPDATE_CHECK_ENABLED] = enabled
    }

    val lastSeenVersionCode: Flow<Int?> =
        dataStore.data.map { sanitizeLastSeenVersionCode(it[LAST_SEEN_VERSION_CODE]) }

    suspend fun setLastSeenVersionCode(versionCode: Int) {
        val sanitized = sanitizeLastSeenVersionCode(versionCode) ?: return
        editPreferences { it[LAST_SEEN_VERSION_CODE] = sanitized }
    }

    suspend fun setNotificationOptInPillDismissed(dismissed: Boolean) = editPreferences {
        it[NOTIFICATION_OPT_IN_PILL_DISMISSED] = dismissed
    }

    suspend fun setNotificationPermissionRequested(requested: Boolean) = editPreferences {
        it[NOTIFICATION_PERMISSION_REQUESTED] = requested
    }

    fun lastSeenVersionCodeFrom(prefs: Preferences): Int? =
        sanitizeLastSeenVersionCode(prefs[LAST_SEEN_VERSION_CODE])

    val lastUpdateCheckEpochMs: Flow<Long> =
        dataStore.data.map { sanitizeEpochMs(it[LAST_UPDATE_CHECK_EPOCH_MS]) }

    suspend fun setLastUpdateCheckEpochMs(epochMs: Long) = editPreferences {
        it[LAST_UPDATE_CHECK_EPOCH_MS] = sanitizeEpochMs(epochMs)
    }

    suspend fun setAppIcon(variant: String, dark: Boolean) = editPreferences {
        it[APP_ICON_VARIANT] = sanitizeAppIconVariant(variant)
        it[APP_ICON_DARK] = dark
    }

    val sideRailPosition: Flow<String?> =
        dataStore.data.map { it[SIDE_RAIL_POSITION] }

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
        resolveTabSwitcherMode(dataStore.data.map { it[TAB_SWITCHER_MODE] }.first())

    suspend fun setTabSwitcherMode(mode: String) =
        editPreferences { it[TAB_SWITCHER_MODE] = sanitizeTabSwitcherMode(mode) }

    suspend fun setExternalIntentRouting(routing: String) = editPreferences {
        it[EXTERNAL_INTENT_ROUTING] = sanitizeExternalRouting(routing)
    }

    /**
     * Guarded search-template writer: invalid templates (wrong scheme,
     * `%s` count != 1, embedded credentials) are rejected before DataStore
     * so the prior valid choice is retained. Legacy `{searchTerms}` migrates
     * to `%s` on write.
     */
    suspend fun setDefaultSearchEngineUrl(url: String) = editPreferences {
        val sanitized = sanitizeSearchTemplate(url) ?: return@editPreferences
        it[DEFAULT_SEARCH_ENGINE_URL] = sanitized
    }

    /** Resolved read for settings init; absent/invalid -> DuckDuckGo. */
    suspend fun resolvedSearchTemplate(): String =
        resolveSearchTemplate(dataStore.data.map { it[DEFAULT_SEARCH_ENGINE_URL] }.first())

    suspend fun setDesktopSiteDefault(enabled: Boolean) = editPreferences { it[DESKTOP_SITE_DEFAULT] = enabled }

    suspend fun setMaxActiveSessions(max: Int) = editPreferences {
        it[MAX_ACTIVE_SESSIONS] = clampPoolOverride(max)
    }

    suspend fun readRawPreferencesSnapshot(): Preferences =
        withContext(Dispatchers.IO) { dataStore.data.first() }

    fun activeWorkspaceIdFrom(prefs: Preferences): String? = prefs[ACTIVE_WORKSPACE_ID]

    fun resolvedActiveTabIdFrom(
        prefs: Preferences,
        workspaceId: String,
        orderedTabIds: List<String>,
    ): String? = resolvePointer(orderedTabIds, prefs[activeTabKey(workspaceId)])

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
            dataStore.edit(block)
        }
}
