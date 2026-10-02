package com.flowlynx.browser.recovery

import com.flowlynx.browser.storage.SafeNavigationUrl

/**
 * Versioned allowlist adapter for engine session snapshots.
 *
 * Pure-JVM: operates on parsed JSON maps/strings, never on Gecko or Android
 * types, so the I/O matrix stays unit-testable.
 *
 * Allowlisted output only:
 * - history entries with safe HTTP(S) URLs (via [SafeNavigationUrl.produce])
 *   plus domain labels (via [SafeNavigationUrl.domainLabel]),
 * - per-entry scroll (scrollX/scrollY) and zoom,
 * - current history index.
 *
 * Everything else — form data, POST bodies, credentials, tokens, cookies,
 * storage, principals, titles, unknown fields, nested unsafe payloads — is
 * excluded before encryption. Null state, unknown schema versions,
 * unsupported engine builds, failed sanitization, or failed canonical
 * round-trip all yield [Result.ReloadOnly] and write no opaque state.
 */
object SessionCheckpointSanitizer {

    const val CHECKPOINT_VERSION: Int = 1

    /** Exact pinned engine build checkpoint support is enabled for. */
    const val SUPPORTED_ENGINE_BUILD: String = "147.0.20260212191108"

    /** Bound on nested frame/children recursion. */
    const val MAX_NESTING_DEPTH: Int = 16

    data class SanitizedCheckpoint(
        /** Canonical filtered engine-state JSON (UTF-8 plaintext for storage). */
        val sanitizedState: String,
        /** Safe fallback URL for reload (revalidated before navigation). */
        val safeFallbackUrl: String,
        val domainLabel: String,
        val historySize: Int,
        val currentIndex: Int,
    )

    sealed interface Result {
        data class Allowed(val checkpoint: SanitizedCheckpoint) : Result
        data class ReloadOnly(val reason: String) : Result
    }

    fun sanitize(
        rawState: String?,
        tabId: String,
        workspaceId: String,
        generation: Long,
        engineBuild: String,
        isPrivate: Boolean,
    ): Result {
        if (isPrivate) return Result.ReloadOnly("private")
        if (tabId.isBlank() || workspaceId.isBlank()) return Result.ReloadOnly("context")
        if (rawState.isNullOrBlank()) return Result.ReloadOnly("null-state")
        if (engineBuild != SUPPORTED_ENGINE_BUILD) return Result.ReloadOnly("unsupported-engine")
        if (generation < 0) return Result.ReloadOnly("generation")

        val parsed = try {
            RecoveryJson.parse(rawState)
        } catch (_: Exception) {
            return Result.ReloadOnly("unparseable")
        }
        @Suppress("UNCHECKED_CAST")
        val root = parsed as? Map<String, Any?> ?: return Result.ReloadOnly("unknown-schema")

        return sanitizeParsed(root)
    }

    /** Map-input overload for fixtures/tests without JSON encoding first. */
    fun sanitizeParsed(root: Map<String, Any?>): Result {
        // Unknown schema versions are RELOAD_ONLY (no opaque write).
        val declaredVersion = root["version"] ?: root["schemaVersion"]
        if (declaredVersion != null) {
            val versionNumber = when (declaredVersion) {
                is Number -> declaredVersion.toLong()
                is String -> declaredVersion.toLongOrNull()
                else -> null
            }
            if (versionNumber != null && versionNumber != CHECKPOINT_VERSION.toLong()) {
                return Result.ReloadOnly("unknown-schema-version")
            }
            if (versionNumber == null) return Result.ReloadOnly("unknown-schema-version")
        }

        val rawHistory = root["history"] ?: root["entries"] ?: root["items"]
        if (rawHistory !is List<*>) return Result.ReloadOnly("no-history")

        val rawIndex = root["currentIndex"] ?: root["index"] ?: root["activeIndex"]
        val requestedIndex = when (rawIndex) {
            is Number -> rawIndex.toInt()
            is String -> rawIndex.toIntOrNull()
            null -> null
            else -> null
        }

        val topEntries = ArrayList<SanitizedEntry>()
        val nestedExtras = ArrayList<SanitizedEntry>()
        for (item in rawHistory) {
            collectTopLevel(item, topEntries, nestedExtras)
        }
        if (topEntries.isEmpty()) return Result.ReloadOnly("no-safe-history")

        // Index and fallback cover top-level entries only; nested frames never
        // shift the current position.
        val currentIndex = when {
            requestedIndex == null -> topEntries.lastIndex
            else -> requestedIndex.coerceIn(0, topEntries.lastIndex)
        }
        val entries = ArrayList<SanitizedEntry>(topEntries.size + nestedExtras.size)
        entries.addAll(topEntries)
        entries.addAll(nestedExtras)

        val historyJson = entries.map { entry ->
            linkedMapOf<String, Any?>(
                "domain" to entry.domainLabel,
                "scrollX" to entry.scrollX,
                "scrollY" to entry.scrollY,
                "url" to entry.safeUrl,
                "zoom" to entry.zoom,
            )
        }
        val canonical = linkedMapOf<String, Any?>(
            "currentIndex" to currentIndex,
            "history" to historyJson,
            "version" to CHECKPOINT_VERSION,
        )
        val serialized = RecoveryJson.stringify(canonical)

        // Same-context canonical round-trip must be stable; otherwise RELOAD_ONLY.
        val roundTrip = try {
            val reparsed = RecoveryJson.parse(serialized)
            RecoveryJson.stringify(reparsed) == serialized
        } catch (_: Exception) {
            false
        }
        if (!roundTrip) return Result.ReloadOnly("round-trip-failed")

        val fallback = entries[currentIndex]
        return Result.Allowed(
            SanitizedCheckpoint(
                sanitizedState = serialized,
                safeFallbackUrl = fallback.safeUrl,
                domainLabel = fallback.domainLabel,
                historySize = entries.size,
                currentIndex = currentIndex,
            ),
        )
    }

    private data class SanitizedEntry(
        val safeUrl: String,
        val domainLabel: String,
        val scrollX: Long,
        val scrollY: Long,
        val zoom: Double,
    )

    private val NESTED_KEYS = listOf("children", "frames", "childFrames")

    /**
     * Collect one top-level history entry plus its nested frames (bounded
     * depth) into extras. Only top-level entries drive the history index.
     */
    private fun collectTopLevel(
        raw: Any?,
        top: MutableList<SanitizedEntry>,
        extras: MutableList<SanitizedEntry>,
    ) {
        if (raw !is Map<*, *>) return
        @Suppress("UNCHECKED_CAST")
        val map = raw as Map<String, Any?>
        extractEntry(map)?.let { top.add(it) }
        for (key in NESTED_KEYS) {
            val nested = map[key]
            if (nested is List<*>) {
                for (child in nested) collectNested(child, extras, depth = 1)
            }
        }
    }

    private fun collectNested(raw: Any?, extras: MutableList<SanitizedEntry>, depth: Int) {
        if (depth > MAX_NESTING_DEPTH) return
        if (raw !is Map<*, *>) return
        @Suppress("UNCHECKED_CAST")
        val map = raw as Map<String, Any?>
        extractEntry(map)?.let { extras.add(it) }
        for (key in NESTED_KEYS) {
            val nested = map[key]
            if (nested is List<*>) {
                for (child in nested) collectNested(child, extras, depth + 1)
            }
        }
    }

    private fun extractEntry(map: Map<String, Any?>): SanitizedEntry? {
        val rawUrl = (map["url"] as? String) ?: (map["uri"] as? String)
        val safe = SafeNavigationUrl.produce(rawUrl) ?: return null
        return SanitizedEntry(
            safeUrl = safe,
            domainLabel = SafeNavigationUrl.domainLabel(safe),
            scrollX = coerceScroll(map["scrollX"] ?: nestedScroll(map, "x")),
            scrollY = coerceScroll(map["scrollY"] ?: nestedScroll(map, "y")),
            zoom = coerceZoom(map["zoom"] ?: map["scale"] ?: map["zoomLevel"]),
        )
    }

    private fun nestedScroll(map: Map<String, Any?>, axis: String): Any? {
        val scroll = map["scroll"] as? Map<*, *> ?: return null
        @Suppress("UNCHECKED_CAST")
        val typed = scroll as? Map<String, Any?> ?: return null
        return typed[axis]
    }

    private fun coerceScroll(raw: Any?): Long {
        val value = when (raw) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull() ?: return 0L
            else -> return 0L
        }
        return value.coerceIn(0L, 100_000L)
    }

    private fun coerceZoom(raw: Any?): Double {
        val value = when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull() ?: return 1.0
            else -> return 1.0
        }
        if (value.isNaN() || value.isInfinite()) return 1.0
        return value.coerceIn(0.1, 10.0)
    }
}
