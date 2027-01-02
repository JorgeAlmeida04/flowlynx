package com.flowlynx.browser.storage

import com.flowlynx.browser.recovery.RecoveryJson
import com.flowlynx.browser.toolbar.FullscreenPolicy
import com.flowlynx.browser.workspaces.WorkspaceIconPolicy
import com.flowlynx.browser.workspaces.WorkspaceManager
import com.flowlynx.browser.workspaces.WorkspaceTheme

/**
 * Pure-JVM privacy-safe versioned JSON Backup & Restore codec (`schemaVersion = 1`).
 *
 * Hard privacy exclusions enforced on BOTH export and import:
 * - Zero Private Workspaces and zero Private Tabs.
 * - Zero cookies, auth tokens, passwords, form/autofill data, or browsing history.
 * - All tab URLs pass through [SafeNavigationUrl.produce] (HTTP(S) only, zero
 *   credentials/userinfo, zero query-parameter auth tokens or fragments).
 */
object BackupCodec {

    const val SCHEMA_VERSION: Int = 1
    const val MAX_BACKUP_BYTES: Int = 2 * 1024 * 1024
    const val MAX_WORKSPACES: Int = 100
    const val MAX_TABS_PER_WORKSPACE: Int = 500
    const val MAX_TITLE_LENGTH: Int = 160

    enum class ImportMode {
        MERGE,
        REPLACE,
    }

    data class ExportOptions(
        val includeWorkspaces: Boolean = true,
        val includeTabs: Boolean = true,
        val includeSettings: Boolean = true,
    )

    data class SourceTab(
        val rawUrl: String,
        val title: String,
        val isPrivate: Boolean,
        val hidden: Boolean,
        val isPinned: Boolean,
    )

    data class SourceWorkspace(
        val name: String,
        val icon: String,
        val theme: String,
        val sortOrder: Int,
        val isPrivate: Boolean,
        val tabs: List<SourceTab>,
    )

    data class BackupTab(
        val url: String,
        val title: String,
        val pinned: Boolean = false,
    )

    data class BackupWorkspace(
        val name: String,
        val icon: String,
        val theme: String,
        val sortOrder: Int,
        val tabs: List<BackupTab>,
    )

    data class BackupSettings(
        val themeMode: String = AppPreferences.DEFAULT_THEME_MODE,
        val extraExpressiveRadii: Boolean = AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII,
        val searchEngineUrl: String = AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE,
        val desktopSiteDefault: Boolean = AppPreferences.DEFAULT_DESKTOP_SITE,
        val wideTabLayoutMode: String = AppPreferences.DEFAULT_WIDE_TAB_LAYOUT_MODE,
        val sideRailPosition: String? = null,
        val backgroundPlayEnabled: Boolean = AppPreferences.DEFAULT_BACKGROUND_PLAY_ENABLED,
        val autoPipEnabled: Boolean = AppPreferences.DEFAULT_AUTO_PIP_ENABLED,
        val fullscreenOrientationMode: String = FullscreenPolicy.DEFAULT_FULLSCREEN_ORIENTATION,
        val maxActiveSessions: Int = AppPreferences.DEFAULT_MAX_ACTIVE_SESSIONS,
        val autoMorphBubble: Boolean = AppPreferences.DEFAULT_AUTO_MORPH_BUBBLE,
        val bubbleAnchored: Boolean = AppPreferences.DEFAULT_BUBBLE_ANCHORED,
        val bubbleMagneticSnap: Boolean = AppPreferences.DEFAULT_BUBBLE_MAGNETIC_SNAP,
        val showActiveMediaChip: Boolean = AppPreferences.DEFAULT_SHOW_ACTIVE_MEDIA_CHIP,
        val pageZoomFactor: Float = AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR,
        val hapticFeedbackEnabled: Boolean = AppPreferences.DEFAULT_HAPTIC_FEEDBACK_ENABLED,
    )

    data class BackupDocument(
        val schemaVersion: Int,
        val appVersion: String,
        val exportedAtEpochMs: Long,
        val workspaces: List<BackupWorkspace>,
        val settings: BackupSettings?,
    )

    data class ImportPreview(
        val schemaVersion: Int,
        val appVersion: String,
        val exportedAtEpochMs: Long,
        val workspaceCount: Int,
        val tabCount: Int,
        val customPaletteCount: Int,
        val hasSettings: Boolean,
    ) {
        fun summaryLine(): String = buildList {
            if (workspaceCount > 0) add(if (workspaceCount == 1) "1 workspace" else "$workspaceCount workspaces")
            if (tabCount > 0) add(if (tabCount == 1) "1 tab" else "$tabCount tabs")
            if (customPaletteCount > 0) {
                add(if (customPaletteCount == 1) "1 custom palette" else "$customPaletteCount custom palettes")
            }
            if (hasSettings) add("settings")
        }.joinToString(" · ").ifEmpty { "Empty backup" }
    }

    sealed interface ParseResult {
        data class Success(val document: BackupDocument, val preview: ImportPreview) : ParseResult
        data class Error(val message: String) : ParseResult
    }

    private fun sanitizeTitle(raw: String?, fallbackUrl: String): String {
        val cleaned = raw.orEmpty()
            .filter { !it.isISOControl() }
            .trim()
            .take(MAX_TITLE_LENGTH)
        return cleaned.ifEmpty { SafeNavigationUrl.domainLabel(fallbackUrl).ifEmpty { "Tab" } }
    }

    private fun sanitizeWorkspaceName(raw: String?, fallbackIndex: Int): String {
        val trimmed = WorkspaceManager.sanitizedName(raw).filter { !it.isISOControl() }.take(WorkspaceManager.MAX_NAME_LENGTH)
        return trimmed.ifEmpty { "Workspace ${fallbackIndex + 1}" }
    }

    /**
     * Build a strictly privacy-scrubbed [BackupDocument] from live state.
     * Private workspaces, private tabs, pending-delete/dismiss tabs, and unsafe
     * or credential-bearing URLs are unconditionally stripped.
     */
    fun buildDocument(
        appVersion: String,
        exportedAtEpochMs: Long,
        sourceWorkspaces: List<SourceWorkspace>,
        sourceSettings: BackupSettings?,
        options: ExportOptions = ExportOptions(),
    ): BackupDocument {
        val safeWorkspaces = if (options.includeWorkspaces) {
            sourceWorkspaces
                .filterNot { it.isPrivate }
                .sortedBy { it.sortOrder }
                .take(MAX_WORKSPACES)
                .mapIndexed { idx, ws ->
                    val safeTabs = if (options.includeTabs) {
                        ws.tabs
                            .filterNot { it.isPrivate || it.hidden }
                            .take(MAX_TABS_PER_WORKSPACE)
                            .mapNotNull { tab ->
                                val safeUrl = SafeNavigationUrl.produce(tab.rawUrl) ?: return@mapNotNull null
                                BackupTab(
                                    url = safeUrl,
                                    title = sanitizeTitle(tab.title, safeUrl),
                                    pinned = tab.isPinned,
                                )
                            }
                    } else {
                        emptyList()
                    }
                    BackupWorkspace(
                        name = sanitizeWorkspaceName(ws.name, idx),
                        icon = WorkspaceIconPolicy.sanitizeIconToken(ws.icon),
                        theme = WorkspaceTheme.sanitizeTheme(ws.theme),
                        sortOrder = idx,
                        tabs = safeTabs,
                    )
                }
        } else {
            emptyList()
        }

        val safeSettings = if (options.includeSettings && sourceSettings != null) {
            sanitizeSettings(sourceSettings)
        } else {
            null
        }

        return BackupDocument(
            schemaVersion = SCHEMA_VERSION,
            appVersion = appVersion.trim().ifEmpty { "1.4.0" },
            exportedAtEpochMs = exportedAtEpochMs.coerceAtLeast(0L),
            workspaces = safeWorkspaces,
            settings = safeSettings,
        )
    }

    fun sanitizeSettings(raw: BackupSettings): BackupSettings = BackupSettings(
        themeMode = AppPreferences.sanitizeThemeMode(raw.themeMode),
        extraExpressiveRadii = raw.extraExpressiveRadii,
        searchEngineUrl = AppPreferences.resolveSearchTemplate(raw.searchEngineUrl),
        desktopSiteDefault = raw.desktopSiteDefault,
        wideTabLayoutMode = AppPreferences.sanitizeWideTabLayoutMode(raw.wideTabLayoutMode),
        sideRailPosition = AppPreferences.sanitizeSideRailPosition(raw.sideRailPosition),
        backgroundPlayEnabled = raw.backgroundPlayEnabled,
        autoPipEnabled = raw.autoPipEnabled,
        fullscreenOrientationMode = FullscreenPolicy.sanitizeFullscreenOrientationMode(raw.fullscreenOrientationMode),
        maxActiveSessions = AppPreferences.clampPoolOverride(raw.maxActiveSessions),
        autoMorphBubble = raw.autoMorphBubble,
        bubbleAnchored = raw.bubbleAnchored,
        bubbleMagneticSnap = raw.bubbleMagneticSnap,
        showActiveMediaChip = raw.showActiveMediaChip,
        pageZoomFactor = AppPreferences.sanitizePageZoomFactor(raw.pageZoomFactor),
        hapticFeedbackEnabled = raw.hapticFeedbackEnabled,
    )

    /** Serialize a [BackupDocument] to canonical UTF-8 JSON. */
    fun encode(doc: BackupDocument): String {
        val root = linkedMapOf<String, Any?>(
            "schemaVersion" to doc.schemaVersion,
            "appVersion" to doc.appVersion,
            "exportedAtEpochMs" to doc.exportedAtEpochMs,
            "workspaces" to doc.workspaces.map { ws ->
                linkedMapOf<String, Any?>(
                    "name" to ws.name,
                    "icon" to ws.icon,
                    "theme" to ws.theme,
                    "sortOrder" to ws.sortOrder,
                    "tabs" to ws.tabs.map { tab ->
                        linkedMapOf<String, Any?>(
                            "url" to tab.url,
                            "title" to tab.title,
                            "pinned" to tab.pinned,
                        )
                    },
                )
            },
            "settings" to doc.settings?.let { s ->
                linkedMapOf<String, Any?>(
                    "themeMode" to s.themeMode,
                    "extraExpressiveRadii" to s.extraExpressiveRadii,
                    "searchEngineUrl" to s.searchEngineUrl,
                    "desktopSiteDefault" to s.desktopSiteDefault,
                    "wideTabLayoutMode" to s.wideTabLayoutMode,
                    "sideRailPosition" to s.sideRailPosition,
                    "backgroundPlayEnabled" to s.backgroundPlayEnabled,
                    "autoPipEnabled" to s.autoPipEnabled,
                    "fullscreenOrientationMode" to s.fullscreenOrientationMode,
                    "maxActiveSessions" to s.maxActiveSessions,
                    "autoMorphBubble" to s.autoMorphBubble,
                    "bubbleAnchored" to s.bubbleAnchored,
                    "bubbleMagneticSnap" to s.bubbleMagneticSnap,
                    "showActiveMediaChip" to s.showActiveMediaChip,
                    "pageZoomFactor" to s.pageZoomFactor.toDouble(),
                    "hapticFeedbackEnabled" to s.hapticFeedbackEnabled,
                )
            },
        )
        return RecoveryJson.stringify(root)
    }

    /** Compute a user-facing [ImportPreview] without writing anything to storage. */
    fun preview(doc: BackupDocument): ImportPreview {
        val tabCount = doc.workspaces.sumOf { it.tabs.size }
        val customPalettes = doc.workspaces.count { ws ->
            WorkspaceTheme.isTriColor(ws.theme) ||
                (WorkspaceTheme.isValidHex(ws.theme) && WorkspaceTheme.paletteFor(ws.theme) == null)
        }
        return ImportPreview(
            schemaVersion = doc.schemaVersion,
            appVersion = doc.appVersion,
            exportedAtEpochMs = doc.exportedAtEpochMs,
            workspaceCount = doc.workspaces.size,
            tabCount = tabCount,
            customPaletteCount = customPalettes,
            hasSettings = doc.settings != null,
        )
    }

    /** Parse, validate, and strictly sanitize a JSON backup string before import. */
    fun decode(jsonText: String?): ParseResult {
        if (jsonText.isNullOrBlank()) {
            return ParseResult.Error("Backup file is empty.")
        }
        if (jsonText.toByteArray(Charsets.UTF_8).size > MAX_BACKUP_BYTES) {
            return ParseResult.Error("Backup file exceeds the 2 MB safety limit.")
        }
        val root = RecoveryJson.parseObject(jsonText)
            ?: return ParseResult.Error("This file is not a valid JSON backup.")

        val versionNum = (root["schemaVersion"] as? Number)?.toInt()
            ?: return ParseResult.Error("Missing backup schemaVersion field.")
        if (versionNum != SCHEMA_VERSION) {
            return ParseResult.Error("Unsupported backup schemaVersion $versionNum (expected $SCHEMA_VERSION).")
        }

        val appVersion = (root["appVersion"] as? String)?.trim().orEmpty().ifEmpty { "unknown" }
        val exportedAt = ((root["exportedAtEpochMs"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)

        val workspacesRaw = root["workspaces"]
        if (workspacesRaw != null && workspacesRaw !is List<*>) {
            return ParseResult.Error("Invalid workspaces list in backup file.")
        }
        val workspaces = (workspacesRaw as? List<*>)
            .orEmpty()
            .take(MAX_WORKSPACES)
            .mapIndexedNotNull { idx, item ->
                @Suppress("UNCHECKED_CAST")
                val wsMap = item as? Map<String, Any?> ?: return@mapIndexedNotNull null
                // Never import anything flagged private even if hand-edited into JSON.
                if (wsMap["isPrivate"] as? Boolean == true) return@mapIndexedNotNull null
                val name = sanitizeWorkspaceName(wsMap["name"] as? String, idx)
                val icon = WorkspaceIconPolicy.sanitizeIconToken(wsMap["icon"] as? String)
                val theme = WorkspaceTheme.sanitizeTheme(wsMap["theme"] as? String)
                val sortOrder = ((wsMap["sortOrder"] as? Number)?.toInt() ?: idx).coerceAtLeast(0)
                val tabs = (wsMap["tabs"] as? List<*>)
                    .orEmpty()
                    .take(MAX_TABS_PER_WORKSPACE)
                    .mapNotNull { tabItem ->
                        @Suppress("UNCHECKED_CAST")
                        val tMap = tabItem as? Map<String, Any?> ?: return@mapNotNull null
                        if (tMap["isPrivate"] as? Boolean == true) return@mapNotNull null
                        val safeUrl = SafeNavigationUrl.produce(tMap["url"] as? String) ?: return@mapNotNull null
                        BackupTab(
                            url = safeUrl,
                            title = sanitizeTitle(tMap["title"] as? String, safeUrl),
                            pinned = tMap["pinned"] as? Boolean ?: false,
                        )
                    }
                BackupWorkspace(
                    name = name,
                    icon = icon,
                    theme = theme,
                    sortOrder = sortOrder,
                    tabs = tabs,
                )
            }
            .sortedBy { it.sortOrder }

        val settingsRaw = root["settings"]
        if (settingsRaw != null && settingsRaw !is Map<*, *>) {
            return ParseResult.Error("Invalid settings block in backup file.")
        }
        val settings = (settingsRaw as? Map<*, *>)?.let { sMap ->
            sanitizeSettings(
                BackupSettings(
                    themeMode = sMap["themeMode"] as? String ?: AppPreferences.DEFAULT_THEME_MODE,
                    extraExpressiveRadii = sMap["extraExpressiveRadii"] as? Boolean ?: AppPreferences.DEFAULT_EXTRA_EXPRESSIVE_RADII,
                    searchEngineUrl = sMap["searchEngineUrl"] as? String ?: AppPreferences.DEFAULT_SEARCH_ENGINE_URL_VALUE,
                    desktopSiteDefault = sMap["desktopSiteDefault"] as? Boolean ?: AppPreferences.DEFAULT_DESKTOP_SITE,
                    wideTabLayoutMode = sMap["wideTabLayoutMode"] as? String ?: AppPreferences.DEFAULT_WIDE_TAB_LAYOUT_MODE,
                    sideRailPosition = sMap["sideRailPosition"] as? String,
                    backgroundPlayEnabled = sMap["backgroundPlayEnabled"] as? Boolean ?: AppPreferences.DEFAULT_BACKGROUND_PLAY_ENABLED,
                    autoPipEnabled = sMap["autoPipEnabled"] as? Boolean ?: AppPreferences.DEFAULT_AUTO_PIP_ENABLED,
                    fullscreenOrientationMode = sMap["fullscreenOrientationMode"] as? String
                        ?: FullscreenPolicy.DEFAULT_FULLSCREEN_ORIENTATION,
                    maxActiveSessions = (sMap["maxActiveSessions"] as? Number)?.toInt()
                        ?: AppPreferences.DEFAULT_MAX_ACTIVE_SESSIONS,
                    autoMorphBubble = sMap["autoMorphBubble"] as? Boolean ?: AppPreferences.DEFAULT_AUTO_MORPH_BUBBLE,
                    bubbleAnchored = sMap["bubbleAnchored"] as? Boolean ?: AppPreferences.DEFAULT_BUBBLE_ANCHORED,
                    bubbleMagneticSnap = sMap["bubbleMagneticSnap"] as? Boolean ?: AppPreferences.DEFAULT_BUBBLE_MAGNETIC_SNAP,
                    showActiveMediaChip = sMap["showActiveMediaChip"] as? Boolean ?: AppPreferences.DEFAULT_SHOW_ACTIVE_MEDIA_CHIP,
                    pageZoomFactor = (sMap["pageZoomFactor"] as? Number)?.toFloat()
                        ?: AppPreferences.DEFAULT_PAGE_ZOOM_FACTOR,
                    hapticFeedbackEnabled = sMap["hapticFeedbackEnabled"] as? Boolean
                        ?: AppPreferences.DEFAULT_HAPTIC_FEEDBACK_ENABLED,
                ),
            )
        }

        if (workspaces.isEmpty() && settings == null) {
            return ParseResult.Error("Backup contains no workspaces, tabs, or settings to import.")
        }

        val doc = BackupDocument(
            schemaVersion = versionNum,
            appVersion = appVersion,
            exportedAtEpochMs = exportedAt,
            workspaces = workspaces,
            settings = settings,
        )
        return ParseResult.Success(document = doc, preview = preview(doc))
    }
}
