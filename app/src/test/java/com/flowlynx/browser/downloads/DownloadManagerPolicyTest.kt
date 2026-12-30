package com.flowlynx.browser.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadManagerPolicyTest {

    @Test
    fun privateIsolationAndDurablePersistenceGuard() {
        assertTrue(DownloadManagerPolicy.allowsDurablePersistence(isPrivate = false))
        assertFalse(DownloadManagerPolicy.allowsDurablePersistence(isPrivate = true))
        assertEquals(
            "cdn.example.org",
            DownloadManagerPolicy.sanitizeOriginHost("https://CDN.Example.Org/file.pdf?sig=secret#hash"),
        )
        assertEquals(
            "",
            DownloadManagerPolicy.sanitizeOriginHost("https://user:pass@cdn.example.org/file.pdf"),
        )
    }

    @Test
    fun buildPanelState_scopesStrictlyByPrivacyClassAndPartitionsActiveVsFinished() {
        val stdActive = sampleItem("s1", DownloadManagerPolicy.DownloadStatus.RUNNING, isPrivate = false, created = 300L)
        val stdDone = sampleItem("s2", DownloadManagerPolicy.DownloadStatus.SUCCESSFUL, isPrivate = false, created = 200L)
        val privActive = sampleItem("p1", DownloadManagerPolicy.DownloadStatus.PENDING, isPrivate = true, created = 400L)
        val privDone = sampleItem("p2", DownloadManagerPolicy.DownloadStatus.SUCCESSFUL, isPrivate = true, created = 100L)

        val stdState = DownloadManagerPolicy.buildPanelState(
            standardItems = listOf(stdDone, stdActive),
            privateItems = listOf(privActive, privDone),
            isPrivateWorkspace = false,
        )
        assertEquals(listOf("s1"), stdState.active.map { it.id })
        assertEquals(listOf("s2"), stdState.finished.map { it.id })
        assertEquals("1", DownloadManagerPolicy.activeBadge(listOf(stdDone, stdActive), listOf(privActive), false))

        val privState = DownloadManagerPolicy.buildPanelState(
            standardItems = listOf(stdDone, stdActive),
            privateItems = listOf(privDone, privActive),
            isPrivateWorkspace = true,
        )
        assertEquals(listOf("p1"), privState.active.map { it.id })
        assertEquals(listOf("p2"), privState.finished.map { it.id })
        assertNull(DownloadManagerPolicy.activeBadge(listOf(stdActive), listOf(privDone), isPrivateWorkspace = true))
    }

    @Test
    fun statusSummaryFormattingAndMissingFileHandling() {
        val running = sampleItem(
            id = "r1",
            status = DownloadManagerPolicy.DownloadStatus.RUNNING,
            bytesDownloaded = 1_048_576L,
            totalBytes = 2_097_152L,
        )
        assertEquals(50, running.progressPercent)
        assertEquals("1.0 MB / 2.0 MB (50%)", DownloadManagerPolicy.statusSummary(running))

        val missing = sampleItem(
            id = "m1",
            status = DownloadManagerPolicy.DownloadStatus.SUCCESSFUL,
            totalBytes = 2048L,
            fileMissing = true,
        )
        assertEquals("File moved or deleted", DownloadManagerPolicy.statusSummary(missing))

        val ok = sampleItem(
            id = "ok1",
            status = DownloadManagerPolicy.DownloadStatus.SUCCESSFUL,
            totalBytes = 2048L,
            fileMissing = false,
        )
        assertEquals("2.0 KB", DownloadManagerPolicy.statusSummary(ok))

        val remaining = DownloadManagerPolicy.itemsAfterClearCompleted(listOf(running, missing, ok))
        assertEquals(listOf("r1"), remaining.map { it.id })
    }

    @Test
    fun categorizeFile_recognizesCommonTypes() {
        assertEquals(DownloadManagerPolicy.FileCategory.PDF, DownloadManagerPolicy.categorizeFile("invoice.pdf", "application/pdf"))
        assertEquals(DownloadManagerPolicy.FileCategory.APK, DownloadManagerPolicy.categorizeFile("flowlynx.apk", null))
        assertEquals(DownloadManagerPolicy.FileCategory.IMAGE, DownloadManagerPolicy.categorizeFile("photo.webp", "image/webp"))
        assertEquals(DownloadManagerPolicy.FileCategory.ARCHIVE, DownloadManagerPolicy.categorizeFile("bundle.zip", null))
        assertEquals(DownloadManagerPolicy.FileCategory.AUDIO, DownloadManagerPolicy.categorizeFile("song.mp3", "audio/mpeg"))
        assertEquals(DownloadManagerPolicy.FileCategory.VIDEO, DownloadManagerPolicy.categorizeFile("clip.mp4", "video/mp4"))
        assertEquals(DownloadManagerPolicy.FileCategory.GENERIC, DownloadManagerPolicy.categorizeFile("mystery.bin", null))
    }

    private fun sampleItem(
        id: String,
        status: DownloadManagerPolicy.DownloadStatus,
        isPrivate: Boolean = false,
        created: Long = 100L,
        bytesDownloaded: Long = 0L,
        totalBytes: Long = -1L,
        fileMissing: Boolean = false,
    ) = DownloadManagerPolicy.DownloadItem(
        id = id,
        systemDownloadId = 42L,
        fileName = "sample.pdf",
        mimeType = "application/pdf",
        originHost = "example.com",
        bytesDownloaded = bytesDownloaded,
        totalBytes = totalBytes,
        status = status,
        createdAtEpochMs = created,
        localUri = "content://downloads/42",
        isPrivate = isPrivate,
        fileMissing = fileMissing,
    )
}
