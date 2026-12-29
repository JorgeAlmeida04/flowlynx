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
 * Pinned GeckoView 147 has no flagged, observable per-context clear API.
 * Workspace engine categories are blocked. Global engine categories use exact
 * flags, and require demonstrated private clearing while private owners are open.
 * History is local. Unsupported mixed selections are blocked in their entirety.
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
        val closeOpenTabs: Boolean = false,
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
    const val CLOSE_TABS_BIT: Int = 8

    /** Explicit FR-19 style blocker code when nothing is selected. */
    const val BLOCKED_NO_CATEGORY: String = "no-category"

    sealed interface Support {
        data object Supported : Support
        data class Blocked(val reasonCode: String) : Support
    }

    const val BLOCKED_WORKSPACE_COOKIES = "workspace-cookies-unsupported"
    const val BLOCKED_WORKSPACE_CACHE = "workspace-cache-unsupported"
    const val BLOCKED_PRIVATE_GLOBAL = "private-global-unverified"
    const val TARGET_MISSING = "purge-target-missing"

    data class CapabilityState(val privateWorkspaceOpen: Boolean, val privateGlobalVerified: Boolean)

    sealed interface Target {
        data class Workspace(val id: java.util.UUID) : Target
        data object All : Target
    }

    /** Operation identity and private targets remain in RAM; caller sets are defensively copied. */
    class ConfirmedPurge(
        categories: Set<Category>,
        val target: Target,
        val closeOpenTabs: Boolean = false,
    ) {
        val categories: Set<Category> = java.util.Collections.unmodifiableSet(categories.toSet())
        val scope: Scope get() = if (target is Target.All) Scope.ALL_WORKSPACES else Scope.ACTIVE_WORKSPACE
        val selection: Selection get() = Selection(categories, scope, closeOpenTabs)
    }

    fun supportFor(
        selection: Selection,
        privateWorkspaceOpen: Boolean = false,
        privateGlobalVerified: Boolean = false,
    ): Support = when {
        selection.categories.isEmpty() && !selection.closeOpenTabs -> Support.Blocked(BLOCKED_NO_CATEGORY)
        selection.scope == Scope.ACTIVE_WORKSPACE && Category.COOKIES_SITE_DATA in selection.categories ->
            Support.Blocked(BLOCKED_WORKSPACE_COOKIES)
        selection.scope == Scope.ACTIVE_WORKSPACE && Category.CACHE in selection.categories ->
            Support.Blocked(BLOCKED_WORKSPACE_CACHE)
        privateWorkspaceOpen && !privateGlobalVerified && needsGlobalEngineClear(selection.categories) ->
            Support.Blocked(BLOCKED_PRIVATE_GLOBAL)
        else -> Support.Supported
    }

    fun isSelectionCommittable(
        selection: Selection,
        privateWorkspaceOpen: Boolean = false,
        privateGlobalVerified: Boolean = false,
    ): Boolean = supportFor(selection, privateWorkspaceOpen, privateGlobalVerified) is Support.Supported

    fun isSelectionCommittable(categories: Set<Category>): Boolean =
        isSelectionCommittable(Selection(categories, Scope.ACTIVE_WORKSPACE))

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

    /** History clears back-forward session history and saved checkpoint artifacts. */
    fun shouldClearHistoryUrls(categories: Set<Category>): Boolean =
        Category.HISTORY in categories

    /**
     * Live open tabs are preserved during Clear History unless the user
     * explicitly opts in to closing open tabs.
     */
    fun shouldCloseOpenTabs(closeOpenTabs: Boolean): Boolean = closeOpenTabs

    /**
     * Durable tab URLs in Room are cleared only when open tabs are actually
     * being closed/wiped; clearing History alone keeps open tabs intact while
     * deleting back-forward history and checkpoints.
     */
    fun shouldClearDurableTabUrls(categories: Set<Category>, closeOpenTabs: Boolean): Boolean =
        closeOpenTabs

    fun markerBitsFor(categories: Set<Category>, closeOpenTabs: Boolean): Int =
        categoriesToBits(categories) or if (closeOpenTabs) CLOSE_TABS_BIT else 0

    fun hasCloseOpenTabsBit(bits: Int): Boolean = (bits and CLOSE_TABS_BIT) != 0

    /** Cookies/site data clears permission overrides plus partition (engine) storage. */
    fun shouldClearSiteData(categories: Set<Category>): Boolean =
        Category.COOKIES_SITE_DATA in categories

    /** Only selected cache clears RAM previews. */
    fun shouldClearPreviews(categories: Set<Category>): Boolean =
        Category.CACHE in categories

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

    /** Count-free effects describing the immutable target and live global semantics. */
    fun confirmationEffects(
        selection: Selection,
        activeWorkspaceName: String?,
    ): List<String> {
        val scopeLabel = when (selection.scope) {
            Scope.ACTIVE_WORKSPACE -> {
                val name = activeWorkspaceName?.takeIf { it.isNotBlank() } ?: "this workspace"
                "Scope: $name only"
            }
            Scope.ALL_WORKSPACES -> "All workspaces, including any opened before clearing completes."
        }
        val lines = ArrayList<String>()
        lines.add(scopeLabel)
        if (Category.HISTORY in selection.categories) {
            lines.add(
                if (selection.closeOpenTabs) {
                    "Clears page history and saved restore state"
                } else {
                    "Clears page history and back-forward stacks (open tabs stay open)"
                },
            )
        }
        if (Category.COOKIES_SITE_DATA in selection.categories) {
            lines.add("Clears cookies, site storage and permissions")
        }
        if (Category.CACHE in selection.categories) {
            lines.add("Clears cached files and tab previews")
        }
        if (selection.closeOpenTabs) {
            lines.add("Closes open tabs in the selected scope")
        }
        lines.add("Workspace names and order are kept")
        return lines
    }
}
