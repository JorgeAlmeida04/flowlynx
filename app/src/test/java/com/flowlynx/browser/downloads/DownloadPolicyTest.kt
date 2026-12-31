package com.flowlynx.browser.downloads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadPolicyTest {

    @Test
    fun resolve_prefersContentDispositionQuotedFilename() {
        val req = DownloadPolicy.resolve(
            url = "https://example.com/download?id=42",
            contentDisposition = """attachment; filename="Q4 Report.pdf"""",
            contentType = "application/pdf; charset=binary",
            isPrivate = false,
            fallbackEpochMs = 1000L,
        )!!
        assertEquals("https://example.com/download?id=42", req.url)
        assertEquals("Q4 Report.pdf", req.fileName)
        assertEquals("application/pdf", req.mimeType)
        assertFalse(req.isPrivate)
    }

    @Test
    fun resolve_prefersRfc5987FilenameStarOverPlainFilename() {
        val req = DownloadPolicy.resolve(
            url = "https://example.com/files/raw",
            contentDisposition = """attachment; filename="fallback.pdf"; filename*=UTF-8''invoice%202026.pdf""",
            contentType = "application/pdf",
            isPrivate = true,
            fallbackEpochMs = 1000L,
        )!!
        assertEquals("invoice 2026.pdf", req.fileName)
        assertTrue(req.isPrivate)
    }

    @Test
    fun resolve_neutralizesPathTraversalInDispositionHeader() {
        val req = DownloadPolicy.resolve(
            url = "https://example.com/get",
            contentDisposition = """attachment; filename="../../etc/evil.apk"""",
            contentType = "application/vnd.android.package-archive",
            isPrivate = false,
        )!!
        assertEquals("evil.apk", req.fileName)
    }

    @Test
    fun resolve_extractsFilenameFromUrlPathWhenNoDisposition() {
        val req = DownloadPolicy.resolve(
            url = "https://cdn.example.org/releases/flowlynx-v1.0.0-arm64-v8a.apk?token=abc",
            contentDisposition = null,
            contentType = "application/vnd.android.package-archive",
            isPrivate = false,
        )!!
        assertEquals("flowlynx-v1.0.0-arm64-v8a.apk", req.fileName)
        assertEquals("application/vnd.android.package-archive", req.mimeType)
    }

    @Test
    fun resolve_usesMimeExtensionOnFallbackName() {
        val req = DownloadPolicy.resolve(
            url = "https://example.com/",
            contentDisposition = null,
            contentType = "application/pdf",
            isPrivate = false,
            fallbackEpochMs = 123456L,
        )!!
        assertEquals("flowlynx_download_123456.pdf", req.fileName)
    }

    @Test
    fun resolve_dropsGenericOctetStreamMimeType() {
        val req = DownloadPolicy.resolve(
            url = "https://example.com/archive.zip",
            contentDisposition = null,
            contentType = "application/octet-stream",
            isPrivate = false,
        )!!
        assertEquals("archive.zip", req.fileName)
        assertNull(req.mimeType)
    }

    @Test
    fun resolve_rejectsNonHttpSchemes() {
        assertNull(DownloadPolicy.resolve("javascript:alert(1)", null, null, false))
        assertNull(DownloadPolicy.resolve("file:///etc/passwd", null, null, false))
        assertNull(DownloadPolicy.resolve("blob:https://example.com/abc", null, null, false))
        assertNull(DownloadPolicy.resolve("data:text/plain;base64,SGk=", null, null, false))
        assertNull(DownloadPolicy.resolve("", null, null, false))
    }

    @Test
    fun sanitizeFileName_preservesExtensionWhenClampingLongName() {
        val longName = "a".repeat(200) + ".tar.gz"
        val sanitized = DownloadPolicy.sanitizeFileName(longName)!!
        assertTrue(sanitized.length <= 120)
        assertTrue(sanitized.endsWith(".gz"))
    }

    @Test
    fun externalResponseRollback_restoresOfflineErrorAndSecurityState() {
        val snapshot = ExternalResponseRollbackPolicy.capture(
            pendingTargetUrl = "https://httpbin.org/response-headers?Content-Disposition=attachment",
            currentUrl = "http://thisdomaindoesnotexist12345.invalid/",
            title = "",
            isSecure = false,
            isOffline = true,
            isCrashed = false,
            certBlocked = false,
            restoreFailed = false,
            loadFailed = true,
        )
        val restored = ExternalResponseRollbackPolicy.resolveRollback(snapshot)!!
        assertEquals("http://thisdomaindoesnotexist12345.invalid/", restored.previousUrl)
        assertEquals(false, restored.previousIsSecure)
        assertTrue(restored.previousIsOffline)
        assertTrue(restored.previousLoadFailed)
        assertFalse(restored.previousCertBlocked)
        assertNull(ExternalResponseRollbackPolicy.resolveRollback(null))
    }

    @Test
    fun externalResponseRollback_restoresSecurePageStateOnDownloadUrl() {
        val snapshot = ExternalResponseRollbackPolicy.capture(
            pendingTargetUrl = "http://downloads.example.org/archive.zip",
            currentUrl = "https://example.com/docs",
            title = "Example Docs",
            isSecure = true,
            isOffline = false,
            isCrashed = false,
            certBlocked = false,
            restoreFailed = false,
            loadFailed = false,
        )
        val restored = ExternalResponseRollbackPolicy.resolveRollback(snapshot)!!
        assertEquals("https://example.com/docs", restored.previousUrl)
        assertEquals("Example Docs", restored.previousTitle)
        assertEquals(true, restored.previousIsSecure)
        assertFalse(restored.previousIsOffline)
    }
}
