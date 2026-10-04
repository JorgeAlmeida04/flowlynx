package com.flowlynx.browser.extensions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files

class ExtensionInstallerTest {

    @Test
    fun acceptsDirectHttpsXpi() {
        assertEquals(
            "https://example.com/addon.xpi",
            ExtensionInstaller.validateRemoteXpiUrl("https://example.com/addon.xpi"),
        )
        assertEquals(
            "https://example.com:8443/dir/tool.XPI",
            ExtensionInstaller.validateRemoteXpiUrl("  https://example.com:8443/dir/tool.XPI  "),
        )
    }

    @Test
    fun rejectsHttpAndUnsupportedSchemes() {
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("http://example.com/addon.xpi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("ftp://example.com/addon.xpi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("file:///tmp/addon.xpi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("about:config"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("data:text/plain,hi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("javascript:alert(1)"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("example.com/addon.xpi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl(null))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("   "))
    }

    @Test
    fun rejectsNonXpiPaths() {
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/addon.zip"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com"))
    }

    @Test
    fun rejectsUnsafeUriParts() {
        // userinfo
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://user:pass@example.com/a.xpi"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://user@example.com/a.xpi"))
        // query / fragment never ride along
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/a.xpi?x=1"))
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/a.xpi#sig"))
        // traversal
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/../a.xpi"))
        // whitespace
        assertNull(ExtensionInstaller.validateRemoteXpiUrl("https://example.com/a b.xpi"))
    }

    @Test
    fun stagingName_blocksTraversal() {
        assertEquals("evil.xpi", ExtensionInstaller.sanitizeStagingName("../../evil.xpi"))
        assertEquals("evil.xpi", ExtensionInstaller.sanitizeStagingName("C:\\tmp\\evil.xpi"))
        assertEquals("extension.xpi", ExtensionInstaller.sanitizeStagingName(null))
        assertEquals("extension.xpi", ExtensionInstaller.sanitizeStagingName(""))
        val suffixed = ExtensionInstaller.sanitizeStagingName("addon")
        assertTrue(suffixed.endsWith(".xpi"))
        assertFalse('/' in suffixed)
        assertFalse('\\' in suffixed)
        assertFalse(".." in suffixed)
    }

    @Test
    fun stagingFile_staysInsideStagingDir() {
        val cache = Files.createTempDirectory("ext-cache").toFile()
        try {
            val staged = ExtensionInstaller.stagingFile(cache, "../../evil.xpi")
            assertEquals(File(cache, ExtensionInstaller.STAGING_DIR_NAME), staged.parentFile)
            assertEquals("evil.xpi", staged.name)
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun copyBounded_successAndCleanup() {
        val cache = Files.createTempDirectory("ext-copy").toFile()
        try {
            val dest = ExtensionInstaller.stagingFile(cache, "tool.xpi")
            val payload = ByteArray(4096) { it.toByte() }
            val result = ExtensionInstaller.copyBounded(ByteArrayInputStream(payload), dest, 8192)
            assertTrue(result is ExtensionInstaller.CopyResult.Success)
            assertEquals(4096L, (result as ExtensionInstaller.CopyResult.Success).bytesCopied)
            assertTrue(dest.isFile)
            ExtensionInstaller.deleteStaging(dest)
            assertFalse(dest.exists())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun copyBounded_tooLargeDeletesPartial() {
        val cache = Files.createTempDirectory("ext-large").toFile()
        try {
            val dest = ExtensionInstaller.stagingFile(cache, "big.xpi")
            val payload = ByteArray(4096) { 1 }
            val result = ExtensionInstaller.copyBounded(ByteArrayInputStream(payload), dest, 16)
            assertTrue(result is ExtensionInstaller.CopyResult.TooLarge)
            assertFalse(dest.exists())
        } finally {
            cache.deleteRecursively()
        }
    }

    @Test
    fun singlePromptGuard_resolvesExactlyOnce() {
        val guard = ExtensionInstaller.SinglePromptGuard()
        assertTrue(guard.tryResolve())
        assertFalse(guard.tryResolve())
        assertFalse(guard.tryResolve())
        assertTrue(guard.isResolved())
        guard.reset()
        assertFalse(guard.isResolved())
        assertTrue(guard.tryResolve())
    }

    @Test
    fun outcomeCodes_coverFailureMatrix() {
        assertEquals(
            ExtensionInstaller.OUTCOME_DOWNLOAD_FAILED,
            ExtensionInstaller.outcomeForInstallCode(-1),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_INVALID_XPI,
            ExtensionInstaller.outcomeForInstallCode(-3),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_UNSUPPORTED,
            ExtensionInstaller.outcomeForInstallCode(-11),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_UNSUPPORTED,
            ExtensionInstaller.outcomeForInstallCode(-12),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_CANCELLED,
            ExtensionInstaller.outcomeForInstallCode(-100),
        )
        assertEquals(
            ExtensionInstaller.OUTCOME_INSTALL_FAILED,
            ExtensionInstaller.outcomeForInstallCode(-999),
        )
    }

    @Test
    fun scopes_areDedupedAndBounded() {
        val scopes = ExtensionInstaller.sanitizeScopes(
            arrayOf("tabs", "tabs", "  "),
            arrayOf("*://*.example.com/*"),
            arrayOf("technicalAndInteraction"),
        )
        assertEquals(listOf("tabs", "*://*.example.com/*", "technicalAndInteraction"), scopes)
        val many = Array(100) { "perm$it" }
        assertTrue((ExtensionInstaller.sanitizeScopes(many, null, null).size) <= 50)
        val long = "p".repeat(250)
        assertEquals(
            listOf("p".repeat(ExtensionInstaller.MAX_SCOPE_LENGTH)),
            ExtensionInstaller.sanitizeScopes(arrayOf(long), null, null),
        )
    }

    @Test
    fun installedRow_labelsActiveAndDisabled() {
        assertEquals(
            "uBlock Origin (active)",
            ExtensionInstaller.formatInstalledRow("uBlock Origin", "ublock@example.com", true),
        )
        assertEquals(
            "Dark Reader (disabled)",
            ExtensionInstaller.formatInstalledRow("Dark Reader", "dark@example.com", false),
        )
    }

    @Test
    fun installedRow_fallsBackToId() {
        assertEquals(
            "my-id (active)",
            ExtensionInstaller.formatInstalledRow(null, "my-id", true),
        )
        assertEquals(
            "my-id (disabled)",
            ExtensionInstaller.formatInstalledRow("   ", "my-id", false),
        )
        assertEquals(
            "my-id (active)",
            ExtensionInstaller.formatInstalledRow("", "  my-id  ", true),
        )
    }

    @Test
    fun installedRow_truncatesToEightyChars() {
        val exact = "e".repeat(80)
        assertEquals(
            "$exact (disabled)",
            ExtensionInstaller.formatInstalledRow(exact, "id", false),
        )
        assertEquals(
            "n".repeat(80) + " (active)",
            ExtensionInstaller.formatInstalledRow("n".repeat(100), "id", true),
        )
    }

    @Test
    fun installedRow_rejectsBlank() {
        assertNull(ExtensionInstaller.formatInstalledRow(null, null, true))
        assertNull(ExtensionInstaller.formatInstalledRow(null, "   ", false))
        assertNull(ExtensionInstaller.formatInstalledRow("  ", "", true))
    }

    @Test
    fun installedRow_flattensNewlineControls() {
        assertEquals(
            "Evil Fake (active)",
            ExtensionInstaller.formatInstalledRow("Evil\nFake", "id", true),
        )
        assertEquals(
            "a  b (disabled)",
            ExtensionInstaller.formatInstalledRow("a\r\nb", "id", false),
        )
        assertEquals(
            "id (active)",
            ExtensionInstaller.formatInstalledRow("\n", "id", true),
        )
    }
}
