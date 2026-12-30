package com.flowlynx.browser.downloads

import com.flowlynx.browser.storage.SafeNavigationUrl
import java.util.Locale

/**
 * Pure-JVM Download Manager state model, status transitions, formatting, and
 * Private Mode RAM-only isolation rules (v1.5.1).
 *
 * Never persists raw query-bearing download URLs: only lowercase [originHost],
 * sanitized [fileName], MIME type, byte counts, and local content URI.
 */
object DownloadManagerPolicy {

    const val MAX_STORED_DOWNLOADS: Int = 500

    enum class DownloadStatus(val wireValue: String) {
        PENDING("PENDING"),
        RUNNING("RUNNING"),
        PAUSED("PAUSED"),
        SUCCESSFUL("SUCCESSFUL"),
        FAILED("FAILED"),
        CANCELLED("CANCELLED");

        val isActive: Boolean
            get() = this == PENDING || this == RUNNING || this == PAUSED

        val isTerminal: Boolean
            get() = this == SUCCESSFUL || this == FAILED || this == CANCELLED

        companion object {
            fun fromWire(raw: String?): DownloadStatus =
                entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: FAILED
        }
    }

    enum class FileCategory {
        PDF,
        APK,
        IMAGE,
        ARCHIVE,
        AUDIO,
        VIDEO,
        DOCUMENT,
        GENERIC,
    }

    data class DownloadItem(
        val id: String,
        val systemDownloadId: Long,
        val fileName: String,
        val mimeType: String?,
        val originHost: String,
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val status: DownloadStatus,
        val createdAtEpochMs: Long,
        val localUri: String?,
        val isPrivate: Boolean = false,
        val fileMissing: Boolean = false,
        val canRetry: Boolean = false,
    ) {
        val progressFraction: Float?
            get() = if (totalBytes > 0L) {
                (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }

        val progressPercent: Int?
            get() = progressFraction?.let { (it * 100f).toInt().coerceIn(0, 100) }

        val category: FileCategory
            get() = categorizeFile(fileName, mimeType)
    }

    data class DownloadsPanelState(
        val active: List<DownloadItem>,
        val finished: List<DownloadItem>,
    ) {
        val activeCount: Int get() = active.size
        val isEmpty: Boolean get() = active.isEmpty() && finished.isEmpty()
        val hasCompletedToClear: Boolean get() = finished.isNotEmpty()
    }

    /** Private downloads stay RAM-only and must never enter Room. */
    fun allowsDurablePersistence(isPrivate: Boolean): Boolean = !isPrivate

    /** Extract privacy-safe lowercase origin host from a validated URL. */
    fun sanitizeOriginHost(rawUrl: String?): String {
        val safe = SafeNavigationUrl.produce(rawUrl) ?: return ""
        return SafeNavigationUrl.domainLabel(safe)
    }

    /**
     * Build the panel view state:
     * - Private mode shows ONLY RAM-only private downloads (never leaks standard
     *   downloads into a private workspace, and private downloads never leak
     *   into standard workspaces).
     * - Standard mode shows ONLY standard downloads.
     */
    fun buildPanelState(
        standardItems: List<DownloadItem>,
        privateItems: List<DownloadItem>,
        isPrivateWorkspace: Boolean,
    ): DownloadsPanelState {
        val scoped = if (isPrivateWorkspace) {
            privateItems.filter { it.isPrivate }
        } else {
            standardItems.filterNot { it.isPrivate }
        }.sortedByDescending { it.createdAtEpochMs }

        val active = scoped.filter { it.status.isActive }
        val finished = scoped.filter { it.status.isTerminal }
        return DownloadsPanelState(active = active, finished = finished)
    }

    /** Active download count badge for the 3-dot Page Menu (scoped to privacy class). */
    fun activeBadge(
        standardItems: List<DownloadItem>,
        privateItems: List<DownloadItem>,
        isPrivateWorkspace: Boolean,
    ): String? {
        val count = buildPanelState(standardItems, privateItems, isPrivateWorkspace).activeCount
        return if (count > 0) count.toString() else null
    }

    /**
     * Map Android's `DownloadManager.STATUS_*` integer constants cleanly without
     * importing Android framework classes into pure-JVM logic.
     */
    fun fromAndroidDownloadStatus(androidStatus: Int): DownloadStatus = when (androidStatus) {
        1 -> DownloadStatus.PENDING     // DownloadManager.STATUS_PENDING
        2 -> DownloadStatus.RUNNING     // DownloadManager.STATUS_RUNNING
        4 -> DownloadStatus.PAUSED      // DownloadManager.STATUS_PAUSED
        8 -> DownloadStatus.SUCCESSFUL  // DownloadManager.STATUS_SUCCESSFUL
        16 -> DownloadStatus.FAILED     // DownloadManager.STATUS_FAILED
        else -> DownloadStatus.FAILED
    }

    fun categorizeFile(fileName: String, mimeType: String?): FileCategory {
        val mime = mimeType?.lowercase(Locale.US).orEmpty()
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return when {
            mime == "application/pdf" || ext == "pdf" -> FileCategory.PDF
            mime == "application/vnd.android.package-archive" || ext == "apk" || ext == "apks" || ext == "xapk" -> FileCategory.APK
            mime.startsWith("image/") || ext in setOf("png", "jpg", "jpeg", "webp", "gif", "svg", "avif", "heic") -> FileCategory.IMAGE
            mime.startsWith("audio/") || ext in setOf("mp3", "wav", "ogg", "flac", "m4a", "opus", "aac") -> FileCategory.AUDIO
            mime.startsWith("video/") || ext in setOf("mp4", "webm", "mkv", "mov", "avi") -> FileCategory.VIDEO
            mime in setOf("application/zip", "application/x-zip-compressed", "application/gzip", "application/x-tar", "application/x-7z-compressed", "application/x-rar-compressed") ||
                ext in setOf("zip", "gz", "tar", "tgz", "7z", "rar", "xz", "bz2") -> FileCategory.ARCHIVE
            mime.startsWith("text/") || ext in setOf("txt", "csv", "md", "json", "xml", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "epub") -> FileCategory.DOCUMENT
            else -> FileCategory.GENERIC
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / kb)
            bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / mb)
            else -> String.format(Locale.US, "%.2f GB", bytes / gb)
        }
    }

    fun statusSummary(item: DownloadItem): String = when (item.status) {
        DownloadStatus.PENDING -> "Starting download..."
        DownloadStatus.RUNNING -> {
            val pct = item.progressPercent
            if (item.totalBytes > 0L && pct != null) {
                "${formatBytes(item.bytesDownloaded)} / ${formatBytes(item.totalBytes)} ($pct%)"
            } else if (item.bytesDownloaded > 0L) {
                "${formatBytes(item.bytesDownloaded)} downloaded"
            } else {
                "Downloading..."
            }
        }
        DownloadStatus.PAUSED -> "Paused"
        DownloadStatus.SUCCESSFUL -> {
            if (item.fileMissing) {
                "File moved or deleted"
            } else if (item.totalBytes > 0L) {
                formatBytes(item.totalBytes)
            } else {
                "Completed"
            }
        }
        DownloadStatus.FAILED -> "Download failed"
        DownloadStatus.CANCELLED -> "Cancelled"
    }

    /** Items retained after "Clear Completed": active downloads stay untouched. */
    fun itemsAfterClearCompleted(items: List<DownloadItem>): List<DownloadItem> =
        items.filter { it.status.isActive }
}
