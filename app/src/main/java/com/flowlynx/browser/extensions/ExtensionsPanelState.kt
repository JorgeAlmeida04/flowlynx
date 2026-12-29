package com.flowlynx.browser.extensions

/**
 * Pure-JVM state & race-guard helpers for [ExtensionsPanel].
 *
 * Keeps all toggle/uninstall/in-flight transitions and popup-teardown checks
 * independent of Android, Compose, and GeckoView so they run under
 * `./gradlew :app:testDebugUnitTest`. Never persists or logs extension lists.
 */
object ExtensionsPanelState {

    // Sanitized outcome codes for extension management actions (never IDs/names).
    const val OUTCOME_ENABLED = "extension_enabled"
    const val OUTCOME_DISABLED = "extension_disabled"
    const val OUTCOME_TOGGLE_FAILED = "extension_toggle_failed"
    const val OUTCOME_PRIVATE_ENABLED = "extension_private_enabled"
    const val OUTCOME_PRIVATE_DISABLED = "extension_private_disabled"
    const val OUTCOME_PRIVATE_TOGGLE_FAILED = "extension_private_toggle_failed"
    const val OUTCOME_UNINSTALLED = "extension_uninstalled"
    const val OUTCOME_UNINSTALL_FAILED = "extension_uninstall_failed"

    const val MAX_VERSION_LENGTH = 32
    const val MAX_DESCRIPTION_LENGTH = 160

    enum class OpenMode {
        POPUP,
        OPTIONS_PAGE,
        NONE,
    }

    data class InstalledExtensionItem(
        val id: String,
        val name: String,
        val version: String,
        val description: String,
        val enabled: Boolean,
        val hasPopupAction: Boolean,
        val allowedInPrivateBrowsing: Boolean = false,
        val optionsPageUrl: String? = null,
    ) {
        val openMode: OpenMode get() = resolveOpenMode(this)
        val isOpenable: Boolean get() = openMode != OpenMode.NONE
    }

    /**
     * Three-way Open contract:
     * 1. Active popup action -> [OpenMode.POPUP]
     * 2. No popup action, non-blank `optionsPageUrl` -> [OpenMode.OPTIONS_PAGE]
     * 3. Neither -> [OpenMode.NONE] (UI hides Open completely).
     */
    fun resolveOpenMode(item: InstalledExtensionItem): OpenMode = when {
        item.hasPopupAction -> OpenMode.POPUP
        !item.optionsPageUrl.isNullOrBlank() -> OpenMode.OPTIONS_PAGE
        else -> OpenMode.NONE
    }

    /** True when the Store detail drawer should offer a primary Open button. */
    fun canOpenFromStore(installed: InstalledExtensionItem?): Boolean =
        installed != null && installed.enabled && installed.isOpenable

    data class Snapshot(
        val items: List<InstalledExtensionItem> = emptyList(),
        val inFlightIds: Set<String> = emptySet(),
        val pendingUninstallId: String? = null,
    ) {
        val enabledCount: Int get() = items.count { it.enabled }
        val ublockInstalled: Boolean
            get() = ExtensionInstaller.containsUblockId(items.map { it.id })
    }

    /**
     * Sanitize engine-owned extension metadata into one display card model.
     * Flattens newlines and enforces length caps; returns null if id or name
     * is unusable.
     */
    fun fromRaw(
        id: String?,
        name: String?,
        version: String?,
        description: String?,
        enabled: Boolean,
        hasPopupAction: Boolean,
        allowedInPrivateBrowsing: Boolean = false,
        optionsPageUrl: String? = null,
    ): InstalledExtensionItem? {
        val cleanId = id?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val rawName = (name?.trim().takeUnless { it.isNullOrEmpty() } ?: cleanId)
            .replace('\n', ' ')
            .replace('\r', ' ')
            .take(ExtensionInstaller.MAX_INSTALLED_NAME_LENGTH)
        if (rawName.isEmpty()) return null
        val cleanVersion = version?.trim().orEmpty()
            .replace('\n', ' ')
            .replace('\r', ' ')
            .take(MAX_VERSION_LENGTH)
        val cleanDescription = description?.trim().orEmpty()
            .replace('\n', ' ')
            .replace('\r', ' ')
            .take(MAX_DESCRIPTION_LENGTH)
        val cleanOptionsUrl = optionsPageUrl?.trim()?.takeIf {
            it.isNotEmpty() && !it.any(Char::isWhitespace)
        }
        return InstalledExtensionItem(
            id = cleanId,
            name = rawName,
            version = cleanVersion,
            description = cleanDescription,
            enabled = enabled,
            hasPopupAction = hasPopupAction,
            allowedInPrivateBrowsing = allowedInPrivateBrowsing,
            optionsPageUrl = cleanOptionsUrl,
        )
    }

    /** Guard against double-tap races or unknown extension IDs. */
    fun canMutate(snapshot: Snapshot, extensionId: String): Boolean =
        extensionId.isNotBlank() &&
            extensionId !in snapshot.inFlightIds &&
            snapshot.items.any { it.id == extensionId }

    /**
     * Optimistically mark [extensionId] as in-flight with [targetEnabled].
     * Returns null when already in-flight or unknown (caller ignores double-tap).
     */
    fun beginToggle(snapshot: Snapshot, extensionId: String, targetEnabled: Boolean): Snapshot? {
        if (!canMutate(snapshot, extensionId)) return null
        return snapshot.copy(
            items = snapshot.items.map { item ->
                if (item.id == extensionId) item.copy(enabled = targetEnabled) else item
            },
            inFlightIds = snapshot.inFlightIds + extensionId,
        )
    }

    /** Reconcile successful enable/disable with engine-reported enabled flag. */
    fun finishToggleSuccess(snapshot: Snapshot, extensionId: String, actualEnabled: Boolean): Snapshot =
        snapshot.copy(
            items = snapshot.items.map { item ->
                if (item.id == extensionId) item.copy(enabled = actualEnabled) else item
            },
            inFlightIds = snapshot.inFlightIds - extensionId,
        )

    /** Revert optimistic toggle state on engine failure and clear in-flight guard. */
    fun finishToggleFailure(snapshot: Snapshot, extensionId: String, previousEnabled: Boolean): Snapshot =
        snapshot.copy(
            items = snapshot.items.map { item ->
                if (item.id == extensionId) item.copy(enabled = previousEnabled) else item
            },
            inFlightIds = snapshot.inFlightIds - extensionId,
        )

    /**
     * Optimistically mark [extensionId] as in-flight with [targetAllowed] for Private Tabs.
     * Returns null when already in-flight or unknown (caller ignores double-tap).
     */
    fun beginPrivateToggle(snapshot: Snapshot, extensionId: String, targetAllowed: Boolean): Snapshot? {
        if (!canMutate(snapshot, extensionId)) return null
        return snapshot.copy(
            items = snapshot.items.map { item ->
                if (item.id == extensionId) item.copy(allowedInPrivateBrowsing = targetAllowed) else item
            },
            inFlightIds = snapshot.inFlightIds + extensionId,
        )
    }

    /** Reconcile successful Private Tabs update with engine-reported flag. */
    fun finishPrivateToggleSuccess(snapshot: Snapshot, extensionId: String, actualAllowed: Boolean): Snapshot =
        snapshot.copy(
            items = snapshot.items.map { item ->
                if (item.id == extensionId) item.copy(allowedInPrivateBrowsing = actualAllowed) else item
            },
            inFlightIds = snapshot.inFlightIds - extensionId,
        )

    /** Revert optimistic Private Tabs state on engine failure and clear in-flight guard. */
    fun finishPrivateToggleFailure(snapshot: Snapshot, extensionId: String, previousAllowed: Boolean): Snapshot =
        snapshot.copy(
            items = snapshot.items.map { item ->
                if (item.id == extensionId) item.copy(allowedInPrivateBrowsing = previousAllowed) else item
            },
            inFlightIds = snapshot.inFlightIds - extensionId,
        )

    /** Open inline uninstall confirmation for [extensionId] if not already in-flight. */
    fun requestUninstall(snapshot: Snapshot, extensionId: String): Snapshot {
        if (!canMutate(snapshot, extensionId)) return snapshot
        return snapshot.copy(pendingUninstallId = extensionId)
    }

    /** Dismiss inline uninstall confirmation without mutating extensions. */
    fun cancelUninstall(snapshot: Snapshot): Snapshot =
        snapshot.copy(pendingUninstallId = null)

    /**
     * Begin uninstall for [extensionId], guarding against double-tap races.
     * Returns null if already in-flight or not present.
     */
    fun beginUninstall(snapshot: Snapshot, extensionId: String): Snapshot? {
        if (!canMutate(snapshot, extensionId)) return null
        return snapshot.copy(
            inFlightIds = snapshot.inFlightIds + extensionId,
            pendingUninstallId = null,
        )
    }

    /** Remove uninstalled extension and clear in-flight/confirmation state. */
    fun finishUninstallSuccess(snapshot: Snapshot, extensionId: String): Snapshot =
        snapshot.copy(
            items = snapshot.items.filterNot { it.id == extensionId },
            inFlightIds = snapshot.inFlightIds - extensionId,
            pendingUninstallId = if (snapshot.pendingUninstallId == extensionId) null else snapshot.pendingUninstallId,
        )

    /** Keep extension in list on uninstall failure and clear in-flight guard. */
    fun finishUninstallFailure(snapshot: Snapshot, extensionId: String): Snapshot =
        snapshot.copy(
            inFlightIds = snapshot.inFlightIds - extensionId,
        )

    /** Replace items from a fresh engine list while preserving any other in-flight IDs and optimistic state. */
    fun replaceFromEngine(snapshot: Snapshot, freshItems: List<InstalledExtensionItem>, completedId: String? = null): Snapshot {
        val nextInFlight = if (completedId != null) snapshot.inFlightIds - completedId else snapshot.inFlightIds
        val validIds = freshItems.map { it.id }.toSet()
        val carriedInFlight = nextInFlight.intersect(validIds)
        val priorById = snapshot.items.associateBy { it.id }
        val mergedItems = freshItems.map { fresh ->
            if (fresh.id in carriedInFlight) {
                priorById[fresh.id]?.let { optimistic ->
                    fresh.copy(
                        enabled = optimistic.enabled,
                        allowedInPrivateBrowsing = optimistic.allowedInPrivateBrowsing,
                    )
                } ?: fresh
            } else {
                fresh
            }
        }
        return Snapshot(
            items = mergedItems,
            inFlightIds = carriedInFlight,
            pendingUninstallId = snapshot.pendingUninstallId?.takeIf { it in validIds },
        )
    }

    /** True when an open popup belongs to the extension being disabled or uninstalled. */
    fun shouldClosePopupForChange(openPopupExtensionId: String?, affectedExtensionId: String): Boolean =
        !openPopupExtensionId.isNullOrBlank() && openPopupExtensionId == affectedExtensionId

    /** True when an open popup in a private tab must close after private access is revoked. */
    fun shouldClosePopupForPrivateRevoke(
        openPopupExtensionId: String?,
        affectedExtensionId: String,
        isPrivateContext: Boolean,
    ): Boolean = isPrivateContext && shouldClosePopupForChange(openPopupExtensionId, affectedExtensionId)
}
