package com.flowlynx.browser.recovery

import com.flowlynx.browser.storage.SafeNavigationUrl

/** Exact allowlist for the pinned Gecko SessionState, never a raw snapshot store. */
object SessionCheckpointSanitizer {
    const val CHECKPOINT_VERSION = 3
    const val SUPPORTED_ENGINE_BUILD = "147.0.20260212191108"

    data class SanitizedCheckpoint(
        val sanitizedState: String,
        val safeFallbackUrl: String,
        val recoveryUrl: String,
        /** RAM-only identity of the engine document before destination reduction. */
        val sourceDocumentUrl: String,
        val domainLabel: String,
        val historySize: Int,
        val currentIndex: Int,
    )
    sealed interface Result {
        data class Allowed(val checkpoint: SanitizedCheckpoint) : Result
        data class ReloadOnly(val reason: String) : Result
    }

    /** Gecko history.index is one-based; Java gotoHistoryIndex uses zero-based offsets. */
    data class EngineHistory(val entries: List<*>, val currentOffset: Int)

    fun engineHistory(root: Map<*, *>): EngineHistory? {
        if (root.containsKey("version") || root.containsKey("schemaVersion")) return null
        val history = root["history"] as? Map<*, *> ?: return null
        val entries = history["entries"] as? List<*> ?: return null
        val index = integer(history["index"]) ?: return null
        if (entries.isEmpty() || index !in 1L..entries.size.toLong()) return null
        return EngineHistory(entries, index.toInt() - 1)
    }

    fun sanitize(rawState: String?, tabId: String, workspaceId: String, generation: Long,
                 engineBuild: String, isPrivate: Boolean): Result {
        if (isPrivate) return Result.ReloadOnly("private")
        if (tabId.isBlank() || workspaceId.isBlank() || generation < 0) return Result.ReloadOnly("context")
        if (engineBuild != SUPPORTED_ENGINE_BUILD) return Result.ReloadOnly("unsupported-engine")
        val root = rawState?.let { RecoveryJson.parseObject(it) } ?: return Result.ReloadOnly("unparseable")
        return sanitizeParsed(root)
    }

    fun sanitizeParsed(root: Map<String, Any?>): Result {
        val history = engineHistory(root) ?: return Result.ReloadOnly("unknown-schema")
        val safeEntries = history.entries.mapIndexedNotNull { offset, raw ->
            val entry = raw as? Map<*, *> ?: return@mapIndexedNotNull null
            val safe = RecoveryDestinationPolicy.produce(entry["url"] as? String) ?: return@mapIndexedNotNull null
            offset to linkedMapOf<String, Any?>("url" to safe)
        }
        // Position belongs to the original current document, never the next eligible row.
        val current = safeEntries.indexOfFirst { it.first == history.currentOffset }
        if (current < 0) return Result.ReloadOnly("unsafe-current-entry")
        val recoveryUrl = safeEntries[current].second["url"] as String
        val fallback = SafeNavigationUrl.produce(recoveryUrl) ?: return Result.ReloadOnly("unsafe-current-entry")
        val sourceDocumentUrl = (history.entries[history.currentOffset] as Map<*, *>)["url"] as String
        val output = linkedMapOf<String, Any?>(
            "history" to linkedMapOf("entries" to safeEntries.map { it.second }, "index" to current + 1),
        )
        // Frame trees are deliberately omitted; they are neither top-level history nor safe position data.
        val scrollData = root["scrolldata"] as? Map<*, *>
        val position = linkedMapOf<String, Any?>()
        val scroll = scrollData?.get("scroll") as? String
        if (scroll != null) {
            val axes = scroll.split(',')
            if (axes.size == 2) {
                val x = axes[0].toLongOrNull()
                val y = axes[1].toLongOrNull()
                if (x != null && y != null && x in 0..100_000 && y in 0..100_000) position["scroll"] = "$x,$y"
            }
        }
        val zoom = scrollData?.get("zoom") as? Map<*, *>
        val resolution = (zoom?.get("resolution") as? Number)?.toDouble()
        val display = zoom?.get("displaySize") as? Map<*, *>
        val width = integer(display?.get("width"))
        val height = integer(display?.get("height"))
        if (resolution != null && resolution.isFinite() && resolution in 0.1..10.0 &&
            width != null && height != null && width in 1..100_000 && height in 1..100_000) {
            position["zoom"] = linkedMapOf("resolution" to resolution,
                "displaySize" to linkedMapOf("width" to width, "height" to height))
        }
        if (position.isNotEmpty()) output["scrolldata"] = position
        return Result.Allowed(SanitizedCheckpoint(RecoveryJson.stringify(output), fallback, recoveryUrl, sourceDocumentUrl,
            SafeNavigationUrl.domainLabel(fallback), safeEntries.size, current))
    }

    private fun integer(value: Any?): Long? {
        val number = value as? Number ?: return null
        val d = number.toDouble()
        return if (d.isFinite() && d == number.toLong().toDouble()) number.toLong() else null
    }
}
