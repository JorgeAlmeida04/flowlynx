package com.flowlynx.browser.storage

/**
 * Spec 6.4 pure-JVM browsing-data purge decisions.
 *
 * Categories are history, cookies/site data, and cache with
 * Active-Workspace or All-Workspaces scope, behind a confirmation that
 * explains the chosen effects. No Android/Gecko types so the scope
 * isolation, capability matrix, marker bitmask, and replay ordering stay
 * unit-testable without a device.
 *
 * Engine capability matrix (pinned GeckoView 147, verified via javap):
 * - Workspace scope uses the void
 *   `StorageController.clearDataForSessionContext(workspaceId)`, which takes
 *   no category flags: it clears the whole workspace engine context. Finer
 *   per-category isolation is therefore NOT available for workspace scope.
 *   History and cache-RAM work need no engine call; cookies/site data needs
 *   the full-context request, whose bundled effect (including the
 *   workspace's cached files) is disclosed in the confirmation instead of
 *   silently over-clearing. Cache-only workspace purges stay RAM-only plus
 *   durable preview/file cleanup with no engine call.
 * - Global scope uses flagged `StorageController.clearData(flags)` limited
 *   to the selected categories: cookies/site data maps to
 *   COOKIES|DOM_STORAGES|AUTH_SESSIONS|PERMISSIONS|SITE_SETTINGS (never the
 *   cache bits) and cache maps to ALL_CACHES (never the cookie/storage
 *   bits). History is durable checkpoint/temp/fallback plus tab-row safe
 *   URLs and needs no engine call in either scope.
 *
 * An empty (no-category) selection is the explicit blocker: it never runs
 * and never touches the engine (cancel/no-op semantics).
 */
object BrowsingDataPurge {

    enum class Category {
        HISTORY,
        COOKIES_SITE_DATA,
        CACHE,
    }

    enum class Scope {
        ACTIVE_WORKSPACE,
        ALL_WORKSPACES,
    }

    data class Selection(
        val categories: Set<Category>,
        val scope: Scope,
    )

    /** Durable marker scope key: one workspace id, or [ALL_SCOPE_KEY] for global. */
    const val ALL_SCOPE_KEY: String = "ALL"

    // Engine ClearFlags mirror (pinned GeckoView 147 StorageController.ClearFlags).
    const val ENGINE_COOKIES: Long = 1L
    const val ENGINE_NETWORK_CACHE: Long = 2L
    const val ENGINE_IMAGE_CACHE: Long = 4L
    const val ENGINE_ALL_CACHES: Long = 6L
    const val ENGINE_DOM_STORAGES: Long = 16L
    const val ENGINE_AUTH_SESSIONS: Long = 32L
    const val ENGINE_PERMISSIONS: Long = 64L
    const val ENGINE_SITE_SETTINGS: Long = 192L

    // Durable marker category bits (structural only: no URLs or browsing state).
    const val HISTORY_BIT: Int = 1
    const val COOKIES_BIT: Int = 2
    const val CACHE_BIT: Int = 4

    /** Explicit FR-19 style blocker code when nothing is selected. */
    const val BLOCKED_NO_CATEGORY: String = "no-category"

    sealed interface Support {
        data object Supported : Support
        data class Blocked(val reasonCode: String) : Support
    }

    /** Empty selections never run: Cancel changes nothing, never touches engine/storage. */
    fun supportFor(selection: Selection): Support =
        if (selection.categories.isEmpty()) Support.Blocked(BLOCKED_NO_CATEGORY)
        else Support.Supported

    /** Pending UI selection is committable only with at least one category. */
    fun isSelectionCommittable(categories: Set<Category>): Boolean = categories.isNotEmpty()

    /**
     * Flagged global engine clear limited to the selected categories.
     * Cookie flags never include cache bits and cache never includes
     * cookie/storage bits; history contributes no engine flags.
     */
    fun globalEngineFlagsFor(categories: Set<Category>): Long {
        var flags = 0L
        if (Category.COOKIES_SITE_DATA in categories) {
            flags = flags or ENGINE_COOKIES or ENGINE_DOM_STORAGES or
                ENGINE_AUTH_SESSIONS or ENGINE_PERMISSIONS or ENGINE_SITE_SETTINGS
        }
        if (Category.CACHE in categories) {
            flags = flags or ENGINE_ALL_CACHES
        }
        return flags
    }

    /** Workspace scope needs the void full-context request only for cookies/site data. */
    fun needsWorkspaceEngineClear(categories: Set<Category>): Boolean =
        Category.COOKIES_SITE_DATA in categories

    /** Global scope needs flagged clearData for cookies and/or cache (never history alone). */
    fun needsGlobalEngineClear(categories: Set<Category>): Boolean =
        Category.COOKIES_SITE_DATA in categories || Category.CACHE in categories

    /** The void workspace request clears the whole context: no finer isolation exists. */
    fun workspaceEngineClearsFullContext(): Boolean = true

    /** History clears durable safe URLs plus checkpoint/temp/fallback artifacts. */
    fun shouldClearHistoryUrls(categories: Set<Category>): Boolean =
        Category.HISTORY in categories

    /** Cookies/site data clears permission overrides plus partition (engine) storage. */
    fun shouldClearSiteData(categories: Set<Category>): Boolean =
        Category.COOKIES_SITE_DATA in categories

    /** Cache clears RAM previews (plus the disclosed bundled engine context for workspace cookies). */
    fun shouldClearPreviews(categories: Set<Category>): Boolean =
        Category.CACHE in categories || Category.COOKIES_SITE_DATA in categories

    /** Private purges stay RAM-only: never durably written. */
    fun shouldWriteDurable(isPrivate: Boolean): Boolean = !isPrivate

    /** Private tabs never trigger an engine context clear (scope isolation). */
    fun shouldClearEngineForPrivate(): Boolean = false

    /** Durable scope key for one purge run. */
    fun scopeKeyFor(scope: Scope, workspaceId: String): String = when (scope) {
        Scope.ACTIVE_WORKSPACE -> workspaceId
        Scope.ALL_WORKSPACES -> ALL_SCOPE_KEY
    }

    fun categoriesToBits(categories: Set<Category>): Int {
        var bits = 0
        if (Category.HISTORY in categories) bits = bits or HISTORY_BIT
        if (Category.COOKIES_SITE_DATA in categories) bits = bits or COOKIES_BIT
        if (Category.CACHE in categories) bits = bits or CACHE_BIT
        return bits
    }

    fun categoriesFromBits(bits: Int): Set<Category> = buildSet {
        if ((bits and HISTORY_BIT) != 0) add(Category.HISTORY)
        if ((bits and COOKIES_BIT) != 0) add(Category.COOKIES_SITE_DATA)
        if ((bits and CACHE_BIT) != 0) add(Category.CACHE)
    }

    /**
     * Scope isolation: ordered standard workspace ids affected by one purge.
     * Active scope touches only [activeId]; global touches every id in order.
     */
    fun affectedWorkspaceIds(
        activeId: String?,
        orderedIds: List<String>,
        scope: Scope,
    ): List<String> = when (scope) {
        Scope.ACTIVE_WORKSPACE -> if (activeId != null && orderedIds.contains(activeId)) {
            listOf(activeId)
        } else {
            emptyList()
        }
        Scope.ALL_WORKSPACES -> orderedIds.toList()
    }

    /** One durable row reference for replay math (ids only, never URLs). */
    data class PurgeRow(val workspaceId: String, val tabId: String)

    /** Durable marker reference for replay math (scope key plus category bits). */
    data class MarkerSpec(val scopeKey: String, val categoriesBits: Int)

    /**
     * Replay-before-expose math: tab ids whose durable safe URLs must be
     * cleared before tabs are shown. A marker clears history URLs for its
     * scope only (its workspace, or every row for ALL); non-history markers
     * clear no URLs. Unaffected rows are never included.
     */
    fun rowsRequiringHistoryClear(
        markers: List<MarkerSpec>,
        rows: List<PurgeRow>,
    ): Set<String> {
        val out = LinkedHashSet<String>()
        for (marker in markers) {
            if ((marker.categoriesBits and HISTORY_BIT) == 0) continue
            if (marker.scopeKey == ALL_SCOPE_KEY) {
                rows.forEach { out.add(it.tabId) }
            } else {
                rows.filter { it.workspaceId == marker.scopeKey }.forEach { out.add(it.tabId) }
            }
        }
        return out
    }

    /**
     * Confirmation effects for the chosen selection. Count-free and
     * browsing-data-free (workspace display name only, never URLs); the
     * workspace cookies line discloses the bundled full-context engine
     * effect so nothing outside the confirmation is cleared.
     */
    fun confirmationEffects(
        selection: Selection,
        activeWorkspaceName: String?,
    ): List<String> {
        val scopeLabel = when (selection.scope) {
            Scope.ACTIVE_WORKSPACE -> {
                val name = activeWorkspaceName?.takeIf { it.isNotBlank() } ?: "this workspace"
                "Scope: $name only"
            }
            Scope.ALL_WORKSPACES -> "Scope: all workspaces"
        }
        val lines = ArrayList<String>()
        lines.add(scopeLabel)
        if (Category.HISTORY in selection.categories) {
            lines.add("Clears page history and saved restore state")
        }
        if (Category.COOKIES_SITE_DATA in selection.categories) {
            if (selection.scope == Scope.ACTIVE_WORKSPACE) {
                lines.add("Clears cookies, site storage and permissions for this workspace (engine clears the whole workspace context, including its cached files)")
            } else {
                lines.add("Clears cookies, site storage and permissions")
            }
        }
        if (Category.CACHE in selection.categories) {
            lines.add("Clears cached files and tab previews")
        }
        lines.add("Workspace names and order are kept")
        return lines
    }
}
