package com.flowlynx.browser.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.graphics.Bitmap
import android.util.LruCache
import java.util.Collections
import java.util.UUID

/**
 * Spec 4.3 bounded RAM-only tab preview store.
 *
 * Previews are captured only on foreground-tab deactivation (see
 * `MainActivity.attachSession`), keyed by stable tab UUID, and held in a
 * fixed byte-budget [LruCache] that lives in RAM only. Nothing here ever
 * touches files, DataStore, Room, image-loader caches, logs, saved state, or
 * backups — for standard and private tabs alike.
 *
 * Capture stays disabled until [configure] runs (called once from
 * `MainActivity.onCreate`), so the byte budget is always preconfigured
 * before the first capture. Private entries are tracked in [privateIds] so
 * [evictAllPrivate] and hard-close [remove] calls drop their references
 * immediately; composed images release their immutable references on disposal.
 *
 * The nested [PreviewBudget] plus the pure sizing/status helpers carry no
 * Android calls so the byte-budget eviction math and card-status mapping
 * stay JVM-unit-testable.
 */
object TabPreviewCache {
    var revision by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    /** Native allocations remain charged until completion, even after invalidation.
     * Duplicate/burst requests coalesce into the existing single global flight.
     */
    class CaptureRequests(private val maxInFlight: Int = 1) {
        private data class Request(val id: UUID, var valid: Boolean = true)
        private var sequence = 0L
        private val pending = mutableMapOf<Long, Request>()
        @Synchronized fun begin(id: UUID): Long? {
            if (pending.size >= maxInFlight || pending.values.any { it.id == id }) return null
            return (++sequence).also { pending[it] = Request(id) }
        }
        @Synchronized fun isCurrent(id: UUID, token: Long): Boolean = pending[token]?.let { it.id == id && it.valid } == true
        @Synchronized fun complete(id: UUID, token: Long): Boolean {
            val request = pending[token] ?: return false
            if (request.id != id) return false
            pending.remove(token)
            return request.valid
        }
        @Synchronized fun invalidate(id: UUID) { pending.values.filter { it.id == id }.forEach { it.valid = false } }
        @Synchronized fun clear() { pending.values.forEach { it.valid = false } }
        @Synchronized fun inFlightCount(): Int = pending.size
    }
    val captureRequests = CaptureRequests()


    /** Fixed RAM budget for all cached previews (standard + private). */
    const val MAX_PREVIEW_BUDGET_BYTES: Int = 12 * 1024 * 1024

    /** Captures are downscaled so the longest edge fits this (px). */
    const val PREVIEW_MAX_DIM_PX: Int = 1600

    /** ARGB_8888 bytes per pixel used for budget math. */
    const val PREVIEW_BYTES_PER_PX: Int = 4

    /** Smallest usable surface edge (px); anything smaller is ineligible. */
    const val MIN_SURFACE_EDGE_PX: Int = 1

    /** Largest surface edge (px) accepted for capture; beyond it is ineligible. */
    const val MAX_SURFACE_EDGE_PX: Int = 4096

    /** Bounded wait for `capturePixels()` before releasing the outgoing session. */
    const val CAPTURE_BEFORE_RELEASE_TIMEOUT_MS: Long = 180L

    /**
     * True when `attachSession` should wait briefly for the outgoing tab's
     * pixel capture before calling `setActive(false)` / `releaseSession()`, so
     * GPU pixels are not yanked away mid-capture.
     */
    fun shouldDeferReleaseForCapture(
        isCaptureEligible: Boolean,
        sameSession: Boolean,
    ): Boolean = isCaptureEligible && !sameSession

    /**
     * Pure-JVM byte-budget LRU ledger mirroring the Android store's eviction
     * order. The production [LruCache] owns real bitmaps; this ledger owns
     * only ids + byte sizes so budget math is unit-testable without bitmaps.
     */
    class PreviewBudget(val maxBytes: Int) {
        data class PutResult(val stored: Boolean, val evicted: List<UUID>)

        private val entries = LinkedHashMap<UUID, Int>(16, 0.75f, true)
        var currentBytes: Int = 0
            private set

        fun put(id: UUID, bytes: Int): PutResult {
            val size = bytes.coerceAtLeast(0)
            if (size > maxBytes.coerceAtLeast(0)) return PutResult(false, emptyList())
            entries.remove(id)?.let { currentBytes -= it }
            val evicted = mutableListOf<UUID>()
            val budget = maxBytes.coerceAtLeast(0)
            val iterator = entries.entries.iterator()
            while (currentBytes + size > budget && iterator.hasNext()) {
                val eldest = iterator.next()
                currentBytes -= eldest.value
                evicted.add(eldest.key)
                iterator.remove()
            }
            if (currentBytes + size > budget) {
                return PutResult(false, evicted)
            }
            entries[id] = size
            currentBytes += size
            return PutResult(true, evicted)
        }

        fun get(id: UUID): Int? = entries[id]

        fun remove(id: UUID): Boolean {
            val size = entries.remove(id) ?: return false
            currentBytes = (currentBytes - size).coerceAtLeast(0)
            return true
        }

        fun keysInLruOrder(): List<UUID> = entries.keys.toList()

        fun clear() {
            entries.clear()
            currentBytes = 0
        }
    }

    /** Budget bytes for a `width × height` ARGB_8888 capture. */
    fun bytesForDimensions(width: Int, height: Int): Long =
        width.coerceAtLeast(0).toLong() * height.coerceAtLeast(0).toLong() * PREVIEW_BYTES_PER_PX

    /**
     * Downscale box for a capture surface: longest edge becomes
     * [PREVIEW_MAX_DIM_PX], aspect preserved, never upscaled. Returns
     * `0 × 0` for degenerate input (caller treats it as ineligible).
     */
    fun scaledDimensions(srcWidth: Int, srcHeight: Int): Pair<Int, Int> {
        if (srcWidth <= 0 || srcHeight <= 0) return 0 to 0
        val longest = maxOf(srcWidth, srcHeight)
        if (longest <= PREVIEW_MAX_DIM_PX) return srcWidth to srcHeight
        val scale = PREVIEW_MAX_DIM_PX.toDouble() / longest.toDouble()
        val w = (srcWidth * scale).toInt().coerceAtLeast(1)
        val h = (srcHeight * scale).toInt().coerceAtLeast(1)
        return w to h
    }

    /**
     * Pure blank-frame decision over a sampled capture: true when there is
     * no page signal — degenerate size or every sample equals the first
     * pixel (e.g. an uncomposited surface placeholder). No Bitmap dependency
     * so the decision stays JVM-unit-testable; callers pass a bounded
     * sample of the capture.
     */
    fun isBlankCapture(
        width: Int,
        height: Int,
        firstPixel: Int,
        sampledPixels: IntArray,
    ): Boolean {
        if (width <= 0 || height <= 0) return true
        for (pixel in sampledPixels) {
            if (pixel != firstPixel) return false
        }
        return true
    }

    /**
     * Capture gate: the surface must be sanely sized, the outgoing tab must
     * hold a live session, and the budget must be configured. Anything else
     * leaves the card without a preview (fallback icon renders instead) and
     * browsing never blocks.
     */
    fun isEligibleForCapture(
        surfaceWidth: Int,
        surfaceHeight: Int,
        hasSession: Boolean,
        isCaptureEnabled: Boolean,
    ): Boolean {
        if (!isCaptureEnabled || !hasSession) return false
        if (surfaceWidth !in MIN_SURFACE_EDGE_PX..MAX_SURFACE_EDGE_PX) return false
        if (surfaceHeight !in MIN_SURFACE_EDGE_PX..MAX_SURFACE_EDGE_PX) return false
        return true
    }

    // --- Android RAM-only store (device only; never touched by JVM tests). ---

    @Volatile
    private var store: LruCache<UUID, Bitmap>? = null

    private val privateIds: MutableSet<UUID> =
        Collections.synchronizedSet(LinkedHashSet())

    /** True once [configure] has installed the byte budget. */
    @Volatile
    var isCaptureEnabled: Boolean = false
        private set

    /**
     * Install the fixed byte budget before any capture. Idempotent: the
     * first call creates the store, later calls only resize it (entries are
     * kept, over-budget eldest entries are evicted by the cache itself).
     */
    @Synchronized
    fun configure(budgetBytes: Int = MAX_PREVIEW_BUDGET_BYTES) {
        val budget = budgetBytes.coerceAtLeast(1)
        try {
            val existing = store
            if (existing == null) {
                store = object : LruCache<UUID, Bitmap>(budget) {
                    override fun sizeOf(key: UUID?, value: Bitmap?): Int {
                        val bmp = value ?: return 0
                        return try {
                            bmp.byteCount
                        } catch (_: Exception) {
                            bytesForDimensions(bmp.width, bmp.height)
                                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                        }
                    }

                    override fun entryRemoved(
                        evicted: Boolean,
                        key: UUID?,
                        oldValue: Bitmap?,
                        newValue: Bitmap?,
                    ) {
                        if (evicted && key != null) {
                            try {
                                privateIds.remove(key)
                            } catch (_: Exception) {
                            }
                        }
                        // A composed card may still own this immutable bitmap for a frame.
                        // Drop cache ownership; let GC reclaim it after the UI releases it.
                        revision++
                    }
                }
            } else {
                try {
                    existing.resize(budget)
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
            return
        }
        isCaptureEnabled = true
    }

    /**
     * Store a capture for a deactivating foreground tab. The cache takes
     * ownership of [bitmap] on success; on failure the caller keeps it
     * (typically recycles immediately). Returns false when capture is not
     * enabled or the store is unavailable.
     */
    fun putOnDeactivate(tabId: UUID, bitmap: Bitmap, isPrivate: Boolean): Boolean {
        if (!isCaptureEnabled) return false
        val cache = try {
            store
        } catch (_: Exception) {
            null
        } ?: return false
        if (isPrivate) privateIds.add(tabId)
        return try {
            cache.put(tabId, bitmap)
            revision++
            true
        } catch (_: Exception) {
            try {
                privateIds.remove(tabId)
            } catch (_: Exception) {
            }
            false
        }
    }

    /** RAM-only lookup; null on miss, eviction, or post-restart (never retried). */
    fun get(tabId: UUID): Bitmap? {
        val cache = try {
            store
        } catch (_: Exception) {
            null
        } ?: return null
        return try {
            cache.get(tabId)
        } catch (_: Exception) {
            null
        }
    }

    fun hasPreview(tabId: UUID): Boolean = get(tabId) != null

    /** Drop one closed/moved tab and invalidate any in-flight capture immediately. */
    fun remove(tabId: UUID) {
        captureRequests.invalidate(tabId)
        revision++
        try {
            privateIds.remove(tabId)
        } catch (_: Exception) {
        }
        try {
            store?.remove(tabId)
        } catch (_: Exception) {
        }
    }

    /** Drop every private preview reference (private-workspace close). */
    fun evictAllPrivate() {
        captureRequests.clear()
        revision++
        val ids: List<UUID> = try {
            ArrayList(privateIds)
        } catch (_: Exception) {
            emptyList()
        }
        try {
            privateIds.clear()
        } catch (_: Exception) {
        }
        for (id in ids) {
            try {
                store?.remove(id)
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Trim cached preview bitmaps to [fraction] of the configured budget under
     * OS memory pressure (`0f` evicts all cached thumbnails while keeping
     * capture enabled for future tab switches).
     */
    fun trimToFraction(fraction: Float) {
        val cache = try {
            store
        } catch (_: Exception) {
            null
        } ?: return
        val clamped = fraction.coerceIn(0f, 1f)
        val targetBytes = (configuredBudgetBytes().toFloat() * clamped).toInt().coerceAtLeast(0)
        try {
            cache.trimToSize(targetBytes)
            revision++
        } catch (_: Exception) {
        }
    }

    /** Test/support escape hatch: drop cache references and invalidate all in-flight captures. */
    fun clear() {
        captureRequests.clear()
        revision++
        try {
            privateIds.clear()
        } catch (_: Exception) {
        }
        try {
            store?.evictAll()
        } catch (_: Exception) {
        }
    }

    fun configuredBudgetBytes(): Int = store?.maxSize() ?: MAX_PREVIEW_BUDGET_BYTES

    fun snapshotBytes(): Int = try {
        store?.size() ?: 0
    } catch (_: Exception) {
        0
    }
}
